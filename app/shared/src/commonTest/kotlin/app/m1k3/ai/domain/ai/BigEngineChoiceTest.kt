package app.m1k3.ai.domain.ai

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BigEngineChoiceTest {
    @Test
    fun aReleaseBuildAlwaysRunsBigOnLlamaCpp() {
        val picked =
            BigEngineChoice.resolve(
                model = LlmModel.Gemma4_E2B,
                choice = BigEngineChoice.LITERT_GPU,
                devBuild = false,
                liteRtFileOnDevice = true,
            )
        assertEquals(LlmModel.Gemma4_E2B, picked.model)
        assertNull(picked.liteRtOnGpu)
    }

    @Test
    fun aDebugBuildRunsBigOnTheEngineThatWasPicked() {
        val cpu = BigEngineChoice.resolve(LlmModel.Gemma4_E2B, BigEngineChoice.LITERT_CPU, devBuild = true, liteRtFileOnDevice = true)
        assertEquals(LlmModel.Gemma4_E2B_LiteRt, cpu.model)
        assertEquals(false, cpu.liteRtOnGpu)

        val gpu = BigEngineChoice.resolve(LlmModel.Gemma4_E2B, BigEngineChoice.LITERT_GPU, devBuild = true, liteRtFileOnDevice = true)
        assertEquals(LlmModel.Gemma4_E2B_LiteRt, gpu.model)
        assertEquals(true, gpu.liteRtOnGpu)

        val llama = BigEngineChoice.resolve(LlmModel.Gemma4_E2B, BigEngineChoice.LLAMA_CPP, devBuild = true, liteRtFileOnDevice = true)
        assertEquals(LlmModel.Gemma4_E2B, llama.model)
        assertNull(llama.liteRtOnGpu)
    }

    @Test
    fun withoutTheLiteRtFileBigStaysOnLlamaCpp() {
        val picked = BigEngineChoice.resolve(LlmModel.Gemma4_E2B, BigEngineChoice.LITERT_GPU, devBuild = true, liteRtFileOnDevice = false)
        assertEquals(LlmModel.Gemma4_E2B, picked.model)
        assertNull(picked.liteRtOnGpu)
    }

    @Test
    fun theChoiceNeverTouchesMiniOrLil() {
        for (model in listOf(LlmModel.Qwen35_0B8, LlmModel.Qwen35_2B)) {
            val picked = BigEngineChoice.resolve(model, BigEngineChoice.LITERT_GPU, devBuild = true, liteRtFileOnDevice = true)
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
    fun theMenuOffersNothingInARelease() {
        assertTrue(BigEngineChoice.menu(devBuild = false, liteRtFileOnDevice = true).isEmpty())
    }

    @Test
    fun theDebugMenuListsEveryEngineAndGreysLiteRtOutWithoutItsFile() {
        val withFile = BigEngineChoice.menu(devBuild = true, liteRtFileOnDevice = true)
        assertEquals(BigEngineChoice.entries.toList(), withFile.map { it.choice })
        assertTrue(withFile.all { it.available })

        val without = BigEngineChoice.menu(devBuild = true, liteRtFileOnDevice = false)
        assertTrue(without.first { it.choice == BigEngineChoice.LLAMA_CPP }.available)
        assertFalse(without.first { it.choice == BigEngineChoice.LITERT_CPU }.available)
        assertFalse(without.first { it.choice == BigEngineChoice.LITERT_GPU }.available)
    }

    @Test
    fun `a saved pick stands only while its row can run`() {
        val all = BigEngineChoice.menu(devBuild = true, liteRtFileOnDevice = true)
        val noFile = BigEngineChoice.menu(devBuild = true, liteRtFileOnDevice = false)
        val release = BigEngineChoice.menu(devBuild = false, liteRtFileOnDevice = true)

        assertEquals(BigEngineChoice.LITERT_GPU, BigEngineChoice.effective("litert_gpu", all))
        assertEquals(BigEngineChoice.LLAMA_CPP, BigEngineChoice.effective("litert_gpu", noFile))
        assertEquals(BigEngineChoice.LLAMA_CPP, BigEngineChoice.effective("litert_gpu", release))
        assertEquals(BigEngineChoice.LLAMA_CPP, BigEngineChoice.effective(null, all))
        assertEquals(BigEngineChoice.LLAMA_CPP, BigEngineChoice.effective("nonsense", all))
    }
}
