package app.m1k3.ai.domain.download

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Signed: Kev + claude-fable-5.2, 2026-12-11. Prior: none (new file). Confidence 0.85.
 */
class DownloadConsentTest {
    private var kept: Set<String> = emptySet()
    private val consent = StoredDownloadConsent(read = { kept }, write = { kept = it })

    @Test
    fun `nothing is accepted until somebody says yes to it`() {
        assertFalse(consent.isAccepted("embeddinggemma-300m-q8_0"))
        assertEquals(DownloadGate.NEEDS_YES, DownloadGate.refusal("embeddinggemma-300m-q8_0", consent))
    }

    @Test
    fun `a yes is for one file and outlives the process that heard it`() {
        consent.accept("qwen35_2b")
        assertTrue(consent.isAccepted("qwen35_2b"))
        assertFalse(consent.isAccepted("gemma4_e2b"))
        assertNull(DownloadGate.refusal("qwen35_2b", consent))
        // Another object over the same store: the next launch, or a WorkManager worker's own instance.
        assertTrue(StoredDownloadConsent(read = { kept }, write = { kept = it }).isAccepted("qwen35_2b"))
    }

    @Test
    fun `a yes is used up when the file lands or the person cancels`() {
        consent.accept("qwen35_2b")
        consent.withdraw("qwen35_2b")
        assertFalse(consent.isAccepted("qwen35_2b"))
        assertEquals(emptySet(), kept)
        consent.withdraw("never-accepted") // nothing to take back is not an error
    }

    @Test
    fun `a second yes to the same file writes nothing`() {
        var writes = 0
        val counted = StoredDownloadConsent(read = { kept }, write = { kept = it; writes++ })
        counted.accept("qwen35_2b")
        counted.accept("qwen35_2b")
        assertEquals(1, writes)
    }
}
