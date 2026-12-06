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

    // The pre-push security read, 2026-12-06: the projector came from a moving branch, was checked
    // by size alone and could be redirected to plain http.
    @Test
    fun `the projector is fetched from one fixed revision and has a checksum to meet`() {
        val projector = Projectors.of(LlmModel.Gemma4_E2B)!!
        assertEquals(
            "https://huggingface.co/unsloth/gemma-4-E2B-it-GGUF/resolve/0314792d7f1f7e229411f620751375812bb9faf2/mmproj-F16.gguf",
            projector.url,
        )
        assertEquals("140be8d7849741f88c50757d529b84373ee8e27052cc2236855b537f4a8215fa", projector.sha256)
    }

    @Test
    fun `a download follows a redirect only to https`() {
        assertTrue(DownloadIntegrity.redirectAllowed("https://us.aws.cdn.hf.co/some/file?sig=1"))
        assertEquals(false, DownloadIntegrity.redirectAllowed("http://us.aws.cdn.hf.co/some/file"))
        assertEquals(false, DownloadIntegrity.redirectAllowed("file:///data/local/tmp/x"))
        assertEquals(false, DownloadIntegrity.redirectAllowed("HTTPS-ish://example.com"))
        assertTrue(DownloadIntegrity.redirectAllowed("HTTPS://huggingface.co/x"))
    }

    @Test
    fun `a checksum matches whatever the case, and a missing one is never a match`() {
        assertTrue(DownloadIntegrity.digestMatches(expected = "AB12cd", actual = "ab12CD"))
        assertEquals(false, DownloadIntegrity.digestMatches(expected = "ab12cd", actual = "ab12ce"))
        assertEquals(false, DownloadIntegrity.digestMatches(expected = "ab12cd", actual = ""))
    }
}
