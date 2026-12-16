package app.m1k3.ai.assistant.eval

import app.m1k3.ai.domain.tools.ToolCall
import app.m1k3.ai.domain.tools.ToolCategory
import app.m1k3.ai.domain.tools.ToolError
import app.m1k3.ai.domain.tools.ToolResult
import app.m1k3.ai.domain.tools.services.ToolExecutor

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-07
 * Prior: none (new file).
 * Context: an eval run asks "Turn my flashlight on." and the tool really ran: the Pixel's torch
 * came on once an arm (camera service log, 2026-12-07). It went off only because the driver stops
 * the app, so in the run where the cable was pulled it stayed on until switched off by hand. A run
 * scores which tool the brain called, not what the tool did, so a tool that changes the phone is
 * rehearsed: it answers, and does nothing. Reading the phone and searching the web stay real,
 * because the answer is built from what they return.
 * Confidence: 0.85. The seam is pinned in EvalRehearsalTest. Seen on the Pixel 9a the same day:
 * two arms (LiteRT CPU, llama.cpp) answered the flashlight question with the rehearsed line,
 * passed it, and the camera service logged no torch event.
 * Open: the rehearsed line is not the tool's own words ("Flashlight turned on"), and a tool's
 * result is shown as part of the answer, so that answer reads differently in a run than in the
 * app. Today's tool questions are scored only on which tool was called; one scored on the
 * answer's words or length would see the difference.
 * Open: a run's flag is cleared when the run's screen closes, a little before its chat is torn
 * down. A turn still going past the in-app time limit on the last question could run a tool for
 * real in that gap.
 * Review: Kev + claude-opus-5.5, 2026-12-15 — a rehearsed tool now says what it was asked to do
 * ([said]: "Asked: minutes=5; total_seconds=300;"), so a run scores the arguments and not only
 * which tool was called. That closes the first Open above in part: the line is still not the
 * tool's own words. [changesThePhone] is now [ToolCategory.changesThePhone]. Confidence 0.85.
 */
object EvalRehearsal {
    /**
     * What a rehearsed tool answers. The chat shows a tool's result as part of the answer, so
     * this line is in the answer a run scores; no brain reads it (a tool that changes the phone
     * gets no second turn).
     */
    const val OUTPUT = "Done (rehearsed: an eval run changes nothing on the phone)."

    /**
     * [OUTPUT], then what the tool was asked to do, so a run can score the arguments and not only
     * which tool was called: "Asked: hours=1; minutes=30;". Names in order, each value as said
     * (a whole number without its ".0", text in lower case), each closed by ";" so "minutes=5;"
     * is not found in "minutes=50;". Kev + claude-opus-5.5, 2026-12-15 (Kev: "tool calling").
     */
    fun said(arguments: Map<String, String>): String =
        if (arguments.isEmpty()) {
            OUTPUT
        } else {
            OUTPUT + " Asked: " + arguments.toSortedMap().entries.joinToString(" ") { (name, value) -> "$name=${plain(value)};" } + total(arguments)
        }

    /** A length of time said in parts is also said whole, so "90 seconds" and "1 minute 30" score alike. */
    private fun total(arguments: Map<String, String>): String {
        val parts = listOf("hours" to 3600L, "minutes" to 60L, "seconds" to 1L).mapNotNull { (name, each) -> arguments[name]?.trim()?.toDoubleOrNull()?.let { (it * each).toLong() } }
        return if (parts.isEmpty()) "" else " total_seconds=${parts.sum()};"
    }

    private fun plain(value: String): String {
        val trimmed = value.trim().trim('"').trim().lowercase()
        val number = trimmed.toDoubleOrNull()
        return if (number != null && number == kotlin.math.floor(number) && kotlin.math.abs(number) < 1e9) number.toLong().toString() else trimmed
    }

    /**
     * True when a tool of this category would leave something changed: a setting, another app in
     * front, a file, something playing, a message sent. Written without an `else` so that a new
     * category has to be placed here before the code compiles.
     */
    fun changesThePhone(category: ToolCategory): Boolean = category.changesThePhone

    /**
     * [real] itself for a tool that only reads. For one that changes the phone, an executor that
     * asks [rehearsing] each time it is called: registries are built before a run is switched on.
     */
    fun wrap(
        category: ToolCategory,
        real: ToolExecutor,
        rehearsing: () -> Boolean,
    ): ToolExecutor = if (changesThePhone(category)) RehearsedInEval(real, rehearsing) else real
}

/**
 * Availability and the argument check are the real tool's. The check is run here too: the native
 * tool path calls [execute] without it, and the real tools refuse a bad call themselves, so a
 * rehearsal that skipped it would pass a call the app refuses.
 *
 * `by real` hands every other member to the real tool. Should [ToolExecutor] ever gain a member
 * that acts, it has to be overridden here as well.
 */
private class RehearsedInEval(
    private val real: ToolExecutor,
    private val rehearsing: () -> Boolean,
) : ToolExecutor by real {
    override suspend fun execute(call: ToolCall): ToolResult {
        if (!rehearsing()) return real.execute(call)
        val refusal = real.validateArguments(call.arguments).exceptionOrNull()
        return if (refusal != null) {
            ToolResult.Failure(
                toolId = toolId,
                error = ToolError.InvalidArguments(refusal.message ?: "invalid arguments"),
                executionTimeMs = 0,
            )
        } else {
            ToolResult.Success(toolId = toolId, output = EvalRehearsal.said(call.arguments), executionTimeMs = 0)
        }
    }
}
