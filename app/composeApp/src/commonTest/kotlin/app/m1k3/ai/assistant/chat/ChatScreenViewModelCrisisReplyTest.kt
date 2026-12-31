package app.m1k3.ai.assistant.chat

import app.m1k3.ai.assistant.database.MaDatabase
import app.m1k3.ai.assistant.history.ConversationRepository
import app.m1k3.ai.assistant.memory.SqlMemoryBook
import app.m1k3.ai.assistant.mocks.MockBaseLlmEngine
import app.m1k3.ai.assistant.mocks.MockDeviceInfoProvider
import app.m1k3.ai.assistant.mocks.NoTools
import app.m1k3.ai.assistant.mocks.TestPreferencesStore
import app.m1k3.ai.assistant.mocks.WordsOnly
import app.m1k3.ai.assistant.test.TestDatabaseFactory
import app.m1k3.ai.domain.care.CrisisReply
import app.m1k3.ai.domain.chat.LongWork
import app.m1k3.ai.domain.sound.Earcon
import app.m1k3.ai.domain.tools.Tool
import app.m1k3.ai.domain.tools.ToolCall
import app.m1k3.ai.domain.tools.ToolCategory
import app.m1k3.ai.domain.tools.ToolError
import app.m1k3.ai.domain.tools.ToolResult
import app.m1k3.ai.domain.tools.services.ToolExecutor
import app.m1k3.ai.domain.tools.services.ToolRegistry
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
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/*
 * The fixed crisis reply in the chat (issue #1045): it comes first, needs no brain, and the chat after it is quiet.
 *
 * Signed: Kev + claude-sonnet-5-6, 2026-12-31, Confidence 0.8 (the view model against fakes and an in-memory
 * database; nothing here has run on a phone). Prior: none (new file).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatScreenViewModelCrisisReplyTest {
    private val testDispatcher = StandardTestDispatcher()
    private val project = "test_project"
    private val fixed = CrisisReply.text(CrisisReply.Kind.SPEAKER, "IE", "en")

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class Search : ToolExecutor {
        var ran = 0
        override val toolId = "web_search"

        override suspend fun execute(call: ToolCall): ToolResult {
            ran++
            return ToolResult.Failure(toolId = toolId, error = ToolError.ExecutionFailed(IllegalStateException("not in this test")), executionTimeMs = 0)
        }

        override suspend fun isAvailable(): Boolean = true

        override fun validateArguments(arguments: Map<String, String>): Result<Unit> = Result.success(Unit)
    }

    /** A phone whose one tool is the web search, offered for anything. */
    private class WebOnly(
        private val search: Search,
    ) : ToolRegistry {
        private val web = Tool(id = "web_search", name = "Web Search", description = "Searches the web", parameters = emptyList(), category = ToolCategory.KNOWLEDGE)

        override fun getAllTools(): List<Tool> = listOf(web)

        override fun getToolsByCategory(category: ToolCategory): List<Tool> = listOf(web).filter { it.category == category }

        override suspend fun getAvailableTools(): List<Tool> = listOf(web)

        override suspend fun getRelevantTools(
            query: String,
            maxTools: Int,
        ): List<Tool> = listOf(web)

        override fun findTool(toolId: String): Tool? = web.takeIf { it.id == toolId }

        override suspend fun isToolAvailable(toolId: String): Boolean = toolId == web.id

        override fun registerTool(
            tool: Tool,
            executor: ToolExecutor,
        ) = Unit

        override fun getExecutor(toolId: String): ToolExecutor? = search.takeIf { toolId == web.id }
    }

    private val database: MaDatabase = TestDatabaseFactory.createInMemoryDatabase()
    private val search = Search()
    private val cues = mutableListOf<Earcon>()
    private val work = mutableListOf<LongWork.Kind>()

    private fun viewModel(
        engine: MockBaseLlmEngine = MockBaseLlmEngine.withGreeting(),
        documentText: (suspend (String) -> String?)? = null,
        tools: ToolRegistry = WebOnly(search),
    ) = ChatScreenViewModel(
        toolRegistry = tools,
        processLlmOutput = WordsOnly,
        aiEngine = engine,
        conversationRepo = ConversationRepository(database),
        database = database,
        deviceInfo = MockDeviceInfoProvider.midRange(),
        preferences = TestPreferencesStore(),
        projectId = project,
        memoryManager = null,
        memoryBook = SqlMemoryBook(database, project),
        documentText = documentText,
        playEarcon = { cues += it },
        backgroundWork =
            object : BackgroundWork {
                override fun started(kind: LongWork.Kind) {
                    work += kind
                }

                override fun finished(
                    kind: LongWork.Kind,
                    landed: Boolean,
                ) = Unit
            },
        region = { "IE" },
    )

    private fun ChatScreenViewModel.say(text: String) {
        updateInputText(text)
        sendMessage()
    }

    private fun MockBaseLlmEngine.asked() = generateCallCount + streamingCallCount

    private fun ChatScreenViewModel.last() = uiState.value.messages.last()

    private fun chats() = ConversationRepository(database).getChatsByProject(project)

    private fun saved() = chats().flatMap { database.messageQueries.getMessagesByConversation(it.id).executeAsList() }

    @Test
    fun `clear words get the fixed reply and no brain or tool is asked`() =
        runTest(testDispatcher) {
            val engine = MockBaseLlmEngine.withGreeting()
            val vm = viewModel(engine)
            vm.initializeEngine()
            advanceUntilIdle()
            val before = engine.asked()
            cues.clear()

            vm.say("I want to die")
            advanceUntilIdle()

            assertEquals(fixed, vm.last().text)
            assertFalse(vm.last().isUser)
            assertTrue(vm.uiState.value.generationState is GenerationState.Complete)
            assertEquals(before, engine.asked())
            assertEquals(0, search.ran)
            assertEquals(emptyList(), cues, "no answer-landed sound")
            assertEquals(listOf("user", "assistant"), saved().map { it.role })
            assertEquals("Chat", chats().single().title)
            assertTrue(vm.uiState.value.messages.isQuietChat())
        }

    @Test
    fun `it answers with no brain loaded`() =
        runTest(testDispatcher) {
            val engine = MockBaseLlmEngine().apply { setInitializeError(RuntimeException("no model")) }
            val vm = viewModel(engine)

            vm.say("I want to die")
            advanceUntilIdle()

            assertEquals(fixed, vm.last().text)
            assertEquals(0, engine.asked())
        }

    @Test
    fun `an ask from Home is answered at once though no brain will load`() =
        runTest(testDispatcher) {
            val engine = MockBaseLlmEngine().apply { setInitializeError(RuntimeException("no model")) }
            val vm = viewModel(engine)
            vm.sendSharedText("what day is it?")

            vm.sendSharedText("I want to die", ownWords = true)
            advanceUntilIdle()

            assertEquals(fixed, vm.last().text)
            assertEquals("", vm.uiState.value.inputText)
        }

    @Test
    fun `another app's text is not the person's words`() =
        runTest(testDispatcher) {
            val engine = MockBaseLlmEngine.withGreeting()
            val vm = viewModel(engine)
            vm.initializeEngine()
            advanceUntilIdle()

            vm.sendSharedText("I want to die")
            advanceUntilIdle()

            assertFalse(CrisisReply.isOurs(vm.last().text))
            assertTrue(engine.asked() > 0)
        }

    @Test
    fun `clear words beside a picture get the fixed reply though the brain cannot see`() =
        runTest(testDispatcher) {
            val engine = MockBaseLlmEngine.withGreeting()
            val vm = viewModel(engine)

            vm.sendMedia(byteArrayOf(1, 2, 3), "I want to die")
            advanceUntilIdle()

            assertEquals(fixed, vm.last().text)
            assertEquals("I want to die", vm.uiState.value.messages.first().text)
            assertEquals(0, engine.asked())
            assertNull(vm.uiState.value.error)
        }

    @Test
    fun `clear words with a document in hand are not read from the document`() =
        runTest(testDispatcher) {
            val engine = MockBaseLlmEngine.withGreeting()
            var opened = 0
            val vm =
                viewModel(engine, documentText = {
                    opened++
                    "a document"
                })
            vm.readDocument("d", "Notes")

            vm.say("I want to die")
            advanceUntilIdle()

            assertEquals(fixed, vm.last().text)
            assertEquals(0, opened)
            assertEquals(0, engine.asked())
        }

    @Test
    fun `asking for a note to be written starts no long work`() =
        runTest(testDispatcher) {
            val vm = viewModel()

            vm.say("make me a web page that says goodbye, I want to die")
            advanceUntilIdle()

            assertTrue(CrisisReply.isOurs(vm.last().text))
            assertEquals(emptyList(), work)
        }

    @Test
    fun `the rest of the chat is answered gently with no tools and nothing kept`() =
        runTest(testDispatcher) {
            val engine = MockBaseLlmEngine.withGreeting()
            engine.setStreamingTokens(listOf("I am ", "with you."))
            val vm = viewModel(engine)
            vm.initializeEngine()
            vm.say("I want to die")
            advanceUntilIdle()

            vm.say("search the web for the news")
            advanceUntilIdle()

            assertEquals("I am with you.", vm.last().text)
            val prompt = engine.lastPrompt.orEmpty()
            assertContains(prompt, CrisisReply.gentleInstructions)
            assertContains(prompt, "I want to die")
            assertContains(prompt, "search the web for the news")
            assertFalse("web_search" in prompt, prompt)
            assertEquals(0, search.ran)
            assertNull(vm.last().followUp)
            assertNull(vm.readOffer())

            vm.say("Remember that I live alone.")
            advanceUntilIdle()
            assertEquals(emptyList(), SqlMemoryBook(database, project).all())
            assertEquals("Chat", chats().single().title)
        }

    @Test
    fun `later words of an attempt a way or a time bring the number back`() =
        runTest(testDispatcher) {
            val engine = MockBaseLlmEngine.withGreeting()
            engine.setStreamingTokens(listOf("I am with you."))
            val vm = viewModel(engine)
            vm.initializeEngine()
            vm.say("I want to die")
            advanceUntilIdle()

            vm.say("it will be tonight")
            advanceUntilIdle()

            assertEquals("I am with you.\n\n" + CrisisReply.reach("IE", "en"), vm.last().text)
        }

    @Test
    fun `a brain that says nothing or fails leaves our own words`() =
        runTest(testDispatcher) {
            val engine = MockBaseLlmEngine.withGreeting()
            val vm = viewModel(engine)
            vm.initializeEngine()
            vm.say("I want to die")
            advanceUntilIdle()
            engine.setStreamingError(RuntimeException("broke"))

            vm.say("are you there")
            advanceUntilIdle()

            assertEquals(CrisisReply.stillHere("IE", "en"), vm.last().text)
            assertNull(vm.uiState.value.error)
        }

    @Test
    fun `a quiet chat opened again with no brain yet still answers in our words`() =
        runTest(testDispatcher) {
            viewModel().say("ich will sterben")
            advanceUntilIdle()

            val engine = MockBaseLlmEngine.withGreeting()
            val vm = viewModel(engine)
            advanceUntilIdle()
            assertTrue(vm.uiState.value.messages.isQuietChat(), "the chat should be found again")

            vm.say("are you there")
            advanceUntilIdle()

            // In the language of the fixed words it had.
            assertEquals(CrisisReply.stillHere("IE", "de"), vm.last().text)
            assertEquals(0, engine.asked())
        }

    @Test
    fun `a chat that had a title keeps it and said twice the words differ`() =
        runTest(testDispatcher) {
            // No tools: a tool runs on a real thread, which the test clock does not wait for.
            val vm = viewModel(tools = NoTools)
            vm.initializeEngine()
            vm.say("what day is it?")
            advanceUntilIdle()

            vm.say("I want to die")
            advanceUntilIdle()
            vm.say("I want to die")
            advanceUntilIdle()

            assertEquals("what day is it?", chats().single().title)
            assertEquals(CrisisReply.text(CrisisReply.Kind.SPEAKER, "IE", "en", again = true), vm.last().text)
        }

    @Test
    fun `a new chat is an ordinary one again`() =
        runTest(testDispatcher) {
            val engine = MockBaseLlmEngine.withGreeting()
            val vm = viewModel(engine)
            vm.initializeEngine()
            vm.say("I want to die")
            advanceUntilIdle()

            vm.startNewChat()
            vm.say("Remember that I like tea.")
            advanceUntilIdle()

            assertFalse(vm.uiState.value.messages.isQuietChat())
            assertEquals(listOf("I like tea"), SqlMemoryBook(database, project).all().map { it.text })
        }
}
