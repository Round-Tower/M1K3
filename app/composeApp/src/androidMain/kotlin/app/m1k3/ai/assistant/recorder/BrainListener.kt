package app.m1k3.ai.assistant.recorder

import app.m1k3.ai.assistant.ai.LiveBrain
import app.m1k3.ai.assistant.ai.LookStopped
import app.m1k3.ai.assistant.ai.MediaCapable
import app.m1k3.ai.assistant.ai.NothingSaid
import app.m1k3.ai.domain.recorder.Transcripts

/**
 * The app's brain as the recorder's ear. It asks whichever brain is the app's at that moment
 * ([LiveBrain]), read afresh for every window, and never loads, wakes by hand or switches one:
 * a brain that sleeps wakes itself for the ask, and one that was never loaded fails the ask.
 *
 * A window is thrown away (a null success) when the app's brain is a different one by the time
 * the answer is back, or when the ask was stopped before a word came. A stop AFTER the first
 * word is not seen here: the brain hands back the cut-short words as a success. The recorder
 * keeps that from mattering by writing down only while its own screen is open, where nothing
 * else can press Stop (ADR 0013, decision 6).
 *
 * A window the brain answered with nothing at all (loud, but no speech in it) is an empty piece,
 * not a failure: failing it would stop every later try at the same window, for good.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-09
 * Prior: none (new file).
 * Context: the design's challenge that day: an engine held from an earlier moment goes stale at
 * a brain switch, and loading it again would put a second brain in memory on a phone that is
 * also the home screen.
 * Confidence: 0.6. Tested against a fake brain; never asked of a real one from here.
 * Review: Kev + claude-opus-5-6, 2026-12-31 — told whether the person is watching, which it does not need: it is only asked
 * when they are (EitherListener). Confidence unchanged.
 * Review: Kev + claude-opus-5-6, 2026-12-31 (asking recordings) — a brain says when nothing was said, so its pieces have no times.
 */
class BrainListener(
    private val brain: LiveBrain,
) : Listener {
    override fun canListen(): Boolean = (brain.engine as? MediaCapable)?.projectorReady() == true

    override suspend fun transcribe(
        wav: ByteArray,
        watched: () -> Boolean,
    ): Result<Piece?> {
        val engine = brain.engine
        val ear = engine as? MediaCapable ?: return Result.failure(IllegalStateException("this brain cannot listen"))
        val said = ear.describeMedia(wav, Transcripts.PROMPT, Transcripts.MAX_TOKENS)
        if (brain.engine !== engine) return Result.success(null)
        return when (said.exceptionOrNull()) {
            null -> said.map { Piece(it.text) }
            is LookStopped -> Result.success(null)
            is NothingSaid -> Result.success(Piece(""))
            else -> said.map { Piece(it.text) }
        }
    }
}
