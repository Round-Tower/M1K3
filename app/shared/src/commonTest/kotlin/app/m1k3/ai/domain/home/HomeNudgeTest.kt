package app.m1k3.ai.domain.home

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: none (new file).
 * Context: Kev, 2026-12-06: "We need a small prompt UI for users to set the launcher or nudge
 * them towards using it". A nudge, so it has manners: never while M1K3 is the home, never in the
 * first chat, three asks at most, a week apart, and "Not now" is always honoured.
 * Confidence: 0.7 (the cadence is my pick, not measured).
 */
class HomeNudgeTest {
    private val fresh = HomeNudge.Seen()

    @Test
    fun `it never asks while M1K3 is already the home`() {
        assertFalse(HomeNudge.shows(isHome = true, seen = fresh.copy(opens = 9), today = 100))
    }

    @Test
    fun `it waits for the second visit, so the first chat is left alone`() {
        assertFalse(HomeNudge.shows(isHome = false, seen = fresh.copy(opens = 1), today = 100))
        assertTrue(HomeNudge.shows(isHome = false, seen = fresh.copy(opens = 2), today = 100))
    }

    @Test
    fun `not now is honoured for a week`() {
        val declined = HomeNudge.declined(fresh.copy(opens = 2), today = 100)

        assertEquals(1, declined.asks)
        assertFalse(HomeNudge.shows(false, declined, today = 100))
        assertFalse(HomeNudge.shows(false, declined, today = 106))
        assertTrue(HomeNudge.shows(false, declined, today = 107))
    }

    @Test
    fun `after three asks it stops for good`() {
        var seen = fresh.copy(opens = 5)
        repeat(HomeNudge.MAX_ASKS) { seen = HomeNudge.declined(seen, today = 100L + it * 7) }

        assertFalse(HomeNudge.shows(false, seen, today = 9_999))
    }

    @Test
    fun `a clock set back does not bring it up early`() {
        val declined = HomeNudge.declined(fresh.copy(opens = 2), today = 100)

        assertFalse(HomeNudge.shows(false, declined, today = 90))
    }

    @Test
    fun `the words say what it is and that it can be undone, with no engineering nouns`() {
        val words = listOf(HomeNudge.TITLE, HomeNudge.DETAIL, HomeNudge.YES, HomeNudge.NO, HomeNudge.IS_HOME, HomeNudge.IS_HOME_DETAIL)

        assertTrue(HomeNudge.DETAIL.contains("change back"), HomeNudge.DETAIL)
        for (line in words) {
            for (banned in listOf("launcher", "default", "role", "activity")) assertFalse(line.lowercase().contains(banned), "$line says $banned")
        }
    }
}
