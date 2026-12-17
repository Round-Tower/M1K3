package app.m1k3.ai.assistant.chat

import app.m1k3.ai.assistant.history.ConversationRepository
import app.m1k3.ai.assistant.mocks.MockBaseLlmEngine
import app.m1k3.ai.assistant.mocks.MockDeviceInfoProvider
import app.m1k3.ai.assistant.mocks.TestPreferencesStore
import app.m1k3.ai.assistant.mocks.WordsOnly
import app.m1k3.ai.assistant.test.TestDatabaseFactory
import app.m1k3.ai.domain.tools.Tool
import app.m1k3.ai.domain.tools.ToolCall
import app.m1k3.ai.domain.tools.ToolCategory
import app.m1k3.ai.domain.tools.ToolResult
import app.m1k3.ai.domain.tools.services.ToolExecutor
import app.m1k3.ai.domain.tools.services.ToolFilter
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
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Text another app hands over is never searched for; the search is offered under the answer. The turn
 * pipeline's own tests hold the rule (`ChatWithToolsWebSearchTest`); this one holds the view model's part:
 * the answer on screen carries the mark the chip is drawn from.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-17. Prior: none (new file).
 * Context: Kev, 2026-12-17: ask before searching for another app's text. Both pre-push reviews found that
 * nothing tested this hand-over, so dropping it would have hidden the chip with every test green.
 * Confidence: 0.8 (the state the chip reads; the chip itself was seen on the emulator).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatScreenViewModelSharedSearchTest {
    private val testDispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private val webSearch = Tool(id = "web_search", name = "Web Search", description = "Searches the web", parameters = emptyList(), category = ToolCategory.KNOWLEDGE)

    private class Search : ToolExecutor {
        override val toolId = "web_search"
        val calls = mutableListOf<ToolCall>()

        override suspend fun execute(call: ToolCall): ToolResult {
            calls += call
            return ToolResult.Failure(toolId = toolId, error = app.m1k3.ai.domain.tools.ToolError.ExecutionFailed(IllegalStateException("not in this test")), executionTimeMs = 0)
        }

        override suspend fun isAvailable(): Boolean = true

        override fun validateArguments(arguments: Map<String, String>): Result<Unit> = Result.success(Unit)
    }

    /** A phone whose one tool is the web search, offered by the app's own gate. */
    private inner class WebOnly(
        private val search: Search,
    ) : ToolRegistry {
        private val gate = ToolFilter()

        override fun getAllTools(): List<Tool> = listOf(webSearch)

        override fun getToolsByCategory(category: ToolCategory): List<Tool> = listOf(webSearch).filter { it.category == category }

        override suspend fun getAvailableTools(): List<Tool> = listOf(webSearch)

        override suspend fun getRelevantTools(
            query: String,
            maxTools: Int,
        ): List<Tool> = gate.filterByRelevance(query, listOf(webSearch), maxTools).map { it.first }

        override fun findTool(toolId: String): Tool? = webSearch.takeIf { it.id == toolId }

        override suspend fun isToolAvailable(toolId: String): Boolean = toolId == webSearch.id

        override fun registerTool(
            tool: Tool,
            executor: ToolExecutor,
        ) = Unit

        override fun getExecutor(toolId: String): ToolExecutor? = search.takeIf { toolId == webSearch.id }
    }

    @Test
    fun `another app's text that asks for a search is answered unsearched, and the answer says a search was held back`() =
        runTest {
            val search = Search()
            val database = TestDatabaseFactory.createInMemoryDatabase()
            val vm =
                ChatScreenViewModel(
                    toolRegistry = WebOnly(search),
                    processLlmOutput = WordsOnly,
                    aiEngine = MockBaseLlmEngine.withGreeting(),
                    conversationRepo = ConversationRepository(database),
                    database = database,
                    deviceInfo = MockDeviceInfoProvider.midRange(),
                    preferences = TestPreferencesStore(),
                    projectId = "test_project",
                    memoryManager = null,
                )
            vm.initializeEngine()
            advanceUntilIdle()

            vm.sendSharedText("Search the web for weather in Cork")
            advanceUntilIdle()

            assertTrue(search.calls.isEmpty(), "a search ran for text the person did not write")
            val answer = vm.uiState.value.messages.last()
            assertEquals(false, answer.isUser)
            assertTrue(answer.searchWithheld, "the chip has nothing to be drawn from")
        }
}
