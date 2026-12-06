package app.m1k3.ai.assistant.ai

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.m1k3.ai.assistant.ai.ma.FakeMaInferenceBackend
import app.m1k3.ai.domain.ai.LlmModel
import app.m1k3.ai.domain.ai.MaInferenceBackend
import app.m1k3.ai.domain.ai.MaMediaBackend
import app.m1k3.ai.domain.ai.MediaAnswer
import app.m1k3.ai.domain.ai.MediaKind
import app.m1k3.ai.domain.ai.Projectors
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.RandomAccessFile

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: none (new file).
 * Context: Kev, 2026-12-06: "using Gemma's audio, and visual capabilities for visual
 * understanding". Looking and listening need the brain's projector file on the phone; a brain
 * without one, or with one half-downloaded, must say so and never reach the native call.
 * Confidence: 0.75 (the gating is tested against a fake; the real encode is a device check).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class LlamaCppEngineMediaTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val modelFile = File.createTempFile("test_model", ".gguf")
    private val models = File(context.filesDir, "models")
    private val fake = FakeMaInferenceBackend()
    private val media = TakesMedia(fake)

    /** The fake backend, plus a recorded media call. */
    private class TakesMedia(
        fake: FakeMaInferenceBackend,
    ) : MaInferenceBackend by fake,
        MaMediaBackend {
        var answer = """{"content":"A fox on a hill.","kind":"image"}"""
        var calls = 0
        var lastProjector: String? = null
        var lastBytes = 0

        override fun describeMedia(
            handle: Long,
            projectorPath: String,
            media: ByteArray,
            prompt: String,
            maxTokens: Int,
            temperature: Float,
            onToken: ((String) -> Unit)?,
        ): String {
            calls++
            lastProjector = projectorPath
            lastBytes = media.size
            onToken?.invoke("A fox")
            return answer
        }
    }

    private fun engine(
        model: LlmModel,
        backend: MaInferenceBackend = media,
    ) = LlamaCppEngine(context = context, model = model, overrideModelPath = modelFile.absolutePath, backend = backend, deviceRamGbOverride = 8)

    /** Big's projector, present and whole (a sparse file: its size without its bytes). */
    private fun projectorOnDisk(megabytes: Long): File {
        val projector = Projectors.of(LlmModel.Gemma4_E2B)!!
        models.mkdirs()
        return File(models, projector.filename).also { file -> RandomAccessFile(file, "rw").use { it.setLength(megabytes * 1024 * 1024) } }
    }

    @Before
    fun clean() {
        models.deleteRecursively()
    }

    @After
    fun tearDown() {
        modelFile.delete()
        models.deleteRecursively()
    }

    @Test
    fun `Big with its projector looks, and the picture reaches the native call`() =
        runBlocking {
            val file = projectorOnDisk(960)
            val big = engine(LlmModel.Gemma4_E2B)
            assertTrue(big.initialize().isSuccess)
            assertTrue(big.projectorReady())

            val heard = mutableListOf<String>()
            val answer = big.describeMedia(ByteArray(1234), "What is this?") { heard += it }

            assertEquals(MediaAnswer.Said("A fox on a hill.", MediaKind.IMAGE), answer.getOrThrow())
            assertEquals(1, media.calls)
            assertEquals(file.absolutePath, media.lastProjector)
            assertEquals(1234, media.lastBytes)
            assertEquals(listOf("A fox"), heard)
        }

    @Test
    fun `a brain with no projector says it reads text only`() =
        runBlocking {
            val lil = engine(LlmModel.Qwen35_2B)
            assertTrue(lil.initialize().isSuccess)
            assertFalse(lil.projectorReady())
            val answer = lil.describeMedia(ByteArray(10), "What is this?")
            assertTrue(answer.isFailure)
            assertEquals(0, media.calls)
        }

    @Test
    fun `Big without its projector, or with half of it, never reaches the native call`() =
        runBlocking {
            val big = engine(LlmModel.Gemma4_E2B)
            assertTrue(big.initialize().isSuccess)
            assertFalse(big.projectorReady())
            assertTrue(big.describeMedia(ByteArray(10), "What is this?").isFailure)

            projectorOnDisk(300)
            assertFalse(big.projectorReady())
            assertTrue(big.describeMedia(ByteArray(10), "What is this?").isFailure)
            assertEquals(0, media.calls)
        }

    @Test
    fun `a native failure comes back as a failure with its reason`() =
        runBlocking {
            projectorOnDisk(960)
            media.answer = """{"error":"media not understood"}"""
            val big = engine(LlmModel.Gemma4_E2B)
            assertTrue(big.initialize().isSuccess)
            val answer = big.describeMedia(ByteArray(10), "What is this?")
            assertTrue(answer.isFailure)
            assertTrue(answer.exceptionOrNull()!!.message!!.contains("media not understood"))
        }

    @Test
    fun `a bridge that can not take media fails plainly`() =
        runBlocking {
            projectorOnDisk(960)
            val big = engine(LlmModel.Gemma4_E2B, backend = fake)
            assertTrue(big.initialize().isSuccess)
            assertTrue(big.describeMedia(ByteArray(10), "What is this?").isFailure)
        }

    @Test
    fun `nothing to look at is refused before anything loads`() =
        runBlocking {
            projectorOnDisk(960)
            val big = engine(LlmModel.Gemma4_E2B)
            assertTrue(big.describeMedia(ByteArray(0), "What is this?").isFailure)
            assertEquals(0, media.calls)
        }
}
