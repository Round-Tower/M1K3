package app.m1k3.ai.domain.ai

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Pixel 9a, 2026-08-22: Qwen3.5-0.8B (Mini) spent its entire 2048-token
 * budget inside <think> — 171s at ~12 tok/s — and never answered.
 *
 * 2026-08-23: Big (Gemma 4 E2B) thinking-ON measured WORSE than off (14/24 vs
 * 16/24) and 4.3x slower (53.9s vs 12.6s), and leaked its <|channel>thought
 * reasoning into answers. So no tier thinks by default now; the [override]
 * seam still lets the eval harness force it either way.
 *
 * Review: Kev + claude-opus-5.5, 2026-12-17 — a spoken turn's own rule ([ThinkingPolicy.thinksThisTurn]).
 */
class ThinkingPolicyTest {
    @AfterTest
    fun resetOverride() {
        ThinkingPolicy.override = null
        ThinkingPolicy.askedFor = false
        ThinkingPolicy.voiceThinks = false
    }

    // Kev, 2026-12-17, after voice said nothing with thinking on: "voice used to use the fast path for voice". On the
    // Mac and iPhone voice mode does not think unless its own switch is on (VoiceThinkingPolicy): latency is the UX.
    @Test
    fun `a spoken turn does not think unless the person asked for thinking in voice mode too`() {
        assertTrue(ThinkingPolicy.thinksThisTurn(brainThinks = true, spoken = false, voiceThinks = false), "typed: as the brain")
        assertFalse(ThinkingPolicy.thinksThisTurn(brainThinks = true, spoken = true, voiceThinks = false), "spoken: fast")
        assertTrue(ThinkingPolicy.thinksThisTurn(brainThinks = true, spoken = true, voiceThinks = true), "spoken, asked for")
        assertFalse(ThinkingPolicy.thinksThisTurn(brainThinks = false, spoken = true, voiceThinks = true), "a brain that never thinks")
        assertFalse(ThinkingPolicy.thinksThisTurn(brainThinks = false, spoken = false, voiceThinks = false))
    }

    @Test
    fun `no tier thinks by default`() {
        assertFalse(ThinkingPolicy.enabled(LlmModel.Gemma4_E2B))
        assertFalse(ThinkingPolicy.enabled(LlmModel.Qwen35_0B8))
        assertFalse(ThinkingPolicy.enabled(LlmModel.Qwen35_2B))
    }

    @Test
    fun `override forces thinking on regardless of tier`() {
        ThinkingPolicy.override = true
        assertTrue(ThinkingPolicy.enabled(LlmModel.Qwen35_0B8))
        assertTrue(ThinkingPolicy.enabled(LlmModel.Qwen35_2B))
        assertTrue(ThinkingPolicy.enabled(LlmModel.Gemma4_E2B))
    }

    @Test
    fun `override forces thinking off regardless of tier`() {
        ThinkingPolicy.override = false
        assertFalse(ThinkingPolicy.enabled(LlmModel.Gemma4_E2B))
    }

    @Test
    fun `null override restores the per-model default (off for every tier)`() {
        ThinkingPolicy.override = true
        ThinkingPolicy.override = null
        assertFalse(ThinkingPolicy.enabled(LlmModel.Qwen35_0B8))
        assertFalse(ThinkingPolicy.enabled(LlmModel.Gemma4_E2B))
    }

    // Kev, 2026-12-15: "I was wondering about model thinking toggle - if Gemma supports this".
    @Test
    fun `the person's switch turns thinking on for Big and for no other brain`() {
        ThinkingPolicy.askedFor = true
        assertTrue(ThinkingPolicy.enabled(LlmModel.Gemma4_E2B))
        // The LiteRT engine holds Big under its own file's name: the chat's prompt said "reason
        // privately" while the engine was told not to think (review, 2026-12-15).
        assertTrue(ThinkingPolicy.enabled(LlmModel.Gemma4_E2B_LiteRt))
        assertFalse(ThinkingPolicy.enabled(LlmModel.Qwen35_0B8))
        assertFalse(ThinkingPolicy.enabled(LlmModel.Qwen35_2B))
    }

    @Test
    fun `an eval's override still has the last word over the switch`() {
        ThinkingPolicy.askedFor = true
        ThinkingPolicy.override = false
        assertFalse(ThinkingPolicy.enabled(LlmModel.Gemma4_E2B))
    }
}
