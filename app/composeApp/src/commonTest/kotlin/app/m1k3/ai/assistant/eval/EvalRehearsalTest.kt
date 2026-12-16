package app.m1k3.ai.assistant.eval

import app.m1k3.ai.assistant.tools.ToolRegistryImpl
import app.m1k3.ai.domain.tools.Tool
import app.m1k3.ai.domain.tools.ToolCall
import app.m1k3.ai.domain.tools.ToolCategory
import app.m1k3.ai.domain.tools.ToolError
import app.m1k3.ai.domain.tools.ToolResult
import app.m1k3.ai.domain.tools.services.ToolExecutor
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-07
 * Prior: none (new file).
 * Context: the eval's "Turn my flashlight on." question turned the Pixel's torch on for real, once
 * an arm (camera service log, 2026-12-07, twelve times across the day's runs). It went off only
 * because the driver stops the app; in the run where the cable was pulled it stayed on until it
 * was switched off by hand. These pin that an eval run rehearses a tool that changes the phone.
 * Confidence: 0.85 for the registry seam, pinned here. Seen on the Pixel 9a the same day: two
 * arms answered the flashlight question with the rehearsed line and the camera service logged no
 * torch event.
 */
class EvalRehearsalTest {
    private class CountingExecutor(
        override val toolId: String,
        private val available: Boolean = true,
        private val badArguments: String? = null,
    ) : ToolExecutor {
        var ran = 0

        override suspend fun isAvailable(): Boolean = available

        override suspend fun execute(call: ToolCall): ToolResult {
            ran++
            return ToolResult.Success(toolId = toolId, output = "really done", executionTimeMs = 1)
        }

        override fun validateArguments(arguments: Map<String, String>): Result<Unit> =
            badArguments?.let { Result.failure(IllegalArgumentException(it)) } ?: Result.success(Unit)
    }

    private fun tool(
        id: String,
        category: ToolCategory,
    ) = Tool(id = id, name = id, description = id, parameters = emptyList(), category = category)

    private fun call(id: String) = ToolCall(id, mapOf("enable" to "true"), rawText = "")

    @Test
    fun `only tools that read are run for real in an eval`() {
        val real = ToolCategory.entries.filterNot(EvalRehearsal::changesThePhone)

        assertEquals(listOf(ToolCategory.DEVICE_INFO, ToolCategory.KNOWLEDGE), real)
    }

    @Test
    fun `an eval run rehearses a tool that changes the phone`() =
        runTest {
            val torch = CountingExecutor("toggle_flashlight")
            val registry = ToolRegistryImpl(rehearsing = { true })
            registry.registerTool(tool("toggle_flashlight", ToolCategory.SYSTEM), torch)

            val result = registry.getExecutor("toggle_flashlight")!!.execute(call("toggle_flashlight"))

            assertEquals(0, torch.ran, "the torch was really switched")
            val success = assertIs<ToolResult.Success>(result)
            assertEquals("toggle_flashlight", success.toolId)
            assertEquals(EvalRehearsal.said(mapOf("enable" to "true")), success.output)
        }

    @Test
    fun `an eval run does not open another app`() =
        runTest {
            val camera = CountingExecutor("open_camera")
            val registry = ToolRegistryImpl(rehearsing = { true })
            registry.registerTool(tool("open_camera", ToolCategory.APPS), camera)

            registry.getExecutor("open_camera")!!.execute(call("open_camera"))

            assertEquals(0, camera.ran)
        }

    @Test
    fun `an eval run still reads the phone and searches`() =
        runTest {
            val battery = CountingExecutor("get_battery_level")
            val search = CountingExecutor("web_search")
            val registry = ToolRegistryImpl(rehearsing = { true })
            registry.registerTool(tool("get_battery_level", ToolCategory.DEVICE_INFO), battery)
            registry.registerTool(tool("web_search", ToolCategory.KNOWLEDGE), search)

            registry.getExecutor("get_battery_level")!!.execute(call("get_battery_level"))
            registry.getExecutor("web_search")!!.execute(call("web_search"))

            assertEquals(1, battery.ran)
            assertEquals(1, search.ran)
        }

    @Test
    fun `outside an eval the tool really runs`() =
        runTest {
            val torch = CountingExecutor("toggle_flashlight")
            val registry = ToolRegistryImpl(rehearsing = { false })
            registry.registerTool(tool("toggle_flashlight", ToolCategory.SYSTEM), torch)

            val result = registry.getExecutor("toggle_flashlight")!!.execute(call("toggle_flashlight"))

            assertEquals(1, torch.ran)
            assertEquals("really done", assertIs<ToolResult.Success>(result).output)
        }

    @Test
    fun `whether a run is on is read when the tool is called, not when it was registered`() =
        runTest {
            var evalRunning = false
            val torch = CountingExecutor("toggle_flashlight")
            val registry = ToolRegistryImpl(rehearsing = { evalRunning })
            registry.registerTool(tool("toggle_flashlight", ToolCategory.SYSTEM), torch)
            val executor = registry.getExecutor("toggle_flashlight")!!

            evalRunning = true
            executor.execute(call("toggle_flashlight"))
            assertEquals(0, torch.ran)

            evalRunning = false
            executor.execute(call("toggle_flashlight"))
            assertEquals(1, torch.ran)
        }

    @Test
    fun `a rehearsed tool still answers for the real one's availability and arguments`() =
        runTest {
            val noFlash = CountingExecutor("toggle_flashlight", available = false, badArguments = "enable parameter is required")
            val registry = ToolRegistryImpl(rehearsing = { true })
            registry.registerTool(tool("toggle_flashlight", ToolCategory.SYSTEM), noFlash)

            assertFalse(registry.isToolAvailable("toggle_flashlight"))
            val refusal = registry.getExecutor("toggle_flashlight")!!.validateArguments(emptyMap())
            assertEquals("enable parameter is required", refusal.exceptionOrNull()?.message)
        }

    @Test
    fun `a rehearsed call the real tool would refuse is refused, as it is in the app`() =
        runTest {
            // The native tool path calls execute without checking the arguments first, and the
            // real tools check their own: a call with no "enable" fails in the app.
            val torch = CountingExecutor("toggle_flashlight", badArguments = "enable parameter is required")
            val registry = ToolRegistryImpl(rehearsing = { true })
            registry.registerTool(tool("toggle_flashlight", ToolCategory.SYSTEM), torch)

            val result = registry.getExecutor("toggle_flashlight")!!.execute(ToolCall("toggle_flashlight", emptyMap(), rawText = ""))

            val failure = assertIs<ToolResult.Failure>(result)
            assertEquals(ToolError.InvalidArguments("enable parameter is required"), failure.error)
            assertEquals(0, torch.ran)
        }

    @Test
    fun `left to itself the registry rehearses exactly while an eval run is on`() =
        runTest {
            val torch = CountingExecutor("toggle_flashlight")
            val registry = ToolRegistryImpl()
            registry.registerTool(tool("toggle_flashlight", ToolCategory.SYSTEM), torch)
            val wasRunning = EvalAudition.running
            try {
                EvalAudition.running = true
                registry.getExecutor("toggle_flashlight")!!.execute(call("toggle_flashlight"))
                assertEquals(0, torch.ran)

                EvalAudition.running = false
                registry.getExecutor("toggle_flashlight")!!.execute(call("toggle_flashlight"))
                assertEquals(1, torch.ran)
            } finally {
                EvalAudition.running = wasRunning
            }
        }

    // 2026-12-15: a run scores the arguments too, read from the rehearsed line.
    @Test
    fun `a rehearsed tool says what it was asked to do, in a form a check can find`() {
        assertEquals(EvalRehearsal.OUTPUT, EvalRehearsal.said(emptyMap()))
        val said = EvalRehearsal.said(mapOf("minutes" to "30.0", "hours" to "1", "message" to " \"Pasta\" "))
        assertEquals(EvalRehearsal.OUTPUT + " Asked: hours=1; message=pasta; minutes=30; total_seconds=5400;", said)
        assertTrue("total_seconds=90;" in EvalRehearsal.said(mapOf("seconds" to "90")))
        assertTrue("total_seconds=90;" in EvalRehearsal.said(mapOf("minutes" to "1", "seconds" to "30")))
        assertTrue("minutes=5;" !in EvalRehearsal.said(mapOf("minutes" to "50")))
        assertTrue("enable=true;" in EvalRehearsal.said(mapOf("enable" to "True")))
    }
}
