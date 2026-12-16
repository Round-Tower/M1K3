package app.m1k3.ai.assistant.voice

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import app.m1k3.ai.assistant.utils.Logger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.resume

private val logger = Logger.withTag("TextToSpeechSpeaker")

/**
 * Android's system [TextToSpeech] as [Speaker] — voice mode's DEFAULT, and
 * its floor: no model to load, no ONNX shape errors, works on every device
 * with a TTS engine installed. Kokoro is the richer voice on top of this,
 * never instead of it (see `KokoroOrPlatformSpeaker`).
 *
 * One utterance plays at a time, but two [speak] calls can overlap (a second
 * "read aloud" tap while the first answer is still being read): the new one
 * flushes the old, and [UtteranceLedger] makes sure the old call returns.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-04 — a flushed utterance is reported
 * with onStop, which was not handled, so the cut-off call never returned (found
 * by a code review; that left the app's "speaking" state stuck on). Utterances
 * now carry their own ids. Not run on a phone yet. Prior: Unknown.
 */
class TextToSpeechSpeaker(
    context: Context,
) : Speaker {
    private val ledger = UtteranceLedger()

    /** Whether the engine connected: known a moment after it is made, when Android calls back. */
    private val connected = CompletableDeferred<Boolean>()

    /** How many times [stop] has been asked for: words still waiting for the engine when it was are dropped. */
    private val stops = AtomicInteger(0)
    private val engine: TextToSpeech =
        TextToSpeech(context.applicationContext) { status ->
            if (status != TextToSpeech.SUCCESS) {
                logger.w { "platform TTS init failed: status=$status" }
            }
            connected.complete(status == TextToSpeech.SUCCESS)
        }.also { tts ->
            tts.setOnUtteranceProgressListener(
                object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}

                    override fun onDone(utteranceId: String?) = ledger.ended(utteranceId)

                    @Deprecated("legacy API, still called on some devices")
                    override fun onError(utteranceId: String?) = ledger.ended(utteranceId)

                    override fun onError(
                        utteranceId: String?,
                        errorCode: Int,
                    ) = ledger.ended(utteranceId)

                    /** Flushed by a newer utterance, or stopped. */
                    override fun onStop(
                        utteranceId: String?,
                        interrupted: Boolean,
                    ) = ledger.ended(utteranceId)
                },
            )
        }

    override suspend fun speak(text: String) {
        if (text.isBlank()) return
        // The engine connects a moment after it is made, and words handed to it before then are refused
        // ("not bound to TTS engine"). Voice mode's welcome is said in that moment: wait for the connection,
        // but not for ever, and say nothing through an engine that did not start.
        val stopsBefore = stops.get()
        if (withTimeoutOrNull(CONNECT_WAIT_MS) { connected.await() } != true) {
            logger.w { "platform TTS is not connected: nothing said" }
            return
        }
        // Stopped while they waited (a tap during the welcome's first moment): they stay unsaid.
        if (stops.get() != stopsBefore) return
        suspendCancellableCoroutine { cont ->
            val id = ledger.begin { if (cont.isActive) cont.resume(Unit) }
            cont.invokeOnCancellation { engine.stop() }
            val result = engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
            if (result != TextToSpeech.SUCCESS) {
                logger.w { "platform TTS speak() rejected the utterance" }
                ledger.ended(id)
            }
        }
    }

    override suspend fun stop() {
        stops.incrementAndGet()
        engine.stop()
    }

    /** Frees the engine's own resources — call once, when voice mode is torn down for good. */
    fun release() {
        engine.shutdown()
    }

    companion object {
        /** The longest the first words wait for the engine to connect. */
        const val CONNECT_WAIT_MS = 3_000L
    }
}
