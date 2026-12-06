package app.m1k3.ai.domain.home

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/*
 * Signed: Kev + claude-opus-5.5, 2026-12-06
 * Prior: none (new file).
 * Context: M1K3 Home hands an ask to the chat through a non-exported alias of MainActivity (the
 * Talk shortcut's pattern). MainActivity is exported, so text sent to it by another app is a share,
 * never a home ask, and never carries the home's facts.
 * Confidence: 0.85.
 */
class HomeAskTest {
    @Test
    fun `an ask is read only through M1K3's private entry`() {
        assertEquals("what's next?", HomeAsk.textFrom(HomeAsk.ENTRY, "  what's next? "))
        assertNull(HomeAsk.textFrom("app.m1k3.ai.assistant.MainActivity", "what's next?"))
        assertNull(HomeAsk.textFrom(null, "what's next?"))
    }

    @Test
    fun `facts are read only through M1K3's private entry`() {
        assertEquals("- Battery: 50%.", HomeAsk.factsFrom(HomeAsk.ENTRY, "- Battery: 50%."))
        assertNull(HomeAsk.factsFrom("app.m1k3.ai.assistant.MainActivity", "- Battery: 50%."))
        assertNull(HomeAsk.factsFrom(HomeAsk.ENTRY, " "))
    }

    @Test
    fun `a blank ask is no ask`() {
        assertNull(HomeAsk.textFrom(HomeAsk.ENTRY, "   "))
        assertNull(HomeAsk.textFrom(HomeAsk.ENTRY, null))
    }
}
