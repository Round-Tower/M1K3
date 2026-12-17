package app.m1k3.ai.domain.chat

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-opus-5.5, 2026-12-17
 * Prior: none (new file).
 * Context: Kev's Pixel log showed him tapping New chat within two seconds of most opens. Asked whether
 * M1K3 should open on a new chat after time away: "yes - new chat after time away please pal".
 * Confidence: 0.8 on the rule; the hour is my pick, not measured.
 */
class TimeAwayTest {
    private val hour = 60 * 60 * 1000L
    private val now = 1_800_000_000_000L

    @Test
    fun `a chat last spoken in an hour or more ago is left for a new one`() {
        assertTrue(TimeAway.opensFresh(lastSaidAt = now - hour, now = now))
        assertTrue(TimeAway.opensFresh(lastSaidAt = now - 9 * hour, now = now))
    }

    @Test
    fun `a chat spoken in within the hour is carried on`() {
        assertFalse(TimeAway.opensFresh(lastSaidAt = now - hour + 1, now = now))
        assertFalse(TimeAway.opensFresh(lastSaidAt = now - 60_000, now = now))
    }

    @Test
    fun `nothing said is nothing to leave, and a clock that went back does not count as away`() {
        assertFalse(TimeAway.opensFresh(lastSaidAt = null, now = now))
        assertFalse(TimeAway.opensFresh(lastSaidAt = now + hour, now = now))
    }

    // Final review of #995: the check ran each time the chat screen came back (History, Settings, a link), so a chat
    // opened from History was left at once. Time away is time M1K3 spent behind other apps, taken once.
    @Test
    fun `time away is the time M1K3 spent behind other apps, and is taken once`() {
        val away = TimeAway.Absence()
        assertEquals(null, away.back(), "never left")

        away.left(at = now - 2 * hour)
        assertEquals(now - 2 * hour, away.back())
        assertEquals(null, away.back(), "taken once: a later return within the app is not time away")
    }

    @Test
    fun `leaving again before coming back keeps the first leaving`() {
        val away = TimeAway.Absence()
        away.left(at = now - 2 * hour)
        away.left(at = now - 60_000)
        assertEquals(now - 2 * hour, away.back())
    }
}
