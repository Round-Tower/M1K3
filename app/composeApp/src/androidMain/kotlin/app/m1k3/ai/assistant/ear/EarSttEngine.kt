package app.m1k3.ai.assistant.ear

import app.m1k3.ai.assistant.utils.Logger
import app.m1k3.ai.domain.ai.Loudness
import app.m1k3.ai.domain.ear.EarTranscript
import app.m1k3.ai.domain.stt.SttEngine
import app.m1k3.ai.domain.stt.SttState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import java.util.concurrent.atomic.AtomicLong

private val logger = Logger.withTag("EarSttEngine")

/** The microphone, open: 16 kHz, one channel. */
interface OpenMic {
    /** Waits for the next samples and returns how many came; none or less means the microphone has gone. */
    fun read(into: ShortArray): Int

    fun close()
}

/**
 * Voice mode's and dictation's ears when tinyasr is on the phone: the sound never leaves it.
 *
 * It behaves as [app.m1k3.ai.assistant.stt.AndroidSttEngine] does, because the voice loop and the chat were built on
 * that: partials are the whole segment so far, a segment ends by itself, and hearing nothing is a benign error. Voice
 * mode's own clock still ends the turn.
 *
 * The microphone is read beside the listening, never between: a slow step, or the models being opened, loses no sound, and
 * a listen that ends hears what was already taken. Between two segments the microphone is shut for a moment, as it is with
 * the phone's recogniser.
 *
 * Signed: Kev + claude-opus-5-6, 2026-12-31
 * Prior: none (new file).
 * Confidence: 0.7. The rules are tested with a fake microphone, and EarOnDeviceTest ran it on Kev's Pixel 9a with recorded
 * speech at a speaker's pace. Nobody has spoken to it. The times below are my picks.
 */
class EarSttEngine(
    private val ear: Hearing,
    private val language: String,
    private val openMic: () -> OpenMic?,
    /** A listen failed, or sound came in faster than it was heard ([BEHIND_MS]): something else should listen next. */
    private val onTrouble: () -> Unit = {},
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : SttEngine {
    private val _state = MutableStateFlow<SttState>(SttState.Idle)
    override val state: StateFlow<SttState> = _state.asStateFlow()

    private val _level = MutableStateFlow(0f)
    override val level: StateFlow<Float> = _level.asStateFlow()

    private var job: Job? = null

    @Volatile
    private var stopWanted = false

    override fun isAvailable(): Boolean = true

    override fun startListening() {
        if (_state.value is SttState.Listening || _state.value is SttState.Processing) return
        stopWanted = false
        _state.value = SttState.Listening()
        lateinit var mine: Job
        mine =
            scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
                val end =
                    try {
                        listen { if (job === mine) _state.value = it }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        logger.w { "ears: a listen failed: ${e::class.simpleName}: ${e.message}" }
                        onTrouble()
                        SttState.Error(FAILED)
                    }
                // A cancelled listen that finished late says nothing over the one after it.
                if (job === mine) {
                    _level.value = 0f
                    _state.value = end
                }
            }
        job = mine
        mine.start()
    }

    override fun stopListening() {
        if (_state.value !is SttState.Listening) return
        stopWanted = true
        _state.value = SttState.Processing
    }

    override fun cancel() {
        job?.cancel()
        job = null
        _level.value = 0f
        _state.value = SttState.Idle
    }

    override fun release() = cancel()

    /** The microphone's sound on its way to the ears. */
    private class Sound {
        val chunks = Channel<ShortArray>(Channel.UNLIMITED)
        val waiting = AtomicLong()

        @Volatile
        var enough = false

        /** The microphone would not open, or gave out before it gave anything. */
        @Volatile
        var none = false
    }

    private suspend fun listen(show: (SttState) -> Unit): SttState =
        coroutineScope {
            val sound = Sound()
            // One coroutine opens, reads and closes the microphone, off the main thread. Nothing suspends between the
            // opening and the try, so a cancel cannot fall between them and leave it open.
            val reading =
                launch(io) {
                    val mic = openMic()
                    try {
                        var heard = false
                        while (mic != null && isActive && !sound.enough) {
                            val samples = ShortArray(CHUNK)
                            val count = mic.read(samples)
                            if (count <= 0) break
                            heard = true
                            sound.waiting.addAndGet(count.toLong())
                            sound.chunks.send(samples.copyOf(count))
                            yield()
                        }
                        sound.none = !heard
                    } finally {
                        mic?.close()
                        sound.chunks.close()
                    }
                }
            try {
                ear.live(language) { live -> hear(live, sound, show) }
            } finally {
                reading.cancel()
            }
        }

    private suspend fun hear(
        live: LiveListen,
        sound: Sound,
        show: (SttState) -> Unit,
    ): SttState {
        val said = EarTranscript()
        // Times are the sound's own, not the clock's, so a slow step does not read as a silence.
        var heardMs = 0L
        var changedMs = 0L
        for (samples in sound.chunks) {
            val behindMs = sound.waiting.addAndGet(-samples.size.toLong()) / SAMPLES_A_MS
            _level.value = Loudness.level(samples)
            heardMs += samples.size / SAMPLES_A_MS
            val before = said.text
            said.hear(live.push(samples))
            if (said.text != before) {
                changedMs = heardMs
                if (!stopWanted) show(SttState.Listening(said.text))
            }
            // Not in the first moments, when the models may still have been opening.
            if (behindMs > BEHIND_MS && heardMs > BEHIND_MS) {
                onTrouble()
                break
            }
            if (stopWanted) break
            val patienceMs =
                when {
                    said.text.isEmpty() -> NOTHING_MS
                    said.turnEnded -> ENDED_MS
                    else -> TRAILED_OFF_MS
                }
            if (heardMs - changedMs >= patienceMs) break
        }
        if (!stopWanted) show(SttState.Processing)
        // Whatever ended it, what the microphone already took is heard: the last word before Stop is in here.
        sound.enough = true
        for (samples in sound.chunks) said.hear(live.push(samples))
        said.hear(live.finish())
        return when {
            said.text.isNotEmpty() -> SttState.Result(said.text)
            sound.none -> SttState.Error(NO_MIC)
            else -> SttState.Error(NOTHING_HEARD, benign = true)
        }
    }

    companion object {
        private const val SAMPLES_A_MS = 16L

        /** A tenth of a second. */
        const val CHUNK = 1_600

        /** Nobody has spoken: the listen ends quietly. */
        const val NOTHING_MS = 8_000L

        /**
         * Quiet after what the library takes for the end of a turn. It says so at the breath between two sentences (half a
         * second, on Kev's Pixel), so it is not enough alone. Longer than voice mode's own wait for a finished thought
         * (EndpointCadence, two and a half seconds), which ends the turn there with no gap in the microphone.
         */
        const val ENDED_MS = 3_000L

        /**
         * Words, then quiet, with no end of turn seen. Longer than voice mode's own longest wait (EndpointCadence, six
         * seconds): ending first changed the words late, which taught that clock a pause nobody had spoken through.
         */
        const val TRAILED_OFF_MS = 7_000L

        /** This much sound waiting means the phone cannot keep up. */
        const val BEHIND_MS = 4_000L

        const val NO_MIC = "The microphone would not open. Something else may be using it."
        const val NOTHING_HEARD = "No speech detected"
        const val FAILED = "M1K3's ears stopped. Try again and your phone's will listen."
    }
}
