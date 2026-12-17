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

    // Final review of #995: the check ran each time the chat screen came back (History, Settings, a link), and read
    // the chat's age. Time away is the time M1K3 spent behind other apps, measured as it comes back, taken once.
    @Test
    fun `time away is measured as M1K3 comes back, and is taken once`() {
        val away = TimeAway.Absence()
        assertEquals(null, away.take(), "never left")

        away.left(at = now - 2 * hour)
        away.back(at = now)
        assertEquals(2 * hour, away.take())
        assertEquals(null, away.take(), "taken once: a later return within the app is not time away")
    }

    // The bot's review of #995: measured only when the chat took it, an hour spent in Settings after a five-minute
    // absence counted as away. It is measured at the return to the front.
    @Test
    fun `time spent in M1K3 after coming back is not time away`() {
        val away = TimeAway.Absence()
        away.left(at = now - 2 * hour - 5 * 60_000)
        away.back(at = now - 2 * hour)

        assertEquals(5 * 60_000L, away.take())
    }

    @Test
    fun `a second absence before the chat took the first counts the longer`() {
        val away = TimeAway.Absence()
        away.left(at = now - 3 * hour)
        away.back(at = now - hour)
        away.left(at = now - 60_000)
        away.back(at = now)

        assertEquals(2 * hour, away.take())
    }

    @Test
    fun `an hour away is long enough`() {
        assertTrue(TimeAway.awayLongEnough(hour))
        assertFalse(TimeAway.awayLongEnough(hour - 1))
    }
}
