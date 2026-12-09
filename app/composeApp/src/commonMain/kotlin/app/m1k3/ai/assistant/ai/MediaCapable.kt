package app.m1k3.ai.assistant.ai

import app.m1k3.ai.domain.ai.MediaAnswer
import app.m1k3.ai.domain.ai.MediaPrompts

/**
 * An engine that can look at a picture or listen to a sound, routed by cast like
 * [NativeChatCapable]. Only llama.cpp with a projector file does today (Big, Gemma 4 E2B).
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: none (new file).
 * Context: Kev, 2026-12-06: "I think we do need Vision on device".
 * Confidence: 0.75.
 */
/**
 * A look or a listen the person stopped before it said anything. It travels as a failure because
 * there is no answer to return, but it is their own doing: the chat shows no error for it. (Not a
 * CancellationException: inside a Result, that reads as the coroutine being cancelled.)
 */
class LookStopped : RuntimeException("stopped")

/**
 * A look or a listen the brain answered with nothing at all, with no stop asked. A failure for a
 * look (there is nothing to show); the recorder reads it as a window with no speech in it.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-09 — given a type of its own (it was a bare
 * RuntimeException) so the recorder can tell "said nothing" from "could not listen": failing a
 * loud window with no speech in it would stop every retry at that same window. Confidence 0.8.
 */
class NothingSaid : RuntimeException("Could not take that in: nothing was said")

interface MediaCapable {
    /** Whether it can look and listen right now: it has a projector, and the file is on the phone and whole. */
    fun projectorReady(): Boolean

    /**
     * Answers [prompt] about one image or audio clip ([media]: a whole JPEG, PNG, WAV, MP3 or
     * FLAC file). The turn stands alone: no history and no tools reach the model with it.
     */
    suspend fun describeMedia(
        media: ByteArray,
        prompt: String,
        maxTokens: Int = MediaPrompts.MAX_TOKENS,
        onToken: (String) -> Unit = {},
    ): Result<MediaAnswer.Said>
}
