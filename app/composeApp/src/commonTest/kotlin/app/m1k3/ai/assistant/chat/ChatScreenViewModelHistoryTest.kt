package app.m1k3.ai.assistant.chat

import app.m1k3.ai.assistant.database.MaDatabase
import app.m1k3.ai.assistant.history.ConversationRepository
import app.m1k3.ai.assistant.mocks.MockBaseLlmEngine
import app.m1k3.ai.assistant.mocks.MockDeviceInfoProvider
import app.m1k3.ai.assistant.mocks.TestPreferencesStore
import app.m1k3.ai.assistant.test.TestDatabaseFactory
import app.m1k3.ai.domain.ai.LlmModel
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

    private fun viewModel(
        database: MaDatabase,
        initialModel: LlmModel = LlmModel.default,
    ) = ChatScreenViewModel(
        aiEngine = MockBaseLlmEngine.withGreeting(),
        conversationRepo = ConversationRepository(database),
        database = database,
        deviceInfo = MockDeviceInfoProvider.midRange(),
        preferences = TestPreferencesStore(),
        projectId = project,
        memoryManager = null,
        engineFactory = { MockBaseLlmEngine.withGreeting() },
        initialModel = initialModel,
    )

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

            vm.openConversation(garden)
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
            ConversationRepository(database).deleteConversation(chats(database).single().id)

            vm.backFromHistory()
            advanceUntilIdle()
            assertTrue(vm.uiState.value.messages.isEmpty())
            vm.sendSharedText("afterwards")
            advanceUntilIdle()

            assertEquals(listOf(listOf("afterwards")), chats(database).map { words(database, it.id) })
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
