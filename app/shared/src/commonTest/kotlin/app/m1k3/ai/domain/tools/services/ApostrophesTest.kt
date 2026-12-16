package app.m1k3.ai.domain.tools.services

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Signed: Kev + claude-fable-5.2, 2026-12-16. Prior: none (new file).
 * Confidence: 0.9.
 */
class ApostrophesTest {
    @Test
    fun `the straight apostrophe and both curly ones come out`() {
        assertEquals("whats", "what's".replace(APOSTROPHES, ""))
        assertEquals("whats", "what\u2019s".replace(APOSTROPHES, ""))
        assertEquals("whats", "what\u2018s".replace(APOSTROPHES, ""))
    }

    @Test
    fun `nothing else does - a quote mark and a backtick stay`() {
        assertEquals("say \"hi\" `now`", "say \"hi\" `now`".replace(APOSTROPHES, ""))
    }
}
