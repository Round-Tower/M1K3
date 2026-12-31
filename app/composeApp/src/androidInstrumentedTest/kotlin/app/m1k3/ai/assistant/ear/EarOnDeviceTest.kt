package app.m1k3.ai.assistant.ear

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.m1k3.ai.domain.ear.EarPack
import app.m1k3.ai.domain.ear.EarTranscript
import app.m1k3.ai.domain.stt.SttState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The real library and the real files, on a phone, through the classes the app uses. Skipped unless the folder
 * "ears-test-files" in the app's own files (put there with run-as) holds EarPack's two files by their local names, and said.pcm (16 kHz, 16-bit, one channel) with
 * said.txt, what is said in it.
 *
 * Signed: Kev + claude-opus-5-6, 2026-12-31. Prior: none (new file). Confidence 0.8: no microphone is in it.
 * Review: Kev + claude-opus-5-6, 2026-12-31 (asking recordings) — every word's time is checked.
 */
@RunWith(AndroidJUnit4::class)
class EarOnDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val dir = File(context.filesDir, "ears-test-files")
    private val recogniser = File(dir, EarPack.recogniser.localName)
    private val speechOrQuiet = File(dir, EarPack.speechOrQuiet.localName)

    private val said: ShortArray by lazy {
        val bytes = File(dir, "said.pcm").readBytes()
        ShortArray(bytes.size / 2).also { ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(it) }
    }

    private fun ear(): Ear {
        assumeTrue("no ears in $dir", recogniser.isFile && speechOrQuiet.isFile)
        return Ear({ recogniser to speechOrQuiet }, File(context.noBackupFilesDir, "ears-test"))
    }

    private fun words(text: String) = text.lowercase().split(Regex("[^\\p{L}\\p{N}']+")).filter { it.isNotEmpty() }

    /** Three words in four, in any order: enough to say it heard this and not something else. */
    private fun assertHeard(text: String) {
        val wanted = words(File(dir, "said.txt").readText())
        val got = words(text).toSet()
        assertTrue("heard: $text", wanted.count { it in got } * 4 >= wanted.size * 3)
    }

    @Test
    fun aWholeRecordingIsWrittenDown() =
        runBlocking {
            val ear = ear()
            val began = System.nanoTime()
            val first = ear.whole(said, "en")
            val opened = System.nanoTime()
            val again = ear.whole(said, "en")
            val ms = (System.nanoTime() - opened) / 1_000_000
            Log.i("EarOnDevice", "whole: ${said.size / 16} ms of sound, opening and hearing ${(opened - began) / 1_000_000} ms, again $ms ms: ${first.text} ${first.starts}")
            assertHeard(first.text)
            // Every word has its moment, in order, inside the sound.
            assertEquals(first.text.split(" ").size, first.starts.size)
            assertEquals(first.starts.sorted(), first.starts)
            assertTrue("${first.starts}", first.starts.all { it in 0..said.size / 16 })
            assertEquals(first, again)
        }

    @Test
    fun aLiveListenHearsTheSameThing() =
        runBlocking {
            val transcript = EarTranscript()
            var slowest = 0L
            var all = 0L
            ear().live("en") { live ->
                for (at in said.indices step EarSttEngine.CHUNK) {
                    val began = System.nanoTime()
                    transcript.hear(live.push(said.copyOfRange(at, minOf(at + EarSttEngine.CHUNK, said.size))))
                    val took = (System.nanoTime() - began) / 1_000_000
                    slowest = maxOf(slowest, took)
                    all += took
                }
                transcript.hear(live.finish())
            }
            Log.i("EarOnDevice", "live: ${said.size / 16} ms of sound in $all ms, slowest step $slowest ms: ${transcript.text}")
            assertHeard(transcript.text)
            assertTrue("slower than the speaker: $all ms", all < said.size / 16)
        }

    /** Through the engine voice mode uses, at the pace of a person speaking. */
    @Test
    fun theVoiceEngineEndsWithTheWords() =
        runBlocking {
            val sound = said + ShortArray(16_000 * 6)
            var at = 0
            val mic =
                object : OpenMic {
                    override fun read(into: ShortArray): Int {
                        Thread.sleep(100)
                        val count = minOf(into.size, sound.size - at)
                        sound.copyInto(into, 0, at, at + count)
                        at += count
                        return count
                    }

                    override fun close() = Unit
                }
            var behind = false
            val stt = EarSttEngine(ear(), "en", { mic }, { behind = true })
            var partials = 0
            val end =
                withContext(Dispatchers.Main) {
                    stt.startListening()
                    withTimeout(60_000) {
                        stt.state.first {
                            if (it is SttState.Listening && it.partialText.isNotEmpty()) partials++
                            it is SttState.Result || it is SttState.Error
                        }
                    }
                }
            Log.i("EarOnDevice", "engine: $partials partials, ended ${(at - said.size) / 16} ms after the sound: $end")
            assertTrue("$end", end is SttState.Result)
            // Three sentences with a breath between: all of them, not the first.
            assertHeard((end as SttState.Result).text)
            assertTrue("no words were shown on the way", partials > 1)
            assertEquals(false, behind)
        }

    @Test
    fun aDamagedFileIsRefusedAndTheAppGoesOn() =
        runBlocking {
            ear()
            val bad = File(context.noBackupFilesDir, "bad.gz")
            java.util.zip.GZIPOutputStream(bad.outputStream()).use { it.write(ByteArray(50_000) { i -> (i * 31).toByte() }) }
            val ear = Ear({ bad to speechOrQuiet }, File(context.noBackupFilesDir, "ears-test"))
            assertTrue(runCatching { ear.whole(said, "en") }.isFailure)
            assertTrue(ear.trouble.value)
            bad.delete()
            Unit
        }
}
