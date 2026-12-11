package app.m1k3.ai.domain.ai

import app.m1k3.ai.domain.chat.BrainArrival
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The size a person is told before a brain is fetched is the file's own, not the floor a finished
 * download is checked against, and for Big it is the size of the file THIS phone would fetch.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-11. Prior: none (new file). Confidence 0.8: the three
 * unpinned sizes were read with a HEAD on each download address that day; they are `main`'s, so a
 * re-upload upstream moves them and nothing here would notice.
 * Context: the screens said "~450 MB", "~1.1 GB" and "~2.8 GB" (the floors) for files of about
 * 533 MB, 1.3 GB and, on a new Big since #972, 2.6 GB.
 */
class BrainDownloadSizeTest {
    private val nothing: (LlmModel) -> Boolean = { false }

    @Test
    fun `each brain's file is listed at its own size`() {
        assertEquals(533, LlmModel.Qwen35_0B8.downloadMb)
        assertEquals(1281, LlmModel.Qwen35_2B.downloadMb)
        assertEquals(3107, LlmModel.Gemma4_E2B.downloadMb)
    }

    @Test
    fun `the engine row's hint names the same size the screens do`() {
        // The hint is a constant string; this holds it to the pin, so a re-pinned file cannot leave it behind.
        assertTrue(BigEngineChoice.FETCH_HINT.endsWith(BrainArrival.sizeLabel(LlmModel.Gemma4_E2B_LiteRt.downloadMb)), BigEngineChoice.FETCH_HINT)
    }

    @Test
    fun `a pinned file's size is its pin's`() {
        assertEquals(2588, LlmModel.Gemma4_E2B_LiteRt.downloadMb)
    }

    @Test
    fun `a file with no size listed falls back to its floor`() {
        assertEquals(52, LlmModel.Qwen3_1B7.downloadMb) // 50 MiB, said in decimal megabytes
    }

    @Test
    fun `no listed size is under the floor its whole file must pass`() {
        (LlmModel.all() + LlmModel.Gemma4_E2B + LlmModel.Gemma4_E2B_LiteRt).forEach { model ->
            assertTrue(model.isWholeFile(model.fileBytes), "${model.id}: a file of its listed size would be refused as cut short")
        }
    }

    @Test
    fun `the sizes read as a person would say them`() {
        assertEquals("about 533 MB", BrainArrival.sizeLabel(M1K3Tier.Mini.downloadSizeMb))
        assertEquals("about 1.3 GB", BrainArrival.sizeLabel(M1K3Tier.Lil.downloadSizeMb))
        assertEquals("about 2.6 GB", BrainArrival.sizeLabel(M1K3Tier.Big.downloadSizeMb))
    }

    @Test
    fun `a phone with nothing fetches LiteRT's file for Big, and that is the size it is told`() {
        assertEquals(LlmModel.Gemma4_E2B_LiteRt, M1K3Tier.Big.fetchOn(savedBigEngineKey = null, onPhone = nothing))
        assertEquals(LlmModel.Gemma4_E2B_LiteRt.downloadMb, M1K3Tier.Big.downloadSizeMb)
    }

    @Test
    fun `Big has nothing to fetch when the file its engine reads is here`() {
        assertNull(M1K3Tier.Big.fetchOn(savedBigEngineKey = null) { it == LlmModel.Gemma4_E2B })
        assertNull(M1K3Tier.Big.fetchOn(BigEngineChoice.LITERT_CPU.key) { it == LlmModel.Gemma4_E2B_LiteRt })
        // LiteRT's file alone, and nothing saved: Big answers through it (the row said "download on first use").
        assertNull(M1K3Tier.Big.fetchOn(savedBigEngineKey = null) { it == LlmModel.Gemma4_E2B_LiteRt })
    }

    @Test
    fun `Big chosen on llama_cpp fetches the llama_cpp file`() {
        assertEquals(LlmModel.Gemma4_E2B, M1K3Tier.Big.fetchOn(BigEngineChoice.LLAMA_CPP.key, nothing))
    }

    @Test
    fun `Mini and Lil fetch their one file, or nothing when it is here`() {
        assertEquals(LlmModel.Qwen35_2B, M1K3Tier.Lil.fetchOn(null, nothing))
        assertNull(M1K3Tier.Lil.fetchOn(null) { it == LlmModel.Qwen35_2B })
        assertEquals(LlmModel.Qwen35_0B8, M1K3Tier.Mini.fetchOn(null, nothing))
    }
}
