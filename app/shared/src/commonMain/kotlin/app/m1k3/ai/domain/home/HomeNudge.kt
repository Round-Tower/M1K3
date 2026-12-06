package app.m1k3.ai.domain.home

/**
 * When M1K3 offers to be the phone's home screen, and in what words. The offer sits under the
 * face on an empty chat; Settings always has the row, so a "Not now" loses nothing.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: none (new file).
 * Context: Kev, 2026-12-06: "We need a small prompt UI for users to set the launcher or nudge
 * them towards using it".
 * Confidence: 0.7. The cadence (from the second visit, three asks, a week apart) is my pick and
 * unmeasured; it errs towards asking too little.
 */
object HomeNudge {
    const val MAX_ASKS = 3
    const val WAIT_DAYS = 7L
    const val FIRST_ON_OPEN = 2

    const val TITLE = "Make M1K3 your home"
    const val DETAIL = "Your apps, your day and M1K3 on one quiet screen. You can change back any time in your phone's settings."
    const val YES = "Set as home"
    const val NO = "Not now"

    /** Settings' row once it is the home. */
    const val IS_HOME = "M1K3 is your home"
    const val IS_HOME_DETAIL = "Press Home from anywhere to come back here."

    /** What the app remembers about the offer: visits so far, times declined, and the day of the last one. */
    data class Seen(
        val opens: Int = 0,
        val asks: Int = 0,
        val lastAskDay: Long? = null,
    )

    fun shows(
        isHome: Boolean,
        seen: Seen,
        today: Long,
    ): Boolean {
        if (isHome || seen.opens < FIRST_ON_OPEN || seen.asks >= MAX_ASKS) return false
        val last = seen.lastAskDay ?: return true
        return today - last >= WAIT_DAYS
    }

    /** "Not now" on [today]. */
    fun declined(
        seen: Seen,
        today: Long,
    ): Seen = seen.copy(asks = seen.asks + 1, lastAskDay = today)
}
