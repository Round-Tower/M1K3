package app.m1k3.ai.assistant.chat

import app.m1k3.ai.assistant.history.ConversationRepository
import app.m1k3.ai.assistant.mocks.MockBaseLlmEngine
import app.m1k3.ai.assistant.mocks.MockDeviceInfoProvider
import app.m1k3.ai.assistant.mocks.TestPreferencesStore
import app.m1k3.ai.assistant.platform.PreferenceKeys
import app.m1k3.ai.assistant.test.TestDatabaseFactory
import app.m1k3.ai.domain.tools.Tool
import app.m1k3.ai.domain.tools.ToolCall
import app.m1k3.ai.domain.tools.ToolCategory
import app.m1k3.ai.domain.tools.ToolResult
import app.m1k3.ai.domain.tools.services.ToolExecutor
import app.m1k3.ai.domain.tools.services.ToolRegistry
import app.m1k3.ai.domain.tools.web.PageFetch
import app.m1k3.ai.domain.tools.web.PageFetcher
import app.m1k3.ai.domain.usecases.chat.LlmOutputProcessor
import app.m1k3.ai.domain.usecases.chat.ProcessedOutput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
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
 * Signed: Kev + claude-opus-5.5, 2026-12-15
 * Prior: none (new file).
 * Context: "Read <site>" under a web answer. The chat must fetch only an address that is a source
 * under its last answer: nothing a model wrote, nothing from an older answer, nothing with web
 * search switched off.
 * Confidence: 0.8.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatScreenViewModelReadPageTest {
    private val testDispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private val source = "https://www.met.example/cork"

    private class Pages : PageFetcher {
        val asked = mutableListOf<String>()

        override suspend fun fetch(url: String): PageFetch {
            asked += url
            return PageFetch.Read("<p>Cork: rain clearing by evening, 9 degrees.</p>")
        }
    }

    private class Chat(
        val vm: ChatScreenViewModel,
        val pages: Pages,
        val prefs: TestPreferencesStore,
    )

    /** A chat whose last answer came from a web search, with [source] under it. */
    private suspend fun TestScope.searchedChat(): Chat {
        val database = TestDatabaseFactory.createInMemoryDatabase()
        val pages = Pages()
        val prefs = TestPreferencesStore()
        val vm =
            ChatScreenViewModel(
                aiEngine = MockBaseLlmEngine.withGreeting(),
                conversationRepo = ConversationRepository(database),
                database = database,
                deviceInfo = MockDeviceInfoProvider.midRange(),
                preferences = prefs,
                projectId = "test_project",
                memoryManager = null,
                toolRegistry = SearchRegistry(source),
                processLlmOutput = TextOnly,
                pageFetcher = pages,
            )
        vm.initializeEngine()
        advanceUntilIdle()
        vm.updateInputText("search the web for weather in Cork")
        vm.sendMessage()
        // The search itself runs on the IO dispatcher, which the test clock does not drive.
        var waited = 0
        while (waited++ < 2_000 && (vm.uiState.value.generationState.isGenerating || source !in vm.uiState.value.messages.lastOrNull()?.text.orEmpty())) {
            advanceUntilIdle()
            Thread.sleep(5)
        }
        assertTrue(source in vm.uiState.value.messages.last().text, "the setup's answer has no source: ${vm.uiState.value.messages.last().text}")
        return Chat(vm, pages, prefs)
    }

    @Test
    fun `a source under the last answer is read, and the tap is the person's line in the chat`() =
        runTest(testDispatcher) {
            val chat = searchedChat()
            assertEquals(source, chat.vm.readOffer())

            chat.vm.readSource(source)
            advanceUntilIdle()

            assertEquals(listOf(source), chat.pages.asked)
            val messages = chat.vm.uiState.value.messages
            assertEquals("Read met.example", messages[messages.size - 2].text)
            assertTrue(messages[messages.size - 2].isUser)
            assertTrue(messages.last().text.endsWith("• $source"), messages.last().text)
            // The page's answer is not itself offered a read: one tap, one page.
            assertEquals(null, chat.vm.readOffer())
        }

    @Test
    fun `an answer that ran no tool does not inherit the search before it`() =
        runTest(testDispatcher) {
            val chat = searchedChat()
            assertTrue(chat.vm.uiState.value.messages.last().toolResults.any { it.toolId == "web_search" })

            chat.vm.updateInputText("why is the sky blue")
            chat.vm.sendMessage()
            advanceUntilIdle()

            assertTrue(chat.vm.uiState.value.messages.last().toolResults.isEmpty(), "a plain answer was marked as a web answer")
        }

    @Test
    fun `an address that is not under the last answer is never fetched`() =
        runTest(testDispatcher) {
            val chat = searchedChat()
            val before = chat.vm.uiState.value.messages.size

            chat.vm.readSource("https://evil.example/steal")
            chat.vm.readSource("https://192.168.1.1/admin")
            advanceUntilIdle()

            assertTrue(chat.pages.asked.isEmpty())
            assertEquals(before, chat.vm.uiState.value.messages.size)
        }

    @Test
    fun `with web search switched off nothing is offered and nothing is fetched`() =
        runTest(testDispatcher) {
            val chat = searchedChat()
            chat.prefs.setBoolean(PreferenceKeys.WEB_SEARCH_ENABLED, false)

            assertEquals(null, chat.vm.readOffer())
            chat.vm.readSource(source)
            advanceUntilIdle()

            assertTrue(chat.pages.asked.isEmpty())
        }

    private class SearchRegistry(
        private val url: String,
    ) : ToolRegistry {
        private val tool = Tool(id = "web_search", name = "Web Search", description = "Searches the web", parameters = emptyList(), category = ToolCategory.KNOWLEDGE)
        private val executor =
            object : ToolExecutor {
                override val toolId = "web_search"

                override suspend fun execute(call: ToolCall): ToolResult =
                    ToolResult.Success(
                        toolId = toolId,
                        output = "",
                        data = mapOf("results" to listOf(mapOf("title" to "Cork weather", "url" to url, "snippet" to "Rain, 9 degrees."))),
                        executionTimeMs = 1,
                    )

                override suspend fun isAvailable(): Boolean = true

                override fun validateArguments(arguments: Map<String, String>): Result<Unit> = Result.success(Unit)
            }

        override fun getAllTools(): List<Tool> = listOf(tool)

        override fun getToolsByCategory(category: ToolCategory): List<Tool> = listOf(tool).filter { it.category == category }

        override suspend fun getAvailableTools(): List<Tool> = listOf(tool)

        override suspend fun getRelevantTools(
            query: String,
            maxTools: Int,
        ): List<Tool> = if ("search the web" in query) listOf(tool) else emptyList()

        override fun findTool(toolId: String): Tool? = tool.takeIf { it.id == toolId }

        override suspend fun isToolAvailable(toolId: String): Boolean = true

        override fun registerTool(
            tool: Tool,
            executor: ToolExecutor,
        ) {}

        override fun getExecutor(toolId: String): ToolExecutor? = executor.takeIf { toolId == tool.id }
    }

    private object TextOnly : LlmOutputProcessor {
        override suspend fun execute(
            llmOutput: String,
            confirmedToolIds: Set<String>,
        ): ProcessedOutput = ProcessedOutput.TextOnly(llmOutput)

        override suspend fun execute(
            llmOutput: String,
            confirmedToolIds: Set<String>,
            offeredToolIds: Set<String>,
        ): ProcessedOutput = ProcessedOutput.TextOnly(llmOutput)

        override fun hasToolCalls(llmOutput: String): Boolean = false

        override fun extractPlainText(llmOutput: String): String = llmOutput
    }
}
