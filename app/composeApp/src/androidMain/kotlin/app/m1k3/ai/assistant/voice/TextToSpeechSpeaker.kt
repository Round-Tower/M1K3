package app.m1k3.ai.assistant.voice

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import app.m1k3.ai.assistant.utils.Logger
import kotlinx.coroutines.suspendCancellableCoroutine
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
    private val engine: TextToSpeech =
        TextToSpeech(context.applicationContext) { status ->
            if (status != TextToSpeech.SUCCESS) {
                logger.w { "platform TTS init failed: status=$status" }
            }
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
        engine.stop()
    }

    /** Frees the engine's own resources — call once, when voice mode is torn down for good. */
    fun release() {
        engine.shutdown()
    }
}
