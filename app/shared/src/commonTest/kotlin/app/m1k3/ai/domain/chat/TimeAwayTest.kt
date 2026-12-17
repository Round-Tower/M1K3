package app.m1k3.ai.domain.chat

import kotlin.test.Test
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
}
