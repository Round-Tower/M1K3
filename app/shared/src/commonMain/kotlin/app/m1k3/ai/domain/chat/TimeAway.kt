package app.m1k3.ai.domain.chat

/**
 * Whether the chat on screen is left for a new one: when M1K3 opens, or comes back to the front, an hour or more
 * after anything was last said in it. The chat it leaves is kept (History); the new one is greeted.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-17
 * Prior: none (new file).
 * Context: Kev's Pixel log showed him tapping New chat within two seconds of most opens. Asked whether M1K3
 * should open on a new chat after time away: "yes - new chat after time away please pal". The Mac and iPhone
 * have no such rule; this is Android's first.
 * Confidence: 0.75. The hour is my pick from one log, not measured.
 * Review: Kev + claude-opus-5.5, 2026-12-17 (final review of #995) — [Absence]: a return to the front counts the
 * time M1K3 spent behind other apps, taken once; the screen coming back within the app counts for nothing.
 */
object TimeAway {
    /** How long since anything was said before the chat is left for a new one. */
    const val FRESH_AFTER_MS = 60 * 60 * 1000L

    /**
     * [lastSaidAt] is when the last message in the open chat was written, null when nothing was. A clock that
     * went back (a time later than [now]) is not time away.
     */
    fun opensFresh(
        lastSaidAt: Long?,
        now: Long,
    ): Boolean = lastSaidAt != null && now - lastSaidAt >= FRESH_AFTER_MS

    /** Whether [awayMs] behind other apps is long enough for a new chat. */
    fun awayLongEnough(awayMs: Long): Boolean = awayMs >= FRESH_AFTER_MS

    /**
     * How long M1K3 last spent behind other apps, measured as it comes back to the front and taken once by the chat:
     * a return within the app (from History, Settings, a dialog) is not time away, a chat opened from History is
     * never left for being old (final review of #995), and time spent in M1K3 after coming back does not count (the
     * bot's review of #995: measured only when the chat took it, an hour in Settings after five minutes away read
     * as an hour away). Two absences before the chat takes one keep the longer.
     */
    class Absence {
        private var leftAt: Long? = null
        private var awayMs: Long? = null

        /** M1K3 went behind other apps at [at]. */
        fun left(at: Long) {
            if (leftAt == null) leftAt = at
        }

        /** M1K3 is in front again at [at]: the time away is measured now. */
        fun back(at: Long) {
            val left = leftAt ?: return
            leftAt = null
            val away = (at - left).coerceAtLeast(0)
            awayMs = maxOf(awayMs ?: 0, away)
        }

        /** The time away since the chat last took one, once; null when M1K3 has not been away. */
        fun take(): Long? = awayMs.also { awayMs = null }
    }
}
