package app.m1k3.ai.domain.tools.services

import app.m1k3.ai.domain.tools.ParameterType
import app.m1k3.ai.domain.tools.Tool
import app.m1k3.ai.domain.tools.ToolCategory
import app.m1k3.ai.domain.tools.ToolParameter
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The clock tool's gate, scored on a set written without sight of the code
 * (docs/evals/2026-12-15-clock-gate): 40 messages that need the phone's clock and 80 that only
 * hold a time-ish word ("what colour is the sky on a clear day"). The numbers here are floors:
 * they move only with a new reading of the set, written into that folder's README.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-15. Prior: none (new file). Confidence 0.7: the set is
 * 120 invented messages, not what people typed.
 */
class ClockGateBlindSetTest {
    private val clock =
        Tool(
            id = "get_current_time",
            name = "Get Current Time",
            description = "Returns the current date, day and time in the specified format",
            parameters = listOf(ToolParameter(name = "format", description = "Time format: 12h, 24h, or full (default: 12h)", type = ParameterType.STRING, required = false)),
            category = ToolCategory.DEVICE_INFO,
        )

    private fun set(name: String): List<String> {
        val file = File("../docs/evals/2026-12-15-clock-gate/blind-set.json")
        assertTrue(file.isFile, "run from the shared module: ${file.absolutePath}")
        return Json.parseToJsonElement(file.readText()).jsonObject[name]!!.jsonArray.map { it.jsonPrimitive.content }
    }

    private fun offered(message: String): Boolean = ToolFilter().filterByRelevance(message, listOf(clock)).isNotEmpty()

    @Test
    fun `the clock is offered when it is asked for, and not for a time-ish word`() {
        val missed = set("clock").filterNot(::offered)
        val wrong = set("not_clock").filter(::offered)
        println("CLOCK-GATE missed ${missed.size}/40: $missed")
        println("CLOCK-GATE wrong ${wrong.size}/80: $wrong")
        assertTrue(missed.size <= MISSED_MAX, "missed ${missed.size}: $missed")
        assertTrue(wrong.size <= WRONG_MAX, "wrong ${wrong.size}: $wrong")
    }

    private companion object {
        const val MISSED_MAX = 6
        const val WRONG_MAX = 0
    }
}
