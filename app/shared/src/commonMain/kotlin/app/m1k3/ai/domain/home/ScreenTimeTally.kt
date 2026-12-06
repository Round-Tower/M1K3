package app.m1k3.ai.domain.home

/** One foreground change from the platform's usage events. */
data class UsageEvent(
    val app: String,
    val className: String?,
    val resumed: Boolean,
    val atMs: Long,
    /** The screen went off (or the phone shut down): whatever was in front stops counting. */
    val screenOff: Boolean = false,
)

/**
 * Today's foreground time per app, from resume/pause events: an open span closes
 * at its pause, or at now; a pause with no resume began before [startMs].
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-06
 * Prior: none (new file; the cut ScreenTimeContextProvider summed daily buckets).
 * Context: M1K3 Home's usage sense (Kev, 2026-12-06). Confidence: 0.8.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — [spans] gives the foreground spans themselves, so the
 * day's heartbeat (DayHeartbeat) reads the same events as the totals. [byApp] sums them; its
 * results are unchanged. Confidence unchanged.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 (later) — an emulator read 32 hours for one app in an
 * 18-hour day. Three causes, three rules: a newly opened app ends the others (a killed app
 * records no pause), the screen going off ends everything, and one app's overlapping screens
 * count once. Split screen now counts only the app touched last; that is the trade. Confidence 0.75.
 */
object ScreenTimeTally {
    /** Each foreground span since [startMs], clipped to the day so far. */
    fun spans(
        events: List<UsageEvent>,
        startMs: Long,
        nowMs: Long,
        ignore: (UsageEvent) -> Boolean = { false },
    ): List<UsageSpan> {
        val open = HashMap<Pair<String, String?>, Long>()
        val seen = HashSet<Pair<String, String?>>()
        val spans = ArrayList<UsageSpan>()

        fun add(
            app: String,
            from: Long,
            to: Long,
        ) {
            val clippedFrom = maxOf(from, startMs)
            val clippedTo = minOf(to, nowMs)
            if (clippedTo > clippedFrom) spans += UsageSpan(app, clippedFrom, clippedTo)
        }
        for (e in events.sortedBy { it.atMs }) {
            if (e.screenOff || e.resumed) {
                // One app is in front at a time: the screen going off, or another app arriving,
                // ends what was open, whether or not its pause was ever recorded.
                val ending = open.keys.filter { e.screenOff || it.first != e.app }
                ending.forEach { key -> add(key.first, open.remove(key)!!, e.atMs) }
                if (e.screenOff) continue
            }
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
        return spans
    }

    fun byApp(
        events: List<UsageEvent>,
        startMs: Long,
        nowMs: Long,
        ignore: (UsageEvent) -> Boolean = { false },
    ): List<Pair<String, Long>> = byApp(spans(events, startMs, nowMs, ignore))

    /** Foreground time per app, most first. An app's overlapping spans count once. */
    fun byApp(spans: List<UsageSpan>): List<Pair<String, Long>> =
        spans
            .groupBy { it.app }
            .mapValues { (_, own) ->
                var total = 0L
                var coveredTo = Long.MIN_VALUE
                for (span in own.sortedBy { it.fromMs }) {
                    val from = maxOf(span.fromMs, coveredTo)
                    if (span.toMs > from) total += span.toMs - from
                    coveredTo = maxOf(coveredTo, span.toMs)
                }
                total
            }.entries
            .sortedByDescending { it.value }
            .map { it.key to it.value }
}

/** One stretch of an app in front. */
data class UsageSpan(
    val app: String,
    val fromMs: Long,
    val toMs: Long,
)
