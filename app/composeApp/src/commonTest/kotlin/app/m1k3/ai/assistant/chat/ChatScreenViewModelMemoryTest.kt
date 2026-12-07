package app.m1k3.ai.assistant.chat

import app.m1k3.ai.assistant.database.MaDatabase
import app.m1k3.ai.assistant.history.ConversationRepository
import app.m1k3.ai.assistant.memory.SqlMemoryBook
import app.m1k3.ai.assistant.mocks.MockBaseLlmEngine
import app.m1k3.ai.assistant.mocks.MockDeviceInfoProvider
import app.m1k3.ai.assistant.mocks.TestPreferencesStore
import app.m1k3.ai.assistant.test.TestDatabaseFactory
import app.m1k3.ai.domain.memory.KeptMemory
import app.m1k3.ai.domain.memory.MemoryBook
import app.m1k3.ai.domain.memory.SaidToRemember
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
import kotlin.test.assertIs
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-07
 * Prior: none (new file).
 * Context: Kev, 2026-12-07: "no memories either..". Nothing on the phone ever wrote a memory. Now
 * the person says "remember that..." and it is kept, in their words, with a reply that needs no
 * brain: the same words every time, on any tier, awake or asleep. These pin that turn.
 * Confidence: 0.8 (the view model against an in-memory database; the chat is seen on the emulator).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatScreenViewModelMemoryTest {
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
        engine: MockBaseLlmEngine = MockBaseLlmEngine.withGreeting(),
        book: MemoryBook? = SqlMemoryBook(database, project),
    ) = ChatScreenViewModel(
        aiEngine = engine,
        conversationRepo = ConversationRepository(database),
        database = database,
        deviceInfo = MockDeviceInfoProvider.midRange(),
        preferences = TestPreferencesStore(),
        projectId = project,
        memoryManager = null,
        engineFactory = { MockBaseLlmEngine.withGreeting() },
        memoryBook = book,
    )

    private fun ChatScreenViewModel.say(text: String) {
        updateInputText(text)
        sendMessage()
    }

    @Test
    fun `saying remember keeps the person's words and answers without the brain`() =
        runTest(testDispatcher) {
            val database = TestDatabaseFactory.createInMemoryDatabase()
            val engine = MockBaseLlmEngine.withGreeting()
            val vm = viewModel(database, engine)

            vm.say("Remember that I'm vegetarian.")
            advanceUntilIdle()

            assertEquals(listOf("I'm vegetarian"), SqlMemoryBook(database, project).all().map { it.text })
            val reply = vm.uiState.value.messages.last()
            assertEquals(false, reply.isUser)
            assertEquals(SaidToRemember.reply("I'm vegetarian", alreadyKept = false), reply.text)
            assertIs<GenerationState.Complete>(vm.uiState.value.generationState)
            assertEquals(0, engine.streamingCallCount + engine.generateCallCount)
        }

    @Test
    fun `the say-so and its reply are part of the chat - kept like any other turn`() =
        runTest(testDispatcher) {
            val database = TestDatabaseFactory.createInMemoryDatabase()
            val vm = viewModel(database)

            vm.say("Remember that I'm vegetarian.")
            advanceUntilIdle()

            val chat = ConversationRepository(database).getChatsByProject(project).single()
            val said = database.messageQueries.getMessagesByConversation(chat.id).executeAsList()
            assertEquals(listOf("user", "assistant"), said.map { it.role })
            assertTrue("I'm vegetarian" in said[1].content)
        }

    @Test
    fun `saying it twice keeps it once and says so`() =
        runTest(testDispatcher) {
            val database = TestDatabaseFactory.createInMemoryDatabase()
            val vm = viewModel(database)

            vm.say("Remember that I'm vegetarian.")
            advanceUntilIdle()
            vm.say("remember that i'm vegetarian")
            advanceUntilIdle()

            assertEquals(1, SqlMemoryBook(database, project).all().size)
            assertEquals(SaidToRemember.reply("I'm vegetarian", alreadyKept = true), vm.uiState.value.messages.last().text)
        }

    @Test
    fun `a question about remembering goes to the brain and keeps nothing`() =
        runTest(testDispatcher) {
            val database = TestDatabaseFactory.createInMemoryDatabase()
            val engine = MockBaseLlmEngine.withGreeting()
            val vm = viewModel(database, engine)

            vm.say("Do you remember my name?")
            advanceUntilIdle()

            assertTrue(SqlMemoryBook(database, project).all().isEmpty())
            assertEquals(1, engine.streamingCallCount + engine.generateCallCount)
        }

    @Test
    fun `a chat with no book answers a say-so as it answers anything`() =
        runTest(testDispatcher) {
            val database = TestDatabaseFactory.createInMemoryDatabase()
            val engine = MockBaseLlmEngine.withGreeting()
            val vm = viewModel(database, engine, book = null)

            vm.say("Remember that I'm vegetarian.")
            advanceUntilIdle()

            assertEquals(1, engine.streamingCallCount + engine.generateCallCount)
        }

    @Test
    fun `a book that cannot be written to hands the turn to the brain - nothing is claimed kept`() =
        runTest(testDispatcher) {
            val database = TestDatabaseFactory.createInMemoryDatabase()
            val engine = MockBaseLlmEngine.withGreeting()
            val broken =
                object : MemoryBook {
                    override fun all(): List<KeptMemory> = emptyList()

                    override fun keep(text: String): MemoryBook.Kept? = error("disk full")

                    override fun forget(id: String) = Unit
                }
            val vm = viewModel(database, engine, book = broken)

            vm.say("Remember that I'm vegetarian.")
            advanceUntilIdle()

            assertTrue(vm.uiState.value.messages.none { "I'll remember" in it.text })
            assertEquals(1, engine.streamingCallCount + engine.generateCallCount)
        }

    @Test
    fun `a say-so from the home screen or voice mode is kept too`() =
        runTest(testDispatcher) {
            val database = TestDatabaseFactory.createInMemoryDatabase()
            val vm = viewModel(database)
            // A shared ask waits for a loaded brain, as every shared ask does, though this one will not use it.
            vm.initializeEngine()
            advanceUntilIdle()

            vm.sendSharedText("remember that my dog is called Biscuit")
            advanceUntilIdle()

            assertEquals(listOf("my dog is called Biscuit"), SqlMemoryBook(database, project).all().map { it.text })
        }
}
