package app.m1k3.ai.domain.chat

/**
 * ChatError - Domain error types for chat generation.
 *
 * Represents error conditions that can occur during AI chat generation.
 * Maps low-level exceptions to domain-level error categories.
 *
 * Domain entity - Pure Kotlin, no platform dependencies.
 *
 * Note: UI-specific formatting (toUserMessage, toEmoji) should be
 * implemented as extension functions in the presentation layer.
 */
sealed class ChatError {
    /** Raw error message from underlying system */
    abstract val message: String

    /** Memory error (OOM during generation) */
    data class OutOfMemory(override val message: String) : ChatError()

    /** Generation timeout */
    data class Timeout(override val message: String) : ChatError()

    /** Model loading or inference error */
    data class ModelError(override val message: String) : ChatError()

    /** Engine initialization error */
    data class EngineInitError(override val message: String) : ChatError()

    /** Unknown/unexpected error */
    data class Unknown(override val message: String) : ChatError()

    /**
     * Something the person should know that is not a failure to answer: the app did something
     * they did not ask for (Big went back to llama.cpp) and says so. Shown as its own words.
     * Signed: Kev + claude-fable-5.2, 2026-12-07. Prior: Unknown. Confidence 0.75.
     */
    data class Notice(override val message: String) : ChatError()

    /**
     * Whether this error is recoverable (user can retry).
     */
    val isRecoverable: Boolean
        get() = when (this) {
            is Timeout -> true
            is OutOfMemory -> true  // Can retry after freeing memory
            is ModelError -> false
            is EngineInitError -> false
            is Unknown -> false
            is Notice -> false
        }

    /**
     * Error category for analytics/logging.
     */
    val category: String
        get() = when (this) {
            is OutOfMemory -> "memory"
            is Timeout -> "timeout"
            is ModelError -> "model"
            is EngineInitError -> "init"
            is Unknown -> "unknown"
            is Notice -> "notice"
        }

    companion object {
        /**
         * What a failure is called, read from its message: memory first, then time, then the model. The one
         * reading: the chat and the turn pipeline each kept a copy until 2026-12-16 ([ChatErrorTest]).
         *
         * It reads the message only, not the type. An `OutOfMemoryError` whose message is "Failed to allocate"
         * is Unknown here; the chat wraps a failure that is not an Exception (`RuntimeException(e)`, whose message
         * leads with the class name) before asking, and that wrap is why it reads as memory there. Keep the wrap.
         */
        fun fromException(e: Throwable): ChatError {
            val message = e.message ?: "Unknown error"
            return when {
                message.contains("OutOfMemory", ignoreCase = true) -> OutOfMemory(message)
                message.contains("timeout", ignoreCase = true) -> Timeout(message)
                message.contains("model", ignoreCase = true) -> ModelError(message)
                else -> Unknown(message)
            }
        }
    }
}
