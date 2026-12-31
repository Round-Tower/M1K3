package app.m1k3.ai.assistant.mocks

import app.m1k3.ai.assistant.ai.BaseLlmEngine
import app.m1k3.ai.domain.ai.GenerationConfig
import app.m1k3.ai.assistant.ai.GenerationResult

/**
 * Mock implementation of BaseLlmEngine for testing.
 *
 * Provides predictable AI responses without requiring
 * actual ONNX runtime or model files.
 *
 * **Usage:**
 * ```kotlin
 * val mockEngine = MockBaseLlmEngine()
 *
 * // Configure response
 * mockEngine.setResponse("Hello! How can I help?")
 *
 * // Or configure streaming tokens
 * mockEngine.setStreamingTokens(listOf("Hello", "world", "!"))
 *
 * // Or simulate error
 * mockEngine.setError(RuntimeException("Model crashed"))
 * ```
 */
class MockBaseLlmEngine : BaseLlmEngine {
    // Configurable responses
    private var responseText: String = "Mock response"
    private var streamingTokens: List<String> = listOf("Mock", "response")
    private var optimalMaxTokens: Int = 256

    // Configurable behavior
    private var initializeResult: Result<Unit> = Result.success(Unit)
    private var generateResult: Result<GenerationResult>? = null
    private var streamingResult: Result<Unit>? = null

    // Tracking
    var initializeCallCount = 0
        private set
    var generateCallCount = 0
        private set
    var streamingCallCount = 0
        private set
    var releaseCallCount = 0
        private set
    var lastPrompt: String? = null
        private set
    var lastConfig: GenerationConfig? = null
        private set

    // ===== Configuration Methods =====

    /**
     * Set the response text for generate() and streaming tokens.
     */
    fun setResponse(text: String) {
        responseText = text
        streamingTokens = text.split(" ")
    }

    /** What a one-off generate returns (a follow-up), leaving the streamed answer as it is. */
    fun setGenerateText(text: String) {
        responseText = text
    }

    /**
     * Set specific streaming tokens.
     */
    fun setStreamingTokens(tokens: List<String>) {
        streamingTokens = tokens
        responseText = tokens.joinToString(" ")
    }

    /**
     * Set initialize() to fail with error.
     */
    fun setInitializeError(error: Exception) {
        initializeResult = Result.failure(error)
    }

    /**
     * Set generate() to fail with error.
     */
    fun setGenerateError(error: Exception) {
        generateResult = Result.failure(error)
    }

    /**
     * Set generateStreaming() to fail with error.
     */
    fun setStreamingError(error: Exception) {
        streamingResult = Result.failure(error)
    }

    /**
     * Set optimal max tokens.
     */
    fun setOptimalMaxTokens(tokens: Int) {
        optimalMaxTokens = tokens
    }

    /**
     * Reset all state.
     */
    fun reset() {
        responseText = "Mock response"
        streamingTokens = listOf("Mock", "response")
        optimalMaxTokens = 256
        initializeResult = Result.success(Unit)
        generateResult = null
        streamingResult = null
        initializeCallCount = 0
        generateCallCount = 0
        streamingCallCount = 0
        releaseCallCount = 0
        lastPrompt = null
        lastConfig = null
    }

    // ===== BaseLlmEngine Implementation =====

    /** How long a stream stays in flight after its first token, deaf to a cancel. */
    var streamingHoldMs: Long = 0

    var stopCount = 0

    override fun stopGeneration() {
        stopCount++
    }

    /** How long a load takes, so a swap can land in the middle of one. */
    var initializeDelayMs: Long = 0

    /** True while [initialize] runs. */
    private var loading = false

    /** A [release] that came while the model was still loading: on a real engine, a leaked or freed-under model. */
    var releasedWhileLoading = false
        private set

    /** A [release] that came while a one-off generate was running. */
    var releasedWhileGenerating = false
        private set

    /** As the app's llama.cpp brains are; a test of a LiteRT-shaped engine says false. */
    override var keepsPromptPrefix: Boolean = true

    override suspend fun initialize(): Result<Unit> {
        initializeCallCount++
        loading = true
        try {
            if (initializeDelayMs > 0) kotlinx.coroutines.delay(initializeDelayMs)
        } finally {
            loading = false
        }
        return initializeResult
    }

    /** How long a one-off generate takes (a follow-up being written), so a cancel can be seen. */
    var generateDelayMs: Long = 0

    /** Thrown by a one-off generate, past its Result. */
    var generateThrows: Exception? = null

    /** The token count a one-off generate reports; null counts its words. */
    var generateTokens: Int? = null

    /** How long a cancelled generate takes to leave, as a native one does. */
    var unwindMs: Long = 0

    /** Generates running now: a cancelled one leaves through its finally. */
    var generatesRunning = 0

    override suspend fun generate(prompt: String, config: GenerationConfig): Result<GenerationResult> {
        generateCallCount++
        lastPrompt = prompt
        lastConfig = config
        if (generateDelayMs > 0) {
            generatesRunning++
            try {
                kotlinx.coroutines.delay(generateDelayMs)
            } finally {
                if (unwindMs > 0) kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { kotlinx.coroutines.delay(unwindMs) }
                generatesRunning--
            }
        }

        generateThrows?.let { throw it }
        // Return error if configured
        generateResult?.let { return it }

        // Return successful result
        return Result.success(
            GenerationResult(
                text = responseText,
                tokensGenerated = generateTokens ?: responseText.split(" ").size,
                inferenceTimeMs = 100,
                tokensPerSecond = 10f
            )
        )
    }

    override suspend fun generateStreaming(
        prompt: String,
        config: GenerationConfig,
        onToken: (String) -> Unit
    ): Result<Unit> {
        streamingCallCount++
        lastPrompt = prompt
        lastConfig = config

        // Return error if configured
        streamingResult?.let { return it }

        // Stream tokens
        streamingTokens.forEachIndexed { index, token ->
            onToken(token)
            if (index == 0 && streamingHoldMs > 0) {
                // As a native engine: a cancel does not reach it, and it can still call back once it moves on.
                generatesRunning++
                try {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) { kotlinx.coroutines.delay(streamingHoldMs) }
                } finally {
                    generatesRunning--
                }
            }
        }

        return Result.success(Unit)
    }

    override fun getOptimalMaxTokens(): Int = optimalMaxTokens

    /** Times [sleep] was asked (the brain's idle window, M1K3 Home). */
    var sleepCallCount = 0

    /** What [sleep] answers: false is a brain that would not sleep (a turn was running). */
    var sleeps = true

    /** Whether the model is in memory: false is a brain whose wake failed. */
    var loadedNow = true

    override val isLoaded: Boolean get() = loadedNow

    override suspend fun sleep(): Boolean {
        sleepCallCount++
        return sleeps
    }

    override fun release() {
        releaseCallCount++
        if (loading) releasedWhileLoading = true
        if (generatesRunning > 0) releasedWhileGenerating = true
    }

    companion object {
        /**
         * Create mock with a simple greeting response.
         */
        fun withGreeting() = MockBaseLlmEngine().apply {
            setResponse("Hello! How can I help you today?")
        }

        /**
         * Create mock with a science explanation.
         */
        fun withScienceResponse() = MockBaseLlmEngine().apply {
            setResponse("Photosynthesis is the process by which plants convert sunlight into energy.")
        }

        /**
         * Create mock that fails on streaming.
         */
        fun withStreamingError() = MockBaseLlmEngine().apply {
            setStreamingError(RuntimeException("Model inference failed"))
        }
    }
}
