package app.m1k3.ai.assistant.ai.litert

import app.m1k3.ai.assistant.ai.NoModelAvailableException
import app.m1k3.ai.domain.ai.GenerationConfig
import app.m1k3.ai.domain.ai.InferenceTuning
import app.m1k3.ai.domain.ai.LlmModel
import app.m1k3.ai.domain.platform.DeviceTier
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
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
        io: kotlinx.coroutines.CoroutineDispatcher = kotlinx.coroutines.Dispatchers.IO,
        /** The tests' stand-in file is seven bytes; the pinned size is checked in its own test. */
        wholeFile: ((Long) -> Boolean)? = { it > 0 },
        media: Boolean = false,
    ): LiteRtLmEngine {
        if (withFile) File(dir, LlmModel.Gemma4_E2B_LiteRt.filename).writeText("weights")
        return if (wholeFile == null) {
            LiteRtLmEngine(LlmModel.Gemma4_E2B_LiteRt, dir, dir, tuning, runtime, backend = backend, io = io)
        } else {
            LiteRtLmEngine(
                model = LlmModel.Gemma4_E2B_LiteRt,
                modelsDir = dir,
                cacheDir = dir,
                tuning = tuning,
                runtime = runtime,
                backend = backend,
                io = io,
                wholeFile = wholeFile,
                media = media,
            )
        }
    }

    @Test
    fun `a model file cut short is refused before the runtime is asked to load it`() =
        runTest {
            // Seven bytes under the model's own name: not the pinned 2.6 GB file.
            val failure = engine(wholeFile = null).initialize().exceptionOrNull()
            assertIs<NoModelAvailableException>(failure)
            assertEquals(0, runtime.loadCalls)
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

    // Gap audit, 2026-12-07: this engine never slept, so Big on LiteRT held its 2.6 GB for as
    // long as the app lived, whatever the idle window or the phone's memory said.
    @Test
    fun `sleep frees the model and the next answer loads it again by itself`() =
        runTest {
            val engine = engine()
            engine.initialize()

            assertTrue(engine.sleep())
            assertEquals(1, runtime.model.closes)

            val text = StringBuilder()
            assertTrue(engine.generateStreaming(rendered, GenerationConfig()) { text.append(it) }.isSuccess)
            assertEquals("ok", text.toString())
            assertEquals(2, runtime.loadCalls)
        }

    @Test
    fun `a stop pressed while a slept brain is waking means it wakes and says nothing`() =
        runTest {
            // There is no model to cancel during the wake, so the stop used to be lost: the brain
            // loaded for seconds and then answered what the person had just stopped.
            val engine = engine()
            engine.initialize()
            engine.sleep()
            runtime.duringLoad = { engine.stopGeneration() }

            val text = StringBuilder()
            val result = engine.generateStreaming(rendered, GenerationConfig()) { text.append(it) }

            assertTrue(result.isSuccess)
            assertEquals("", text.toString())
            assertEquals(null, runtime.model.lastRequest)
            // The brain is awake, and the next ask is answered: a stop does not outlive its turn.
            runtime.duringLoad = null
            assertTrue(engine.generateStreaming(rendered, GenerationConfig()) { text.append(it) }.isSuccess)
            assertEquals("ok", text.toString())
            assertEquals(2, runtime.loadCalls)
        }

    // ---- Pictures and sound through LiteRT (2026-12-07). The same 2.6 GB file takes them (its
    // model card: "Text, image, and audio inputs"), with no projector to download.

    @Test
    fun `with media off the engine does not offer to look`() =
        runTest {
            val engine = engine()
            engine.initialize()
            assertFalse(engine.projectorReady())
            assertTrue(engine.describeMedia(jpeg, "What is this?").isFailure)
            assertEquals(null, runtime.model.lastMedia)
        }

    @Test
    fun `with media on a picture and its question reach the model, and what it says comes back`() =
        runTest {
            val engine = engine(media = true)
            engine.initialize()
            assertTrue(runtime.loadedWithMedia)
            assertTrue(engine.projectorReady())
            runtime.model.pieces = listOf("A red ", "bicycle.")

            val heard = StringBuilder()
            val said = engine.describeMedia(jpeg, "What is this?") { heard.append(it) }.getOrThrow()

            assertEquals("A red bicycle.", said.text)
            assertEquals(app.m1k3.ai.domain.ai.MediaKind.IMAGE, said.kind)
            assertEquals("A red bicycle.", heard.toString())
            assertEquals(app.m1k3.ai.domain.ai.MediaKind.IMAGE, runtime.model.lastMediaKind)
            assertEquals("What is this?", runtime.model.lastMediaPrompt)
        }

    @Test
    fun `a sound is told from a picture by its first bytes, and anything else is refused`() =
        runTest {
            val engine = engine(media = true)
            engine.initialize()
            val wav = "RIFF".toByteArray() + ByteArray(4) + "WAVE".toByteArray() + ByteArray(32)
            assertEquals(app.m1k3.ai.domain.ai.MediaKind.AUDIO, engine.describeMedia(wav, "What is said?").getOrThrow().kind)
            assertTrue(engine.describeMedia("plain words".toByteArray(), "What is this?").isFailure)
        }

    @Test
    fun `a look wakes a slept brain like any other turn`() =
        runTest {
            val engine = engine(media = true)
            engine.initialize()
            engine.sleep()
            assertTrue(engine.describeMedia(jpeg, "What is this?").isSuccess)
            assertEquals(2, runtime.loadCalls)
        }

    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) + ByteArray(32)

    // From the pre-push review, 2026-12-07: the look's comment claimed an answer's ownership
    // rules and no test tried one; a stop came back as an error; and a WebP was read as sound.

    @Test
    fun `a stop pressed while a slept brain wakes for a look is a stopped look, not an error`() =
        runTest {
            val engine = engine(media = true)
            engine.initialize()
            engine.sleep()
            runtime.duringLoad = { engine.stopGeneration() }

            val result = engine.describeMedia(jpeg, "What is this?")

            assertTrue(result.exceptionOrNull() is app.m1k3.ai.assistant.ai.LookStopped)
            assertEquals(null, runtime.model.lastMedia)
        }

    @Test
    fun `a look stopped before it has said anything is a stopped look`() =
        runTest {
            val engine = engine(media = true)
            engine.initialize()
            runtime.model.pieces = emptyList()
            runtime.model.hold = CompletableDeferred()
            val looking = async { engine.describeMedia(jpeg, "What is this?") }
            runtime.model.started.await()

            engine.stopGeneration()
            runtime.model.hold?.complete(Unit)

            assertTrue(looking.await().exceptionOrNull() is app.m1k3.ai.assistant.ai.LookStopped)
            assertEquals(1, runtime.model.cancels)
        }

    @Test
    fun `a look that says nothing with no stop is still a failure`() =
        runTest {
            val engine = engine(media = true)
            engine.initialize()
            runtime.model.pieces = emptyList()

            val failure = engine.describeMedia(jpeg, "What is this?").exceptionOrNull()

            assertTrue(failure != null && failure !is app.m1k3.ai.assistant.ai.LookStopped)
        }

    @Test
    fun `release during a look stops it, and closes the model only once the look has ended`() =
        runTest {
            val engine = engine(media = true)
            engine.initialize()
            runtime.model.hold = CompletableDeferred()
            val looking = async { engine.describeMedia(jpeg, "What is this?") }
            runtime.model.started.await()

            engine.release()
            assertEquals(1, runtime.model.cancels)
            assertEquals(0, runtime.model.closes)

            runtime.model.hold?.complete(Unit)
            looking.await()
            assertEquals(listOf("answered", "closed"), runtime.model.events)
        }

    @Test
    fun `sleep waits for the look in flight`() =
        runTest {
            val engine = engine(io = StandardTestDispatcher(testScheduler), media = true)
            engine.initialize()
            runtime.model.hold = CompletableDeferred()
            val looking = async { engine.describeMedia(jpeg, "What is this?") }
            runCurrent()
            assertTrue(runtime.model.started.isCompleted, "the look should be in flight")

            val sleeping = async { engine.sleep() }
            runCurrent()
            assertEquals(0, runtime.model.closes, "sleep must not close a model a look is using")
            assertFalse(sleeping.isCompleted)

            runtime.model.hold?.complete(Unit)
            assertTrue(looking.await().isSuccess)
            assertTrue(sleeping.await())
            assertEquals(1, runtime.model.closes)
        }

    @Test
    fun `a WebP or an AVI is not a sound, though it starts as a WAV does`() {
        fun riff(form: String) = "RIFF".toByteArray() + ByteArray(4) + form.toByteArray() + ByteArray(32)
        assertEquals(app.m1k3.ai.domain.ai.MediaKind.AUDIO, LiteRtMediaKinds.of(riff("WAVE")))
        assertEquals(null, LiteRtMediaKinds.of(riff("WEBP")))
        assertEquals(null, LiteRtMediaKinds.of(riff("AVI ")))
        assertEquals(null, LiteRtMediaKinds.of("RIFF".toByteArray()))
    }

    @Test
    fun `an engine that never loaded neither sleeps nor wakes`() =
        runTest {
            val engine = engine()
            assertFalse(engine.sleep())
            assertTrue(engine.generateStreaming(rendered, GenerationConfig()) {}.isFailure)
            assertEquals(0, runtime.loadCalls)
        }

    @Test
    fun `a brain that slept and cannot load again says so plainly`() =
        runTest {
            val engine = engine()
            engine.initialize()
            engine.sleep()
            runtime.loadError = OutOfMemoryError("no room")

            val failure = engine.generateStreaming(rendered, GenerationConfig()) {}.exceptionOrNull()
            assertTrue(failure?.message.orEmpty().contains("couldn't load again"), failure?.message)
        }

    @Test
    fun `release after a sleep stays released`() =
        runTest {
            val engine = engine()
            engine.initialize()
            engine.sleep()
            engine.release()

            assertTrue(engine.generateStreaming(rendered, GenerationConfig()) {}.isFailure)
            assertEquals(1, runtime.loadCalls)
        }

    @Test
    fun `a release that lands while the model is loading frees what the load brings back`() =
        runTest {
            // A brain switch drops this engine; a model that finished loading afterwards had no owner.
            val engine = engine()
            runtime.duringLoad = { engine.release() }

            assertTrue(engine.initialize().isFailure)
            assertEquals(1, runtime.model.closes)
            assertTrue(engine.generateStreaming(rendered, GenerationConfig()) {}.isFailure)
        }

    // Pre-push review, 2026-12-07: the first version of this test passed with or without the
    // lock in sleep(), because under runTest the answer could finish before sleep was dispatched.
    // The engine runs on the test's own dispatcher here, so each step is taken in order.
    @Test
    fun `sleep waits for the answer in flight`() =
        runTest {
            val engine = engine(io = StandardTestDispatcher(testScheduler))
            engine.initialize()
            runtime.model.hold = CompletableDeferred()
            val answering = async { engine.generateStreaming(rendered, GenerationConfig()) {} }
            runCurrent()
            assertTrue(runtime.model.started.isCompleted, "the answer should be in flight")

            val sleeping = async { engine.sleep() }
            runCurrent()
            assertEquals(0, runtime.model.closes, "sleep must not close a model an answer is using")
            assertFalse(sleeping.isCompleted)

            runtime.model.hold?.complete(Unit)
            assertTrue(answering.await().isSuccess)
            assertTrue(sleeping.await())
            assertEquals(listOf("answered", "closed"), runtime.model.events)
        }

    @Test
    fun `a model is closed once, whichever of sleep and release takes it`() =
        runTest {
            val slept = engine()
            slept.initialize()
            slept.sleep()
            slept.release()
            assertEquals(1, runtime.model.closes)

            runtime.model.closes = 0
            val released = engine()
            released.initialize()
            released.release()
            assertFalse(released.sleep())
            assertEquals(1, runtime.model.closes)
        }

    @Test
    fun `a released engine can be loaded again, and the first model is closed once`() =
        runTest {
            val engine = engine(io = StandardTestDispatcher(testScheduler))
            engine.initialize()
            runtime.model.hold = CompletableDeferred()
            val answering = async { engine.generateStreaming(rendered, GenerationConfig()) {} }
            runCurrent()

            engine.release()
            runtime.model.hold?.complete(Unit)
            answering.await()
            assertEquals(1, runtime.model.closes)

            // Released is not the end of the engine: a retry loads it again.
            assertTrue(engine.initialize().isSuccess)
            assertEquals(2, runtime.loadCalls)
        }

    @Test
    fun `a second release while the first model's answer still runs closes the newer model at once`() =
        runTest {
            // Release, load again, release again, all while one answer is held: the handoff of the
            // first model must not be written over by the second (it would never be closed).
            val first = FakeLoadedModel()
            val second = FakeLoadedModel()
            runtime.models = ArrayDeque(listOf(first, second))
            val engine = engine(io = StandardTestDispatcher(testScheduler))
            engine.initialize()
            runCurrent()
            first.hold = CompletableDeferred()
            val answering = async { engine.generateStreaming(rendered, GenerationConfig()) {} }
            runCurrent()

            engine.release()
            val reloading = async { engine.initialize() }
            runCurrent()
            assertTrue(reloading.await().isSuccess)
            engine.release()
            assertEquals(1, second.closes)
            assertEquals(0, first.closes)

            first.hold?.complete(Unit)
            answering.await()
            assertEquals(1, first.closes)
        }

    @Test
    fun `release during an answer stops it, and closes the model only once the answer has ended`() =
        runTest {
            // The runtime closes its conversation when an answer ends; an engine closed under it
            // is a native use-after-close.
            val engine = engine()
            engine.initialize()
            runtime.model.hold = CompletableDeferred()
            val answering = async { engine.generateStreaming(rendered, GenerationConfig()) {} }
            runtime.model.started.await()

            engine.release()
            assertEquals(1, runtime.model.cancels)
            assertEquals(0, runtime.model.closes)

            runtime.model.hold?.complete(Unit)
            answering.await()
            assertEquals(listOf("answered", "closed"), runtime.model.events)
        }
}

private class FakeLiteRtRuntime : LiteRtRuntime {
    val model = FakeLoadedModel()

    /** When set, each load hands out the next of these, so a test can tell two loads apart. */
    var models: ArrayDeque<FakeLoadedModel>? = null
    var loadError: Throwable? = null
    var loadCalls = 0

    /** Runs in the middle of a load, so a test can act while one is in flight. */
    var duringLoad: (() -> Unit)? = null
    var lastContextTokens: Int? = null
    var loadedPath: String? = null
    var loadedBackend: LiteRtBackend? = null
    var loadedWithMedia = false

    override fun load(
        modelPath: String,
        backend: LiteRtBackend,
        cacheDir: String,
        maxContextTokens: Int,
        media: Boolean,
    ): LiteRtLoadedModel {
        loadCalls += 1
        loadError?.let { throw it }
        duringLoad?.invoke()
        loadedPath = modelPath
        loadedBackend = backend
        loadedWithMedia = media
        lastContextTokens = maxContextTokens
        return models?.removeFirst() ?: model
    }
}

private class FakeLoadedModel : LiteRtLoadedModel {
    var pieces: List<String> = listOf("ok")
    var benchmark: LiteRtBenchmark? = null
    var answerError: Throwable? = null
    var lastRequest: LiteRtRequest? = null
    var cancels = 0
    var closed = false
    var closes = 0

    /** When set, an answer waits here after it has started, so a test can act while it is in flight. */
    var hold: CompletableDeferred<Unit>? = null
    val started = CompletableDeferred<Unit>()
    val events = mutableListOf<String>()

    override suspend fun answer(
        request: LiteRtRequest,
        onText: (String) -> Unit,
    ): LiteRtBenchmark? {
        lastRequest = request
        answerError?.let { throw it }
        started.complete(Unit)
        hold?.await()
        pieces.forEach(onText)
        events += "answered"
        return benchmark
    }

    var lastMedia: ByteArray? = null
    var lastMediaKind: app.m1k3.ai.domain.ai.MediaKind? = null
    var lastMediaPrompt: String? = null

    override suspend fun describe(
        media: ByteArray,
        kind: app.m1k3.ai.domain.ai.MediaKind,
        prompt: String,
        maxTokens: Int,
        onText: (String) -> Unit,
    ): LiteRtBenchmark? {
        lastMedia = media
        lastMediaKind = kind
        lastMediaPrompt = prompt
        started.complete(Unit)
        hold?.await()
        pieces.forEach(onText)
        events += "answered"
        return benchmark
    }

    override fun cancel() {
        cancels += 1
    }

    override fun close() {
        closed = true
        closes += 1
        events += "closed"
    }
}
