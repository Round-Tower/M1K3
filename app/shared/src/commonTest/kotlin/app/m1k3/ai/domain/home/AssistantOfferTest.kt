package app.m1k3.ai.domain.home

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-07
 * Prior: none (new file).
 * Context: Kev, 2026-12-07: "we need the open to make M1K3 the default assistant on device - a
 * prompt, a nice modal with steps, and an open settings directly onto the default assistant
 * selector". Android will not let an app ask for the assistant role the way it asks for the
 * home: the person picks it in the phone's settings, so the offer is steps and a door.
 * Confidence: 0.8 for the rule (pure). The cadence is the home offer's, unmeasured.
 */
class AssistantOfferTest {
    @Test
    fun `it is offered to someone who has opened M1K3 a few times and has another assistant`() {
        assertTrue(AssistantOffer.shows(isAssistant = false, homeOffered = false, opens = 3, seen = HomeNudge.Seen(), today = 100))
    }

    @Test
    fun `never when M1K3 is the assistant already`() {
        assertFalse(AssistantOffer.shows(isAssistant = true, homeOffered = false, opens = 3, seen = HomeNudge.Seen(), today = 100))
    }

    @Test
    fun `not on a phone that cannot say who its assistant is`() {
        // Before Android 10 there is no role to read: Settings keeps the row, the card stays away.
        assertFalse(AssistantOffer.shows(isAssistant = null, homeOffered = false, opens = 3, seen = HomeNudge.Seen(), today = 100))
    }

    @Test
    fun `one offer at a time - the home's goes first`() {
        assertFalse(AssistantOffer.shows(isAssistant = false, homeOffered = true, opens = 3, seen = HomeNudge.Seen(), today = 100))
    }

    @Test
    fun `not on the first visit`() {
        assertFalse(AssistantOffer.shows(isAssistant = false, homeOffered = false, opens = 1, seen = HomeNudge.Seen(), today = 100))
        assertTrue(AssistantOffer.shows(isAssistant = false, homeOffered = false, opens = HomeNudge.FIRST_ON_OPEN, seen = HomeNudge.Seen(), today = 100))
    }

    @Test
    fun `a not-now waits a week, and three are the end of it`() {
        val once = AssistantOffer.declined(HomeNudge.Seen(), today = 100)
        assertFalse(AssistantOffer.shows(false, false, opens = 5, seen = once, today = 106))
        assertTrue(AssistantOffer.shows(false, false, opens = 5, seen = once, today = 107))
        val thrice = AssistantOffer.declined(AssistantOffer.declined(once, 107), 114)
        assertFalse(AssistantOffer.shows(false, false, opens = 50, seen = thrice, today = 500))
    }

    // From the pre-push review, 2026-12-07.

    @Test
    fun `the steps opened and closed without choosing M1K3 is a not-now too`() {
        // Only "Not now" was counted, so "Show me how" then a closed sheet brought the card back
        // on every empty chat with no end. The home's offer counts a closed sheet; so does this.
        val closed = AssistantOffer.closedSteps(isAssistant = false, seen = HomeNudge.Seen(), today = 100)
        assertEquals(HomeNudge.Seen(asks = 1, lastAskDay = 100), closed)
        assertFalse(AssistantOffer.shows(false, false, opens = 5, seen = closed, today = 101))
    }

    @Test
    fun `the steps closed with M1K3 chosen is not a no`() {
        assertEquals(HomeNudge.Seen(), AssistantOffer.closedSteps(isAssistant = true, seen = HomeNudge.Seen(), today = 100))
    }

    @Test
    fun `a second no on the same day is the same no`() {
        // A quick double tap, or "Not now" after a closed sheet, is one answer.
        val once = AssistantOffer.declined(HomeNudge.Seen(), today = 100)
        assertEquals(once, AssistantOffer.declined(once, today = 100))
        assertEquals(once, AssistantOffer.closedSteps(isAssistant = false, seen = once, today = 100))
    }

    @Test
    fun `it waits out the day the home's offer was turned down`() {
        // The home card's "Not now" made room, and this one slid into its place in the same breath.
        assertFalse(AssistantOffer.shows(false, homeOffered = false, opens = 5, seen = HomeNudge.Seen(), today = 100, homeAskedDay = 100))
        assertTrue(AssistantOffer.shows(false, homeOffered = false, opens = 5, seen = HomeNudge.Seen(), today = 101, homeAskedDay = 100))
        assertTrue(AssistantOffer.shows(false, homeOffered = false, opens = 5, seen = HomeNudge.Seen(), today = 100, homeAskedDay = null))
    }

    @Test
    fun `the steps are the phone's own words, in the order they are met`() {
        // Read off the emulator's settings (Android 16), 2026-12-07.
        assertEquals(
            listOf("Tap Open assistant settings, below.", "Tap Default digital assistant app.", "Choose M1K3, then OK."),
            AssistantOffer.STEPS.map { it.text },
        )
    }

    // Read off Kev's Pixel 9a (Android 17), 2026-12-07, with M1K3 already its assistant: holding
    // the power button was set to the power menu, the corner swipe was switched off, and the
    // gesture he tried ("long press of home") was Google's Circle to Search, which never goes to
    // an assistant. The sheet said "hold the power button, or swipe up from a bottom corner" and
    // stopped there, so neither opened M1K3 and nothing said why.
    @Test
    fun `the sheet says what to do when the phone's own triggers are switched off`() {
        assertTrue("Press & hold power button" in AssistantOffer.GESTURES)
        assertTrue("Digital assistant" in AssistantOffer.GESTURES)
        assertTrue("Swipe to invoke assistant" in AssistantOffer.GESTURES)
        // Named by searching Settings, not by a path: the path moves between Android versions.
        assertTrue("search" in AssistantOffer.GESTURES.lowercase())
    }

    @Test
    fun `the sheet says which gesture is Google's own search and never the assistant`() {
        assertTrue("bar at the bottom" in AssistantOffer.GESTURES)
        assertTrue("never" in AssistantOffer.GESTURES)
    }

    @Test
    fun `the sheet does not promise that a trigger works on every phone`() {
        assertTrue("On a Pixel:" !in AssistantOffer.AFTER)
        assertTrue("if your phone has them switched on" in AssistantOffer.AFTER.lowercase() || "as your phone is set" in AssistantOffer.AFTER.lowercase())
    }

    @Test
    fun `each step names the one thing to look for, so the sheet can make it stand out`() {
        // Kev, 2026-12-07, on the first cut: "the styling needs to be more onbrand".
        assertEquals(listOf(AssistantOffer.OPEN, "Default digital assistant app", "M1K3"), AssistantOffer.STEPS.map { it.name })
        for (step in AssistantOffer.STEPS) assertTrue(step.text.contains(step.name))
    }

    @Test
    fun `it says plainly what M1K3 does not take, since Android's own warning says an assistant can`() {
        assertTrue(AssistantOffer.PRIVACY.contains("takes nothing from"))
    }
}
