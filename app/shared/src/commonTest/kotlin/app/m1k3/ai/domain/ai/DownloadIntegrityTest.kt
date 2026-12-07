package app.m1k3.ai.domain.ai

import kotlin.test.Test
import kotlin.test.assertEquals

class DownloadIntegrityTest {
    @Test
    fun `within one percent short is complete`() {
        assertEquals(DownloadIntegrity.Verdict.COMPLETE, DownloadIntegrity.check(actualBytes = 995, expectedBytes = 1000))
        assertEquals(DownloadIntegrity.Verdict.COMPLETE, DownloadIntegrity.check(actualBytes = 1000, expectedBytes = 1000))
    }

    @Test
    fun `materially short is truncated`() {
        assertEquals(DownloadIntegrity.Verdict.TRUNCATED, DownloadIntegrity.check(actualBytes = 900, expectedBytes = 1000))
    }

    @Test
    fun `bigger than the server promised is corrupt not complete`() {
        // The Pixel (2026-08-21): two concurrent downloads appended into one .tmp and
        // a "≥99%" check happily accepted a 2x file.
        assertEquals(DownloadIntegrity.Verdict.OVERSIZE, DownloadIntegrity.check(actualBytes = 2000, expectedBytes = 1000))
    }

    @Test
    fun `a pinned file one byte short is truncated, so it resumes and is not hashed and thrown away`() {
        // 2026-12-07: a pinned file inside the 1% slack went on to the hash check, failed it,
        // and 2.6 GB of good bytes were deleted where the next try could have resumed.
        val whole = 2_588_147_712L
        assertEquals(DownloadIntegrity.Verdict.TRUNCATED, DownloadIntegrity.check(whole - 1, whole, exact = true))
        assertEquals(DownloadIntegrity.Verdict.COMPLETE, DownloadIntegrity.check(whole, whole, exact = true))
        assertEquals(DownloadIntegrity.Verdict.OVERSIZE, DownloadIntegrity.check(whole + 1, whole, exact = true))
    }

    @Test
    fun `unknown expected size cannot be judged`() {
        assertEquals(DownloadIntegrity.Verdict.COMPLETE, DownloadIntegrity.check(actualBytes = 123, expectedBytes = 0))
    }
}
