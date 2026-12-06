package app.m1k3.ai.domain.ai

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: none (new file).
 * Context: Kev's Pixel, 2026-12-06: the projector download died twice in eleven seconds with
 * "Software caused connection abort" and waited for a tap each time. Confidence: 0.8.
 */
class DownloadRetryTest {
    @Test
    fun `a cut that gained bytes is tried again at once and forgets earlier stalls`() {
        assertEquals(0, DownloadRetry.stalls(before = 3, gainedBytes = 31_000_000))
        assertEquals(DownloadRetry.Next.Again(waitMs = 2_000), DownloadRetry.after(stalls = 0))
    }

    @Test
    fun `cuts that gain nothing wait longer each time, never more than half a minute`() {
        assertEquals(1, DownloadRetry.stalls(before = 0, gainedBytes = 0))
        val waits = (1 until DownloadRetry.STALLS_ALLOWED).map { (DownloadRetry.after(it) as DownloadRetry.Next.Again).waitMs }
        assertEquals(waits.sorted(), waits)
        assertTrue(waits.all { it in 2_001..30_000 })
    }

    @Test
    fun `after enough cuts in a row with nothing gained this run gives up`() {
        assertEquals(DownloadRetry.Next.GiveUp, DownloadRetry.after(DownloadRetry.STALLS_ALLOWED))
        assertEquals(DownloadRetry.Next.GiveUp, DownloadRetry.after(DownloadRetry.STALLS_ALLOWED + 4))
    }

    @Test
    fun `the system is asked to run it again a few times, then the person is told`() {
        assertTrue(DownloadRetry.runAgain(runAttempt = 0))
        assertTrue(DownloadRetry.runAgain(runAttempt = DownloadRetry.RUNS_ALLOWED - 2))
        assertEquals(false, DownloadRetry.runAgain(runAttempt = DownloadRetry.RUNS_ALLOWED - 1))
    }
}
