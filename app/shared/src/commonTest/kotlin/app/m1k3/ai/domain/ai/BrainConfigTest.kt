package app.m1k3.ai.domain.ai

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-07
 * Prior: none (new file).
 * Context: Kev, 2026-12-07: "let's persist the model choice across opens and the inference engine
 * (we likely need a Domain config here)". The tier was saved by onboarding only, so a brain picked
 * from the chat was gone at the next open, and a LiteRT pick lay unused on a phone set up as Lil.
 * Confidence: 0.85 (pure; the keys are the ones phones already hold).
 */
class BrainConfigTest {
    @Test
    fun `a phone that has saved nothing is Lil on llama cpp`() {
        assertEquals(BrainConfig(M1K3Tier.Lil, BigEngineChoice.LLAMA_CPP), BrainConfig.fromSaved(tierKey = null, bigEngineKey = null))
    }

    @Test
    fun `what phones already hold reads as before`() {
        assertEquals(M1K3Tier.Mini, BrainConfig.fromSaved("mini", null).tier)
        assertEquals(M1K3Tier.Lil, BrainConfig.fromSaved("lil", null).tier)
        assertEquals(M1K3Tier.Big, BrainConfig.fromSaved("big", null).tier)
        assertEquals(BigEngineChoice.LITERT_GPU, BrainConfig.fromSaved("big", "litert_gpu").bigEngine)
    }

    @Test
    fun `a key this build does not know falls back, it does not throw`() {
        assertEquals(BrainConfig(M1K3Tier.Lil, BigEngineChoice.LLAMA_CPP), BrainConfig.fromSaved("huge", "tensor_rt"))
    }

    @Test
    fun `every tier's key reads back as that tier`() {
        for (tier in M1K3Tier.all()) {
            assertEquals(tier, BrainConfig.tierOf(BrainConfig.keyOf(tier)))
        }
    }

    @Test
    fun `the keys are the ones already on phones`() {
        assertEquals("selected_m1k3_tier", BrainConfig.TIER_KEY)
        assertEquals("debug_big_engine", BrainConfig.BIG_ENGINE_KEY)
        assertEquals(listOf("mini", "lil", "big"), listOf(M1K3Tier.Mini, M1K3Tier.Lil, M1K3Tier.Big).map(BrainConfig::keyOf))
    }

    @Test
    fun `a model names the tier it answers for, and Big's LiteRT file is Big`() {
        assertEquals(M1K3Tier.Mini, BrainConfig.tierFor(LlmModel.Qwen35_0B8))
        assertEquals(M1K3Tier.Lil, BrainConfig.tierFor(LlmModel.Qwen35_2B))
        assertEquals(M1K3Tier.Big, BrainConfig.tierFor(LlmModel.Gemma4_E2B))
        assertEquals(M1K3Tier.Big, BrainConfig.tierFor(LlmModel.Gemma4_E2B_LiteRt))
    }

    @Test
    fun `a model that answers for no tier names none, so nothing is saved for it`() {
        val tiered = M1K3Tier.all().map { it.model } + LlmModel.Gemma4_E2B_LiteRt
        for (model in LlmModel.all().filterNot { it in tiered }) {
            assertNull(BrainConfig.tierFor(model), model.id)
        }
    }

    @Test
    fun `the engine that answers is the saved one only when this phone can run it`() {
        val saved = BrainConfig(M1K3Tier.Big, BigEngineChoice.LITERT_GPU)
        assertEquals(BigEngineChoice.LITERT_GPU, saved.effectiveBigEngine(BigEngineChoice.menu(devBuild = true, liteRtFileOnDevice = true)))
        assertEquals(BigEngineChoice.LLAMA_CPP, saved.effectiveBigEngine(BigEngineChoice.menu(devBuild = true, liteRtFileOnDevice = false)))
        assertEquals(BigEngineChoice.LLAMA_CPP, saved.effectiveBigEngine(BigEngineChoice.menu(devBuild = false, liteRtFileOnDevice = true)))
    }
}
