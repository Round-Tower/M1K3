package app.m1k3.ai.assistant.stt

/**
 * Signed: Kev + claude-sonnet-4-6, 2026-04-06
 * Format: MurphySig v0.1 (https://murphysig.dev/spec)
 *
 * Context: Android SpeechRecognizer implementation of domain SttEngine interface.
 * Chose Android's built-in recognizer over Whisper (too heavy for a background task)
 * and CMU PocketSphinx (unmaintained). On-device on Android 13+, cloud fallback on
 * older versions — consistent with M1K3's privacy-first approach where possible.
 * Domain interface lives in shared/ so iOS gets SFSpeechRecognizer when we get there.
 * RECORD_AUDIO permission added to manifest.
 *
 * Confidence: 0.8 — SpeechRecognizer is well-understood Android API. Partial results
 * wired for real-time text preview in input field. Main uncertainty: ERROR_RECOGNIZER_BUSY
 * on rapid retaps needs UX guard (already handled via isListening check).
 * Open: Should we debounce mic button to prevent accidental double-taps?
 *
 * Review: Kev + claude-opus-5.5, 2026-12-05 — error 11 (ERROR_SERVER_DISCONNECTED) ended
 * every listen on Kev's Pixel a few seconds in; the system log said "Connection to speech
 * recognition service lost" each time. startListening destroyed and rebuilt the recogniser,
 * the voice loop restarts it after every segment, and every session shared ONE listener, so a
 * destroyed recogniser's last callbacks landed on the new listen. Now: one recogniser, reused;
 * a listener per session that drops callbacks from any earlier one; a dropped or busy service
 * is rebuilt once per listen without a word to the user (words already heard end the listen as
 * a Result, so they are never lost); hearing nothing is a benign Error. Kinds and messages live
 * in the domain (SttErrorPolicy). The recogniser sits behind [Recognizer] so this is tested
 * (AndroidSttEngineTest). Its lines go through the app's logger, so they reach the shareable log
 * file (codes and lengths, never words). Confidence 0.75: the fix matches the log; the Pixel has
 * not run it yet.
 * Review: Kev + claude-opus-5.5, 2026-12-05 (#945's follow-ups) — a cancel's ERROR_CLIENT reaching the
 * next listen's listener is dropped once, before ready (SttErrorPolicy.isCancelEcho). Confidence 0.7.
 * Review: Kev + claude-fable-5.2, 2026-12-09 — the 04-06 note above says "on-device on Android 13+",
 * but nothing here asked for that: `createSpeechRecognizer` is whichever recogniser the phone has
 * as its default, and that one may use the network. Now a phone that has a recogniser working on
 * the phone alone (Android 12+, `createOnDeviceSpeechRecognizer`) is asked for it. Where it lacks
 * the language, or will not build, the listen goes on with the default as before, and stays
 * there; so does a phone whose own recogniser has never once been ready and fails outright
 * (pre-push review: with the language codes alone, such a phone lost voice input). A phone
 * without one is unchanged. Confidence 0.6: the choice is tested behind the seam;
 * the on-device recogniser has not been heard on Kev's Pixel (partial results, the level and
 * where a listen ends may differ from the default's), and whether the default sends audio off
 * the phone was not traced.
 * Review: Kev + claude-opus-5.5, 2026-12-17 — Kev's Pixel listened with `onDevice=false` and the log could not
 * say why. Every listen now asks to stay on the phone (EXTRA_PREFER_OFFLINE, which asks for an offline engine only),
 * and the log says which recogniser listened and why. A default recogniser that cannot listen offline is asked
 * again without it (SttErrorPolicy.dropsOfflineOnly), and the screen then says speech may use the internet
 * (SpeechWhere). Review (final review of #995): "worked offline" is words heard, not "ready", and an empty result
 * counts as hearing nothing. Confidence 0.7.
 */

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import app.m1k3.ai.assistant.utils.Logger
import app.m1k3.ai.domain.stt.SttEngine
import app.m1k3.ai.domain.stt.SttErrorKind
import app.m1k3.ai.domain.stt.SpeechWhere
import app.m1k3.ai.domain.stt.SttErrorPolicy
import app.m1k3.ai.domain.stt.SttState
import app.m1k3.ai.domain.voice.VoiceBars
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The slice of [SpeechRecognizer] the engine uses; a seam for tests. */
internal interface Recognizer {
    fun setListener(listener: RecognitionListener)

    fun start(intent: Intent)

    fun stop()

    fun cancel()

    fun destroy()
}

private val logger = Logger.withTag("AndroidSttEngine")

private class PlatformRecognizer(
    private val recognizer: SpeechRecognizer,
) : Recognizer {
    override fun setListener(listener: RecognitionListener) = recognizer.setRecognitionListener(listener)

    override fun start(intent: Intent) = recognizer.startListening(intent)

    override fun stop() = recognizer.stopListening()

    override fun cancel() = recognizer.cancel()

    override fun destroy() = recognizer.destroy()
}

/**
 * Android Speech-to-Text engine using SpeechRecognizer.
 *
 * Uses the built-in Android speech recognition service: the recogniser that works on the
 * phone alone where the phone has one (Android 12+), and the phone's default recogniser, which
 * may use the network, where it has none or that one cannot serve ([SttErrorPolicy.leavesOnDevice]).
 *
 * Must be created on the main thread.
 */
class AndroidSttEngine internal constructor(
    private val context: Context,
    /** Builds a recogniser: the one that works on the phone alone when asked for (true), else the phone's default. */
    private val newRecognizer: (onDevice: Boolean) -> Recognizer,
    private val now: () -> Long = { android.os.SystemClock.elapsedRealtime() },
    /** Whether this phone has a recogniser that works on the phone alone. Asked once. */
    private val onDeviceAvailable: () -> Boolean = { false },
    /** Whether listens ask to stay offline at first ([offlineOnly]). */
    preferOffline: Boolean = true,
) : SttEngine {
    constructor(context: Context) : this(
        context,
        { onDevice ->
            PlatformRecognizer(
                if (onDevice && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                } else {
                    SpeechRecognizer.createSpeechRecognizer(context)
                },
            )
        },
        onDeviceAvailable = { Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && SpeechRecognizer.isOnDeviceRecognitionAvailable(context) },
    )

    companion object {
        /** Rebuilds allowed within one listen before the drop is shown. */
        private const val MAX_RECONNECTS = 1
    }

    private val _state = MutableStateFlow<SttState>(SttState.Idle)
    override val state: StateFlow<SttState> = _state.asStateFlow()

    // The recogniser's own loudness reading, for voice mode's bars when the face is None. Only a
    // level: no sound is kept or read here.
    // Signed (level): Kev + claude-fable-5.2, 2026-12-06. Prior: Unknown. Confidence 0.65: a
    // recogniser need not report one, and the Pixel's has not been watched.
    // Review: Kev + claude-fable-5.2, 2026-12-07 — it rested only at the end of speech, so an
    // error, a cancel or a final result left the bars standing at the last reading until the
    // next listen's first one. It rests now whenever a listen is over and when one begins.
    private val _level = MutableStateFlow(0f)
    override val level: StateFlow<Float> = _level.asStateFlow()

    private val _mayUseNetwork = MutableStateFlow(false)

    /** Whether this listen may send what is said over the network ([SpeechWhere]): set as each listen begins. */
    override val mayUseNetwork: StateFlow<Boolean> = _mayUseNetwork.asStateFlow()

    private var recognizer: Recognizer? = null

    /**
     * Whether listens use the recogniser that works on the phone alone. Null until the first
     * listen asks the phone; false for good once that recogniser would not build or lacked the
     * language.
     */
    private var onDevice: Boolean? = null

    /** Whether the recogniser that works on the phone alone has been ready for speech at least once. */
    private var onDeviceReadyOnce = false

    /** The live session; callbacks carrying any other number are from a listen that is over. */
    private var session = 0

    /** Whether the recogniser has a listen running (so stop/cancel mean something to it). */
    private var running = false
    private var reconnects = 0
    private var lastPartial = ""

    /** When the last running listen was cancelled (elapsed ms); the next listen may hear its echo. */
    private var cancelledAt: Long? = null

    private inner class SessionListener(
        private val id: Int,
        private val cancelledAt: Long?,
    ) : RecognitionListener {
        private var ready = false
        private var echoesDropped = 0

        private fun current(event: String): Boolean {
            if (id == session) return true
            logger.d { "stt: dropped $event from ended session $id (now $session)" }
            return false
        }

        override fun onReadyForSpeech(params: Bundle?) {
            if (!current("ready")) return
            ready = true
            if (onDevice == true) onDeviceReadyOnce = true
            logger.d { "stt: ready (session $id)" }
            if (_state.value !is SttState.Listening) _state.value = SttState.Listening(lastPartial)
        }

        override fun onBeginningOfSpeech() {
            if (current("begin")) logger.d { "stt: speech begun (session $id)" }
        }

        override fun onRmsChanged(rmsdB: Float) {
            if (id == session) _level.value = VoiceBars.micLevel(rmsdB)
        }

        override fun onBufferReceived(buffer: ByteArray?) {}

        override fun onEndOfSpeech() {
            if (!current("end")) return
            logger.d { "stt: end of speech (session $id)" }
            _level.value = 0f
            _state.value = SttState.Processing
        }

        override fun onError(error: Int) {
            if (!current("error ${SttErrorPolicy.name(error)}")) return
            if (SttErrorPolicy.isCancelEcho(error, ready, cancelledAt?.let { now() - it }, echoesDropped)) {
                echoesDropped++
                logger.d { "stt: dropped a cancel's echo (session $id)" }
                return
            }
            handleError(error)
        }

        override fun onResults(results: Bundle?) {
            if (!current("results")) return
            running = false
            _level.value = 0f
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            logger.d { "stt: result, ${text.length} chars (session $id)" }
            if (text.isBlank()) {
                // Heard nothing: the same as "no match", so a recogniser that cannot listen offline is caught here too.
                handleError(SpeechRecognizer.ERROR_NO_MATCH)
                return
            }
            heardWords()
            _state.value = SttState.Result(text)
        }

        override fun onPartialResults(partialResults: Bundle?) {
            if (!current("partial")) return
            val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            if (partial.isNotBlank()) {
                heardWords()
                lastPartial = partial
                _state.value = SttState.Listening(partialText = partial)
            }
        }

        override fun onEvent(
            eventType: Int,
            params: Bundle?,
        ) {}
    }

    private fun handleError(code: Int) {
        running = false
        _level.value = 0f
        val kind = SttErrorPolicy.kind(code)
        logger.w { "stt: error ${SttErrorPolicy.name(code)} ($code) kind=$kind session=$session reconnects=$reconnects onDevice=$onDevice" }
        when {
            onDevice == true &&
                SttErrorPolicy.leavesOnDevice(
                    code,
                    everReady = onDeviceReadyOnce,
                    heard = lastPartial.isNotBlank(),
                    retriesLeft = reconnects < MAX_RECONNECTS,
                ) -> {
                // The phone's own recogniser lacks the language, or has never worked here: the default one may.
                logger.w { "stt: leaving the on-device recogniser (${SttErrorPolicy.name(code)}); using the phone's default from here on" }
                onDevice = false
                recognizer?.destroy()
                recognizer = null
                begin()
            }

            onDevice != true &&
                offlineOnly &&
                SttErrorPolicy.dropsOfflineOnly(
                    code,
                    heard = lastPartial.isNotBlank(),
                    everHeard = offlineHeardOnce,
                    retriesLeft = reconnects < MAX_RECONNECTS,
                ) -> {
                // The phone's default recogniser cannot listen offline here: ask again, letting it use the network.
                logger.w { "stt: the phone's default recogniser cannot listen offline (${SttErrorPolicy.name(code)}); asking without" }
                offlineOnly = false
                begin()
            }

            kind == SttErrorKind.RECONNECT && lastPartial.isNotBlank() -> {
                // Keep what was heard; the caller decides whether to listen on.
                _state.value = SttState.Result(lastPartial)
            }

            kind == SttErrorKind.RECONNECT && reconnects < MAX_RECONNECTS -> {
                reconnects++
                recognizer?.destroy()
                recognizer = null
                begin()
            }

            else -> {
                _state.value = SttState.Error(SttErrorPolicy.message(code), benign = kind == SttErrorKind.SILENCE)
            }
        }
    }

    override fun startListening() {
        if (_state.value is SttState.Listening || _state.value is SttState.Processing) {
            logger.w { "stt: already listening/processing" }
            return
        }
        reconnects = 0
        begin()
    }

    private fun begin() {
        try {
            val r = recognizer ?: build().also { recognizer = it }
            _mayUseNetwork.value = SpeechWhere.mayUseNetwork(onDevice, offlineOnly)
            if (running) {
                r.cancel()
                cancelledAt = now()
            }
            val lastCancel = cancelledAt
            cancelledAt = null
            session++
            lastPartial = ""
            _level.value = 0f
            r.setListener(SessionListener(session, lastCancel))
            _state.value = SttState.Listening()
            r.start(listenIntent())
            running = true
            logger.d { "stt: listening (session $session, reconnects $reconnects)" }
        } catch (e: Exception) {
            logger.e(e) { "stt: failed to start" }
            running = false
            _state.value = SttState.Error("Failed to start: ${e.message}")
        }
    }

    /** A recogniser that works on the phone alone where the phone has one; its default otherwise. */
    private fun build(): Recognizer {
        val here = onDevice ?: runCatching(onDeviceAvailable).getOrDefault(false).also { onDevice = it }
        if (here) {
            try {
                // Said here, so a later move to the default is explained by its own line, not "has none".
                saidWhy = true
                return newRecognizer(true).also { logger.i { "stt: using the on-device recogniser" } }
            } catch (e: Exception) {
                logger.w(e) { "stt: the on-device recogniser would not build; using the phone's default" }
                onDevice = false
            }
        } else if (!saidWhy) {
            logger.i {
                "stt: the phone says it has no recogniser of its own (Android ${Build.VERSION.SDK_INT}); " +
                    "using its default, asked to stay offline"
            }
        }
        saidWhy = true
        return newRecognizer(false)
    }

    /** Whether the log has said which recogniser listens and why: once an engine is enough. */
    private var saidWhy = false

    /** Whether listens ask to stay offline. Dropped for good, with a log line, when the default recogniser cannot. */
    private var offlineOnly = preferOffline

    /**
     * Whether the default recogniser, asked to stay offline, has once heard words ([SttErrorPolicy.dropsOfflineOnly]).
     * Words, not "ready": one with no offline pack may open the microphone and hear nothing for good.
     */
    private var offlineHeardOnce = false

    private fun heardWords() {
        if (onDevice != true && offlineOnly) offlineHeardOnce = true
    }

    private fun listenIntent() =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            // Keep the sound on the phone where the recogniser can: the default one may otherwise use the network.
            // A recogniser that cannot listen offline here is asked again without ([offlineOnly]).
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, offlineOnly)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        }

    override fun stopListening() {
        if (!running) return
        try {
            recognizer?.stop()
            logger.d { "stt: stopped (session $session)" }
        } catch (e: Exception) {
            logger.w(e) { "stt: error stopping" }
        }
    }

    override fun cancel() {
        try {
            if (running) {
                recognizer?.cancel()
                cancelledAt = now()
            }
            logger.d { "stt: cancelled (session $session)" }
        } catch (e: Exception) {
            logger.w(e) { "stt: error cancelling" }
        }
        running = false
        session++ // whatever the cancelled listen still says is ignored
        _level.value = 0f
        _state.value = SttState.Idle
    }

    override fun release() {
        try {
            recognizer?.destroy()
            logger.d { "stt: released" }
        } catch (e: Exception) {
            logger.w(e) { "stt: error releasing" }
        }
        recognizer = null
        running = false
        session++
        _state.value = SttState.Idle
    }

    override fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(context)
}
