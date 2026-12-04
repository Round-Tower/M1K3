package app.m1k3.ai.assistant.ai.litert

import app.m1k3.ai.assistant.ai.NoModelAvailableException
import app.m1k3.ai.domain.ai.GenerationConfig
import app.m1k3.ai.domain.ai.InferenceTuning
import app.m1k3.ai.domain.ai.LlmModel
import app.m1k3.ai.domain.platform.DeviceTier
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LiteRtLmEngineTest {
    private lateinit var dir: File
    private lateinit var runtime: FakeLiteRtRuntime

    private val rendered =
        "<bos><start_of_turn>system\nYou are M1K3.<end_of_turn>\n" +
            "<start_of_turn>user\nHello<end_of_turn>\n<start_of_turn>model\n"

    @Before
    fun setUp() {
        dir = File.createTempFile("litert", "").apply { delete(); mkdirs() }
        runtime = FakeLiteRtRuntime()
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    private val tuning = InferenceTuning.resolve(DeviceTier.HIGH_END, LlmModel.Gemma4_E2B_LiteRt)

    private fun engine(
        withFile: Boolean = true,
        backend: LiteRtBackend = LiteRtBackend.CPU,
    ): LiteRtLmEngine {
        if (withFile) File(dir, LlmModel.Gemma4_E2B_LiteRt.filename).writeText("weights")
        return LiteRtLmEngine(
            model = LlmModel.Gemma4_E2B_LiteRt,
            modelsDir = dir,
            cacheDir = dir,
            tuning = tuning,
            runtime = runtime,
            backend = backend,
        )
    }

    @Test
    fun `a missing model file fails to load and names the model`() =
        runTest {
            val failure = engine(withFile = false).initialize().exceptionOrNull()
            assertIs<NoModelAvailableException>(failure)
            assertNull(runtime.loadedPath)
        }

    @Test
    fun `it loads the model file on the backend it was given and never another`() =
        runTest {
            val gpu = engine(backend = LiteRtBackend.GPU)
            assertTrue(gpu.initialize().isSuccess)
            assertEquals(LiteRtBackend.GPU, runtime.loadedBackend)
            assertEquals(File(dir, LlmModel.Gemma4_E2B_LiteRt.filename).absolutePath, runtime.loadedPath)
        }

    @Test
    fun `a backend that will not load is a failure, not a quiet switch to the other`() =
        runTest {
            runtime.loadError = IllegalStateException("no OpenCL")
            val result = engine(backend = LiteRtBackend.GPU).initialize()
            assertTrue(result.isFailure)
            assertEquals(1, runtime.loadCalls)
        }

    @Test
    fun `loading twice loads once`() =
        runTest {
            val engine = engine()
            engine.initialize()
            engine.initialize()
            assertEquals(1, runtime.loadCalls)
        }

    @Test
    fun `generating before loading is a failure`() =
        runTest {
            assertTrue(engine().generateStreaming(rendered, GenerationConfig()) {}.isFailure)
        }

    @Test
    fun `the persona goes in once, as the instruction, and the user turn is the message`() =
        runTest {
            val engine = engine()
            engine.initialize()
            engine.generateStreaming(rendered, GenerationConfig()) {}
            val request = assertNotNull(runtime.model.lastRequest)
            assertEquals("You are M1K3.", request.split.systemInstruction)
            assertEquals("Hello", request.split.message)
            assertTrue(request.split.history.isEmpty())
        }

    @Test
    fun `sampling and the token cap come from the turn's config`() =
        runTest {
            val engine = engine()
            engine.initialize()
            engine.generateStreaming(rendered, GenerationConfig(maxTokens = 99, temperature = 0.3f, topP = 0.8f, topK = 12)) {}
            val request = assertNotNull(runtime.model.lastRequest)
            assertEquals(99, request.maxOutputTokens)
            assertEquals(0.3f, request.temperature)
            assertEquals(0.8f, request.topP)
            assertEquals(12, request.topK)
        }

    @Test
    fun `a zero token cap means the engine decides, with the cap llama dot cpp would use`() =
        runTest {
            // The chat sends maxTokens = 0 for "engine decides". LiteRT-LM throws on 0
            // (Pixel 9a, 2026-12-04: every turn failed), and both engines must answer
            // under the same cap or their timings do not compare.
            val engine = engine()
            engine.initialize()
            engine.generateStreaming(rendered, GenerationConfig(maxTokens = 0)) {}
            assertEquals(tuning.maxTokens, assertNotNull(runtime.model.lastRequest).maxOutputTokens)
            assertEquals(tuning.maxTokens, engine.getOptimalMaxTokens())
        }

    @Test
    fun `the context it loads with is the tuned one`() =
        runTest {
            engine().initialize()
            assertEquals(tuning.nCtx, runtime.lastContextTokens)
        }

    @Test
    fun `text streams out piece by piece and generate returns it whole`() =
        runTest {
            runtime.model.pieces = listOf("Hi", " there", ".")
            val engine = engine()
            engine.initialize()
            val seen = mutableListOf<String>()
            assertTrue(engine.generateStreaming(rendered, GenerationConfig()) { seen += it }.isSuccess)
            assertEquals(listOf("Hi", " there", "."), seen)

            val whole = engine.generate(rendered, GenerationConfig()).getOrThrow()
            assertEquals("Hi there.", whole.text)
        }

    @Test
    fun `generate reports the runtime's own token count when it has one`() =
        runTest {
            runtime.model.pieces = listOf("Hi there.")
            runtime.model.benchmark = LiteRtBenchmark(0.4, 20, 7, 100.0, 12.5)
            val engine = engine()
            engine.initialize()
            val result = engine.generate(rendered, GenerationConfig()).getOrThrow()
            assertEquals(7, result.tokensGenerated)
            assertEquals(runtime.model.benchmark, engine.lastBenchmark)
        }

    @Test
    fun `a runtime error is a failure, not a crash`() =
        runTest {
            runtime.model.answerError = IllegalStateException("native fell over")
            val engine = engine()
            engine.initialize()
            assertTrue(engine.generateStreaming(rendered, GenerationConfig()) {}.isFailure)
        }

    @Test
    fun `a prompt with nothing to answer is refused before the runtime sees it`() =
        runTest {
            val engine = engine()
            engine.initialize()
            assertTrue(engine.generateStreaming("<start_of_turn>system\nOnly this.<end_of_turn>\n", GenerationConfig()) {}.isFailure)
            assertNull(runtime.model.lastRequest)
        }

    @Test
    fun `stop reaches the runtime and release closes it`() =
        runTest {
            val engine = engine()
            engine.initialize()
            engine.stopGeneration()
            assertEquals(1, runtime.model.cancels)
            engine.release()
            assertTrue(runtime.model.closed)
            assertTrue(engine.generateStreaming(rendered, GenerationConfig()) {}.isFailure)
        }
}

private class FakeLiteRtRuntime : LiteRtRuntime {
    val model = FakeLoadedModel()
    var loadError: Throwable? = null
    var loadCalls = 0
    var lastContextTokens: Int? = null
    var loadedPath: String? = null
    var loadedBackend: LiteRtBackend? = null

    override fun load(
        modelPath: String,
        backend: LiteRtBackend,
        cacheDir: String,
        maxContextTokens: Int,
    ): LiteRtLoadedModel {
        loadCalls += 1
        loadError?.let { throw it }
        loadedPath = modelPath
        loadedBackend = backend
        lastContextTokens = maxContextTokens
        return model
    }
}

private class FakeLoadedModel : LiteRtLoadedModel {
    var pieces: List<String> = listOf("ok")
    var benchmark: LiteRtBenchmark? = null
    var answerError: Throwable? = null
    var lastRequest: LiteRtRequest? = null
    var cancels = 0
    var closed = false

    override suspend fun answer(
        request: LiteRtRequest,
        onText: (String) -> Unit,
    ): LiteRtBenchmark? {
        lastRequest = request
        answerError?.let { throw it }
        pieces.forEach(onText)
        return benchmark
    }

    override fun cancel() {
        cancels += 1
    }

    override fun close() {
        closed = true
    }
}
