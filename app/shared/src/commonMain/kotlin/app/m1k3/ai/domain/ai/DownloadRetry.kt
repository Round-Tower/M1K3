package app.m1k3.ai.domain.ai

/**
 * What a large download does when its connection is cut: go again by itself, from where it
 * stopped. A cut that gained bytes costs nothing; cuts that gain nothing wait longer each
 * time and, after [STALLS_ALLOWED] in a row, hand the job back to the system to run again
 * when the network returns. Only after [RUNS_ALLOWED] such runs is the person told.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: none (new file).
 * Context: Kev's Pixel, 2026-12-06: the 986 MB projector download was cut twice in eleven
 * seconds ("Software caused connection abort") and each time waited for a tap (Kev: "download
 * needs to survive being background with work manager").
 * Confidence: 0.7 (the rule is pinned; the counts and waits are my picks, unmeasured).
 */
object DownloadRetry {
    const val STALLS_ALLOWED = 5
    const val RUNS_ALLOWED = 4

    private const val FIRST_WAIT_MS = 2_000L
    private const val LONGEST_WAIT_MS = 30_000L

    sealed interface Next {
        data class Again(
            val waitMs: Long,
        ) : Next

        data object GiveUp : Next
    }

    /** Cuts in a row that gained nothing, after one more cut that gained [gainedBytes]. */
    fun stalls(
        before: Int,
        gainedBytes: Long,
    ): Int = if (gainedBytes > 0) 0 else before + 1

    fun after(stalls: Int): Next =
        when {
            stalls >= STALLS_ALLOWED -> Next.GiveUp
            stalls <= 0 -> Next.Again(FIRST_WAIT_MS)
            else -> Next.Again(minOf(LONGEST_WAIT_MS, FIRST_WAIT_MS * (1L shl stalls)))
        }

    /** Whether the system should run the job again after run number [runAttempt] (from 0) gave up. */
    fun runAgain(runAttempt: Int): Boolean = runAttempt < RUNS_ALLOWED - 1
}
