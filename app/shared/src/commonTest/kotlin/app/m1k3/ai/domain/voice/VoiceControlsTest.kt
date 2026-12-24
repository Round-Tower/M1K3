package app.m1k3.ai.domain.voice

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-05
 * Prior: none (new file).
 * Context: Kev, of the voice screen on his Pixel: "it's hard to dismiss, mute and it's unbalanced
 * in layout". The screen had no way to mute at all, though the loop machine has had one since
 * August. These pin what the mic button does and says in each state.
 * Confidence: 0.85 on the rules; the words on the buttons are mine and unread by Kev.
 */
class VoiceControlsTest {
    @Test
    fun `a parked mic offers to start listening`() {
        val mic = VoiceControls.mic(VoiceLoopState.Idle)

        assertEquals(VoiceMicAction.START_LISTENING, mic.action)
        assertEquals("Talk", mic.label)
        assertFalse(mic.micIsLive)
    }

    @Test
    fun `every button's spoken name contains the word printed under it`() {
        // Voice Access matches what a person says ("tap Talk") against the spoken name.
        val states =
            listOf(VoiceLoopState.Idle, VoiceLoopState.Listening(""), VoiceLoopState.Speaking("a"))
        for (state in states) {
            val mic = VoiceControls.mic(state)
            assertTrue(mic.accessibilityLabel.contains(mic.label, ignoreCase = true), "$state: ${mic.accessibilityLabel}")
        }
        assertTrue(VoiceControls.LEAVE_ACCESSIBILITY_LABEL.contains(VoiceControls.LEAVE_LABEL))
    }

    @Test
    fun `the face says what a tap on it does, and nothing when a tap does nothing`() {
        assertEquals("talk", VoiceControls.faceTapLabel(VoiceLoopState.Idle))
        assertEquals("interrupt", VoiceControls.faceTapLabel(VoiceLoopState.Speaking("a")))
        assertEquals(null, VoiceControls.faceTapLabel(VoiceLoopState.Listening("hello")))
        assertEquals(null, VoiceControls.faceTapLabel(VoiceLoopState.AwaitingAnswer("q")))
    }

    @Test
    fun `a listening mic can be muted without leaving`() {
        val mic = VoiceControls.mic(VoiceLoopState.Listening("what time"))

        assertEquals(VoiceMicAction.MUTE, mic.action)
        assertEquals("Mute", mic.label)
        assertEquals("Mute microphone", mic.accessibilityLabel)
        assertEquals("Talk to M1K3", VoiceControls.mic(VoiceLoopState.Idle).accessibilityLabel)
        assertTrue(mic.micIsLive, "the button shows the mic is open")
    }

    @Test
    fun `while M1K3 thinks the mic button holds its place and does nothing`() {
        val mic = VoiceControls.mic(VoiceLoopState.AwaitingAnswer("what time is it"))

        assertEquals(VoiceMicAction.NONE, mic.action)
        assertFalse(mic.enabled)
        assertFalse(mic.micIsLive)
    }

    @Test
    fun `while M1K3 speaks the button interrupts`() {
        val mic = VoiceControls.mic(VoiceLoopState.Speaking("Half nine."))

        assertEquals(VoiceMicAction.INTERRUPT, mic.action)
        assertEquals("Interrupt", mic.label)
        assertTrue(mic.enabled)
    }

    @Test
    fun `every state keeps a word under the button`() {
        val states =
            listOf(
                VoiceLoopState.Idle,
                VoiceLoopState.Listening(""),
                VoiceLoopState.AwaitingAnswer("q"),
                VoiceLoopState.Speaking("a"),
                VoiceLoopState.Ended,
            )
        for (state in states) {
            val mic = VoiceControls.mic(state)
            assertTrue(mic.label.isNotBlank(), "a label keeps the row from jumping in $state")
        }
    }

    @Test
    fun `a tap on the face wakes a parked mic and interrupts speech`() {
        assertEquals(VoiceMicAction.START_LISTENING, VoiceControls.faceTap(VoiceLoopState.Idle))
        assertEquals(VoiceMicAction.INTERRUPT, VoiceControls.faceTap(VoiceLoopState.Speaking("a")))
    }

    @Test
    fun `a tap on the face never mutes`() {
        // The face is most of the screen: a stray touch must not close the mic mid-sentence.
        assertEquals(VoiceMicAction.NONE, VoiceControls.faceTap(VoiceLoopState.Listening("hello")))
        assertEquals(VoiceMicAction.NONE, VoiceControls.faceTap(VoiceLoopState.AwaitingAnswer("q")))
        assertEquals(VoiceMicAction.NONE, VoiceControls.faceTap(VoiceLoopState.Ended))
    }

    // Kev, 2026-12-17, testing on his Pixel: "perhaps the voice screen should have this toggle - it is slow". The
    // switch for thinking in voice mode sits beside Talk and Leave, and only where it changes something.
    @Test
    fun `the think button is there only when the brain thinks`() {
        assertEquals(null, VoiceControls.think(brainThinks = false, voiceThinks = true))
        assertTrue(VoiceControls.think(brainThinks = true, voiceThinks = false) != null)
    }

    @Test
    fun `the think button says it is on or off, and its spoken name holds its word`() {
        val off = VoiceControls.think(brainThinks = true, voiceThinks = false)!!
        val on = VoiceControls.think(brainThinks = true, voiceThinks = true)!!
        assertFalse(off.on)
        assertTrue(on.on)
        assertEquals(off.label, on.label, "the word stays put: the state is shown, not renamed")
        for (control in listOf(off, on)) {
            assertTrue(control.label in control.accessibilityLabel, control.accessibilityLabel)
        }
        assertTrue("slower" in on.stateDescription.lowercase(), on.stateDescription)
        assertTrue("quick" in off.stateDescription.lowercase(), off.stateDescription)
    }

    // Kev + claude-opus-5.5, 2026-12-24: the voice screen's follow-up chip shows only where a tap is
    // taken (VoiceLoopMachine's Chosen), and goes once the person has started saying something else.
    @Test
    fun `the follow-up chip shows where a tap on it is taken`() {
        val words = "What should I pack for it?"
        assertEquals(words, VoiceControls.followUp(VoiceLoopState.Idle, words))
        assertEquals(words, VoiceControls.followUp(VoiceLoopState.Listening(""), words))
        assertEquals(words, VoiceControls.followUp(VoiceLoopState.Speaking("an answer"), words))
    }

    @Test
    fun `the follow-up chip goes while a question is heard or answered, and when there is none`() {
        val words = "What should I pack for it?"
        assertEquals(null, VoiceControls.followUp(VoiceLoopState.Listening("how about"), words))
        assertEquals(null, VoiceControls.followUp(VoiceLoopState.AwaitingAnswer("how about"), words))
        assertEquals(null, VoiceControls.followUp(VoiceLoopState.Ended, words))
        assertEquals(null, VoiceControls.followUp(VoiceLoopState.Idle, null))
        assertEquals(null, VoiceControls.followUp(VoiceLoopState.Idle, "  "))
    }
}
