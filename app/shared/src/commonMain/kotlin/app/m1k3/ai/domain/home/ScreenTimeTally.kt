package app.m1k3.ai.domain.home

/** One foreground change from the platform's usage events. */
data class UsageEvent(
    val app: String,
    val className: String?,
    val resumed: Boolean,
    val atMs: Long,
)

/**
 * Today's foreground time per app, from resume/pause events: an open span closes
 * at its pause, or at now; a pause with no resume began before [startMs].
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-06
 * Prior: none (new file; the cut ScreenTimeContextProvider summed daily buckets).
 * Context: M1K3 Home's usage sense (Kev, 2026-12-06). Confidence: 0.8.
 */
object ScreenTimeTally {
    fun byApp(
        events: List<UsageEvent>,
        startMs: Long,
        nowMs: Long,
        ignore: (UsageEvent) -> Boolean = { false },
    ): List<Pair<String, Long>> {
        val open = HashMap<Pair<String, String?>, Long>()
        val seen = HashSet<Pair<String, String?>>()
        val total = HashMap<String, Long>()
        fun add(
            app: String,
            from: Long,
            to: Long,
        ) {
            val span = minOf(to, nowMs) - maxOf(from, startMs)
            if (span > 0) total[app] = (total[app] ?: 0L) + span
        }
        for (e in events.sortedBy { it.atMs }) {
            if (ignore(e)) continue
            val key = e.app to e.className
            if (e.resumed) {
                if (key !in open) open[key] = e.atMs
            } else {
                val from = open.remove(key) ?: if (key in seen) null else startMs
                if (from != null) add(e.app, from, e.atMs)
            }
            seen += key
        }
        open.forEach { (key, from) -> add(key.first, from, nowMs) }
        return total.entries.sortedByDescending { it.value }.map { it.key to it.value }
    }
}
