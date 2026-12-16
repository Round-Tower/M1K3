package app.m1k3.ai.assistant.mocks

import app.m1k3.ai.domain.tools.Tool
import app.m1k3.ai.domain.tools.ToolCategory
import app.m1k3.ai.domain.tools.services.ToolExecutor
import app.m1k3.ai.domain.tools.services.ToolRegistry
import app.m1k3.ai.domain.usecases.chat.LlmOutputProcessor
import app.m1k3.ai.domain.usecases.chat.ProcessedOutput

/**
 * A phone with no tools, for a chat test that is not about tools. The chat always runs the turn pipeline
 * ([app.m1k3.ai.assistant.chat.usecase.ChatWithToolsUseCase]); until 2026-12-16 a view model built without a
 * registry ran an older path of its own that the app never took, and most of the chat's tests ran on that.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-16. Prior: none (new file).
 * Confidence: 0.85 (two empty fakes).
 */
object NoTools : ToolRegistry {
    override fun getAllTools(): List<Tool> = emptyList()

    override fun getToolsByCategory(category: ToolCategory): List<Tool> = emptyList()

    override suspend fun getAvailableTools(): List<Tool> = emptyList()

    override suspend fun getRelevantTools(
        query: String,
        maxTools: Int,
    ): List<Tool> = emptyList()

    override fun findTool(toolId: String): Tool? = null

    override suspend fun isToolAvailable(toolId: String): Boolean = false

    override fun registerTool(
        tool: Tool,
        executor: ToolExecutor,
    ) = Unit

    override fun getExecutor(toolId: String): ToolExecutor? = null
}

/** A brain's answer is its words: nothing in it is read as a tool call. */
object WordsOnly : LlmOutputProcessor {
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
