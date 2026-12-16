package app.m1k3.ai.assistant.embedding

import android.content.Context
import app.m1k3.ai.assistant.ai.download.HttpModelDownloadManager
import app.m1k3.ai.assistant.ai.ma.MaBridge
import app.m1k3.ai.domain.embedding.EmbeddingModelSpec
import co.touchlab.kermit.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * MaEmbeddingEngine — EmbeddingGemma-300m through the Ma / llama.cpp bridge.
 *
 * Replaces MiniLmEmbeddingEngine (deleted 2026-12-16), whose ONNX model was never bundled in
 * `assets/` — so on-device RAG was silently dead (every query degraded to
 * keyword LIKE). This engine runs Google's EmbeddingGemma as GGUF through the
 * SAME native engine and tokenizer the chat brains use: one runtime, one
 * tokenizer, real 768-dim retrieval.
 *
 * ## Model file
 * The GGUF (~318MB Q8_0) is downloaded on first load via the shared
 * [HttpModelDownloadManager] (single-flight, resume, integrity — the same path
 * the brains use) into `filesDir/models`. **[loadModel] never fetches it**: with no file it
 * fails with [EmbedderNotHere], and notes are found by their exact words until the person says yes
 * to the file (NotesSearchStore is the only thing that fetches it). Until 2026-12-11 a load fetched
 * the file itself, at every launch, with nothing shown (Kev: "downloads should be handled via the
 * user accepting them").
 *
 * Review: Kev + claude-fable-5.2, 2026-12-11 — the paragraph above. Prior: Unknown (the file is
 * older and unsigned; this note covers that one change). Confidence 0.8.
 *
 * ## Threading
 * One native context, not thread-safe per handle — [embed] serializes on a
 * [Mutex]. All native work is off the main thread (Dispatchers.IO).
 *
 * ## Vectors
 * The native side already L2-normalizes (cosine-ready), so [embed] returns the
 * vector verbatim — no second normalize pass.
 */
/** The embedder's file is not on this phone. Not an error to show: the person has not said yes to it (yet). */
class EmbedderNotHere : IllegalStateException("The notes model is not on this phone.")

class MaEmbeddingEngine(
    private val context: Context,
    private val downloadManager: HttpModelDownloadManager,
) : EmbeddingEngine {
    private val logger = Logger.withTag(TAG)
    private val mutex = Mutex()

    private var handle: Long = 0L

    override val modelName: String = EmbeddingModelSpec.MODEL_ID
    override val embeddingDimensions: Int = EmbeddingModelSpec.DIMENSIONS
    override val maxTokens: Int = EmbeddingModelSpec.CONTEXT_TOKENS

    override var isLoaded: Boolean = false
        private set

    override suspend fun loadModel(): Result<Unit> =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                if (isLoaded && handle != 0L) return@withContext Result.success(Unit)

                val path =
                    downloadManager.localPath(
                        EmbeddingModelSpec.FILENAME,
                        EmbeddingModelSpec.MIN_FILE_SIZE_MB,
                    ) ?: return@withContext Result.failure(EmbedderNotHere())

                val nativeLibDir = context.applicationInfo.nativeLibraryDir ?: ""
                logger.i { "Loading EmbeddingGemma: $path" }
                val h =
                    MaBridge.initEmbedding(
                        modelPath = path,
                        nCtx = EmbeddingModelSpec.CONTEXT_TOKENS,
                        nativeLibraryDir = nativeLibDir,
                        preferredCpuVariant = "",
                    )
                if (h == 0L) {
                    isLoaded = false
                    return@withContext Result.failure(
                        RuntimeException("EmbeddingGemma failed to load (file may be corrupt or incompatible)."),
                    )
                }
                handle = h
                isLoaded = true
                logger.i { "EmbeddingGemma loaded (dims=$embeddingDimensions, ctx=$maxTokens)" }
                Result.success(Unit)
            }
        }

    override suspend fun unloadModel() {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                if (handle != 0L) MaBridge.release(handle)
                handle = 0L
                isLoaded = false
                logger.i { "EmbeddingGemma unloaded" }
            }
        }
    }

    override suspend fun embed(
        text: String,
        taskType: EmbeddingTaskType,
    ): Result<FloatArray> =
        withContext(Dispatchers.IO) {
            if (!isLoaded || handle == 0L) {
                return@withContext Result.failure(IllegalStateException("Model not loaded. Call loadModel() first."))
            }
            if (text.isBlank()) {
                return@withContext Result.failure(IllegalArgumentException("Text cannot be blank"))
            }
            val prompt = EmbeddingModelSpec.renderPrompt(text, taskType)
            mutex.withLock {
                val vec = MaBridge.embed(handle, prompt)
                if (vec == null || vec.isEmpty()) {
                    Result.failure(RuntimeException("Embedding failed (native returned no vector)."))
                } else {
                    Result.success(vec)
                }
            }
        }

    override suspend fun embedBatch(
        texts: List<String>,
        taskType: EmbeddingTaskType,
    ): Result<List<FloatArray>> =
        withContext(Dispatchers.IO) {
            if (texts.isEmpty()) {
                return@withContext Result.failure(IllegalArgumentException("Text list cannot be empty"))
            }
            val out = ArrayList<FloatArray>(texts.size)
            for ((i, t) in texts.withIndex()) {
                val r = embed(t, taskType)
                r
                    .getOrElse { return@withContext Result.failure(it) }
                    .let(out::add)
            }
            Result.success(out)
        }

    companion object {
        private const val TAG = "MaEmbeddingEngine"
    }
}
