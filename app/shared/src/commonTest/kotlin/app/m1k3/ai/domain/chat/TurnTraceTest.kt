package app.m1k3.ai.domain.chat

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Signed: Kev + claude-opus-5.5, 2026-12-05
 * Prior: none (new file)
 * Context: Kev: "make the chat turns / tools / artefacts easier to debug via logging". A web turn
 * on his Pixel answered as an HTML page and the log could not say which route it took.
 * Confidence: 0.85
 *
 * Review: Kev + claude-opus-5.5, 2026-12-05 (spoken turns) — a voice turn is marked, and so is an answer
 * the spoken cap cut back to a whole sentence. Confidence unchanged.
 * Review: Kev + claude-opus-5.5, 2026-12-17 — an empty answer and a thought-out turn are pinned.
 */
class TurnTraceTest {
    @Test
    fun `a web turn reads as one line`() {
        val trace =
            TurnTrace(turn = 7, engine = "LiteRtLmEngine", gate = "asked", offered = listOf("web_search"))
                .routed("web")
                .ran(TurnTrace.ToolRun("web_search", ok = true, ms = 812, sources = 3))
                .answered(chars = 412, tokens = 38, ms = 2140, artifacts = 1, htmlStripped = true, offersSearch = false)

        assertEquals(
            "turn 7 · engine=LiteRtLmEngine · route=web · gate=asked · offered=[web_search] · " +
                "ran=[web_search ok 812ms 3src] · answer=412c 38tok 2140ms · artifacts=1 · html=stripped · ok",
            trace.line(),
        )
    }

    @Test
    fun `a plain turn leaves out what did not happen`() {
        val trace =
            TurnTrace(turn = 1, engine = "LlamaCppEngine", gate = "not-asked", offered = emptyList())
                .routed("prompt")
                .answered(chars = 90, tokens = 20, ms = 900, artifacts = 0, htmlStripped = false, offersSearch = true)

        assertEquals(
            "turn 1 · engine=LlamaCppEngine · route=prompt · gate=not-asked · offered=[] · answer=90c 20tok 900ms · chip=search · ok",
            trace.line(),
        )
    }

    @Test
    fun `a failed tool and a failed turn say so`() {
        val trace =
            TurnTrace(turn = 2, engine = "E", gate = "asked", offered = listOf("web_search"))
                .routed("web")
                .ran(TurnTrace.ToolRun("web_search", ok = false, ms = 3000))
                .failed("Timeout")

        val line = trace.line()
        assertTrue("ran=[web_search failed 3000ms]" in line, line)
        assertTrue(line.endsWith("failed:Timeout"), line)
    }

    @Test
    fun `a spoken turn says so, and how it ended`() {
        val trace =
            TurnTrace(turn = 4, engine = "E", gate = "not-asked", offered = emptyList(), spoken = true)
                .routed("plain")
                .answered(chars = 300, tokens = 160, ms = 9000, artifacts = 0, htmlStripped = false, offersSearch = false)
                .trimmedToSentence()

        assertTrue("engine=E · spoken · route=plain" in trace.line(), trace.line())
        assertTrue("· cut=sentence" in trace.line(), trace.line())
    }

    // Kev's Pixel, 2026-12-17: two voice turns came back with nothing to say and the line read `ok`,
    // and nothing in it said the brain had thought first (the thinking had eaten the whole cap).
    @Test
    fun `an answer with nothing in it is empty, not ok`() {
        val trace =
            TurnTrace(turn = 2, engine = "E", gate = "not-asked", offered = emptyList(), spoken = true)
                .routed("plain")
                .answered(chars = 0, tokens = 0, ms = 13352, artifacts = 0, htmlStripped = false, offersSearch = false)

        assertTrue(trace.line().endsWith("answer=0c 0tok 13352ms · empty"), trace.line())
    }

    @Test
    fun `a turn the brain thought through first says so`() {
        val thought = TurnTrace(turn = 1, engine = "E", gate = "not-asked", offered = emptyList(), thought = true).routed("plain")
        val straight = TurnTrace(turn = 1, engine = "E", gate = "not-asked", offered = emptyList()).routed("plain")

        assertTrue("engine=E · think · route=plain" in thought.line(), thought.line())
        assertFalse("think" in straight.line(), straight.line())
    }

    @Test
    fun `a turn with no answer yet is open`() {
        assertTrue(
            TurnTrace(turn = 3, engine = "E", gate = "x", offered = emptyList()).line().endsWith("route=? · gate=x · offered=[] · open"),
        )
    }

    // #945's review: the gate word came from a second ToolFilter and could say "lookup" while the
    // registry's filter shut the web (a device tool named alongside). It now agrees with what ran.
    @Test
    fun `the gate word agrees with what was offered`() {
        assertEquals("lookup", TurnTrace.gate("lookup", webOffered = true, webOn = true))
        assertEquals("lookup>shut", TurnTrace.gate("lookup", webOffered = false, webOn = true))
        assertEquals("off", TurnTrace.gate("asked", webOffered = false, webOn = false))
        assertEquals("about-someone", TurnTrace.gate("about-someone", webOffered = false, webOn = true))
        assertEquals("not-asked", TurnTrace.gate("not-asked", webOffered = false, webOn = true))
    }

    // ----- did the chip help? (2026-12-15) Counts only: which chip showed, and how a search was reached.

    @Test
    fun `the line says why the chip showed`() {
        val base = TurnTrace(turn = 1, engine = "E", gate = "not-asked", offered = emptyList(), route = "plain")
        val world = base.answered(10, 3, 100, artifacts = 0, htmlStripped = false, offersSearch = true, chip = "world").line()
        assertTrue("chip=search:world" in world, world)
        val noData = base.answered(10, 3, 100, artifacts = 0, htmlStripped = false, offersSearch = true, chip = "no-live-data").line()
        assertTrue("chip=search ·" in noData, noData)
        val none = base.answered(10, 3, 100, artifacts = 0, htmlStripped = false, offersSearch = false).line()
        assertFalse("chip=" in none, none)
    }

    @Test
    fun `the line says how a search was reached`() {
        val base = TurnTrace(turn = 2, engine = "E", gate = "asked", offered = listOf("web_search"), route = "web")
        assertTrue("from=chip" in base.reached("chip").line())
        assertTrue("after=plain" in base.reached("plain").line())
        assertFalse("from=" in base.line() || "after=" in base.line())
    }

    @Test
    fun `how a search was reached is read from the turn before it`() {
        // The chip showed and the next message is its draft: a tap. Edited drafts still count.
        assertEquals("chip", TurnTrace.reachedBy(gate = "asked", isChipDraft = true, chipShownBefore = true, routeBefore = "plain"))
        // No chip was showing: the same words were typed.
        assertEquals("plain", TurnTrace.reachedBy(gate = "asked", isChipDraft = true, chipShownBefore = false, routeBefore = "plain"))
        assertEquals("plain", TurnTrace.reachedBy(gate = "asked", isChipDraft = false, chipShownBefore = true, routeBefore = "plain"))
        // The app was reopened on a chat (no turn before in this sitting): the draft's exact words are the chip's.
        assertEquals("chip", TurnTrace.reachedBy(gate = "asked", isChipDraft = true, chipShownBefore = false, routeBefore = null))
        // A search that follows a search, or opens a chat, was reached by nothing.
        assertEquals(null, TurnTrace.reachedBy(gate = "asked", isChipDraft = false, chipShownBefore = false, routeBefore = "web"))
        assertEquals(null, TurnTrace.reachedBy(gate = "asked", isChipDraft = false, chipShownBefore = false, routeBefore = null))
        assertEquals(null, TurnTrace.reachedBy(gate = "not-asked", isChipDraft = false, chipShownBefore = true, routeBefore = "plain"))
    }

    // 2026-12-15 (context): nothing budgets the whole prompt, so the line says how full the
    // brain's window was, as the runtime counted it. Numbers only.
    @Test
    fun `the line says how much of the window the prompt took, when the engine counted it`() {
        val base = TurnTrace(turn = 1, engine = "LiteRtLmEngine", gate = "not-asked", offered = emptyList()).routed("plain")
        val counted = base.answered(chars = 90, tokens = 20, ms = 900, artifacts = 0, htmlStripped = false, offersSearch = false).prompted(tokens = 812, window = 3072)
        assertTrue("prompt=812/3072" in counted.line(), counted.line())
        // Most of the window gone before the answer starts is worth seeing at a glance.
        val full = base.answered(chars = 90, tokens = 20, ms = 900, artifacts = 0, htmlStripped = false, offersSearch = false).prompted(tokens = 2500, window = 3072)
        assertTrue("prompt=2500/3072!" in full.line(), full.line())
        val uncounted = base.answered(chars = 90, tokens = 20, ms = 900, artifacts = 0, htmlStripped = false, offersSearch = false)
        assertTrue("prompt=" !in uncounted.line())
    }
}
