package app.m1k3.ai.assistant.chat

import app.m1k3.ai.assistant.ai.BaseLlmEngine
import app.m1k3.ai.assistant.database.MaDatabase
import app.m1k3.ai.assistant.history.ConversationRepository
import app.m1k3.ai.assistant.mocks.MockBaseLlmEngine
import app.m1k3.ai.assistant.mocks.MockDeviceInfoProvider
import app.m1k3.ai.assistant.mocks.NoTools
import app.m1k3.ai.assistant.mocks.TestPreferencesStore
import app.m1k3.ai.assistant.mocks.WordsOnly
import app.m1k3.ai.assistant.test.TestDatabaseFactory
import app.m1k3.ai.domain.ai.GenerationConfig
import app.m1k3.ai.assistant.ai.GenerationResult
import app.m1k3.ai.domain.ai.LlmModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-07
 * Prior: none (new file).
 * Context: Kev, 2026-12-07: "the chat history needs some work.. was trying to get to an older
 * chat, and it's not showing". It was not hidden: "New chat" and every brain or engine switch
 * DELETED every message and every conversation, and each open of the app left an empty
 * conversation behind. A chat is kept until the person deletes it; these pin that.
 * Confidence: 0.8 (the view model against an in-memory database; the screens are seen on the emulator).
 * Review: Kev + claude-opus-5.5, 2026-12-17 — a new chat after an hour away (Kev: "new chat after time away please
 * pal"), on opening and on coming back to the front; the chat left is kept.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatScreenViewModelHistoryTest {
    private val testDispatcher = StandardTestDispatcher()
    private val project = "test_project"

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** An engine whose answers wait at [gate] when one is set, so a test can act while a turn is in flight. */
    private class Held(
        private val inner: MockBaseLlmEngine,
    ) : BaseLlmEngine by inner {
        var gate: CompletableDeferred<Unit>? = null

        override suspend fun generate(
            prompt: String,
            config: GenerationConfig,
        ): Result<GenerationResult> {
            gate?.await()
            return inner.generate(prompt, config)
        }

        override suspend fun generateStreaming(
            prompt: String,
            config: GenerationConfig,
            onToken: (String) -> Unit,
        ): Result<Unit> {
            gate?.await()
            return inner.generateStreaming(prompt, config, onToken)
        }
    }

    private fun viewModel(
        database: MaDatabase,
        initialModel: LlmModel = LlmModel.default,
        engine: BaseLlmEngine = MockBaseLlmEngine.withGreeting(),
        /** How far ahead of the real clock this view model's own clock runs: an hour or more is time away. */
        later: Long = 0L,
    ) = ChatScreenViewModel(
        toolRegistry = NoTools,
        processLlmOutput = WordsOnly,
        aiEngine = engine,
        conversationRepo = ConversationRepository(database),
        database = database,
        deviceInfo = MockDeviceInfoProvider.midRange(),
        preferences = TestPreferencesStore(),
        projectId = project,
        memoryManager = null,
        engineFactory = { MockBaseLlmEngine.withGreeting() },
        initialModel = initialModel,
        now = { kotlin.time.Clock.System.now().toEpochMilliseconds() + later },
    )

    private val hourAway = app.m1k3.ai.domain.chat.TimeAway.FRESH_AFTER_MS + 60_000

    private fun chats(database: MaDatabase) = ConversationRepository(database).getConversationsByProject(project)

    private fun words(
        database: MaDatabase,
        conversationId: Long,
    ) = database.messageQueries
        .getMessagesByConversation(conversationId)
        .executeAsList()
        .filter { it.role == "user" }
        .map { it.content }

    @Test
    fun `a new chat keeps the one before it`() =
        runTest(testDispatcher) {
            val database = TestDatabaseFactory.createInMemoryDatabase()
            val vm = viewModel(database)
            vm.initializeEngine()
            advanceUntilIdle()
            vm.sendSharedText("the first chat")
            advanceUntilIdle()

            vm.startNewChat()
            advanceUntilIdle()
            assertTrue(vm.uiState.value.messages.isEmpty(), "the new chat starts empty")
            vm.sendSharedText("the second chat")
            advanceUntilIdle()

            val kept = chats(database)
            assertEquals(2, kept.size)
            assertEquals(setOf(listOf("the first chat"), listOf("the second chat")), kept.map { words(database, it.id) }.toSet())
        }

    @Test
    fun `changing the brain keeps the chat it leaves`() =
        runTest(testDispatcher) {
            val database = TestDatabaseFactory.createInMemoryDatabase()
            val vm = viewModel(database, initialModel = LlmModel.Qwen35_2B)
            vm.initializeEngine()
            advanceUntilIdle()
            vm.sendSharedText("asked of Lil")
            advanceUntilIdle()

            vm.switchModel(LlmModel.Qwen35_0B8)
            advanceUntilIdle()

            assertTrue(vm.uiState.value.messages.isEmpty(), "the new brain starts a new chat")
            assertEquals(listOf(listOf("asked of Lil")), chats(database).map { words(database, it.id) })
        }

    @Test
    fun `the app opens on the last chat, and only that one`() =
        runTest(testDispatcher) {
            val database = TestDatabaseFactory.createInMemoryDatabase()
            val first = viewModel(database)
            first.initializeEngine()
            advanceUntilIdle()
            first.sendSharedText("an older chat")
            advanceUntilIdle()
            first.startNewChat()
            advanceUntilIdle()
            first.sendSharedText("the latest chat")
            advanceUntilIdle()

            val reopened = viewModel(database)
            advanceUntilIdle()

            assertEquals(listOf("the latest chat"), reopened.uiState.value.messages.filter { it.isUser }.map { it.text })
        }

    // Kev, 2026-12-17: "new chat after time away please pal". His log showed a tap on New chat within two
    // seconds of most opens.
    @Test
    fun `after an hour away the app opens on a new chat, and the last one is kept`() =
        runTest(testDispatcher) {
            val database = TestDatabaseFactory.createInMemoryDatabase()
            val first = viewModel(database)
            first.initializeEngine()
            advanceUntilIdle()
            first.sendSharedText("said this morning")
            advanceUntilIdle()

            val reopened = viewModel(database, later = hourAway)
            advanceUntilIdle()

            assertTrue(reopened.uiState.value.messages.isEmpty(), "a new chat")
            assertEquals(listOf(listOf("said this morning")), chats(database).map { words(database, it.id) })
        }

    @Test
    fun `within the hour the app opens on the last chat`() =
        runTest(testDispatcher) {
            val database = TestDatabaseFactory.createInMemoryDatabase()
            val first = viewModel(database)
            first.initializeEngine()
            advanceUntilIdle()
            first.sendSharedText("said a minute ago")
            advanceUntilIdle()

            val reopened = viewModel(database, later = 30 * 60 * 1000L)
            advanceUntilIdle()

            assertEquals(listOf("said a minute ago"), reopened.uiState.value.messages.filter { it.isUser }.map { it.text })
        }

    @Test
    fun `coming back to the front after an hour away starts a new chat, and sooner keeps it`() =
        runTest(testDispatcher) {
            val database = TestDatabaseFactory.createInMemoryDatabase()
            var ahead = 0L
            val vm =
                ChatScreenViewModel(
                    toolRegistry = NoTools,
                    processLlmOutput = WordsOnly,
                    aiEngine = MockBaseLlmEngine.withGreeting(),
                    conversationRepo = ConversationRepository(database),
                    database = database,
                    deviceInfo = MockDeviceInfoProvider.midRange(),
                    preferences = TestPreferencesStore(),
                    projectId = project,
                    memoryManager = null,
                    engineFactory = { MockBaseLlmEngine.withGreeting() },
                    now = { kotlin.time.Clock.System.now().toEpochMilliseconds() + ahead },
                )
            vm.initializeEngine()
            advanceUntilIdle()
            vm.sendSharedText("before lunch")
            advanceUntilIdle()

            val realNow = kotlin.time.Clock.System.now().toEpochMilliseconds()
            ahead = 10 * 60 * 1000L
            vm.freshAfterTimeAway(leftAt = realNow)
            advanceUntilIdle()
            assertTrue(vm.uiState.value.messages.isNotEmpty(), "ten minutes behind other apps is not away")

            ahead = hourAway
            vm.freshAfterTimeAway(leftAt = realNow)
            advanceUntilIdle()
            assertTrue(vm.uiState.value.messages.isEmpty(), "an hour is")
            assertEquals(1, chats(database).size, "the chat it left is kept")
        }

    // Final review of #995: the check ran each time the chat screen came back, so a chat opened from History, its
    // last message hours old, was left at once. A return counts the time M1K3 was behind other apps, not the chat's age.
    @Test
    fun `a chat opened from history is not left for being old`() =
        runTest(testDispatcher) {
            val database = TestDatabaseFactory.createInMemoryDatabase()
            val first = viewModel(database)
            first.initializeEngine()
            advanceUntilIdle()
            first.sendSharedText("yesterday's chat")
            advanceUntilIdle()
            val yesterday = chats(database).single().id

            val today = viewModel(database, later = hourAway * 20)
            advanceUntilIdle()
            assertTrue(today.openConversation(yesterday))
            advanceUntilIdle()
            // Five minutes behind other apps (a link, say), as the person reads it.
            today.freshAfterTimeAway(leftAt = kotlin.time.Clock.System.now().toEpochMilliseconds() + hourAway * 20 - 5 * 60 * 1000L)
            advanceUntilIdle()

            assertEquals(listOf("yesterday's chat"), today.uiState.value.messages.filter { it.isUser }.map { it.text })
        }

    @Test
    fun `opening the app leaves no empty chat behind`() =
        runTest(testDispatcher) {
            val database = TestDatabaseFactory.createInMemoryDatabase()
            repeat(3) {
                viewModel(database)
                advanceUntilIdle()
            }
            assertEquals(0, chats(database).size)
        }

    @Test
    fun `an older chat can be opened, and what is said next goes into it`() =
        runTest(testDispatcher) {
            val database = TestDatabaseFactory.createInMemoryDatabase()
            val vm = viewModel(database)
            vm.initializeEngine()
            advanceUntilIdle()
            vm.sendSharedText("about the garden")
            advanceUntilIdle()
            val garden = chats(database).single().id
            vm.startNewChat()
            advanceUntilIdle()
            vm.sendSharedText("about the car")
            advanceUntilIdle()

            assertEquals(true, vm.openConversation(garden))
            advanceUntilIdle()
            assertEquals(listOf("about the garden"), vm.uiState.value.messages.filter { it.isUser }.map { it.text })
            vm.sendSharedText("and the shed")
            advanceUntilIdle()

            assertEquals(listOf("about the garden", "and the shed"), words(database, garden))
            assertEquals(2, chats(database).size)
        }

    @Test
    fun `a chat deleted from the history while it was open gives way to a new one`() =
        runTest(testDispatcher) {
            val database = TestDatabaseFactory.createInMemoryDatabase()
            val vm = viewModel(database)
            vm.initializeEngine()
            advanceUntilIdle()
            vm.sendSharedText("to be deleted")
            advanceUntilIdle()
            val deleted = chats(database).single().id
            ConversationRepository(database).deleteConversation(deleted)

            vm.ensureChatStillThere()
            advanceUntilIdle()
            assertTrue(vm.uiState.value.messages.isEmpty())
            vm.sendSharedText("afterwards")
            advanceUntilIdle()

            assertEquals(listOf(listOf("afterwards")), chats(database).map { words(database, it.id) })
            assertTrue(words(database, deleted).isEmpty(), "what was said in the deleted chat is gone too")
        }

    // From the pre-push review, 2026-12-07.

    @Test
    fun `a question asked after its chat was deleted behind the chat's back still makes a chat that is listed`() =
        runTest(testDispatcher) {
            // System Back from the history skipped the check: the next question went in under
            // the deleted chat's id and was never seen again.
            val database = TestDatabaseFactory.createInMemoryDatabase()
            val vm = viewModel(database)
            vm.initializeEngine()
            advanceUntilIdle()
            vm.sendSharedText("to be deleted")
            advanceUntilIdle()
            ConversationRepository(database).deleteConversation(chats(database).single().id)

            vm.sendSharedText("asked without the check")
            advanceUntilIdle()

            assertEquals(listOf(listOf("asked without the check")), chats(database).map { words(database, it.id) })
        }

    @Test
    fun `a question asked as a new brain comes up lands whole in the new chat`() =
        runTest(testDispatcher) {
            // The brain was called ready before the chat was reset, so a waiting ask could put
            // its question in the old chat and its answer in a new, hidden one.
            val database = TestDatabaseFactory.createInMemoryDatabase()
            val vm = viewModel(database, initialModel = LlmModel.Qwen35_2B)
            vm.initializeEngine()
            advanceUntilIdle()
            vm.sendSharedText("asked of Lil")
            advanceUntilIdle()

            vm.switchModel(LlmModel.Qwen35_0B8)
            vm.sendSharedText("asked during the switch")
            advanceUntilIdle()

            val listed = chats(database)
            assertEquals(setOf(listOf("asked of Lil"), listOf("asked during the switch")), listed.map { words(database, it.id) }.toSet())
            val fresh = listed.single { words(database, it.id) == listOf("asked during the switch") }
            assertEquals(listOf("user", "assistant"), database.messageQueries.getMessagesByConversation(fresh.id).executeAsList().map { it.role })
            // Nothing was said into a chat that is not listed.
            assertEquals(4L, database.messageQueries.getMessageCount(project).executeAsOne())
        }

    @Test
    fun `a reply whose chat was deleted while it was being written is not kept, and makes no hidden chat`() =
        runTest(testDispatcher) {
            val database = TestDatabaseFactory.createInMemoryDatabase()
            val slow = Held(MockBaseLlmEngine.withGreeting())
            val vm = viewModel(database, engine = slow)
            vm.initializeEngine()
            advanceUntilIdle()
            vm.sendSharedText("a chat to keep")
            advanceUntilIdle()
            vm.startNewChat()
            advanceUntilIdle()

            slow.gate = CompletableDeferred()
            vm.sendSharedText("deleted mid-answer")
            advanceUntilIdle()
            val doomed = chats(database).single { words(database, it.id) == listOf("deleted mid-answer") }.id
            ConversationRepository(database).deleteConversation(doomed)
            vm.ensureChatStillThere()
            slow.gate?.complete(Unit)
            advanceUntilIdle()

            assertEquals(listOf(listOf("a chat to keep")), chats(database).map { words(database, it.id) })
            assertEquals(1, ConversationRepository(database).getConversationsByProject(project).size, "no hidden chat was made for the answer")
            assertEquals(2L, database.messageQueries.getMessageCount(project).executeAsOne())
        }

    @Test
    fun `an older chat is not opened over an answer in flight, and says so`() =
        runTest(testDispatcher) {
            val database = TestDatabaseFactory.createInMemoryDatabase()
            val slow = Held(MockBaseLlmEngine.withGreeting())
            val vm = viewModel(database, engine = slow)
            vm.initializeEngine()
            advanceUntilIdle()
            vm.sendSharedText("the first")
            advanceUntilIdle()
            val first = chats(database).single().id
            vm.startNewChat()
            advanceUntilIdle()
            slow.gate = CompletableDeferred()
            vm.sendSharedText("the second, still being answered")
            advanceUntilIdle()

            assertEquals(false, vm.openConversation(first))
            slow.gate?.complete(Unit)
            advanceUntilIdle()
            assertEquals(true, vm.openConversation(first))
            assertEquals(listOf("the first"), vm.uiState.value.messages.filter { it.isUser }.map { it.text })
        }

    @Test
    fun `an eval's wipe is still a wipe, of its own project`() =
        runTest(testDispatcher) {
            val database = TestDatabaseFactory.createInMemoryDatabase()
            val vm = viewModel(database)
            vm.initializeEngine()
            advanceUntilIdle()
            vm.sendSharedText("an eval question")
            advanceUntilIdle()

            vm.forgetAllChats()
            advanceUntilIdle()

            assertEquals(0, chats(database).size)
            assertEquals(0L, database.messageQueries.getMessageCount(project).executeAsOne())
            assertTrue(vm.uiState.value.messages.isEmpty())
        }
}
