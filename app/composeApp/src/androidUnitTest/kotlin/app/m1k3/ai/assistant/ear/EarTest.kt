package app.m1k3.ai.assistant.ear

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import java.io.File
import java.util.zip.GZIPOutputStream
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Signed: Kev + claude-opus-5-6, 2026-12-31. Prior: none (new file). Confidence 0.8: the native side is a fake here.
 * Review: Kev + claude-opus-5-6, 2026-12-31 (pre-push review) — a recording waits for a speaker, and a crash's leavings are cleared.
 * Review: Kev + claude-opus-5-6, 2026-12-31 (asking recordings) — what is heard has a text and times.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class EarTest {
    private val dir: File = createTempDirectory("ear").toFile()
    private val scratch = File(dir, "scratch")

    private class FakeNative(
        private val refuses: Boolean = false,
        private val listens: Boolean = true,
    ) : EarNative {
        val calls = mutableListOf<String>()
        var unpacked = ""

        override fun open(
            recogniser: String,
            speechOrQuiet: String,
        ): Long {
            unpacked = File(recogniser).readText() + "/" + File(speechOrQuiet).readText()
            calls += "open"
            if (refuses) throw UnsatisfiedLinkError("no library")
            return 7
        }

        override fun close(models: Long) {
            calls += "close"
        }

        override fun whole(
            models: Long,
            language: String,
            samples: ShortArray,
        ): ByteArray {
            calls += "whole $language ${samples.size}"
            return """[[{"text":"Olé.","start":0,"end":1}]]""".encodeToByteArray()
        }

        override fun begin(
            models: Long,
            language: String,
        ): Long {
            if (!listens) throw IllegalStateException("no such language")
            calls += "begin"
            return 9
        }

        override fun push(
            session: Long,
            samples: ShortArray,
            count: Int,
        ): ByteArray? = null

        override fun finish(session: Long): ByteArray = "[]".encodeToByteArray()

        override fun end(session: Long) {
            calls += "end"
        }
    }

    private fun gz(
        name: String,
        text: String,
    ) = File(dir, name).also { GZIPOutputStream(it.outputStream()).use { out -> out.write(text.toByteArray()) } }

    private fun TestScope.ear(
        native: EarNative,
        here: Boolean = true,
    ): Ear {
        val files = gz("asr.gz", "words") to gz("vad.gz", "quiet")
        return Ear({ files.takeIf { here } }, scratch, { native }, idleMs = 60_000, thread = StandardTestDispatcher(testScheduler))
    }

    @Test
    fun `it unpacks both files, opens once for many uses, and leaves no copy behind`() =
        runTest {
            val native = FakeNative()
            val ear = ear(native)
            assertEquals("Olé.", ear.whole(ShortArray(3), "es").text)
            ear.whole(ShortArray(4), "es")
            assertEquals("words/quiet", native.unpacked)
            assertEquals(listOf("open", "whole es 3", "whole es 4"), native.calls)
            assertEquals(emptyList(), scratch.list().orEmpty().toList())
        }

    @Test
    fun `what a crash left unpacked is cleared at the next opening`() =
        runTest {
            scratch.mkdirs()
            File(scratch, "half-unpacked.tzf").writeText("left behind")
            ear(FakeNative()).whole(ShortArray(1), "en")
            assertEquals(emptyList(), scratch.list().orEmpty().toList())
        }

    @Test
    fun `it lets go a minute after the last use, and opens again for the next`() =
        runTest {
            val native = FakeNative()
            val ear = ear(native)
            ear.whole(ShortArray(1), "en")
            advanceTimeBy(59_000)
            runCurrent()
            ear.whole(ShortArray(1), "en")
            advanceTimeBy(59_000)
            runCurrent()
            assertFalse("close" in native.calls, "used again in time")
            advanceTimeBy(2_000)
            runCurrent()
            assertEquals("close", native.calls.last())
            ear.whole(ShortArray(1), "en")
            assertEquals(2, native.calls.count { it == "open" })
        }

    @Test
    fun `it never closes under a listen, even when the files are removed`() =
        runTest {
            val native = FakeNative()
            val ear = ear(native)
            val over = CompletableDeferred<Unit>()
            val listening = launch { ear.live("en") { over.await() } }
            runCurrent()
            ear.release()
            advanceTimeBy(300_000)
            runCurrent()
            assertEquals(listOf("open", "begin"), native.calls)
            over.complete(Unit)
            listening.join()
            assertEquals(listOf("open", "begin", "end", "close"), native.calls, "closed as the listen ended, not a minute on")
        }

    @Test
    fun `a recording waits while somebody is speaking, and goes on when they stop`() =
        runTest {
            val native = FakeNative()
            val ear = ear(native)
            val over = CompletableDeferred<Unit>()
            val listening = launch { ear.live("en") { over.await() } }
            runCurrent()
            val writing = launch { ear.whole(ShortArray(5), "en") }
            runCurrent()
            assertFalse(native.calls.any { it.startsWith("whole") })
            over.complete(Unit)
            listening.join()
            writing.join()
            assertEquals("whole en 5", native.calls.last())
        }

    @Test
    fun `a cancelled listen is ended, whenever it is cancelled`() =
        runTest {
            val native = FakeNative()
            val ear = ear(native)
            val listening = launch { ear.live("en") { CompletableDeferred<Unit>().await() } }
            runCurrent()
            listening.cancelAndJoin()
            assertEquals(listOf("open", "begin", "end"), native.calls)

            // Cancelled from inside the opening itself: the handle must not be lost.
            var opening: kotlinx.coroutines.Job? = null
            val cancels =
                object : EarNative by native {
                    override fun begin(
                        models: Long,
                        language: String,
                    ): Long = native.begin(models, language).also { opening?.cancel() }
                }
            native.calls.clear()
            val second = ear(cancels)
            opening = launch { second.live("en") { } }
            runCurrent()
            assertEquals(listOf("open", "begin", "end"), native.calls)
        }

    @Test
    fun `a listen that will not begin does not hold the models open`() =
        runTest {
            val native = FakeNative(listens = false)
            val ear = ear(native)
            assertFailsWith<IllegalStateException> { ear.live("xx") { } }
            advanceTimeBy(61_000)
            runCurrent()
            assertEquals("close", native.calls.last())
        }

    @Test
    fun `a library that will not load is trouble, not the end of the app`() =
        runTest {
            val ear = ear(FakeNative(refuses = true))
            assertFailsWith<IllegalStateException> { ear.whole(ShortArray(1), "en") }
            assertTrue(ear.trouble.value)
            assertEquals(emptyList(), scratch.list().orEmpty().toList())
        }

    @Test
    fun `without its files it fails, and says so to whoever asked`() =
        runTest {
            val ear = ear(FakeNative(), here = false)
            assertFailsWith<IllegalStateException> { ear.whole(ShortArray(1), "en") }
            assertFalse(ear.trouble.value, "files that are not here are not a fault")
        }

}
