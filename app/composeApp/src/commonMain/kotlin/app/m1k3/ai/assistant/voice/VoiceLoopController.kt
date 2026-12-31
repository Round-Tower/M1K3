package app.m1k3.ai.assistant.voice

import app.m1k3.ai.assistant.utils.Logger
import app.m1k3.ai.domain.care.CrisisReply
import app.m1k3.ai.domain.chat.LongWork
import app.m1k3.ai.domain.stt.SttEngine
import app.m1k3.ai.domain.stt.SttState
import app.m1k3.ai.domain.voice.EndpointCadence
import app.m1k3.ai.domain.voice.SegmentTranscript
import app.m1k3.ai.domain.voice.SilenceEndpointer
import app.m1k3.ai.domain.voice.VoiceLoopCommand
import app.m1k3.ai.domain.voice.SpokenAnswer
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
 * What a turn may do while its answer is still being written: [sayEarly] hands over the first sentence
 * ([SpokenAnswer.early]) to be said now. Only the first is taken; the rest is said when the answer lands.
 */
interface VoiceTurn {
    fun sayEarly(sentence: String)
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
 *
 * Review: Kev + claude-opus-5.5, 2026-12-17 — it speaks as the answer is written: the first sentence goes as soon
 * as the answer has moved past it in plain words ([VoiceTurn.sayEarly]), the rest when it lands
 * ([SpokenAnswer.rest]). One thing is said at a time, in order ([speech]). Talking over an answer still being
 * written stops it ([stopTurn]) and its late words are dropped. Code and pages are never read out: each is
 * "on screen" ([SpokenAnswer.of]), and the caption shows the words said. Kev, testing build 19: "voice does still
 * read some html tags and CSS". Confidence: 0.75, tested here; the timing wants hearing on a phone.
 *
 * Review: Kev + claude-sonnet-5-6, 2026-12-31: no long-work heads-up ahead of the fixed crisis reply or in a quiet
 * chat (#1045). Prior: as above. Confidence 0.85, tested.
 */
class VoiceLoopController(
    private val stt: SttEngine,
    private val speaker: Speaker,
    private val runTurn: suspend VoiceTurn.(String) -> Result<String>,
    /** Stops the answer being written: the person talked over it. */
    private val stopTurn: () -> Unit = {},
    private val scope: CoroutineScope,
    cadence: EndpointCadence = EndpointCadence.CONVERSATIONAL,
    private val clock: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    private val tickMs: Long = 100L,
    private val echoGraceMs: Long = 350L,
    /** The longest a welcome may keep the microphone waiting ([begin]). */
    private val welcomeCapMs: Long = 5_000L,
    /** Whether the chat on screen is a quiet one (`isQuietChat`): nothing is announced there. */
    private val quietChat: () -> Boolean = { false },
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
    private val speakJobs = mutableListOf<Job>()

    // Said one at a time, in the order asked: an early sentence and the rest of its answer must not overlap.
    private val speech = Mutex()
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

    fun interrupt() {
        val writing = turnJob?.isActive == true
        dispatch(VoiceLoopEvent.Interrupt)
        // Talked over while the answer is still being written: stop it, and drop whatever it says late.
        if (writing && machine.state is VoiceLoopState.Listening) abandonTurn()
    }

    fun mute() = dispatch(VoiceLoopEvent.Mute)

    /** A follow-up chip tapped: its words run as the next turn, as if said ([VoiceLoopEvent.Chosen]). */
    fun choose(words: String) = dispatch(VoiceLoopEvent.Chosen(words))

    /**
     * Something else took the phone's audio (a call) while M1K3 spoke or listened: voice mode parks and says nothing
     * more of this answer. The answer itself is let finish: it lands in the chat, where it can be read.
     */
    fun pause() {
        dispatch(VoiceLoopEvent.Pause)
        if (machine.state is VoiceLoopState.Idle) turnGeneration += 1
    }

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
        var saidEarly: String? = null
        val turn =
            object : VoiceTurn {
                override fun sayEarly(sentence: String) {
                    if (generation != turnGeneration || saidEarly != null || sentence.isBlank()) return
                    saidEarly = sentence
                    dispatch(VoiceLoopEvent.AnswerChunk(sentence))
                }
            }
        // Long work (a page, a quiz, code) is said to take a minute before it starts: a minute of quiet is no hang.
        // Nor ahead of the fixed words, or anywhere in a chat that has had them.
        LongWork.of(question)?.takeUnless { quietChat() || CrisisReply.cue(question) != null }?.let { kind -> turn.sayEarly(LongWork.headsUp(kind)) }
        turnJob =
            scope.launch {
                val result = turn.runTurn(question)
                if (generation != turnGeneration) return@launch // superseded by barge-in + a new question
                result
                    .onSuccess { answer ->
                        val early = saidEarly
                        if (early == null) {
                            dispatch(VoiceLoopEvent.AnswerReady(SpokenAnswer.of(answer)))
                        } else {
                            val rest = SpokenAnswer.rest(answer, said = early)
                            if (rest.isNotBlank()) dispatch(VoiceLoopEvent.AnswerChunk(rest))
                            dispatch(VoiceLoopEvent.AnswerCompleted)
                        }
                    }.onFailure { e ->
                        val message = e.message ?: "The turn failed."
                        _lastError.value = message
                        logger.e(e) { "voice turn failed" }
                        dispatch(VoiceLoopEvent.AnswerFailed(message))
                    }
            }
    }

    private fun abandonTurn() {
        turnGeneration += 1
        turnJob?.cancel()
        turnJob = null
        stopTurn()
    }

    private fun speak(text: String) {
        speakJobs.removeAll { !it.isActive }
        speakJobs +=
            scope.launch {
                speech.withLock {
                    // Markdown, code, pages and <think> blocks are for the eye, not the ear (the Mac hit this as
                    // #93), and so is the "Web sources" list under a search answer ([SpokenAnswer.of]).
                    val said = SpokenAnswer.of(text)
                    if (said.isNotBlank()) speaker.speak(said)
                }
                dispatch(VoiceLoopEvent.SpeechFinished)
            }
    }

    private fun stopSpeaking() {
        speakJobs.forEach { it.cancel() }
        speakJobs.clear()
        scope.launch { speaker.stop() }
    }
}
