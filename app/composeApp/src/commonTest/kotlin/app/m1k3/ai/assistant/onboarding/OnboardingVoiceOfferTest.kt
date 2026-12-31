package app.m1k3.ai.assistant.onboarding

import app.m1k3.ai.domain.tts.VoicePackState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-05
 * Prior: none (new file).
 * Context: the voice offer on the first-run screen. Kev: "we need a proper onboarding polish pass
 * too - especially to allow downloads so M1K3 is setup nicely".
 * Confidence: 0.8 on the rules; the wording is mine and unread by Kev.
 * Review: Kev + claude-opus-5-6, 2026-12-31 — the ears' card. Confidence unchanged.
 */
class OnboardingVoiceOfferTest {
    private val size = "93 MB"

    @Test
    fun `before anything is downloaded the offer says how big it is and what happens without it`() {
        val offer = OnboardingVoiceOffer.of(VoicePackState.NotInstalled, size)

        assertTrue(size in offer.detail, offer.detail)
        assertTrue("this phone's voice" in offer.detail, offer.detail)
        assertEquals("Get the voice", offer.action)
        assertNull(offer.progress)
    }

    @Test
    fun `while it downloads there is progress and nothing more to press`() {
        val offer = OnboardingVoiceOffer.of(VoicePackState.Downloading(0.42f), size)

        assertEquals(0.42f, assertNotNull(offer.progress))
        assertTrue("42%" in offer.detail, offer.detail)
        assertNull(offer.action)
    }

    @Test
    fun `once it is on the phone the offer says so and asks for nothing`() {
        val offer = OnboardingVoiceOffer.of(VoicePackState.Installed, size)

        assertTrue("On this phone" in offer.detail, offer.detail)
        assertNull(offer.action)
        assertNull(offer.progress)
    }

    @Test
    fun `the ears' card says the size, the host and what they are for, and asks for nothing once they are here`() {
        val offer = OnboardingVoiceOffer.ears(VoicePackState.NotInstalled)
        for (said in listOf("34 MB", "Hugging Face", "voice mode", "recordings")) assertTrue(said in offer.detail, offer.detail)
        assertEquals("Get the ears", offer.action)
        assertEquals(0.4f, OnboardingVoiceOffer.ears(VoicePackState.Downloading(0.4f)).progress)
        assertEquals("Try again", OnboardingVoiceOffer.ears(VoicePackState.Failed("It stopped.")).action)
        assertNull(OnboardingVoiceOffer.ears(VoicePackState.Installed).action)
    }

    @Test
    fun `a failure shows its own words and offers another go`() {
        val offer = OnboardingVoiceOffer.of(VoicePackState.Failed("The download stopped. Check the connection."), size)

        assertEquals("The download stopped. Check the connection.", offer.detail)
        assertEquals("Try again", offer.action)
        assertTrue(offer.failed)
    }
}
