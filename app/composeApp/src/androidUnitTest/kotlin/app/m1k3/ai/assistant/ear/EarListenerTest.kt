package app.m1k3.ai.assistant.ear

import app.m1k3.ai.assistant.recorder.Listener
import app.m1k3.ai.assistant.recorder.Piece
import app.m1k3.ai.domain.ai.Wav
import app.m1k3.ai.domain.ear.EarTranscript
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Signed: Kev + claude-opus-5-6, 2026-12-31. Prior: none (new file). Confidence 0.85.
 * Review: Kev + claude-opus-5-6, 2026-12-31 (later) — out of sight the ears work alone.
 * Review: Kev + claude-opus-5-6, 2026-12-31 (pre-push review) — leaving, then failing; and ears that arrive mid-window.
 * Review: Kev + claude-opus-5-6, 2026-12-31 (asking recordings) — each word's time.
 */
class EarListenerTest {
    private class FakeHearing(
        private val answer: () -> String,
    ) : Hearing {
        val heard = mutableListOf<Pair<Int, String>>()

        override suspend fun whole(
            samples: ShortArray,
            language: String,
        ): EarTranscript.Heard {
            heard += samples.size to language
            return answer().let { EarTranscript.Heard(it, it.split(" ").map { 5 }) }
        }

        override suspend fun <T> live(
            language: String,
            listen: suspend (LiveListen) -> T,
        ): T = error("not here")
    }

    private class Brain(
        var can: Boolean,
    ) : Listener {
        var asked = 0

        override fun canListen() = can

        override suspend fun transcribe(
            wav: ByteArray,
            watched: () -> Boolean,
        ): Result<Piece?> {
            asked++
            return Result.success(Piece("the brain"))
        }
    }

    private val wav = Wav.pcm16(ShortArray(320), 16_000)

    @Test
    fun `the ears write it down with a brain that cannot listen`() =
        runTest {
            val hearing = FakeHearing { "oat milk" }
            val brain = Brain(can = false)
            val listener = EitherListener(EarListener(hearing) { "en" }, brain)
            assertTrue(listener.canListen())
            assertEquals("oat milk", listener.transcribe(wav).getOrThrow()?.text)
            assertEquals(listOf(5, 5), listener.transcribe(wav).getOrThrow()?.starts, "with each word's time")
            assertEquals(listOf(320 to "en", 320 to "en"), hearing.heard)
            assertEquals(0, brain.asked)
        }

    @Test
    fun `without the ears the brain does it, and with neither nobody can`() =
        runTest {
            val brain = Brain(can = true)
            val listener = EitherListener(EarListener(FakeHearing { "" }) { null }, brain)
            assertEquals("the brain", listener.transcribe(wav).getOrThrow()?.text)
            brain.can = false
            assertFalse(listener.canListen())
            assertEquals("get ears", EitherListener(brain, brain, neither = { "get ears" }).cannotSays())
        }

    @Test
    fun `ears that fail pass the piece to a brain that can listen, else they fail`() =
        runTest {
            val brain = Brain(can = true)
            val listener = EitherListener(EarListener(FakeHearing { error("would not open") }) { "en" }, brain)
            assertEquals("the brain", listener.transcribe(wav).getOrThrow()?.text)
            brain.can = false
            assertTrue(listener.transcribe(wav).isFailure)
        }

    @Test
    fun `out of sight the ears work alone, and a brain that has a window is not trusted unseen`() =
        runTest {
            val brain = Brain(can = true)
            val broken = EitherListener(EarListener(FakeHearing { error("gone") }) { "en" }, brain)
            assertTrue(broken.worksUnseen())
            assertTrue(broken.transcribe(wav) { false }.isFailure)
            assertEquals(0, brain.asked)
            var during = true
            val watched =
                object : Listener by brain {
                    lateinit var either: EitherListener

                    override suspend fun transcribe(
            wav: ByteArray,
            watched: () -> Boolean,
        ): Result<Piece?> {
                        during = either.worksUnseen()
                        return brain.transcribe(wav)
                    }
                }
            watched.either = EitherListener(EarListener(FakeHearing { error("gone") }) { "en" }, watched)
            watched.either.transcribe(wav)
            assertFalse(during, "leaving now must stop it")
            assertTrue(watched.either.worksUnseen())
            // They leave while the ears are at it, and then the ears fail: no brain.
            var here = true
            val asked = brain.asked
            assertTrue(EitherListener(EarListener(FakeHearing { here = false; error("gone") }) { "en" }, brain).transcribe(wav) { here }.isFailure)
            assertEquals(asked, brain.asked)
            // The ears arrive while a brain has the window: it is still a brain's.
            var language: String? = null
            during = true
            watched.either = EitherListener(EarListener(FakeHearing { "" }) { language.also { language = "en" } }, watched)
            watched.either.transcribe(wav)
            assertFalse(during)
        }

    @Test
    fun `leaving stops the writing and is not taken for a failure`() =
        runTest {
            val brain = Brain(can = true)
            val listener = EitherListener(EarListener(FakeHearing { throw CancellationException("left") }) { "en" }, brain)
            assertFailsWith<CancellationException> { listener.transcribe(wav) }
            assertEquals(0, brain.asked)
        }
}
