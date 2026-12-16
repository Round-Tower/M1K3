package app.m1k3.ai.domain.sound

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-05
 * Prior: none (new file).
 * Context: Kev, 2026-12-05: "we need haptics / earcons on every button to make M1K3 feel alive".
 * These pin what each kind of touch feels and sounds like, and the two switches that silence them.
 * Confidence: 0.8 on the rules; which sound suits which touch is mine and unheard by Kev.
 */
class TouchFeedbackTest {
    @Test
    fun `every kind of touch is felt`() {
        for (touch in Touch.entries) assertNotNull(TouchFeedback.cue(touch).haptic, touch.name)
    }

    @Test
    fun `a plain tap, a pick and a switch tick, as picks do on the iPhone`() {
        for (touch in listOf(Touch.TAP, Touch.PICK, Touch.TOGGLE)) {
            assertEquals(Earcon.SELECTION_TICK, TouchFeedback.cue(touch).earcon, touch.name)
        }
    }

    @Test
    fun `a touch whose action makes its own sound adds none`() {
        // Sending starts a turn (which has its sounds); voice mode and the mic have theirs.
        assertNull(TouchFeedback.cue(Touch.SEND).earcon)
        assertNull(TouchFeedback.cue(Touch.QUIET).earcon)
        assertNull(TouchFeedback.cue(Touch.REMOVE).earcon)
    }

    @Test
    fun `stopping an answer and finishing setup have their own sounds`() {
        assertEquals(Earcon.STOP, TouchFeedback.cue(Touch.STOP).earcon)
        assertEquals(Earcon.DONE_CHORD, TouchFeedback.cue(Touch.DONE).earcon)
    }

    @Test
    fun `heavier touches feel heavier`() {
        assertEquals(Haptic.LIGHT, TouchFeedback.cue(Touch.TAP).haptic)
        assertEquals(Haptic.MEDIUM, TouchFeedback.cue(Touch.SEND).haptic)
        assertEquals(Haptic.STRONG, TouchFeedback.cue(Touch.REMOVE).haptic)
        assertEquals(Haptic.SUCCESS, TouchFeedback.cue(Touch.DONE).haptic)
    }

    @Test
    fun `a touch plays its haptic and its sound`() {
        val felt = mutableListOf<Haptic>()
        val heard = mutableListOf<Earcon>()
        val router = TouchFeedbackRouter(hapticsOn = { true }, haptic = felt::add, earcon = heard::add)

        router.play(Touch.TAP)
        router.play(Touch.SEND)

        assertEquals(listOf(Haptic.LIGHT, Haptic.MEDIUM), felt)
        assertEquals(listOf(Earcon.SELECTION_TICK), heard)
    }

    @Test
    fun `with haptics off a touch is still heard, never felt`() {
        val felt = mutableListOf<Haptic>()
        val heard = mutableListOf<Earcon>()
        val router = TouchFeedbackRouter(hapticsOn = { false }, haptic = felt::add, earcon = heard::add)

        router.play(Touch.TAP)

        assertTrue(felt.isEmpty())
        assertEquals(listOf(Earcon.SELECTION_TICK), heard)
    }

    @Test
    fun `haptics are on until the person turns them off`() {
        assertEquals("haptics_enabled", TouchFeedback.HAPTICS_PREF_KEY)
        assertTrue(TouchFeedback.HAPTICS_DEFAULT)
    }

    @Test
    fun `the hello in an empty chat is felt lightly and makes no sound`() {
        assertEquals(TouchCue(Haptic.LIGHT, null), TouchFeedback.cue(Touch.HELLO))
    }
}
