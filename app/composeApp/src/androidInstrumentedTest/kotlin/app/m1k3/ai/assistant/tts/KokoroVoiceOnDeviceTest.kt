package app.m1k3.ai.assistant.tts

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.m1k3.ai.domain.tts.TtsResult
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * M1K3's own voice on a real device: the downloaded model loads, a sentence
 * becomes a plausible length of audio, and the samples are left in the app's
 * files so they can be pulled and compared with the same tokens run on a Mac.
 *
 * Skipped when the voice files are not on the device: it never fetches anything itself.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.7. Prior: none (new file).
 */
@RunWith(AndroidJUnit4::class)
class KokoroVoiceOnDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val store = KokoroVoiceStore(modelsDir = File(context.filesDir, "models"), download = { emptyFlow() })

    @Test
    fun aSentenceBecomesSpeechLengthAudio() =
        runBlocking {
            // Files copied onto the device by hand are checked against the pinned hashes here; nothing is fetched.
            if (!store.isInstalled) store.installNow()
            assumeTrue("M1K3's voice is not on this device", store.isInstalled)
            val engine = KokoroTtsEngine(context, store)
            try {
                engine.loadModel().getOrThrow()

                val started = System.nanoTime()
                val result = engine.synthesize(SENTENCE)
                val tookMs = (System.nanoTime() - started) / 1_000_000

                val audio = assertIs<TtsResult.Success>(result).audio
                val seconds = audio.samples.size / 24_000.0
                val bytes = ByteBuffer.allocate(audio.samples.size * 4).order(ByteOrder.LITTLE_ENDIAN)
                audio.samples.forEach(bytes::putFloat)
                File(context.filesDir, "voice-check.f32").writeBytes(bytes.array())
                File(context.filesDir, "voice-check.txt").writeText("seconds=$seconds tookMs=$tookMs")
                // Four words and a name: between one and five seconds, and not silence.
                assertTrue(seconds in 1.0..5.0, "audio was $seconds s")
                assertTrue(audio.samples.maxOf { abs(it) } > 0.05f, "audio is near silent")

            } finally {
                engine.release()
            }
        }

    private companion object {
        const val SENTENCE = "Hello there, I'm M1K3."
    }
}
