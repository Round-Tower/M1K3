package app.m1k3.ai.domain.voice

import app.m1k3.ai.domain.voice.VoiceLoopCommand as Cmd
import app.m1k3.ai.domain.voice.VoiceLoopEvent as Ev
import app.m1k3.ai.domain.voice.VoiceLoopState as St
import kotlin.test.Test
import kotlin.test.assertEquals

/** Port of the Mac's VoiceLoopMachineTests — the loop is a pure transition table. */
class VoiceLoopMachineTest {
    @Test
    fun `begin starts listening`() {
        val m = VoiceLoopMachine()
        assertEquals(listOf(Cmd.StartListening(afterEchoGrace = false)), m.handle(Ev.Begin))
        assertEquals(St.Listening(""), m.state)
    }

    @Test
    fun `partials update the caption only while listening`() {
        val m = VoiceLoopMachine()
        assertEquals(emptyList(), m.handle(Ev.Partial("hi")))
        m.handle(Ev.Begin)
        m.handle(Ev.Partial("what time"))
        assertEquals(St.Listening("what time"), m.state)
    }

    @Test
    fun `endpointed text runs a turn and whole answer speaks then relistens`() {
        val m = VoiceLoopMachine()
        m.handle(Ev.Begin)
        assertEquals(listOf(Cmd.StopListening, Cmd.RunTurn("what time is it")), m.handle(Ev.Endpointed(" what time is it ")))
        assertEquals(St.AwaitingAnswer("what time is it"), m.state)
        assertEquals(listOf(Cmd.Speak("Half nine.")), m.handle(Ev.AnswerReady("Half nine.")))
        assertEquals(St.Speaking("Half nine."), m.state)
        assertEquals(listOf(Cmd.StartListening(afterEchoGrace = true)), m.handle(Ev.SpeechFinished))
        assertEquals(St.Listening(""), m.state)
    }

    @Test
    fun `chunked answers queue and only relisten once drained and completed`() {
        val m = VoiceLoopMachine()
        m.handle(Ev.Begin)
        m.handle(Ev.Endpointed("tell me a story"))
        assertEquals(listOf(Cmd.Speak("Once.")), m.handle(Ev.AnswerChunk("Once.")))
        assertEquals(listOf(Cmd.Speak("Twice.")), m.handle(Ev.AnswerChunk("Twice.")))
        assertEquals(St.Speaking("Once. Twice."), m.state)
        assertEquals(emptyList(), m.handle(Ev.SpeechFinished))
        assertEquals(emptyList(), m.handle(Ev.AnswerCompleted))
        assertEquals(listOf(Cmd.StartListening(afterEchoGrace = true)), m.handle(Ev.SpeechFinished))
    }

    @Test
    fun `empty listens retry then park idle`() {
        val m = VoiceLoopMachine()
        m.handle(Ev.Begin)
        repeat(VoiceLoopMachine.MAX_EMPTY_LISTENS - 1) {
            assertEquals(listOf(Cmd.StopListening, Cmd.StartListening(afterEchoGrace = false)), m.handle(Ev.Endpointed("")))
        }
        assertEquals(listOf(Cmd.StopListening), m.handle(Ev.Endpointed("   ")))
        assertEquals(St.Idle, m.state)
    }

    @Test
    fun `interrupt while speaking barges in`() {
        val m = VoiceLoopMachine()
        m.handle(Ev.Begin); m.handle(Ev.Endpointed("q")); m.handle(Ev.AnswerReady("a long answer"))
        assertEquals(listOf(Cmd.StopSpeaking, Cmd.StartListening(afterEchoGrace = true)), m.handle(Ev.Interrupt))
        assertEquals(emptyList(), m.handle(Ev.Interrupt))
    }

    @Test
    fun `failure before any speech parks idle, after speech drains`() {
        val m = VoiceLoopMachine()
        m.handle(Ev.Begin); m.handle(Ev.Endpointed("q"))
        assertEquals(emptyList(), m.handle(Ev.AnswerFailed("boom")))
        assertEquals(St.Idle, m.state)
    }

    @Test
    fun `mute parks a listen and exit ends everything`() {
        val m = VoiceLoopMachine()
        m.handle(Ev.Begin)
        assertEquals(listOf(Cmd.StopListening), m.handle(Ev.Mute))
        assertEquals(St.Idle, m.state)
        assertEquals(listOf(Cmd.StopSpeaking, Cmd.StopListening), m.handle(Ev.Exit))
        assertEquals(St.Ended, m.state)
        assertEquals(emptyList(), m.handle(Ev.Begin))
    }

    // Kev, 2026-12-16: "welcome on voice mode". The Mac's machine has no such event; this one is Android's.
    @Test
    fun `a welcome is said first, and listening starts when it has been said`() {
        val m = VoiceLoopMachine()
        assertEquals(listOf(Cmd.Speak("Morning, Kev. I'm listening.")), m.handle(Ev.Welcome("Morning, Kev. I'm listening.")))
        assertEquals(St.Speaking("Morning, Kev. I'm listening."), m.state)
        assertEquals(listOf(Cmd.StartListening(afterEchoGrace = true)), m.handle(Ev.SpeechFinished))
        assertEquals(St.Listening(""), m.state)
    }

    @Test
    fun `a tap during the welcome cuts it short and listens`() {
        val m = VoiceLoopMachine()
        m.handle(Ev.Welcome("Go ahead."))
        assertEquals(listOf(Cmd.StopSpeaking, Cmd.StartListening(afterEchoGrace = true)), m.handle(Ev.Interrupt))
        assertEquals(St.Listening(""), m.state)
        // The welcome's own end, arriving late, starts nothing twice.
        assertEquals(emptyList(), m.handle(Ev.SpeechFinished))
    }

    @Test
    fun `a welcome with nothing to say just listens`() {
        val m = VoiceLoopMachine()
        assertEquals(listOf(Cmd.StartListening(afterEchoGrace = false)), m.handle(Ev.Welcome("  ")))
        assertEquals(St.Listening(""), m.state)
    }

    @Test
    fun `a welcome is only for the way in`() {
        val m = VoiceLoopMachine()
        m.handle(Ev.Begin)
        assertEquals(emptyList(), m.handle(Ev.Welcome("Go ahead.")))
        assertEquals(St.Listening(""), m.state)
    }

    @Test
    fun `leaving during the welcome stops it`() {
        val m = VoiceLoopMachine()
        m.handle(Ev.Welcome("Go ahead."))
        assertEquals(listOf(Cmd.StopSpeaking, Cmd.StopListening), m.handle(Ev.Exit))
        assertEquals(emptyList(), m.handle(Ev.SpeechFinished))
    }

    @Test
    fun `an answer after a welcome still speaks and relistens as before`() {
        val m = VoiceLoopMachine()
        m.handle(Ev.Welcome("Go ahead."))
        m.handle(Ev.SpeechFinished)
        m.handle(Ev.Endpointed("what time is it"))
        assertEquals(listOf(Cmd.Speak("Half nine.")), m.handle(Ev.AnswerReady("Half nine.")))
        assertEquals(listOf(Cmd.StartListening(afterEchoGrace = true)), m.handle(Ev.SpeechFinished))
    }

    // Code review, 2026-12-17: a call taking the audio mid-sentence must park voice mode, not let it reopen the mic.
    @Test
    fun `pause parks voice mode from speaking or listening, and later answer events are ignored`() {
        val m = VoiceLoopMachine()
        m.handle(Ev.Begin)
        m.handle(Ev.Endpointed("tell me a story"))
        m.handle(Ev.AnswerChunk("Once."))
        assertEquals(listOf(Cmd.StopSpeaking, Cmd.StopListening), m.handle(Ev.Pause))
        assertEquals(St.Idle, m.state)
        assertEquals(emptyList(), m.handle(Ev.SpeechFinished))
        assertEquals(emptyList(), m.handle(Ev.AnswerCompleted))
        assertEquals(St.Idle, m.state)

        m.handle(Ev.Begin)
        assertEquals(listOf(Cmd.StopSpeaking, Cmd.StopListening), m.handle(Ev.Pause))
        assertEquals(St.Idle, m.state)
        assertEquals(emptyList(), m.handle(Ev.Pause))
    }

    // Follow-ups, 2026-12-18: a tapped chip is asked as if it were said, from wherever the loop stands.
    @Test
    fun `a chosen follow-up runs as a turn from listening, stopping the microphone`() {
        val m = VoiceLoopMachine()
        m.handle(Ev.Begin)
        assertEquals(listOf(Cmd.StopListening, Cmd.RunTurn("And by train?")), m.handle(Ev.Chosen("And by train?")))
        assertEquals(St.AwaitingAnswer("And by train?"), m.state)
    }

    @Test
    fun `a chosen follow-up stops the answer still being said once it is all written`() {
        val m = VoiceLoopMachine()
        m.handle(Ev.Begin)
        m.handle(Ev.Endpointed("how far is cork"))
        m.handle(Ev.AnswerReady("About three hours."))
        assertEquals(listOf(Cmd.StopSpeaking, Cmd.RunTurn("And by train?")), m.handle(Ev.Chosen("And by train?")))
        assertEquals(St.AwaitingAnswer("And by train?"), m.state)
    }

    @Test
    fun `a chosen follow-up runs from a paused loop`() {
        val m = VoiceLoopMachine()
        m.handle(Ev.Begin)
        m.handle(Ev.Mute)
        assertEquals(listOf(Cmd.RunTurn("And by train?")), m.handle(Ev.Chosen("And by train?")))
    }

    @Test
    fun `a chosen follow-up is ignored while an answer is still being written, and when blank`() {
        val m = VoiceLoopMachine()
        m.handle(Ev.Begin)
        m.handle(Ev.Endpointed("tell me a story"))
        assertEquals(emptyList(), m.handle(Ev.Chosen("And then?")))
        m.handle(Ev.AnswerChunk("Once."))
        assertEquals(emptyList(), m.handle(Ev.Chosen("And then?")))
        m.handle(Ev.AnswerCompleted)
        m.handle(Ev.SpeechFinished)
        assertEquals(emptyList(), m.handle(Ev.Chosen("   ")))
    }

    @Test
    fun `a chosen follow-up never cuts off someone who has started speaking`() {
        val m = VoiceLoopMachine()
        m.handle(Ev.Begin)
        m.handle(Ev.Partial("actually what"))
        assertEquals(emptyList(), m.handle(Ev.Chosen("And by train?")))
        assertEquals(St.Listening("actually what"), m.state)
    }
}
