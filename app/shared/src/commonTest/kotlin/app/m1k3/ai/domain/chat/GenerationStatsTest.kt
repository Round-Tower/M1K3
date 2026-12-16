package app.m1k3.ai.domain.chat

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * A turn's numbers, worked out in one place. The turn pipeline and the chat each did this sum themselves
 * (three copies) until 2026-12-16.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-16. Prior: none (new file).
 * Confidence: 0.9 (pure).
 */
class GenerationStatsTest {
    @Test
    fun `speed is tokens over seconds`() {
        val stats = GenerationStats.of(tokenCount = 50, durationMs = 2_000)
        assertEquals(25f, stats.tokensPerSecond)
        assertEquals(50, stats.tokenCount)
        assertEquals(2_000L, stats.durationMs)
    }

    @Test
    fun `a turn that took no time has no speed, not a division by zero`() {
        assertEquals(0f, GenerationStats.of(tokenCount = 12, durationMs = 0).tokensPerSecond)
        assertEquals(0f, GenerationStats.of(tokenCount = 0, durationMs = 0).tokensPerSecond)
    }

    @Test
    fun `what the notes brought rides along from the context`() {
        val context = EnrichedContext(
                context = "",
                intentCategory = "general",
                ragInfo = "2 notes",
                ragSources = "a.md",
                ragConfidence = 0.8,
                hasRagContext = true,
                hasMemoryContext = false,
            )
        val stats = GenerationStats.of(tokenCount = 10, durationMs = 1_000, context = context)
        assertEquals("2 notes", stats.ragInfo)
        assertEquals("a.md", stats.ragSources)
        assertEquals(0.8, stats.ragConfidence)
    }

    @Test
    fun `with no context there is nothing from the notes`() {
        val stats = GenerationStats.of(tokenCount = 10, durationMs = 1_000)
        assertNull(stats.ragInfo)
        assertNull(stats.ragSources)
        assertNull(stats.ragConfidence)
    }
}
