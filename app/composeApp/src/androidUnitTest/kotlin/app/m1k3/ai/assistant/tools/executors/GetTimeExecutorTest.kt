package app.m1k3.ai.assistant.tools.executors

import app.m1k3.ai.domain.tools.ToolCall
import app.m1k3.ai.domain.tools.ToolResult
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertIs
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-05
 * Prior: none (new file; the executor had no tests).
 * Context: in both eval runs of 2026-12-05 on the Pixel, Big on LiteRT answered "what time is it"
 * with "✗ Invalid arguments: format must be 'short', 'long', or 'date'" and nothing else. LiteRT's
 * tool calls are not held to the schema the way llama.cpp's grammar holds them, so the model sent
 * a format of its own. The harness did not record which; these cover the likely shapes.
 * Confidence: 0.8 that this removes the error. Not yet re-run on the phone.
 */
class GetTimeExecutorTest {
    private val tool = GetTimeExecutor()

    private fun call(vararg args: Pair<String, String>) = ToolCall(tool.toolId, mapOf(*args), rawText = "")

    @Test
    fun `a format the tool does not know is not a reason to refuse the time`() =
        runTest {
            for (format in listOf("full", "HH:mm", "12-hour", "", "datetime", "LONG")) {
                val arguments = mapOf("format" to format)

                assertTrue(tool.validateArguments(arguments).isSuccess, "format '$format' was refused")
                val result = tool.execute(ToolCall(tool.toolId, arguments, rawText = ""))
                val told = assertIs<ToolResult.Success>(result, "format '$format'")
                assertTrue(told.output.startsWith("Current time: "), told.output)
            }
        }

    @Test
    fun `the formats it knows still shape the answer`() =
        runTest {
            val short = assertIs<ToolResult.Success>(tool.execute(call("format" to "short"))).output
            val date = assertIs<ToolResult.Success>(tool.execute(call("format" to "date"))).output
            val long = assertIs<ToolResult.Success>(tool.execute(call())).output

            assertTrue(" at " !in short && "," !in short, short)
            assertTrue(" at " !in date && "," in date, date)
            assertTrue(" at " in long, long)
        }

    @Test
    fun `an argument it was never told about does not stop it either`() =
        runTest {
            assertTrue(tool.validateArguments(mapOf("timezone" to "Europe/Dublin")).isSuccess)
        }
}
