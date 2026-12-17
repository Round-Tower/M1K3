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
}
