package app.m1k3.ai.assistant.ai.litert

import app.m1k3.ai.assistant.ai.BaseLlmEngine
import app.m1k3.ai.assistant.ai.GenerationResult
import app.m1k3.ai.assistant.ai.NoModelAvailableException
import app.m1k3.ai.domain.ai.GemmaPromptSplit
import app.m1k3.ai.domain.ai.GenerationConfig
import app.m1k3.ai.domain.ai.InferenceTuning
import app.m1k3.ai.domain.ai.LlmModel
import app.m1k3.ai.domain.ai.ThinkingPolicy
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

private val logger = Logger.withTag("LiteRtLmEngine")

/**
 * A second way to run a brain: Google's LiteRT-LM reading a `.litertlm` file,
 * beside [app.m1k3.ai.assistant.ai.LlamaCppEngine] reading GGUF. An AUDITION
 * (docs/adr/0008-litert-lm-second-engine.md): it runs only for
 * [LlmModel.Gemma4_E2B_LiteRt], which no picker offers.
 *
 * It is not [app.m1k3.ai.assistant.ai.NativeChatCapable]: tool turns take the
 * prompt-engineered path, as they do for Gemini Nano. The one rendered prompt
 * is taken apart by [GemmaPromptSplit] so the persona reaches the model once,
 * through LiteRT-LM's own template.
 *
 * The backend is fixed when the engine is built and there is NO fallback: a
 * GPU load that fails is a failure. A quiet switch to the CPU would put CPU
 * numbers under a GPU label.
 *
 * Everything that touches the library is behind [LiteRtRuntime], so this
 * class is tested with a fake.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.6. The logic is
 * tested; the library calls behind the seam are checked only by running them
 * on a phone. Prior: none (new file).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-04 (later) — first run on the
 * Pixel 9a: the model loaded on CPU in 6.8 s, then every turn threw, because
 * the chat's "engine decides" token cap is 0 and LiteRT-LM refuses 0. The cap
 * and the context size now come from [InferenceTuning], the same numbers
 * llama.cpp runs under. Confidence 0.6.
 */
class LiteRtLmEngine(
    private val model: LlmModel,
    private val modelsDir: File,
    private val cacheDir: File,
    /** The same device-and-model tuning llama.cpp gets: its context size and reply cap, so the two compare. */
    private val tuning: InferenceTuning,
    private val runtime: LiteRtRuntime = GoogleLiteRtRuntime,
    private val backend: LiteRtBackend = LiteRtBackendOverride.preferred ?: LiteRtBackend.CPU,
    private val overrideModelPath: String? = null,
) : BaseLlmEngine {
    private val loadMutex = Mutex()

    @Volatile
    private var loaded: LiteRtLoadedModel? = null

    /** What the runtime measured on the last answer, if it measures. */
    @Volatile
    var lastBenchmark: LiteRtBenchmark? = null
        private set

    override suspend fun initialize(): Result<Unit> =
        withContext(Dispatchers.IO) {
            loadMutex.withLock {
                if (loaded != null) return@withLock Result.success(Unit)
                val file = overrideModelPath?.let(::File)?.takeIf { it.exists() } ?: File(modelsDir, model.filename)
                if (!file.exists() || file.length() == 0L) {
                    return@withLock Result.failure(NoModelAvailableException(model = model, cause = null))
                }
                try {
                    val started = System.currentTimeMillis()
                    loaded = runtime.load(file.absolutePath, backend, cacheDir.absolutePath, tuning.nCtx)
                    logger.i { "loaded ${model.id} on $backend in ${System.currentTimeMillis() - started} ms" }
                    Result.success(Unit)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    logger.e(e) { "load failed on $backend" }
                    Result.failure(e)
                }
            }
        }

    override suspend fun generate(
        prompt: String,
        config: GenerationConfig,
    ): Result<GenerationResult> {
        val text = StringBuilder()
        val started = System.currentTimeMillis()
        return generateStreaming(prompt, config) { text.append(it) }.map {
            val elapsed = System.currentTimeMillis() - started
            val tokens = lastBenchmark?.decodeTokens?.takeIf { it > 0 } ?: (text.length / CHARS_PER_TOKEN)
            GenerationResult(
                text = text.toString(),
                tokensGenerated = tokens,
                inferenceTimeMs = elapsed,
                tokensPerSecond = if (elapsed > 0) tokens * 1000f / elapsed else 0f,
            )
        }
    }

    override suspend fun generateStreaming(
        prompt: String,
        config: GenerationConfig,
        onToken: (String) -> Unit,
    ): Result<Unit> {
        val model = loaded ?: return Result.failure(IllegalStateException("LiteRT-LM engine is not loaded"))
        val request = LiteRtRequest.from(prompt, config, defaultMaxTokens = getOptimalMaxTokens(), thinking = ThinkingPolicy.enabled(this.model))
        if (request.split.message.isBlank()) {
            return Result.failure(IllegalArgumentException("the prompt has no user turn to answer"))
        }
        return withContext(Dispatchers.IO) {
            try {
                lastBenchmark = model.answer(request, onToken)
                lastBenchmark?.let { logger.i { "$backend $it" } }
                Result.success(Unit)
            } catch (e: CancellationException) {
                model.cancel()
                throw e
            } catch (e: Throwable) {
                logger.e(e) { "answer failed" }
                Result.failure(e)
            }
        }
    }

    override fun stopGeneration() {
        loaded?.cancel()
    }

    override fun getOptimalMaxTokens(): Int = tuning.maxTokens

    override fun release() {
        val model = loaded ?: return
        loaded = null
        runCatching { model.close() }.onFailure { logger.w(it) { "close threw" } }
    }

    private companion object {
        const val CHARS_PER_TOKEN = 4
    }
}

/** Where LiteRT-LM runs the model. */
enum class LiteRtBackend { CPU, GPU }

/**
 * The backend the next [LiteRtLmEngine] is built on. Set by the eval harness
 * before the engine exists (the same pattern as `CpuVariantOverride`); null
 * means CPU.
 */
object LiteRtBackendOverride {
    @Volatile
    var preferred: LiteRtBackend? = null

    fun parse(value: String?): LiteRtBackend? = LiteRtBackend.entries.firstOrNull { it.name.equals(value?.trim(), ignoreCase = true) }
}

/** One answer's worth of work for the runtime. */
data class LiteRtRequest(
    val split: GemmaPromptSplit.Split,
    val temperature: Float,
    val topP: Float,
    val topK: Int,
    val repetitionPenalty: Float?,
    val maxOutputTokens: Int,
    val thinking: Boolean,
) {
    companion object {
        fun from(
            prompt: String,
            config: GenerationConfig,
            defaultMaxTokens: Int,
            thinking: Boolean,
        ) = LiteRtRequest(
            split = GemmaPromptSplit.split(prompt),
            temperature = config.temperature ?: 1.0f,
            topP = config.topP ?: 0.95f,
            topK = config.topK ?: 64,
            repetitionPenalty = config.repetitionPenalty,
            // 0 is the chat's "engine decides" (GenerationConfigBuilder); LiteRT-LM throws on it.
            maxOutputTokens = config.maxTokens?.takeIf { it > 0 } ?: defaultMaxTokens,
            thinking = thinking,
        )
    }
}

/** What LiteRT-LM measured on an answer, in its own token counts. */
data class LiteRtBenchmark(
    val timeToFirstTokenSeconds: Double,
    val prefillTokens: Int,
    val decodeTokens: Int,
    val prefillTokensPerSecond: Double,
    val decodeTokensPerSecond: Double,
)

/** The library, as much of it as the engine needs. */
interface LiteRtRuntime {
    /** Loads a model. Throws when the file or the backend will not load. */
    fun load(
        modelPath: String,
        backend: LiteRtBackend,
        cacheDir: String,
        maxContextTokens: Int,
    ): LiteRtLoadedModel
}

interface LiteRtLoadedModel : AutoCloseable {
    /** Streams the answer through [onText] and returns when it is whole. */
    suspend fun answer(
        request: LiteRtRequest,
        onText: (String) -> Unit,
    ): LiteRtBenchmark?

    /** Stops an answer in flight; what has streamed so far stands. */
    fun cancel()
}
