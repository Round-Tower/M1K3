package app.m1k3.ai.assistant.embedding

import android.content.Context
import co.touchlab.kermit.Logger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Android implementation of EmbeddingEngineManager
 *
 * **Application-layer lifecycle manager** for embedding engines.
 * For domain-layer contracts, see `domain.repositories.EmbeddingRepository`.
 *
 * Wraps EmbeddingModelManager with proper lifecycle and state management.
 *
 * Thread Safety:
 * - Uses Mutex for initialization locking
 * - @Volatile for status visibility across threads
 * - All suspend functions run on Dispatchers.IO
 *
 * Performance:
 * - Caches engine after first load (singleton pattern)
 * - Model load time: 2-5 seconds (ONNX Runtime initialization)
 * - Memory footprint: ~18MB (MiniLM-L6) or ~180MB (Gemma)
 *
 * Usage:
 * ```kotlin
 * val manager = EmbeddingEngineManagerImpl.getInstance(context)
 *
 * // Initialize async
 * scope.launch {
 *     manager.initialize().onSuccess { engine ->
 *         println("Loaded: ${engine.modelName}")
 *     }
 * }
 * ```
 */
class EmbeddingEngineManagerImpl(
    private val context: Context,
    /**
     * Shared engine instance — same object injected into SemanticRetrievalService via Koin.
     * When initialize() calls loadModel() on this engine, all holders see it become loaded.
     * Pass null to create a fresh engine (legacy/test path).
     */
    private val sharedEngine: EmbeddingEngine? = null
) : EmbeddingEngineManager {

    companion object {
        private const val TAG = "EmbeddingEngineManager"
        private val logger = Logger.withTag(TAG)

        @Volatile
        private var INSTANCE: EmbeddingEngineManagerImpl? = null

        /**
         * Get singleton instance (application-scoped)
         */
        fun getInstance(context: Context): EmbeddingEngineManagerImpl {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: EmbeddingEngineManagerImpl(context.applicationContext).also {
                    INSTANCE = it
                }
            }
        }
    }

    private val modelManager = EmbeddingModelManager(context)
    private val initMutex = Mutex()

    @Volatile
    private var cachedEngine: EmbeddingEngine? = null

    @Volatile
    private var currentStatus = EmbeddingLoadStatus(LoadState.IDLE)

    /**
     * Initialize embedding engine with thread-safe singleton pattern.
     *
     * Flow:
     * 1. Check if already loaded (fast path)
     * 2. Acquire mutex lock
     * 3. Double-check loading (another coroutine may have loaded)
     * 4. Load model on IO dispatcher
     * 5. Cache engine and update status
     * 6. Release lock
     *
     * @return Result<EmbeddingEngine> with loaded engine or error
     */
    override suspend fun initialize(): Result<EmbeddingEngine> = withContext(Dispatchers.IO) {
        // Fast path: already loaded
        cachedEngine?.let {
            if (it.isLoaded) {
                return@withContext Result.success(it)
            }
        }

        // Slow path: acquire lock and load
        initMutex.withLock {
            // Double-check: another coroutine may have loaded while we waited
            cachedEngine?.let {
                if (it.isLoaded) {
                    return@withContext Result.success(it)
                }
            }

            try {
                currentStatus = EmbeddingLoadStatus(LoadState.LOADING)
                logger.i { "Initializing embedding engine" }

                val startTime = System.currentTimeMillis()

                // Use shared engine (same instance as Koin singleton) or create one
                val engine = sharedEngine ?: modelManager.getEmbeddingEngine()

                // Load ONNX model (this is the slow part: 2-5 seconds)
                val loadResult = engine.loadModel()

                if (loadResult.isSuccess) {
                    val loadTime = System.currentTimeMillis() - startTime

                    cachedEngine = engine
                    currentStatus = EmbeddingLoadStatus(
                        state = LoadState.READY,
                        loadTimeMs = loadTime,
                        modelName = engine.modelName,
                        dimensions = engine.embeddingDimensions
                    )

                    logger.i { "Loaded ${engine.modelName} in ${loadTime}ms (${engine.embeddingDimensions}-dim)" }
                    Result.success(engine)
                } else {
                    val error = loadResult.exceptionOrNull()?.message ?: "Unknown error"
                    currentStatus = EmbeddingLoadStatus(
                        state = LoadState.ERROR,
                        error = error
                    )

                    logger.e { "Failed to load embedding model: $error" }
                    Result.failure(loadResult.exceptionOrNull() ?: Exception(error))
                }
            } catch (e: Exception) {
                currentStatus = EmbeddingLoadStatus(
                    state = LoadState.ERROR,
                    error = e.message ?: "Initialization failed"
                )

                logger.e(e) { "Embedding engine failed to initialize" }
                e.printStackTrace()
                Result.failure(e)
            }
        }
    }

    /**
     * Get cached embedding engine (null if not initialized).
     *
     * Thread-safe: uses @Volatile for visibility.
     *
     * @return EmbeddingEngine if loaded, null otherwise
     */
    override fun getEngine(): EmbeddingEngine? = cachedEngine

    /**
     * Get current loading status.
     *
     * Thread-safe: uses @Volatile for visibility.
     *
     * @return EmbeddingLoadStatus with state and timing
     */
    override fun getStatus(): EmbeddingLoadStatus = currentStatus

    /**
     * Release embedding engine resources.
     *
     * Unloads ONNX model and frees memory.
     * Thread-safe: uses mutex lock.
     */
    override suspend fun release(): Unit = withContext(Dispatchers.IO) {
        initMutex.withLock {
            cachedEngine?.let { engine ->
                logger.i { "Releasing ${engine.modelName}" }
                engine.unloadModel()
                cachedEngine = null
                currentStatus = EmbeddingLoadStatus(LoadState.IDLE)
                logger.i { "Resources released" }
            }
        }
    }

    /**
     * Check if engine is ready to use.
     *
     * @return true if engine is loaded and ready
     */
    override fun isReady(): Boolean {
        return cachedEngine?.isLoaded == true &&
                currentStatus.state == LoadState.READY
    }
}
