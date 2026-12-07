package app.m1k3.ai.domain.home

/** What the phone itself says (no permission needed). Null where it can't be read. */
data class DeviceVitals(
    val batteryPct: Int? = null,
    val charging: Boolean = false,
    val storageUsedPct: Int? = null,
    val ramAvailableMb: Long? = null,
    val ramTotalMb: Long? = null,
    /** The platform's thermal status is severe or worse. */
    val hot: Boolean = false,
    val network: Network = Network.UNKNOWN,
    val metered: Boolean = false,
) {
    enum class Network { WIFI, CELLULAR, OTHER, NONE, UNKNOWN }
}

/** The calendar sense: the next event, already formatted for the person's clock. */
data class NextEvent(
    val title: String,
    val startsInMinutes: Long,
    val startLabel: String,
)

/** The usage sense: today so far. */
data class ScreenTime(
    val totalMinutes: Long,
    val topApps: List<String>,
)

/** The notifications sense: how many are waiting, and from which apps (most first). */
data class Waiting(
    val count: Int,
    val apps: List<String>,
)

/** Everything the pulse may speak of. A sense that is off is null. */
data class PulseInput(
    val vitals: DeviceVitals,
    val nextEvent: NextEvent? = null,
    val waiting: Waiting? = null,
    val screenTime: ScreenTime? = null,
    val chatsToday: Int? = null,
    /** The waiting notifications sorted by kind (NotificationTriage), when the sense is on. */
    val triage: Triage? = null,
    val heartbeat: Heartbeat? = null,
    /** The day's one wellbeing line (Wellbeing.note), if it has one. */
    val wellbeing: String? = null,
    /** The name Kev gave where the phone is. Never coordinates. */
    val place: String? = null,
    /** The street that place is on, when Kev had it looked up (PlaceAddress). For the brain only: the pulse line does not say it. */
    val placeAddress: String? = null,
    /** The last look around, when fresh: Bluetooth in range and the local network (Around.kt). Counts only. */
    val nearby: NearbySummary? = null,
    val network: NetworkSummary? = null,
)

/**
 * M1K3 Home's pulse: at most [MAX_LINES] short lines, written from templates
 * (no model: it is on screen at once and costs nothing). What needs the person
 * comes first; the battery fills a quiet day.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-06
 * Prior: none (new file).
 * Context: Kev asked for "activity summary, overall device and user intelligence" on the home screen.
 * Screen time is stated, never judged. Confidence: 0.75 (the order will change once lived with).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — the second pass. Sorted notifications lead with
 * people (NotificationTriage), and one wellbeing note may follow the screen time. Confidence unchanged.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 (third pass) — PulseInput carries the last look
 * around for an ask's facts; the pulse's own lines do not use it. Confidence unchanged.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 — a low battery and an event within the hour are one
 * line ("Standup in 25 min, battery 12%."), which frees the second (Kev: "Go for the Context
 * Intelligence"). Both bars are the ones already here; nothing new is read. Confidence unchanged.
 */
object DayPulse {
    const val MAX_LINES = 2
    const val LOW_BATTERY_PCT = 15
    const val FULL_STORAGE_PCT = 90
    const val SOON_MINUTES = 60L

    fun lines(input: PulseInput): List<String> {
        val v = input.vitals
        val lines = mutableListOf<String>()
        val battery = v.batteryPct
        val low = battery != null && battery <= LOW_BATTERY_PCT && !v.charging

        val soonEvent = input.nextEvent?.takeIf { it.startsInMinutes <= SOON_MINUTES }
        // A flat phone before something to be at is one piece of news: said as one line, it
        // leaves the other for what is waiting.
        if (low && soonEvent != null) {
            lines += soon(soonEvent).removeSuffix(".") + ", battery $battery%."
        } else {
            if (low) lines += "$battery% battery, worth a charge."
        }
        if (v.hot) lines += "The phone is running hot."
        if (soonEvent != null && !low) lines += soon(soonEvent)
        val sorted = input.triage?.let(NotificationTriage::line)
        if (sorted != null) lines += sorted else input.waiting?.takeIf { it.count > 0 }?.let { lines += waiting(it) }
        input.nextEvent?.takeIf { it.startsInMinutes > SOON_MINUTES }?.let { lines += "Next: ${it.title} at ${it.startLabel}." }
        input.screenTime?.takeIf { it.totalMinutes >= 1 }?.let { lines += screen(it) }
        input.wellbeing?.let { lines += it }
        v.storageUsedPct?.takeIf { it >= FULL_STORAGE_PCT }?.let { lines += "Storage $it% full." }
        input.chatsToday?.takeIf { it > 0 }?.let { lines += if (it == 1) "1 chat with M1K3 today." else "$it chats with M1K3 today." }

        if (lines.isEmpty() && battery != null) {
            lines += if (v.charging) "$battery%, charging." else "$battery% battery."
        }
        return lines.take(MAX_LINES)
    }

    private fun soon(event: NextEvent): String =
        if (event.startsInMinutes <= 0) "${event.title} now." else "${event.title} in ${event.startsInMinutes} min."

    private fun waiting(w: Waiting): String {
        val from = w.apps.take(2)
        return if (from.isEmpty()) "${w.count} waiting." else "${w.count} waiting: ${from.joinToString(", ")}."
    }

    private fun screen(s: ScreenTime): String {
        val h = s.totalMinutes / 60
        val m = s.totalMinutes % 60
        val time = if (h > 0) "${h}h ${m}m" else "${m}m"
        val top = s.topApps.firstOrNull()
        return if (top == null) "$time on the phone today." else "$time on the phone today, mostly $top."
    }
}
