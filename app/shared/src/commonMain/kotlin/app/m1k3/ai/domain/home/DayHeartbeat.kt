package app.m1k3.ai.domain.home

/** The day so far: screen minutes in each hour, how often the phone was picked up, the longest run. */
data class Heartbeat(
    val minutesByHour: List<Int>,
    val pickups: Int,
    val longestStretchMinutes: Int,
    /** The day's screen time, counted once (not the hours' whole minutes added up). */
    val totalMinutes: Int = minutesByHour.sum(),
)

/**
 * The day's heartbeat, from the usage sense's foreground spans and unlocks. Overlapping spans
 * (two apps in a split screen, a hand-over between activities) count once. A stretch is screen
 * time with no gap of a minute or more: a hop through the home screen does not end one.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: none (new file).
 * Context: Kev, 2026-12-06: "heartbeat of activity". Drawn on M1K3 Home as a strip of the
 * pixel face's blocks, one column an hour. Confidence: 0.8 (hours are counted from local
 * midnight in fixed 60-minute steps, so a clock-change day is an hour out after the change).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — the pre-push review: the day's total is counted
 * once from the merged time, not as the hours' whole minutes added up. Confidence 0.8.
 */
object DayHeartbeat {
    const val HOURS = 24

    /** The most blocks an hour draws. */
    const val LEVELS = 4

    /** A gap shorter than this does not end a stretch. */
    const val STRETCH_GAP_MS = 60_000L

    private const val HOUR_MS = 3_600_000L

    fun of(
        spans: List<UsageSpan>,
        unlocksMs: List<Long>,
        startMs: Long,
        nowMs: Long,
    ): Heartbeat {
        val merged = merge(spans, gapMs = 0)
        val byHour = LongArray(HOURS)
        for ((from, to) in merged) {
            var at = from
            while (at < to) {
                val hour = ((at - startMs) / HOUR_MS).toInt().coerceIn(0, HOURS - 1)
                // The last bucket takes whatever is left of a day longer than 24 hours.
                val hourEnd = if (hour == HOURS - 1) to else startMs + (hour + 1) * HOUR_MS
                val until = minOf(to, hourEnd)
                byHour[hour] += until - at
                at = until
            }
        }
        val longest = merge(spans, gapMs = STRETCH_GAP_MS).maxOfOrNull { it.second - it.first } ?: 0L
        return Heartbeat(
            minutesByHour = byHour.map { (it / 60_000L).toInt() },
            pickups = unlocksMs.count { it in startMs..nowMs },
            longestStretchMinutes = (longest / 60_000L).toInt(),
            totalMinutes = (byHour.sum() / 60_000L).toInt(),
        )
    }

    /** How many blocks an hour with [minutes] of screen time draws: none, then one per quarter hour begun. */
    fun level(minutes: Int): Int = if (minutes < 1) 0 else ((minutes + 14) / 15).coerceAtMost(LEVELS)

    private fun merge(
        spans: List<UsageSpan>,
        gapMs: Long,
    ): List<Pair<Long, Long>> {
        val out = ArrayList<Pair<Long, Long>>()
        for (span in spans.sortedBy { it.fromMs }) {
            val last = out.lastOrNull()
            if (last != null && span.fromMs - last.second < gapMs.coerceAtLeast(1)) {
                out[out.size - 1] = last.first to maxOf(last.second, span.toMs)
            } else {
                out += span.fromMs to span.toMs
            }
        }
        return out
    }
}

/**
 * One line about the day, or none. It encourages and never scolds: a lighter day than
 * yesterday is said, a heavier one is not.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: none (new file).
 * Context: Kev, 2026-12-06: "wellbeing". The tone rule is his edtech one ("encourage, never
 * punish"), applied here on my own reading. Confidence: 0.6 (the wording wants living with).
 */
object Wellbeing {
    const val LATE_FROM_HOUR = 23
    const val LATE_UNTIL_HOUR = 5
    const val LATE_MINUTES = 10
    const val LIGHTER_BY_MINUTES = 15
    const val LONG_STRETCH_MINUTES = 60

    fun note(
        today: Heartbeat,
        yesterdayByNowMinutes: Int?,
        hourOfDay: Int,
    ): String? {
        val late = hourOfDay >= LATE_FROM_HOUR || hourOfDay < LATE_UNTIL_HOUR
        val lighterBy = yesterdayByNowMinutes?.minus(today.totalMinutes) ?: 0
        return when {
            late && today.minutesByHour.getOrElse(hourOfDay) { 0 } >= LATE_MINUTES -> "It's late. This will all keep till morning."
            lighterBy >= LIGHTER_BY_MINUTES -> "${Durations.short(lighterBy)} lighter than this time yesterday."
            today.longestStretchMinutes >= LONG_STRETCH_MINUTES ->
                "${Durations.short(today.longestStretchMinutes)} without a break today. Stretch the legs?"
            today.pickups == 1 -> "1 pickup today."
            today.pickups > 1 -> "${today.pickups} pickups today."
            else -> null
        }
    }
}

object Durations {
    /** Minutes as "45m", "1h" or "2h 10m". */
    fun short(minutes: Int): String {
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h == 0 -> "${m}m"
            m == 0 -> "${h}h"
            else -> "${h}h ${m}m"
        }
    }
}
