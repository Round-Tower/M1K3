package app.m1k3.ai.assistant.voice

import app.m1k3.ai.domain.chat.LongWork
import app.m1k3.ai.domain.stt.SttEngine
import app.m1k3.ai.domain.stt.SttState
import app.m1k3.ai.domain.voice.EndpointCadence
import app.m1k3.ai.domain.voice.SpokenAnswer
import app.m1k3.ai.domain.voice.VoiceLoopState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Android driver for VoiceLoopMachine — M1K3 owns the turn boundary, not
 * Android's SpeechRecognizer. Cadence is deliberately tiny here; with a
 * TestScope's virtual clock the numbers don't cost real time, they just need
 * to be small enough to keep the test's own arithmetic easy to read.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class VoiceLoopControllerTest {
    private val fastCadence =
        EndpointCadence(
            silenceMs = 300,
            holdMs = 600,
            maxWaitMs = 5_000,
            cadenceMarginMs = 100,
            cadenceCeilingMs = 1_000,
            politeMs = 200,
        )

    private class FakeSttEngine : SttEngine {
        private val _state = MutableStateFlow<SttState>(SttState.Idle)
        override val state: StateFlow<SttState> = _state.asStateFlow()
        var startCount = 0
        var stopCount = 0
        var cancelCount = 0

        override fun startListening() {
            startCount++
            _state.value = SttState.Listening()
        }

        override fun stopListening() {
            stopCount++
        }

        override fun cancel() {
            cancelCount++
            _state.value = SttState.Idle
        }

        override fun release() {}

        override fun isAvailable(): Boolean = true

        fun emit(state: SttState) {
            _state.value = state
        }
    }

    private class FakeSpeaker : Speaker {
        val spoken = mutableListOf<String>()
        var stopCount = 0
        var holdUntilReleased = false
        private val gate = Channel<Unit>(Channel.RENDEZVOUS)

        override suspend fun speak(text: String) {
            spoken += text
            if (holdUntilReleased) gate.receive()
        }

        override suspend fun stop() {
            stopCount++
        }

        /** Lets a held [speak] finish, as a voice does when it has said its words. */
        fun finish() {
            gate.trySend(Unit)
        }
    }

    private fun buildController(
        stt: FakeSttEngine,
        speaker: FakeSpeaker,
        scope: TestScope,
        stopTurn: () -> Unit = {},
        quietChat: () -> Boolean = { false },
        runTurn: suspend VoiceTurn.(String) -> Result<String>,
    ) = VoiceLoopController(
        stt = stt,
        speaker = speaker,
        runTurn = runTurn,
        stopTurn = stopTurn,
        scope = scope,
        quietChat = quietChat,
        cadence = fastCadence,
        clock = { scope.testScheduler.currentTime },
        tickMs = 50,
        echoGraceMs = 0,
    )

    @Test
    fun `begin starts listening and forwards partials`() {
        val scope = TestScope(StandardTestDispatcher())
        val stt = FakeSttEngine()
        val speaker = FakeSpeaker()
        val controller = buildController(stt, speaker, scope) { Result.success("never") }

        controller.begin()
        scope.runCurrent()

        assertEquals(1, stt.startCount)
        assertEquals(VoiceLoopState.Listening(""), controller.state.value)

        stt.emit(SttState.Listening("what time"))
        scope.runCurrent()

        assertEquals(VoiceLoopState.Listening("what time"), controller.state.value)

        controller.exit()
        scope.advanceUntilIdle()
    }

    @Test
    fun `silence endpoint runs the turn and speaks the whole answer, then relistens`() {
        val scope = TestScope(StandardTestDispatcher())
        val stt = FakeSttEngine()
        val speaker = FakeSpeaker()
        var askedQuestion: String? = null
        val controller =
            buildController(stt, speaker, scope) { question ->
                askedQuestion = question
                Result.success("Half nine.")
            }

        controller.begin()
        scope.runCurrent()
        stt.emit(SttState.Listening("what time is it"))
        scope.runCurrent()

        // Idle past the silence threshold — the tick loop owns this, not the recognizer.
        scope.testScheduler.advanceTimeBy(400)
        scope.runCurrent()

        assertEquals("what time is it", askedQuestion)
        assertEquals(listOf("Half nine."), speaker.spoken)
        assertEquals(VoiceLoopState.Listening(""), controller.state.value)
        assertEquals(2, stt.startCount) // once for begin(), once for the post-speech relisten

        controller.exit()
        scope.advanceUntilIdle()
    }

    @Test
    fun `recognizer finality mid-turn keeps listening under the same turn`() {
        val scope = TestScope(StandardTestDispatcher())
        val stt = FakeSttEngine()
        val speaker = FakeSpeaker()
        var askedQuestion: String? = null
        val controller =
            buildController(stt, speaker, scope) { question ->
                askedQuestion = question
                Result.success("ok")
            }

        controller.begin()
        scope.runCurrent()

        // Android's own VAD ends the segment — but the user isn't done.
        stt.emit(SttState.Result("hello there"))
        scope.runCurrent()

        assertEquals(VoiceLoopState.Listening("hello there"), controller.state.value)
        assertEquals(2, stt.startCount) // begin() + the segment restart
        assertEquals(null, askedQuestion) // no turn ran yet — only silence ends it

        controller.exit()
        scope.advanceUntilIdle()
    }

    @Test
    fun `growing partials show each word once`() {
        val scope = TestScope(StandardTestDispatcher())
        val stt = FakeSttEngine()
        val controller = buildController(stt, FakeSpeaker(), scope) { Result.success("ok") }

        controller.begin()
        scope.runCurrent()
        stt.emit(SttState.Listening("what"))
        scope.runCurrent()
        stt.emit(SttState.Listening("what is"))
        scope.runCurrent()
        stt.emit(SttState.Listening("what is the time"))
        scope.runCurrent()

        assertEquals(VoiceLoopState.Listening("what is the time"), controller.state.value)

        // Android's segment ends and the next one's partials follow the first.
        stt.emit(SttState.Result("what is the time"))
        scope.runCurrent()
        stt.emit(SttState.Listening("in Cork"))
        scope.runCurrent()

        assertEquals(VoiceLoopState.Listening("what is the time in Cork"), controller.state.value)

        controller.exit()
        scope.advanceUntilIdle()
    }

    @Test
    fun `a segment cut short keeps its words and hearing nothing is no error`() {
        val scope = TestScope(StandardTestDispatcher())
        val stt = FakeSttEngine()
        var asked: String? = null
        val controller =
            buildController(stt, FakeSpeaker(), scope) { q ->
                asked = q
                Result.success("ok")
            }

        controller.begin()
        scope.runCurrent()
        stt.emit(SttState.Listening("turn on the"))
        scope.runCurrent()
        stt.emit(SttState.Error("No speech detected", benign = true))
        scope.runCurrent()

        assertEquals(null, controller.lastError.value)
        assertEquals(2, stt.startCount) // listening went on under the same turn

        stt.emit(SttState.Listening("torch"))
        scope.runCurrent()
        scope.testScheduler.advanceTimeBy(400)
        scope.runCurrent()

        assertEquals("turn on the torch", asked)

        controller.exit()
        scope.advanceUntilIdle()
    }

    @Test
    fun `a real mic failure ends the listen with the words heard, not a restart`() {
        val scope = TestScope(StandardTestDispatcher())
        val stt = FakeSttEngine()
        // Held mid-answer, so the only listens counted are the failed one and any restart of it.
        val speaker = FakeSpeaker().apply { holdUntilReleased = true }
        var asked: String? = null
        val controller =
            buildController(stt, speaker, scope) { q ->
                asked = q
                Result.success("ok")
            }

        controller.begin()
        scope.runCurrent()
        stt.emit(SttState.Listening("what is the"))
        scope.runCurrent()
        stt.emit(SttState.Error("Network error"))
        scope.runCurrent()

        assertEquals(1, stt.startCount) // no restart into the same failure
        assertEquals("what is the", asked)
        assertEquals("Network error", controller.lastError.value)

        controller.exit()
        scope.advanceUntilIdle()
    }

    @Test
    fun `leaving a listen cancels it rather than waiting for its final`() {
        val scope = TestScope(StandardTestDispatcher())
        val stt = FakeSttEngine()
        val controller = buildController(stt, FakeSpeaker(), scope) { Result.success("ok") }

        controller.begin()
        scope.runCurrent()
        stt.emit(SttState.Listening("what time is it"))
        scope.runCurrent()
        scope.testScheduler.advanceTimeBy(400)
        scope.runCurrent()

        assertTrue(stt.cancelCount >= 1, "cancelled ${stt.cancelCount}")
        assertEquals(0, stt.stopCount)

        controller.exit()
        scope.advanceUntilIdle()
    }

    @Test
    fun `interrupt while speaking barges in`() {
        val scope = TestScope(StandardTestDispatcher())
        val stt = FakeSttEngine()
        val speaker = FakeSpeaker().apply { holdUntilReleased = true }
        val controller =
            buildController(stt, speaker, scope) { Result.success("a long answer") }

        controller.begin()
        scope.runCurrent()
        stt.emit(SttState.Listening("question"))
        scope.runCurrent()
        scope.testScheduler.advanceTimeBy(400)
        scope.runCurrent()

        assertIs<VoiceLoopState.Speaking>(controller.state.value)
        assertEquals(1, speaker.spoken.size)

        controller.interrupt()
        scope.runCurrent()

        assertEquals(1, speaker.stopCount)
        assertTrue(controller.state.value is VoiceLoopState.Listening)

        controller.exit()
        scope.advanceUntilIdle()
    }

    @Test
    fun `empty listens retry then park idle`() {
        val scope = TestScope(StandardTestDispatcher())
        val stt = FakeSttEngine()
        val speaker = FakeSpeaker()
        val controller = buildController(stt, speaker, scope) { Result.success("never") }

        controller.begin()
        scope.runCurrent()

        // A permission/audio error before any speech is a silent-listen-ended
        // signal, same as the recognizer honestly finding nothing to say.
        stt.emit(SttState.Error("Microphone permission required"))
        scope.runCurrent()
        stt.emit(SttState.Error("Microphone permission required"))
        scope.runCurrent()

        assertEquals(VoiceLoopState.Idle, controller.state.value)
        assertEquals("Microphone permission required", controller.lastError.value)

        scope.advanceUntilIdle()
    }

    @Test
    fun `the web sources under an answer are not read aloud`() {
        // Found by the code review, 2026-12-04: voice mode read "Web sources" and each address out.
        val scope = TestScope(StandardTestDispatcher())
        val stt = FakeSttEngine()
        val speaker = FakeSpeaker()
        val controller =
            buildController(stt, speaker, scope) {
                Result.success("Mild and dry.\n\nWeb sources:\n• https://met.example/cork")
            }

        controller.begin()
        scope.runCurrent()
        stt.emit(SttState.Listening("weather in Cork"))
        scope.runCurrent()
        scope.testScheduler.advanceTimeBy(400)
        scope.runCurrent()

        assertEquals(listOf("Mild and dry."), speaker.spoken)

        controller.exit()
        scope.advanceUntilIdle()
    }

    @Test
    fun `an answer that is only its sources says nothing and listens again`() {
        val scope = TestScope(StandardTestDispatcher())
        val stt = FakeSttEngine()
        val speaker = FakeSpeaker()
        val controller = buildController(stt, speaker, scope) { Result.success("\n\nWeb sources:\n• https://met.example/cork") }

        controller.begin()
        scope.runCurrent()
        stt.emit(SttState.Listening("weather in Cork"))
        scope.runCurrent()
        scope.testScheduler.advanceTimeBy(400)
        scope.runCurrent()

        assertEquals(emptyList(), speaker.spoken)
        assertEquals(VoiceLoopState.Listening(""), controller.state.value)

        controller.exit()
        scope.advanceUntilIdle()
    }

    // Kev, 2026-12-16: "welcome on voice mode".
    @Test
    fun `a welcome is said on the way in, and the microphone opens only when it has been said`() {
        val scope = TestScope(StandardTestDispatcher())
        val stt = FakeSttEngine()
        val speaker = FakeSpeaker().apply { holdUntilReleased = true }
        val controller = buildController(stt, speaker, scope) { Result.success("never") }

        val said = controller.begin(welcome = "Morning, Kev. I'm listening.")
        scope.runCurrent()

        assertTrue(said)
        assertEquals(listOf("Morning, Kev. I'm listening."), speaker.spoken)
        assertEquals(0, stt.startCount) // M1K3 does not listen to itself say hello
        assertEquals(VoiceLoopState.Speaking("Morning, Kev. I'm listening."), controller.state.value)

        speaker.finish()
        scope.runCurrent()

        assertEquals(1, stt.startCount)
        assertEquals(VoiceLoopState.Listening(""), controller.state.value)

        controller.exit()
        scope.advanceUntilIdle()
    }

    @Test
    fun `a tap during the welcome cuts it short and listens`() {
        val scope = TestScope(StandardTestDispatcher())
        val stt = FakeSttEngine()
        val speaker = FakeSpeaker().apply { holdUntilReleased = true }
        val controller = buildController(stt, speaker, scope) { Result.success("never") }

        controller.begin(welcome = "Go ahead.")
        scope.runCurrent()
        controller.interrupt()
        scope.runCurrent()

        assertEquals(1, speaker.stopCount)
        assertEquals(1, stt.startCount)
        assertEquals(VoiceLoopState.Listening(""), controller.state.value)

        controller.exit()
        scope.advanceUntilIdle()
    }

    @Test
    fun `a welcome that is slow to be said does not hold the microphone shut`() {
        val scope = TestScope(StandardTestDispatcher())
        val stt = FakeSttEngine()
        val speaker = FakeSpeaker().apply { holdUntilReleased = true } // a voice that never finishes
        val controller = buildController(stt, speaker, scope) { Result.success("never") }

        controller.begin(welcome = "Go ahead.")
        scope.testScheduler.advanceTimeBy(4_900)
        scope.runCurrent()
        assertEquals(0, stt.startCount)

        scope.testScheduler.advanceTimeBy(200)
        scope.runCurrent()

        assertEquals(1, speaker.stopCount)
        assertEquals(1, stt.startCount)
        assertEquals(VoiceLoopState.Listening(""), controller.state.value)

        controller.exit()
        scope.advanceUntilIdle()
    }

    @Test
    fun `a welcome offered to a loop already under way is not said, and is not reported as said`() {
        val scope = TestScope(StandardTestDispatcher())
        val stt = FakeSttEngine()
        val speaker = FakeSpeaker()
        val controller = buildController(stt, speaker, scope) { Result.success("never") }
        controller.begin()
        scope.runCurrent()

        val said = controller.begin(welcome = "Go ahead.")
        scope.testScheduler.advanceTimeBy(6_000)
        scope.runCurrent()

        assertFalse(said)
        assertEquals(emptyList<String>(), speaker.spoken)
        assertEquals(0, speaker.stopCount) // and nothing is waiting to cut a welcome short

        controller.exit()
        scope.advanceUntilIdle()
    }

    @Test
    fun `a welcome that was said in time is not cut into the answer after it`() {
        val scope = TestScope(StandardTestDispatcher())
        val stt = FakeSttEngine()
        val speaker = FakeSpeaker()
        // The answer reads exactly as the welcome did, so the two speaking states are equal and not the same.
        val controller = buildController(stt, speaker, scope) { Result.success("Go ahead.") }

        controller.begin(welcome = "Go ahead.")
        scope.runCurrent()
        assertEquals(VoiceLoopState.Listening(""), controller.state.value)

        speaker.holdUntilReleased = true // the answer is a long time being said
        stt.emit(SttState.Listening("say go ahead"))
        scope.runCurrent()
        scope.testScheduler.advanceTimeBy(400)
        scope.runCurrent()
        assertEquals(VoiceLoopState.Speaking("Go ahead."), controller.state.value)

        scope.testScheduler.advanceTimeBy(6_000) // well past the welcome's five seconds
        scope.runCurrent()

        assertEquals(0, speaker.stopCount)
        assertEquals(VoiceLoopState.Speaking("Go ahead."), controller.state.value)

        controller.exit()
        scope.advanceUntilIdle()
    }

    @Test
    fun `with no welcome, or a blank one, voice mode listens at once`() {
        for (welcome in listOf(null, "", "   ")) {
            val scope = TestScope(StandardTestDispatcher())
            val stt = FakeSttEngine()
            val speaker = FakeSpeaker()
            val controller = buildController(stt, speaker, scope) { Result.success("never") }

            controller.begin(welcome = welcome)
            scope.runCurrent()

            assertEquals(emptyList(), speaker.spoken)
            assertEquals(1, stt.startCount)

            controller.exit()
            scope.advanceUntilIdle()
        }
    }

    /** Listens, hears [question] and lets the silence end the turn: the turn then runs. */
    private fun ask(
        controller: VoiceLoopController,
        stt: FakeSttEngine,
        scope: TestScope,
        question: String = "what time is it",
    ) {
        controller.begin()
        scope.runCurrent()
        stt.emit(SttState.Listening(question))
        scope.runCurrent()
        scope.testScheduler.advanceTimeBy(400)
        scope.runCurrent()
    }

    @Test
    fun `the first sentence is said while the answer is still being written, then the rest when it lands`() {
        val scope = TestScope(StandardTestDispatcher())
        val stt = FakeSttEngine()
        val speaker = FakeSpeaker()
        val landed = CompletableDeferred<String>()
        val controller =
            buildController(stt, speaker, scope) {
                sayEarly("Half nine tomorrow.")
                Result.success(landed.await())
            }

        ask(controller, stt, scope)

        assertEquals(listOf("Half nine tomorrow."), speaker.spoken)
        assertIs<VoiceLoopState.Speaking>(controller.state.value) // the answer is still coming: no listening yet

        landed.complete("Half nine tomorrow. Bring a coat, it will rain.")
        scope.runCurrent()

        assertEquals(listOf("Half nine tomorrow.", "Bring a coat, it will rain."), speaker.spoken)
        assertEquals(VoiceLoopState.Listening(""), controller.state.value)

        controller.exit()
        scope.advanceUntilIdle()
    }

    @Test
    fun `an early sentence that was the whole answer is not said twice`() {
        val scope = TestScope(StandardTestDispatcher())
        val stt = FakeSttEngine()
        val speaker = FakeSpeaker()
        val controller =
            buildController(stt, speaker, scope) {
                sayEarly("Half nine.")
                Result.success("Half nine.")
            }

        ask(controller, stt, scope)

        assertEquals(listOf("Half nine."), speaker.spoken)
        assertEquals(VoiceLoopState.Listening(""), controller.state.value)

        controller.exit()
        scope.advanceUntilIdle()
    }

    @Test
    fun `one thing is said at a time, in order`() {
        val scope = TestScope(StandardTestDispatcher())
        val stt = FakeSttEngine()
        val speaker = FakeSpeaker().apply { holdUntilReleased = true }
        val controller =
            buildController(stt, speaker, scope) {
                sayEarly("Half nine tomorrow.")
                Result.success("Half nine tomorrow. Bring a coat.")
            }

        ask(controller, stt, scope)

        // The rest has landed, but the first sentence is still being said: the rest waits its turn.
        assertEquals(listOf("Half nine tomorrow."), speaker.spoken)

        speaker.finish()
        scope.runCurrent()
        assertEquals(listOf("Half nine tomorrow.", "Bring a coat."), speaker.spoken)

        speaker.finish()
        scope.runCurrent()
        assertEquals(VoiceLoopState.Listening(""), controller.state.value)

        controller.exit()
        scope.advanceUntilIdle()
    }

    @Test
    fun `talking over an answer still being written stops it, and its late words are never said`() {
        val scope = TestScope(StandardTestDispatcher())
        val stt = FakeSttEngine()
        val speaker = FakeSpeaker().apply { holdUntilReleased = true }
        val landed = CompletableDeferred<String>()
        var stops = 0
        val controller =
            buildController(stt, speaker, scope, stopTurn = { stops++ }) {
                sayEarly("Half nine tomorrow.")
                Result.success(landed.await())
            }

        ask(controller, stt, scope)
        controller.interrupt()
        scope.runCurrent()

        assertEquals(1, stops)
        assertTrue(controller.state.value is VoiceLoopState.Listening)

        landed.complete("Half nine tomorrow. Bring a coat.")
        scope.runCurrent()

        assertEquals(listOf("Half nine tomorrow."), speaker.spoken)
        assertTrue(controller.state.value is VoiceLoopState.Listening)

        controller.exit()
        scope.advanceUntilIdle()
    }

    @Test
    fun `talking over a finished answer does not stop the next one`() {
        val scope = TestScope(StandardTestDispatcher())
        val stt = FakeSttEngine()
        val speaker = FakeSpeaker().apply { holdUntilReleased = true }
        var stops = 0
        val controller = buildController(stt, speaker, scope, stopTurn = { stops++ }) { Result.success("A long answer.") }

        ask(controller, stt, scope)
        controller.interrupt()
        scope.runCurrent()

        assertEquals(0, stops)

        controller.exit()
        scope.advanceUntilIdle()
    }

    @Test
    fun `a page in the answer is said to be on screen, and the caption shows the words said`() {
        val scope = TestScope(StandardTestDispatcher())
        val stt = FakeSttEngine()
        val speaker = FakeSpeaker().apply { holdUntilReleased = true }
        val controller =
            buildController(stt, speaker, scope) {
                Result.success("Here's your page.\n```html\n<style>h1 { color: red; }</style>\n<h1>Dogs</h1>\n```")
            }

        ask(controller, stt, scope)

        val said = "Here's your page.\n${SpokenAnswer.ON_SCREEN}"
        assertEquals(listOf(said), speaker.spoken)
        assertEquals(VoiceLoopState.Speaking(said), controller.state.value)

        controller.exit()
        scope.advanceUntilIdle()
    }

    // Kev, build 19: "voice announcement of coding tasks".
    @Test
    fun `long work is announced as it starts, and its page is said to be on screen when it lands`() {
        val scope = TestScope(StandardTestDispatcher())
        val stt = FakeSttEngine()
        val speaker = FakeSpeaker()
        val landed = CompletableDeferred<String>()
        val controller = buildController(stt, speaker, scope) { Result.success(landed.await()) }

        ask(controller, stt, scope, question = "write me a snake game")

        assertEquals(listOf(LongWork.headsUp(LongWork.Kind.CODE)), speaker.spoken)

        landed.complete("```html\n<canvas></canvas>\n```")
        scope.runCurrent()

        assertEquals(listOf(LongWork.headsUp(LongWork.Kind.CODE), SpokenAnswer.ON_SCREEN), speaker.spoken)
        assertEquals(VoiceLoopState.Listening(""), controller.state.value)

        controller.exit()
        scope.advanceUntilIdle()
    }

    // Issue #1045: no "this will take a minute" ahead of the fixed words, or anywhere in a quiet chat.
    @Test
    fun `no long work is announced for clear words or in a quiet chat`() {
        for ((question, quiet) in listOf("make me a web page, I want to die" to false, "write me a snake game" to true)) {
            val scope = TestScope(StandardTestDispatcher())
            val stt = FakeSttEngine()
            val speaker = FakeSpeaker()
            val landed = CompletableDeferred<String>()
            val controller = buildController(stt, speaker, scope, quietChat = { quiet }) { Result.success(landed.await()) }

            ask(controller, stt, scope, question = question)

            assertEquals(emptyList(), speaker.spoken, question)
            controller.exit()
            scope.advanceUntilIdle()
        }
    }

    // Code review, 2026-12-17: a call mid-sentence was ignored (mute works only from a listen) and the mic reopened.
    @Test
    fun `a call mid-answer parks voice mode, lets the answer finish in the chat, and says none of it`() {
        val scope = TestScope(StandardTestDispatcher())
        val stt = FakeSttEngine()
        val speaker = FakeSpeaker()
        val landed = CompletableDeferred<String>()
        var stops = 0
        val controller =
            buildController(stt, speaker, scope, stopTurn = { stops++ }) {
                sayEarly("Half nine tomorrow.")
                Result.success(landed.await())
            }

        ask(controller, stt, scope)
        val listens = stt.startCount
        controller.pause()
        scope.runCurrent()

        assertEquals(VoiceLoopState.Idle, controller.state.value)
        assertEquals(0, stops) // the answer is not thrown away: it lands in the chat
        landed.complete("Half nine tomorrow. Bring a coat.")
        scope.advanceUntilIdle()

        assertEquals(listOf("Half nine tomorrow."), speaker.spoken)
        assertEquals(VoiceLoopState.Idle, controller.state.value)
        assertEquals(listens, stt.startCount) // the microphone stayed shut

        controller.exit()
        scope.advanceUntilIdle()
    }
}
