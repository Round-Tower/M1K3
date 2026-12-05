package app.m1k3.ai.assistant.voice

import app.m1k3.ai.assistant.utils.Logger
import app.m1k3.ai.domain.tts.AudioSample
import app.m1k3.ai.domain.tts.TtsEngine
import app.m1k3.ai.domain.tts.Voice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

private val logger = Logger.withTag("KokoroOrPlatformSpeaker")

/**
 * Kokoro when it works, the platform voice when it doesn't — voice mode (and
 * "speak replies aloud") must work regardless of Kokoro's ONNX health (the
 * "/encoder/bert/Expand invalid shape" failure logged 2026-04). ANY Kokoro
 * failure — a thrown exception, a load failure, or a stream that gives no audio —
 * falls straight through to [platform] rather than surfacing silence.
 *
 * Audio playback for a successful Kokoro synthesis is injected ([playAudio],
 * [stopAudio]) rather than a hard dependency on the concrete `AudioPlayer` —
 * keeps this class portable and testable with plain fakes. [playAudio] SUSPENDS
 * until playback has finished — the loop treats speak() returning as "the user
 * has heard it" and reopens the mic, so a merely-queued buffer would have M1K3
 * transcribing its own voice (review catch, 2026-08-21).
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.7, for the streaming
 * path only: an answer is made and played piece by piece, the phone's voice
 * speaks when Kokoro is not downloaded or gives no sound at all, and a voice
 * that stops part way is left stopped (the rest of that answer goes unspoken).
 * Prior: Unknown.
 */
class KokoroOrPlatformSpeaker(
    private val kokoro: TtsEngine,
    private val platform: Speaker,
    private val playAudio: suspend (AudioSample) -> Unit,
    private val stopAudio: () -> Unit,
    private val voice: () -> Voice = { Voice.default },
    /** Whether M1K3's own voice is on this phone. When it is not, the phone's voice speaks and Kokoro is never touched. */
    private val available: () -> Boolean = { true },
) : Speaker {
    override suspend fun speak(text: String) {
        if (text.isBlank()) return
        if (!available()) {
            platform.speak(text)
            return
        }
        // Pieces heard, or begun: once one has started, the phone's voice must
        // not say the answer again from the top.
        var started = 0
        val failure =
            runCatching {
                if (!kokoro.isLoaded) kokoro.loadModel().getOrThrow()
                coroutineScope {
                    // Made on one side, played on the other: the first sentence
                    // is playing while the second is still being made.
                    val pieces = Channel<AudioSample>(Channel.UNLIMITED)
                    val playing =
                        launch {
                            for (piece in pieces) {
                                started++
                                playAudio(piece)
                            }
                        }
                    val made =
                        try {
                            kokoro.synthesizeStreaming(text, voice()) { pieces.trySend(it) }
                        } finally {
                            pieces.close()
                        }
                    playing.join()
                    made.getOrThrow()
                }
            }.exceptionOrNull()
        // A cancelled speak (barge-in / exit) must NOT fall through to the
        // platform voice — that would restart speech the user just stopped.
        if (failure is CancellationException) throw failure
        if (failure != null) logger.w(failure) { "Kokoro stopped after $started piece(s)" }
        if (started == 0) platform.speak(text)
    }

    override suspend fun stop() {
        stopAudio()
        platform.stop()
    }
}
