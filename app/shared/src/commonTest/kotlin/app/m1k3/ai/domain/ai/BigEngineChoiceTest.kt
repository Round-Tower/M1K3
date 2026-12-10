package app.m1k3.ai.domain.ai

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BigEngineChoiceTest {
    // Kev, 2026-12-10: "I think we need LiteRT as standard". The rule no longer asks which build
    // it is in: the store's build picks an engine for Big exactly as a developer's does.
    @Test
    fun bigRunsOnTheEngineThatWasPicked() {
        val cpu = BigEngineChoice.resolve(LlmModel.Gemma4_E2B, BigEngineChoice.LITERT_CPU, liteRtFileOnDevice = true)
        assertEquals(LlmModel.Gemma4_E2B_LiteRt, cpu.model)
        assertEquals(false, cpu.liteRtOnGpu)

        val gpu = BigEngineChoice.resolve(LlmModel.Gemma4_E2B, BigEngineChoice.LITERT_GPU, liteRtFileOnDevice = true)
        assertEquals(LlmModel.Gemma4_E2B_LiteRt, gpu.model)
        assertEquals(true, gpu.liteRtOnGpu)

        val llama = BigEngineChoice.resolve(LlmModel.Gemma4_E2B, BigEngineChoice.LLAMA_CPP, liteRtFileOnDevice = true)
        assertEquals(LlmModel.Gemma4_E2B, llama.model)
        assertNull(llama.liteRtOnGpu)
    }

    @Test
    fun withoutTheLiteRtFileBigStaysOnLlamaCpp() {
        val picked = BigEngineChoice.resolve(LlmModel.Gemma4_E2B, BigEngineChoice.LITERT_GPU, liteRtFileOnDevice = false)
        assertEquals(LlmModel.Gemma4_E2B, picked.model)
        assertNull(picked.liteRtOnGpu)
    }

    @Test
    fun theChoiceNeverTouchesMiniOrLil() {
        for (model in listOf(LlmModel.Qwen35_0B8, LlmModel.Qwen35_2B)) {
            val picked = BigEngineChoice.resolve(model, BigEngineChoice.LITERT_GPU, liteRtFileOnDevice = true)
            assertEquals(model, picked.model)
            assertNull(picked.liteRtOnGpu)
        }
    }

    @Test
    fun aSavedKeyReadsBackAndAnUnknownOneMeansLlamaCpp() {
        for (choice in BigEngineChoice.entries) assertEquals(choice, BigEngineChoice.fromKey(choice.key))
        assertEquals(BigEngineChoice.LLAMA_CPP, BigEngineChoice.fromKey(null))
        assertEquals(BigEngineChoice.LLAMA_CPP, BigEngineChoice.fromKey("vulkan"))
    }

    @Test
    fun theMenuListsEveryEngineAndGreysLiteRtOutWithoutItsFile() {
        val withFile = BigEngineChoice.menu(liteRtFileOnDevice = true)
        assertEquals(BigEngineChoice.entries.toList(), withFile.map { it.choice })
        assertTrue(withFile.all { it.available })

        val without = BigEngineChoice.menu(liteRtFileOnDevice = false)
        assertTrue(without.first { it.choice == BigEngineChoice.LLAMA_CPP }.available)
        assertFalse(without.first { it.choice == BigEngineChoice.LITERT_CPU }.available)
        assertFalse(without.first { it.choice == BigEngineChoice.LITERT_GPU }.available)
    }

    // The chip reads [effective] over [menu]; the engine that is built reads [resolve]. Nothing
    // but this ties the two together now that neither asks which build it is in.
    @Test
    fun `the engine the chip names is the engine that is built`() {
        for (choice in BigEngineChoice.entries) {
            for (fileOnDevice in listOf(true, false)) {
                val named = BigEngineChoice.effective(choice.key, BigEngineChoice.menu(liteRtFileOnDevice = fileOnDevice))
                val built = BigEngineChoice.resolve(LlmModel.Gemma4_E2B, choice, liteRtFileOnDevice = fileOnDevice)
                val case = "${choice.key}, file on device: $fileOnDevice"
                assertEquals(named != BigEngineChoice.LLAMA_CPP, built.model == LlmModel.Gemma4_E2B_LiteRt, case)
                assertEquals(
                    when (named) {
                        BigEngineChoice.LLAMA_CPP -> null
                        BigEngineChoice.LITERT_CPU -> false
                        BigEngineChoice.LITERT_GPU -> true
                    },
                    built.liteRtOnGpu,
                    case,
                )
            }
        }
    }

    @Test
    fun `a saved pick stands only while its row can run`() {
        val all = BigEngineChoice.menu(liteRtFileOnDevice = true)
        val noFile = BigEngineChoice.menu(liteRtFileOnDevice = false)

        assertEquals(BigEngineChoice.LITERT_GPU, BigEngineChoice.effective("litert_gpu", all))
        assertEquals(BigEngineChoice.LLAMA_CPP, BigEngineChoice.effective("litert_gpu", noFile))
        // A platform with no second engine hands over no rows at all.
        assertEquals(BigEngineChoice.LLAMA_CPP, BigEngineChoice.effective("litert_gpu", emptyList()))
        assertEquals(BigEngineChoice.LLAMA_CPP, BigEngineChoice.effective(null, all))
        assertEquals(BigEngineChoice.LLAMA_CPP, BigEngineChoice.effective("nonsense", all))
    }
}
