package app.m1k3.ai.assistant.recorder

import app.m1k3.ai.assistant.ai.BaseLlmEngine
import app.m1k3.ai.assistant.ai.LiveBrain
import app.m1k3.ai.assistant.ai.LookStopped
import app.m1k3.ai.assistant.ai.MediaCapable
import app.m1k3.ai.assistant.ai.NothingSaid
import app.m1k3.ai.assistant.mocks.MockBaseLlmEngine
import app.m1k3.ai.domain.ai.LlmModel
import app.m1k3.ai.domain.ai.MediaAnswer
import app.m1k3.ai.domain.ai.MediaKind
import app.m1k3.ai.domain.recorder.Transcripts
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Signed: Kev + claude-fable-5.2, 2026-12-09
 * Prior: none (new file).
 * Context: the recorder asks the app's brain as it is at that moment, and believes nothing a
 * changed or stopped brain hands back.
 * Confidence: 0.75: a fake brain.
 * Review: Kev + claude-opus-5-6, 2026-12-31 (asking recordings) — the words' times.
 */
class BrainListenerTest {
    private class Hearing(
        inner: MockBaseLlmEngine = MockBaseLlmEngine.withGreeting(),
        var ready: Boolean = true,
        var answer: Result<MediaAnswer.Said> = Result.success(MediaAnswer.Said("Move the raised bed.", MediaKind.AUDIO)),
    ) : BaseLlmEngine by inner,
        MediaCapable {
        var prompt: String? = null
        var maxTokens: Int? = null
        var initializes = 0
        var during: (() -> Unit)? = null

        override suspend fun initialize(): Result<Unit> {
            initializes++
            return Result.success(Unit)
        }

        override fun projectorReady(): Boolean = ready

        override suspend fun describeMedia(
            media: ByteArray,
            prompt: String,
            maxTokens: Int,
            onToken: (String) -> Unit,
        ): Result<MediaAnswer.Said> {
            this.prompt = prompt
            this.maxTokens = maxTokens
            during?.invoke()
            return answer
        }
    }

    private val model = LlmModel.Gemma4_E2B_LiteRt

    @Test
    fun `a brain that can listen is asked to transcribe, with room for a window of speech`() =
        runTest {
            val ear = Hearing()
            val listener = BrainListener(LiveBrain(model, ear))

            assertTrue(listener.canListen())
            assertEquals("Move the raised bed.", listener.transcribe(ByteArray(64)).getOrThrow()?.text)
            assertEquals(Transcripts.PROMPT, ear.prompt)
            assertEquals(Transcripts.MAX_TOKENS, ear.maxTokens)
        }

    @Test
    fun `it never loads the brain itself`() =
        runTest {
            val ear = Hearing()
            BrainListener(LiveBrain(model, ear)).transcribe(ByteArray(64))
            assertEquals(0, ear.initializes)
        }

    @Test
    fun `a brain that reads text only cannot listen, and says so before anything is asked`() =
        runTest {
            assertFalse(BrainListener(LiveBrain(model, MockBaseLlmEngine.withGreeting())).canListen())
            assertFalse(BrainListener(LiveBrain(model, Hearing(ready = false))).canListen())
            assertTrue(BrainListener(LiveBrain(model, MockBaseLlmEngine.withGreeting())).transcribe(ByteArray(64)).isFailure)
        }

    @Test
    fun `the brain is read afresh for every window, so a switch between windows is followed`() =
        runTest {
            val first = Hearing()
            val second = Hearing(answer = Result.success(MediaAnswer.Said("From the new brain.", MediaKind.AUDIO)))
            val brain = LiveBrain(model, first)
            val listener = BrainListener(brain)
            listener.transcribe(ByteArray(64))

            brain.becomes(model, second)

            assertEquals("From the new brain.", listener.transcribe(ByteArray(64)).getOrThrow()?.text)
        }

    @Test
    fun `what comes back from a brain that was switched away meanwhile is thrown away`() =
        runTest {
            val ear = Hearing()
            val brain = LiveBrain(model, ear)
            ear.during = { brain.becomes(model, Hearing()) }

            val heard = BrainListener(brain).transcribe(ByteArray(64))

            assertTrue(heard.isSuccess)
            assertNull(heard.getOrThrow())
        }

    @Test
    fun `a stopped ask is thrown away too, and a real failure stays a failure`() =
        runTest {
            val stopped = BrainListener(LiveBrain(model, Hearing(answer = Result.failure(LookStopped())))).transcribe(ByteArray(64))
            assertTrue(stopped.isSuccess)
            assertNull(stopped.getOrThrow())

            val failed = BrainListener(LiveBrain(model, Hearing(answer = Result.failure(RuntimeException("no memory"))))).transcribe(ByteArray(64))
            assertTrue(failed.isFailure)
        }

    @Test
    fun `a window the brain answers with nothing is a window with no speech, not a failure`() =
        runTest {
            // Loud, but nothing said in it (music, a kettle). Failed, every retry would stop at this
            // same window and the recording could never be written down.
            val heard = BrainListener(LiveBrain(model, Hearing(answer = Result.failure(NothingSaid())))).transcribe(ByteArray(64))
            assertEquals("", heard.getOrThrow()?.text)
        }
}
