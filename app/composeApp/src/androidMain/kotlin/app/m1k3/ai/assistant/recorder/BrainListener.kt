package app.m1k3.ai.assistant.recorder

import app.m1k3.ai.assistant.ai.LiveBrain
import app.m1k3.ai.assistant.ai.LookStopped
import app.m1k3.ai.assistant.ai.MediaCapable
import app.m1k3.ai.domain.recorder.Transcripts

/**
 * The app's brain as the recorder's ear. It asks whichever brain is the app's at that moment
 * ([LiveBrain]), read afresh for every window, and never loads, wakes by hand or switches one:
 * a brain that sleeps wakes itself for the ask, and one that was never loaded fails the ask.
 *
 * A window is thrown away (a null success) when the app's brain is a different one by the time
 * the answer is back, or when the ask was stopped: either way what came back may be cut short,
 * and it must not be filed as what was said.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-09
 * Prior: none (new file).
 * Context: the design's challenge that day: an engine held from an earlier moment goes stale at
 * a brain switch, and loading it again would put a second brain in memory on a phone that is
 * also the home screen.
 * Confidence: 0.6. Tested against a fake brain; never asked of a real one from here.
 */
class BrainListener(
    private val brain: LiveBrain,
) : Listener {
    override fun ready(): Listener.Ready =
        if ((brain.engine as? MediaCapable)?.projectorReady() == true) Listener.Ready.YES else Listener.Ready.CANNOT_LISTEN

    override suspend fun transcribe(wav: ByteArray): Result<String?> {
        val engine = brain.engine
        val ear = engine as? MediaCapable ?: return Result.failure(IllegalStateException("this brain cannot listen"))
        val said = ear.describeMedia(wav, Transcripts.PROMPT, Transcripts.MAX_TOKENS)
        if (brain.engine !== engine) return Result.success(null)
        if (said.exceptionOrNull() is LookStopped) return Result.success(null)
        return said.map { it.text }
    }
}
