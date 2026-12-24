package app.m1k3.ai.assistant.ai

import androidx.test.core.app.ApplicationProvider
import app.m1k3.ai.assistant.ai.ma.FakeMaInferenceBackend
import app.m1k3.ai.domain.ai.GenerationConfig
import app.m1k3.ai.domain.ai.LlmModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/*
 * Signed: Kev + claude-opus-5.5, 2026-12-06
 * Prior: none (new file).
 * Context: M1K3 Home (the launcher jam). Kev: the brain loads when he asks and sleeps when idle. A
 * challenger pass found release() takes neither of the engine's locks, so freeing the model from
 * outside would pull it out from under a turn still decoding. sleep() waits for the turn; the next
 * generation wakes the brain itself, so the chat never learns it slept.
 * Confidence: 0.85.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class LlamaCppEngineSleepTest {
    private lateinit var backend: FakeMaInferenceBackend
    private lateinit var engine: LlamaCppEngine
    private lateinit var modelFile: File

    @Before
    fun setUp() {
        backend = FakeMaInferenceBackend()
        modelFile = File.createTempFile("test_model", ".gguf")
        engine =
            LlamaCppEngine(
                context = ApplicationProvider.getApplicationContext(),
                model = LlmModel.Gemma3_1B,
                overrideModelPath = modelFile.absolutePath,
                backend = backend,
                deviceRamGbOverride = 8,
            )
    }

    @After
    fun tearDown() {
        modelFile.delete()
    }

    @Test
    fun `sleep frees the model and the next turn loads it again`() =
        runBlocking {
            assertTrue(engine.initialize().isSuccess)

            assertTrue(engine.sleep())
            assertEquals(1, backend.releaseCallCount)

            val answer = engine.generate("hello", GenerationConfig())
            assertTrue(answer.isSuccess)
            assertEquals(2, backend.initCallCount)
        }

    @Test
    fun `sleep on an engine that never loaded does nothing and wakes nothing`() =
        runBlocking {
            assertFalse(engine.sleep())
            assertFalse(backend.releaseCalled)
            // Never initialised (not asleep): a turn still fails as before rather than loading.
            assertTrue(engine.generate("hello", GenerationConfig()).isFailure)
            assertFalse(backend.initCalled)
        }

    @Test
    fun `sleep waits for a turn that is decoding`() =
        runBlocking {
            assertTrue(engine.initialize().isSuccess)
            val decoding = CountDownLatch(1)
            val finish = CountDownLatch(1)
            backend.whileGenerating = {
                decoding.countDown()
                finish.await(5, TimeUnit.SECONDS)
            }

            val turn = async(Dispatchers.Default) { engine.generate("hello", GenerationConfig()) }
            withContext(Dispatchers.IO) { assertTrue(decoding.await(5, TimeUnit.SECONDS)) }
            val nap = async(Dispatchers.Default) { engine.sleep() }

            withContext(Dispatchers.IO) { Thread.sleep(200) }
            assertFalse("released mid-turn", backend.releaseCalled)

            finish.countDown()
            assertTrue(turn.await().isSuccess)
            assertTrue(nap.await())
            assertEquals(1, backend.releaseCallCount)
        }

    // Pre-push review, 2026-12-06: release() takes no engine lock, so a brain switch racing the idle
    // clock's sleep() could free the same native handle twice.
    @Test
    fun `release racing sleep frees the context once`() =
        runBlocking {
            repeat(50) {
                backend.reset()
                assertTrue(engine.initialize().isSuccess)
                val nap = async(Dispatchers.Default) { engine.sleep() }
                val drop = async(Dispatchers.Default) { engine.release() }
                nap.await()
                drop.await()
                assertEquals("freed twice on round $it", 1, backend.releaseCallCount)
            }
        }

    @Test
    fun `it keeps the last prompt for the next turn, so it is not asked for anything in between`() {
        kotlin.test.assertTrue(engine.keepsPromptPrefix)
    }
}
