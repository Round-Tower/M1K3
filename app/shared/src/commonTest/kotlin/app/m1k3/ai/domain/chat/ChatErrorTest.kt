package app.m1k3.ai.domain.chat

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/**
 * What a failure is called. The chat and the turn pipeline each kept a copy of this reading, and a third, wider one
 * sat here unused (it read "OOM" inside "room" as out of memory). One reading now, the one the app was running.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-16. Prior: none (new file).
 * Confidence: 0.85 (pure; the four readings are the two deleted copies', case for case).
 */
class ChatErrorTest {
    @Test
    fun `a failure is named from its message`() {
        assertIs<ChatError.OutOfMemory>(ChatError.fromException(RuntimeException("java.lang.OutOfMemoryError: heap")))
        assertIs<ChatError.Timeout>(ChatError.fromException(RuntimeException("Generation timeout after 60s")))
        assertIs<ChatError.ModelError>(ChatError.fromException(IllegalStateException("The model is not loaded")))
        assertIs<ChatError.Unknown>(ChatError.fromException(RuntimeException("disk full")))
    }

    @Test
    fun `the first reading that fits wins - memory, then time, then the model`() {
        assertIs<ChatError.OutOfMemory>(ChatError.fromException(RuntimeException("OutOfMemory while loading the model")))
        assertIs<ChatError.Timeout>(ChatError.fromException(RuntimeException("model timeout")))
    }

    @Test
    fun `a failure that says nothing is unknown, and says so`() {
        val error = ChatError.fromException(RuntimeException())
        assertIs<ChatError.Unknown>(error)
        assertEquals("Unknown error", error.message)
    }

    @Test
    fun `a word that only holds the letters is not the failure`() {
        // "room" holds "oom"; "preloaded" holds "load". Neither is a memory or a start-up failure.
        assertIs<ChatError.Unknown>(ChatError.fromException(RuntimeException("There is no room left")))
        assertIs<ChatError.Unknown>(ChatError.fromException(RuntimeException("preloaded data was stale")))
    }

    // The chat wraps an Error before asking. Unwrapped, the same failure has no name in its message.
    @Test
    fun `an error is named by its message, so the chat's wrap is what names an out-of-memory`() {
        val oom = OutOfMemoryError("Failed to allocate a 64 byte allocation")
        assertIs<ChatError.Unknown>(ChatError.fromException(oom))
        assertIs<ChatError.OutOfMemory>(ChatError.fromException(RuntimeException(oom)))
    }
}
