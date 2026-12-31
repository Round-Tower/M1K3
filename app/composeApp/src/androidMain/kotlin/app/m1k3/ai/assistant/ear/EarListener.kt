package app.m1k3.ai.assistant.ear

import app.m1k3.ai.assistant.recorder.Listener
import app.m1k3.ai.assistant.recorder.Piece
import app.m1k3.ai.domain.ai.Wav
import kotlinx.coroutines.CancellationException

/**
 * M1K3's ears as the recorder's: a recording is written down whichever brain is in, or none.
 *
 * Signed: Kev + claude-opus-5-6, 2026-12-31. Prior: none (new file). Confidence 0.8.
 * Review: Kev + claude-opus-5-6, 2026-12-31 (later) — the ears work out of sight ([worksUnseen]); a brain never takes over there.
 * Review: Kev + claude-opus-5-6, 2026-12-31 (pre-push review) — a brain is not asked if the person left while the ears were
 * failing, and one that has a window is never trusted unseen, however it came to have it. Confidence 0.8.
 * Review: Kev + claude-opus-5-6, 2026-12-31 (asking recordings) — each word's time goes with it.
 */
class EarListener(
    private val ear: Hearing,
    /** The language to listen in, or null when the ears are not here or do not know the phone's. */
    private val language: () -> String?,
) : Listener {
    override fun canListen(): Boolean = language() != null

    override fun worksUnseen(): Boolean = true

    override suspend fun transcribe(
        wav: ByteArray,
        watched: () -> Boolean,
    ): Result<Piece?> {
        val heardIn = language() ?: return Result.failure(IllegalStateException("the ears are not on this phone"))
        val samples = Wav.samples(wav) ?: return Result.failure(IllegalArgumentException("not a recording"))
        return try {
            ear.whole(samples, heardIn).let { Result.success(Piece(it.text, it.starts)) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}

/** [first] while it can listen, and [second] where it cannot or failed: the ears, then a brain that can. */
class EitherListener(
    private val first: Listener,
    private val second: Listener,
    private val neither: () -> String = second::cannotSays,
) : Listener {
    override fun cannotSays(): String = neither()

    override fun canListen(): Boolean = first.canListen() || second.canListen()

    /** Whether [second] has this window. It cannot be believed out of sight just because [first] could have been. */
    @Volatile
    private var onSecond = false

    override fun worksUnseen(): Boolean = !onSecond && first.canListen() && first.worksUnseen()

    /** Out of sight a failure is a failure: it waits for the person, and is not passed to a brain nobody is watching. */
    override suspend fun transcribe(
        wav: ByteArray,
        watched: () -> Boolean,
    ): Result<Piece?> {
        if (first.canListen()) {
            val heard = first.transcribe(wav, watched)
            if (heard.isSuccess || !second.canListen()) return heard
            if (!watched()) return heard
        }
        onSecond = true
        return try {
            second.transcribe(wav, watched)
        } finally {
            onSecond = false
        }
    }
}
