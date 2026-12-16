package app.m1k3.ai.domain.sound

import app.m1k3.ai.domain.voice.VoiceLoopState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EarconCuesTest {
    @Test
    fun `a sound plays only when sounds are on and M1K3 is not speaking`() {
        assertTrue(EarconCues.shouldPlay(enabled = true, speaking = false))
        assertFalse(EarconCues.shouldPlay(enabled = true, speaking = true))
        assertFalse(EarconCues.shouldPlay(enabled = false, speaking = false))
    }

    @Test
    fun `an answer lands with a sound unless it is about to be read aloud`() {
        assertEquals(Earcon.ANSWER_LANDED, EarconCues.answerLanded(willBeSpoken = false))
        assertNull(EarconCues.answerLanded(willBeSpoken = true))
    }

    @Test
    fun `entering voice mode chimes and the first listen is silent`() {
        assertEquals(Earcon.WAKE_CHIME, EarconCues.forVoice(from = null, to = VoiceLoopState.Idle, listensSoFar = 0))
        assertNull(EarconCues.forVoice(from = VoiceLoopState.Idle, to = VoiceLoopState.Listening(""), listensSoFar = 0))
    }

    @Test
    fun `the mic opening again after an answer is marked`() {
        assertEquals(
            Earcon.LISTEN_START,
            EarconCues.forVoice(from = VoiceLoopState.Speaking("hi"), to = VoiceLoopState.Listening(""), listensSoFar = 1),
        )
    }

    @Test
    fun `words arriving while listening make no sound`() {
        assertNull(EarconCues.forVoice(from = VoiceLoopState.Listening("he"), to = VoiceLoopState.Listening("hello"), listensSoFar = 1))
    }

    @Test
    fun `the end of the user's turn is marked`() {
        assertEquals(
            Earcon.ENDPOINT_HEARD,
            EarconCues.forVoice(from = VoiceLoopState.Listening("hello"), to = VoiceLoopState.AwaitingAnswer("hello"), listensSoFar = 1),
        )
    }

    @Test
    fun `M1K3 starting to speak makes no sound and leaving voice mode does`() {
        assertNull(EarconCues.forVoice(from = VoiceLoopState.AwaitingAnswer("q"), to = VoiceLoopState.Speaking("a"), listensSoFar = 1))
        assertEquals(Earcon.VOICE_EXIT, EarconCues.forVoice(from = VoiceLoopState.Listening(""), to = VoiceLoopState.Ended, listensSoFar = 1))
        assertNull(EarconCues.forVoice(from = VoiceLoopState.Ended, to = VoiceLoopState.Ended, listensSoFar = 1))
    }

    // Kev, 2026-12-16: "welcome on voice mode". The words come between the chime and the first listen.
    @Test
    fun `after a spoken welcome the first listen is marked - the microphone is open now`() {
        assertNull(EarconCues.forVoice(from = VoiceLoopState.Idle, to = VoiceLoopState.Speaking("Go ahead."), listensSoFar = 0))
        assertEquals(
            Earcon.LISTEN_START,
            EarconCues.forVoice(from = VoiceLoopState.Speaking("Go ahead."), to = VoiceLoopState.Listening(""), listensSoFar = 0),
        )
    }
}
