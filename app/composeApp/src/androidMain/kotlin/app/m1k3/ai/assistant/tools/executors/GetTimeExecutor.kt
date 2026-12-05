package app.m1k3.ai.assistant.tools.executors

import app.m1k3.ai.domain.tools.ToolCall
import app.m1k3.ai.domain.tools.ToolError
import app.m1k3.ai.domain.tools.ToolResult
import app.m1k3.ai.domain.tools.services.ToolExecutor
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Get Time Executor - Gets current date and time
 *
 * Pure Kotlin implementation (no Android-specific APIs needed).
 * Supports multiple format options.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-05, for the argument handling only.
 * Prior: Unknown (unsigned file).
 * Context: a format the tool does not know used to fail the whole call, and the
 * failure was the answer the person saw. On LiteRT, where nothing holds the
 * model's arguments to the schema, that was the answer to "what time is it" in
 * both of the day's eval runs on the Pixel. A format is a preference: an
 * unknown one now gets the long form.
 * Confidence: 0.8. Not yet re-run on the phone.
 */
class GetTimeExecutor : ToolExecutor {

    override val toolId = "get_current_time"

    override suspend fun isAvailable(): Boolean = true

    override suspend fun execute(call: ToolCall): ToolResult {
        val startTime = System.currentTimeMillis()

        return try {
            val format = call.getArgumentOrDefault("format", "long").trim().lowercase(Locale.ROOT)
            val now = Date()

            val (pattern, output) = when (format) {
                "short" -> "h:mm a" to SimpleDateFormat("h:mm a", Locale.getDefault()).format(now)
                "date" -> "EEEE, MMMM d, yyyy" to SimpleDateFormat("EEEE, MMMM d, yyyy", Locale.getDefault()).format(now)
                else -> "EEEE, MMMM d, yyyy 'at' h:mm a" to SimpleDateFormat("EEEE, MMMM d, yyyy 'at' h:mm a", Locale.getDefault()).format(now)
            }

            ToolResult.Success(
                toolId = toolId,
                output = "Current time: $output",
                data = mapOf(
                    "formatted" to output,
                    "timestamp" to now.time,
                    "format" to format
                ),
                executionTimeMs = System.currentTimeMillis() - startTime
            )
        } catch (e: Exception) {
            ToolResult.Failure(
                toolId = toolId,
                error = ToolError.ExecutionFailed(e),
                executionTimeMs = System.currentTimeMillis() - startTime
            )
        }
    }

    /**
     * Nothing here is worth refusing the time over: [execute] gives the long
     * form for a format it does not know, and ignores arguments it never asked for.
     */
    override fun validateArguments(arguments: Map<String, String>): Result<Unit> = Result.success(Unit)
}
