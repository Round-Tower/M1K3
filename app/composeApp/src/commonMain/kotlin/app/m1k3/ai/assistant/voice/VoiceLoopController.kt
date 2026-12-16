package app.m1k3.ai.assistant.voice

import app.m1k3.ai.assistant.utils.Logger
import app.m1k3.ai.domain.stt.SttEngine
import app.m1k3.ai.domain.stt.SttState
import app.m1k3.ai.domain.tools.web.WebGrounding
import app.m1k3.ai.domain.voice.EndpointCadence
import app.m1k3.ai.domain.voice.SegmentTranscript
import app.m1k3.ai.domain.voice.SilenceEndpointer
import app.m1k3.ai.domain.voice.VoiceLoopCommand
import app.m1k3.ai.domain.voice.SpeechTextPolish
import app.m1k3.ai.domain.voice.VoiceLoopEvent
import app.m1k3.ai.domain.voice.VoiceLoopMachine
import app.m1k3.ai.domain.voice.VoiceLoopState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.time.Clock

private val logger = Logger.withTag("VoiceLoopController")

/** A user-facing turn failure — the message is shown, not logged-and-lost. */
class VoiceTurnFailure(
    message: String,
) : Exception(message)

/**
 * Voice mode's spoken-audio sink. Injected so the loop stays testable with
 * fakes and the platform layer adapts its own TTS seam (Kokoro, Android
 * `TextToSpeech`, ...) without this module depending on either. [speak]
 * suspends until the utterance is done — that's the loop's only signal that
 * sound reached the user.
 */
interface Speaker {
    suspend fun speak(text: String)

    suspend fun stop()
}

/**
 * The Android driver for the shared [VoiceLoopMachine] — port of the Mac's
 * `VoiceLoopController.swift`, adapted to Kotlin coroutines and Android's
 * one-shot [SttEngine] instead of Swift's continuous `AsyncStream`. The
 * machine stays a pure transition table (shared/domain/voice); everything
 * here is task lifetime + the seams.
 *
 * M1K3 owns the turn boundary, not the recogniser: Android's SpeechRecognizer
 * ends a "segment" on its own VAD (a [SttState.Result] or a benign
 * [SttState.Error]) far sooner than a real pause. A segment that carried text
 * does NOT end the turn — listening restarts immediately under the SAME turn
 * (commit-and-continue) and the accumulated transcript keeps flowing into
 * [SilenceEndpointer], the one thing allowed to actually end it.
 *
 * Signed (this part only): Kev + claude-opus-5.5, 2026-12-05
 * Prior: Unknown
 * Context: the turn's words are a [SegmentTranscript]. A partial is the whole segment so far, and
 * appending each one showed every word twice on Kev's Pixel. A benign recogniser end (heard
 * nothing) no longer sets [lastError]; a segment cut short by an error keeps its words; a real
 * failure ends the listen with them instead of restarting into the same failure; and leaving a
 * listen cancels it, so its late final cannot reach the next one (review pass).
 * Confidence: 0.85
 */
class VoiceLoopController(
    private val stt: SttEngine,
    private val speaker: Speaker,
    private val runTurn: suspend (String) -> Result<String>,
    private val scope: CoroutineScope,
    cadence: EndpointCadence = EndpointCadence.CONVERSATIONAL,
    private val clock: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    private val tickMs: Long = 100L,
    private val echoGraceMs: Long = 350L,
    /** The longest a welcome may keep the microphone waiting ([begin]). */
    private val welcomeCapMs: Long = 5_000L,
) {
    private val machine = VoiceLoopMachine()
    private val endpointer = SilenceEndpointer(cadence)

    private val _state = MutableStateFlow<VoiceLoopState>(VoiceLoopState.Idle)
    val state: StateFlow<VoiceLoopState> = _state.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    private val transcript = SegmentTranscript()
    private var sttJob: Job? = null
    private var tickJob: Job? = null
    private var turnJob: Job? = null
    private var speakJob: Job? = null
    private var turnGeneration = 0

    // ===== User intents =====

    /**
     * Voice mode starts. With a [welcome] M1K3 says it first and listens when it has been said (a tap cuts it
     * short); with none it listens at once, which is what the phone's assist trigger asks for. True when the
     * welcome is being said: the caller counts a hello only when there was one.
     */
    fun begin(welcome: String? = null): Boolean {
        _lastError.value = null
        if (welcome.isNullOrBlank()) {
            dispatch(VoiceLoopEvent.Begin)
            return false
        }
        val before = machine.state
        dispatch(VoiceLoopEvent.Welcome(welcome))
        // The welcome is said only from rest: a loop already under way ignores it, and then there is
        // nothing to report and nothing to cut short.
        val saying = machine.state
        if (saying === before || saying !is VoiceLoopState.Speaking) return false
        // A voice that is slow to start (a cold engine) must not hold the microphone shut: if this welcome is
        // still being said after [welcomeCapMs], it is cut short and M1K3 listens. This one: the very state
        // it began, not a later answer that happens to read the same.
        scope.launch {
            delay(welcomeCapMs)
            if (machine.state === saying) dispatch(VoiceLoopEvent.Interrupt)
        }
        return true
    }

    fun interrupt() = dispatch(VoiceLoopEvent.Interrupt)

    fun mute() = dispatch(VoiceLoopEvent.Mute)

    fun exit() = dispatch(VoiceLoopEvent.Exit)

    // ===== Reducer plumbing =====

    private fun dispatch(event: VoiceLoopEvent) {
        val commands = machine.handle(event)
        _state.value = machine.state
        commands.forEach(::execute)
    }

    private fun execute(command: VoiceLoopCommand) {
        when (command) {
            is VoiceLoopCommand.StartListening -> startListen(command.afterEchoGrace)
            VoiceLoopCommand.StopListening -> stopListen()
            is VoiceLoopCommand.RunTurn -> runTurnCommand(command.question)
            is VoiceLoopCommand.Speak -> speak(command.text)
            VoiceLoopCommand.StopSpeaking -> stopSpeaking()
        }
    }

    // ===== Listening internals =====

    private fun startListen(afterEchoGrace: Boolean) {
        transcript.reset()
        endpointer.reset()
        sttJob?.cancel()
        tickJob?.cancel()
        sttJob =
            scope.launch {
                if (afterEchoGrace && echoGraceMs > 0) delay(echoGraceMs)
                if (!isActive) return@launch
                stt.startListening()
                startEndpointTick()
                stt.state.collect { s -> onSttState(s) }
            }
    }

    private fun onSttState(s: SttState) {
        when (s) {
            is SttState.Listening -> {
                // A partial is the whole segment so far: it replaces, never appends.
                ingest(transcript.partial(s.partialText), restartSegment = false)
            }

            is SttState.Result -> {
                // A non-empty Result is Android's own segment boundary, not the
                // user's — commit what it heard and keep the same turn going.
                if (s.text.isNotBlank()) ingest(transcript.commit(s.text), restartSegment = true)
            }

            is SttState.Error -> {
                // Hearing nothing is a boundary, not a failure to show.
                if (!s.benign) _lastError.value = s.message
                logger.w { "voice mic error: ${s.message} benign=${s.benign}" }
                val heard = transcript.commitLive()
                if (!s.benign) {
                    // A real failure (no permission, no network, the service gone twice):
                    // restarting would fail again at once. End the listen with what was heard.
                    tickJob?.cancel()
                    dispatch(VoiceLoopEvent.Endpointed(heard))
                } else if (heard.isNotBlank()) {
                    // Mid-turn: the error is the recogniser's segment boundary; keep its words.
                    stt.startListening()
                } else {
                    // Nothing heard yet — this is a silent listen ending, same
                    // as the recogniser reporting no speech.
                    tickJob?.cancel()
                    dispatch(VoiceLoopEvent.Endpointed(""))
                }
            }

            else -> {}
        }
    }

    private fun ingest(
        heard: String,
        restartSegment: Boolean,
    ) {
        dispatch(VoiceLoopEvent.Partial(heard))
        endpointer.ingest(heard, clock())
        if (restartSegment) stt.startListening()
    }

    private fun stopListen() {
        sttJob?.cancel()
        sttJob = null
        tickJob?.cancel()
        tickJob = null
        // Cancel, not stop: the turn already took its words, and a stopped listen's late final
        // would land in the next listen and ask the question twice (review pass, 2026-12-05).
        stt.cancel()
    }

    private fun startEndpointTick() {
        tickJob =
            scope.launch {
                while (isActive) {
                    delay(tickMs)
                    val decision = endpointer.decision(clock()) ?: continue
                    logger.i {
                        "voice endpoint: ${decision.reason} idle=${decision.idleMs}ms required=${decision.requiredMs}ms"
                    }
                    dispatch(VoiceLoopEvent.Endpointed(transcript.text()))
                    return@launch
                }
            }
    }

    // ===== Turn + speak internals =====

    private fun runTurnCommand(question: String) {
        turnGeneration += 1
        val generation = turnGeneration
        turnJob =
            scope.launch {
                val result = runTurn(question)
                if (generation != turnGeneration) return@launch // superseded by barge-in + a new question
                result
                    .onSuccess { answer -> dispatch(VoiceLoopEvent.AnswerReady(answer)) }
                    .onFailure { e ->
                        val message = e.message ?: "The turn failed."
                        _lastError.value = message
                        logger.e(e) { "voice turn failed" }
                        dispatch(VoiceLoopEvent.AnswerFailed(message))
                    }
            }
    }

    private fun speak(text: String) {
        speakJob =
            scope.launch {
                // Markdown, code fences and <think> blocks are for the eye, not the
                // ear (the Mac hit this as #93 — "voice would have spoken raw markdown").
                // So is the "Web sources" list under a search answer: addresses are not said.
                val words = WebGrounding.withoutFooter(text)
                val said = SpeechTextPolish.polish(words).ifBlank { words }
                if (said.isNotBlank()) speaker.speak(said)
                dispatch(VoiceLoopEvent.SpeechFinished)
            }
    }

    private fun stopSpeaking() {
        speakJob?.cancel()
        speakJob = null
        scope.launch { speaker.stop() }
    }
}
