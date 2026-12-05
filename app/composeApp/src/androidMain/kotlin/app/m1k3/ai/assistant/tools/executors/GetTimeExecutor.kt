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
 * failure was the answer the person saw: on LiteRT, the answer to "what time is
 * it" in both of the day's eval runs on the Pixel. A format is a preference: an
 * unknown one now gets the full form.
 * Confidence: 0.8. Not yet re-run on the phone.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-05 (later, from the code review) — I
 * had blamed LiteRT for sending a format outside the schema. The schema was the
 * fault: the registry offered "12h, 24h, or full" and this tool knew only
 * short, long and date, so a model that did as it was told was refused. The
 * tool now knows the three the registry offers (12h, 24h, full) and "date",
 * 24h really is 24-hour, and the result records the format used, not the text
 * sent. The registry's words are unchanged: they are in every tier's prompt,
 * and my first fold reworded them without an eval.
 */
class GetTimeExecutor : ToolExecutor {

    override val toolId = "get_current_time"

    override suspend fun isAvailable(): Boolean = true

    override suspend fun execute(call: ToolCall): ToolResult {
        val startTime = System.currentTimeMillis()

        return try {
            val format = formatFor(call.getArgument("format"))
            val now = Date()
            val pattern =
                when (format) {
                    "12h" -> "h:mm a"
                    "24h" -> "HH:mm"
                    "date" -> "EEEE, MMMM d, yyyy"
                    else -> "EEEE, MMMM d, yyyy 'at' h:mm a"
                }
            val output = SimpleDateFormat(pattern, Locale.getDefault()).format(now)

            ToolResult.Success(
                toolId = toolId,
                output = "Current time: $output",
                data = mapOf(
                    "formatted" to output,
                    "timestamp" to now.time,
                    // The format that was USED, one of [FORMATS]: never the text the model sent,
                    // which would be copied into the next prompt as if the tool had said it.
                    "format" to format,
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

    companion object {
        /** The formats the model is offered (AndroidToolRegistry's words; a test holds the two together). */
        val FORMATS: List<String> = listOf("12h", "24h", "full")

        /**
         * The format to use for what was asked: one of [FORMATS] or "date" (known, not offered),
         * and "full" for anything else or nothing. Nothing asked gets "full", not the "12h" the
         * schema calls its default: "what's the date?" with no format must still get a date.
         */
        fun formatFor(asked: String?): String =
            when (val wanted = asked?.trim()?.lowercase(Locale.ROOT)) {
                "12h", "short" -> "12h"
                "24h" -> "24h"
                "date" -> "date"
                else -> if (wanted in FORMATS) wanted!! else "full"
            }
    }
}
