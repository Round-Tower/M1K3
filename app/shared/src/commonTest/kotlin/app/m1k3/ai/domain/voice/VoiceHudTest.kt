package app.m1k3.ai.domain.voice

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-opus-5.5, 2026-12-05
 * Prior: none (new file).
 * Context: Kev's goal: "Notifications / OS HUD". The card the phone shows (shade, lock screen,
 * headset buttons) while M1K3 talks or listens. It names what M1K3 is doing and never what was
 * said: a lock screen is read by whoever holds the phone.
 * Confidence: 0.8.
 * Review: Kev + claude-opus-5.5, 2026-12-17 — when the card asks for the microphone, pinned.
 */
class VoiceHudTest {
    @Test
    fun `no card when M1K3 is quiet and voice mode is off`() {
        assertNull(VoiceHud.card(voice = null, speaking = false))
        assertNull(VoiceHud.card(voice = VoiceLoopState.Ended, speaking = false))
    }

    @Test
    fun `a reply read aloud in chat can be stopped`() {
        val card = VoiceHud.card(voice = null, speaking = true)!!

        assertEquals(HudLine.SPEAKING, card.line)
        assertEquals(listOf(HudAction.STOP), card.actions)
        assertFalse(card.voiceMode)
    }

    @Test
    fun `voice mode shows what M1K3 is doing and can always be ended`() {
        val listening = VoiceHud.card(VoiceLoopState.Listening(""), speaking = false)!!
        val thinking = VoiceHud.card(VoiceLoopState.AwaitingAnswer("q"), speaking = false)!!
        val speaking = VoiceHud.card(VoiceLoopState.Speaking("a"), speaking = true)!!
        val paused = VoiceHud.card(VoiceLoopState.Idle, speaking = false)!!

        assertEquals(HudLine.LISTENING, listening.line)
        assertEquals(listOf(HudAction.MUTE, HudAction.END), listening.actions)
        assertEquals(HudLine.THINKING, thinking.line)
        assertEquals(listOf(HudAction.END), thinking.actions)
        assertEquals(HudLine.SPEAKING, speaking.line)
        assertEquals(listOf(HudAction.STOP, HudAction.END), speaking.actions)
        assertEquals(HudLine.PAUSED, paused.line)
        assertEquals(listOf(HudAction.TALK, HudAction.END), paused.actions)
        assertTrue(listOf(listening, thinking, speaking, paused).all { it.voiceMode })
    }

    @Test
    fun `the card never carries what was asked or said`() {
        val asked = VoiceHud.card(VoiceLoopState.AwaitingAnswer("my private question"), speaking = false)
        val said = VoiceHud.card(VoiceLoopState.Speaking("my private answer"), speaking = true)
        val heard = VoiceHud.card(VoiceLoopState.Listening("my private words"), speaking = false)

        for (card in listOf(asked, said, heard)) {
            assertFalse("private" in card.toString(), "$card")
        }
    }

    @Test
    fun `the headset button does what the card's first action does`() {
        assertEquals(HudAction.STOP, VoiceHud.card(null, speaking = true)!!.headsetAction)
        assertEquals(HudAction.TALK, VoiceHud.card(VoiceLoopState.Idle, speaking = false)!!.headsetAction)
        assertEquals(HudAction.MUTE, VoiceHud.card(VoiceLoopState.Listening(""), speaking = false)!!.headsetAction)
    }

    @Test
    fun `a locked phone's card can quiet M1K3 but not start it listening`() {
        // Security pass, 2026-12-05: anyone holding a locked phone could press Talk and hear answers
        // drawn from private memories.
        assertFalse(VoiceHud.allows(HudAction.TALK, locked = true))
        for (action in listOf(HudAction.STOP, HudAction.MUTE, HudAction.END)) assertTrue(VoiceHud.allows(action, locked = true), "$action")
        for (action in HudAction.entries) assertTrue(VoiceHud.allows(action, locked = false), "$action")
    }

    // Kev's Pixel, 2026-12-16: the card asked for the microphone, was refused, and asked again 20 ms
    // later and at every change in voice mode, each with a stack trace.
    // Code review, 2026-12-17: a refusal remembered for the service's life left voice mode without the microphone
    // after M1K3 came back to the front. It is asked for from the front, kept once held, and not asked for otherwise.
    @Test
    fun `the card asks for the microphone in voice mode, with leave, from the front or while it holds it`() {
        assertTrue(VoiceHud.asksForMicrophone(voiceMode = true, micAllowed = true, mayAsk = true, holding = false))
        assertTrue(VoiceHud.asksForMicrophone(voiceMode = true, micAllowed = true, mayAsk = false, holding = true))
        assertFalse(VoiceHud.asksForMicrophone(voiceMode = true, micAllowed = true, mayAsk = false, holding = false))
        assertFalse(VoiceHud.asksForMicrophone(voiceMode = false, micAllowed = true, mayAsk = true, holding = true))
        assertFalse(VoiceHud.asksForMicrophone(voiceMode = true, micAllowed = false, mayAsk = true, holding = true))
    }

    // Final review of #995: a Stop or Mute tap on the lock screen put the card up again from behind, where the phone
    // may refuse the microphone, and voice mode stopped hearing until M1K3 was in front.
    @Test
    fun `a button on a card that is up does not put the card up again`() {
        assertFalse(VoiceHud.putsCardUp(fromButton = true, cardUp = true))
        assertTrue(VoiceHud.putsCardUp(fromButton = true, cardUp = false), "a button with no card up: it must show one")
        assertTrue(VoiceHud.putsCardUp(fromButton = false, cardUp = true), "a start from M1K3 must show its card at once")
    }
}
