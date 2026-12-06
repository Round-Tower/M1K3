package app.m1k3.ai.domain.home

/** How much an app is used ([weight]: any scale, bigger is more) and when it was last opened from home. */
data class AppUse(
    val weight: Long = 0L,
    val lastOpenedMs: Long? = null,
)

/**
 * The few apps offered at the top of the app list: the two opened most recently in the last
 * day, newest first, then the most used. An app never opened is never suggested, and apps
 * already on the home ([exclude]) are left out: the list is opened for what the home lacks.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: none (new file).
 * Context: Kev, 2026-12-06: "perhaps a suggestions too - depending on usage / recently open".
 * Counts only, kept in the home's own prefs; nothing here leaves the phone.
 * Confidence: 0.7 (four seats, two recent, a one-day window: my picks, for Kev to live with).
 */
object AppSuggestions {
    const val LIMIT = 4
    const val RECENT_SEATS = 2
    const val RECENT_WINDOW_MS = 24L * 60 * 60 * 1000

    fun suggest(
        apps: List<AppEntry>,
        use: (AppEntry) -> AppUse,
        nowMs: Long,
        exclude: Set<String> = emptySet(),
        limit: Int = LIMIT,
    ): List<AppEntry> {
        val known = apps.filter { it.key !in exclude }.map { it to use(it) }
        val recent =
            known
                .filter { (_, used) -> used.lastOpenedMs?.let { it <= nowMs && nowMs - it <= RECENT_WINDOW_MS } == true }
                .sortedByDescending { (_, used) -> used.lastOpenedMs }
                .take(RECENT_SEATS)
                .map { it.first }
        val most =
            known
                .filter { (app, used) -> app !in recent && (used.weight > 0 || used.lastOpenedMs != null) }
                .sortedWith(compareByDescending<Pair<AppEntry, AppUse>> { it.second.weight }.thenBy { it.first.label.lowercase() })
                .map { it.first }
        return (recent + most).take(limit)
    }
}
