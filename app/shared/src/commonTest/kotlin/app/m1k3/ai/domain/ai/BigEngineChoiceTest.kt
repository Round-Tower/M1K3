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

    // Kev, 2026-12-10: "yes - i think bigs default should be lite RT". The default is what a Big
    // set up from nothing is given, and SAVED then. It is never read off a missing key: no key
    // already means "this phone chose llama.cpp, or predates the choice" (the challenger's read).
    @Test
    fun `a missing key still reads as llama cpp`() {
        assertEquals(BigEngineChoice.LLAMA_CPP, BigEngineChoice.fromKey(null))
        assertEquals(BigEngineChoice.LITERT_CPU, BigEngineChoice.NEW_BIG)
    }

    @Test
    fun `a Big set up from nothing is LiteRT and fetches only LiteRT's file`() {
        val setUp = BigEngineChoice.setUp(savedKey = null, ggufOnPhone = false, liteRtOnPhone = false)
        assertEquals(BigEngineChoice.NEW_BIG, setUp.engine)
        assertEquals(LlmModel.Gemma4_E2B_LiteRt, setUp.fetch)

        // The file is already here (a fetch that landed before its pick was saved): nothing to fetch.
        val here = BigEngineChoice.setUp(savedKey = null, ggufOnPhone = false, liteRtOnPhone = true)
        assertEquals(BigEngineChoice.NEW_BIG, here.engine)
        assertNull(here.fetch)

        // A key this build does not know is nothing saved.
        assertEquals(setUp, BigEngineChoice.setUp(savedKey = "vulkan", ggufOnPhone = false, liteRtOnPhone = false))
    }

    @Test
    fun `a phone that already has Big's llama cpp file stays on it`() {
        for (liteRtOnPhone in listOf(true, false)) {
            val setUp = BigEngineChoice.setUp(savedKey = null, ggufOnPhone = true, liteRtOnPhone = liteRtOnPhone)
            assertEquals(BigEngineChoice.LLAMA_CPP, setUp.engine, "LiteRT file on phone: $liteRtOnPhone")
            assertNull(setUp.fetch)
        }
    }

    @Test
    fun `llama cpp chosen on purpose fetches the llama cpp file and never LiteRT's`() {
        val none = BigEngineChoice.setUp(savedKey = "llama_cpp", ggufOnPhone = false, liteRtOnPhone = true)
        assertEquals(BigEngineChoice.LLAMA_CPP, none.engine)
        assertEquals(LlmModel.Gemma4_E2B, none.fetch)

        val here = BigEngineChoice.setUp(savedKey = "llama_cpp", ggufOnPhone = true, liteRtOnPhone = false)
        assertEquals(BigEngineChoice.LLAMA_CPP, here.engine)
        assertNull(here.fetch)
    }

    @Test
    fun `a saved LiteRT pick fetches LiteRT's file unless llama cpp can answer meanwhile`() {
        val ready = BigEngineChoice.setUp(savedKey = "litert_gpu", ggufOnPhone = false, liteRtOnPhone = true)
        assertEquals(BigEngineChoice.LITERT_GPU, ready.engine)
        assertNull(ready.fetch)

        val neither = BigEngineChoice.setUp(savedKey = "litert_gpu", ggufOnPhone = false, liteRtOnPhone = false)
        assertEquals(BigEngineChoice.LITERT_GPU, neither.engine)
        assertEquals(LlmModel.Gemma4_E2B_LiteRt, neither.fetch)

        // As [effective] has always read it: the LiteRT file has gone, the GGUF is here.
        val gone = BigEngineChoice.setUp(savedKey = "litert_gpu", ggufOnPhone = true, liteRtOnPhone = false)
        assertEquals(BigEngineChoice.LLAMA_CPP, gone.engine)
        assertNull(gone.fetch)
    }

    @Test
    fun `whatever is set up, the chip names the engine that was set up once its file is here`() {
        for (savedKey in listOf(null, "llama_cpp", "litert_cpu", "litert_gpu")) {
            for (ggufOnPhone in listOf(true, false)) {
                for (liteRtOnPhone in listOf(true, false)) {
                    val setUp = BigEngineChoice.setUp(savedKey, ggufOnPhone, liteRtOnPhone)
                    val case = "saved $savedKey, gguf $ggufOnPhone, litert $liteRtOnPhone"
                    // What is fetched is the file the engine reads.
                    val reads = if (setUp.engine == BigEngineChoice.LLAMA_CPP) LlmModel.Gemma4_E2B else LlmModel.Gemma4_E2B_LiteRt
                    setUp.fetch?.let { assertEquals(reads, it, case) }
                    // And nothing is fetched that is already here.
                    val onPhone = if (reads == LlmModel.Gemma4_E2B) ggufOnPhone else liteRtOnPhone
                    assertEquals(!onPhone, setUp.fetch != null, case)
                    // Once the fetch has landed and the engine is saved, the chip ([effective])
                    // names that engine, and [resolve] builds it.
                    val liteRtAfter = liteRtOnPhone || setUp.fetch == LlmModel.Gemma4_E2B_LiteRt
                    assertEquals(setUp.engine, BigEngineChoice.effective(setUp.engine.key, BigEngineChoice.menu(liteRtAfter)), case)
                    val built = BigEngineChoice.resolve(LlmModel.Gemma4_E2B, setUp.engine, liteRtFileOnDevice = liteRtAfter)
                    assertEquals(reads, built.model, case)
                }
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
