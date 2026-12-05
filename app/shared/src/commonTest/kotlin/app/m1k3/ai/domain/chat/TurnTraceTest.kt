package app.m1k3.ai.domain.chat

import kotlin.test.Test
import kotlin.test.assertEquals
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
}
