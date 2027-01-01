package app.m1k3.ai.assistant.embedding

import app.m1k3.ai.assistant.utils.Logger
import app.m1k3.ai.domain.embedding.EmbeddingModelSpec
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.EmbeddingEngineConfig
import com.google.ai.edge.litertlm.EmbeddingOptions
import com.google.ai.edge.litertlm.InputData
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import com.google.ai.edge.litertlm.EmbeddingEngine as LiteRtEmbedder

private val logger = Logger.withTag("LiteRtEmbeddingEngine")

/**
 * EmbeddingGemma 2 on LiteRT-LM, the runtime Big already runs on. CPU only: it is asked for a note or a question at a
 * time, and the GPU is the brain's.
 *
 * Loading never fetches: with no file it fails with [EmbedderNotHere], as MaEmbeddingEngine does.
 *
 * Signed: Kev + claude-opus-5-6, 2026-12-31
 * Prior: none (new file); its shape is MaEmbeddingEngine's.
 * Context: Kev: "Does android have an embedding model yet? GemmaEmbed 2 is the obvious choice".
 * Confidence: 0.7: the runtime is Google's and new to this app.
 */
class LiteRtEmbeddingEngine(
    override val modelName: String,
    /** The whole file on this phone, or null. */
    private val file: () -> File?,
    /** Where the runtime keeps what it works out at the first load. */
    private val cacheDir: File,
    override val embeddingDimensions: Int = EmbeddingModelSpec.DIMENSIONS,
    override val maxTokens: Int = EmbeddingModelSpec.CONTEXT_TOKENS,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : EmbeddingEngine {
    private val mutex = Mutex()
    private var engine: LiteRtEmbedder? = null

    override val isLoaded: Boolean get() = engine != null

    override suspend fun loadModel(): Result<Unit> =
        withContext(io) {
            mutex.withLock {
                if (engine != null) return@withLock Result.success(Unit)
                val model = file() ?: return@withLock Result.failure(EmbedderNotHere())
                cacheDir.mkdirs()
                val opening =
                    LiteRtEmbedder(
                        EmbeddingEngineConfig(
                            modelPath = model.absolutePath,
                            backend = Backend.CPU(),
                            cacheDir = cacheDir.absolutePath,
                            maxInputLength = maxTokens,
                        ),
                    )
                try {
                    opening.initialize()
                    engine = opening
                    logger.i { "$modelName loaded (dims=$embeddingDimensions, ctx=$maxTokens)" }
                    Result.success(Unit)
                } catch (e: Exception) {
                    runCatching { opening.close() }
                    Result.failure(RuntimeException("$modelName failed to load.", e))
                }
            }
        }

    override suspend fun unloadModel() {
        withContext(io) {
            mutex.withLock {
                engine?.close()
                engine = null
            }
        }
    }

    override suspend fun embed(
        text: String,
        taskType: EmbeddingTaskType,
    ): Result<FloatArray> =
        withContext(io) {
            if (text.isBlank()) return@withContext Result.failure(IllegalArgumentException("Text cannot be blank"))
            mutex.withLock {
                val live = engine ?: return@withLock Result.failure(IllegalStateException("Model not loaded. Call loadModel() first."))
                try {
                    val input = listOf(InputData.Text(EmbeddingModelSpec.renderPrompt(text, taskType)))
                    val vector = live.computeEmbedding(input, EmbeddingOptions(normalize = true, outputSize = embeddingDimensions)).embedding
                    if (vector.size == embeddingDimensions && vector.all { it.isFinite() }) {
                        Result.success(vector)
                    } else {
                        Result.failure(RuntimeException("Embedding failed (${vector.size} numbers, or not numbers)."))
                    }
                } catch (e: Exception) {
                    Result.failure(e)
                }
            }
        }

    override suspend fun embedBatch(
        texts: List<String>,
        taskType: EmbeddingTaskType,
    ): Result<List<FloatArray>> {
        if (texts.isEmpty()) return Result.failure(IllegalArgumentException("Text list cannot be empty"))
        return Result.success(texts.map { text -> embed(text, taskType).getOrElse { return Result.failure(it) } })
    }
}
