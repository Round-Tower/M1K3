package app.m1k3.ai.domain.home

import app.m1k3.ai.domain.chat.EnrichedContext

/**
 * What M1K3 Home hands an ask: the phone's vitals and the senses that are on,
 * as a short block for that one turn. It rides as context ahead of the question
 * ([withTurnFacts]), never inside it, so the web query (built from the question
 * and the saved user messages) and the saved chat never hold it.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-06
 * Prior: none (new file).
 * Context: Kev's senses for M1K3 Home are "summaries only, never saved to memory, never sent to the
 * web" (2026-12-06). Tool and prompt words move small brains (12-05: a few words of a tool schema
 * took two refusals to zero), so this block is plain and says when to use it; an eval is owed.
 * Confidence: 0.75.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — the second pass adds the place's name (never
 * coordinates), the day's pickups, and the waiting notifications by kind. Confidence unchanged.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 (third pass) — the last look around (Bluetooth in
 * range, the local network) rides as counts, with no device's name. Confidence unchanged.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — mail became its own kind of notification, so it
 * is counted here by name ("2 emails"); before, it was among the updates. No other line changed.
 */
object TurnFacts {
    const val HEADER = "What the phone shows right now (use it only if the question is about it):"

    fun render(input: PulseInput): String? {
        val v = input.vitals
        val lines =
            buildList {
                v.batteryPct?.let { add("- Battery: $it%" + if (v.charging) ", charging." else ".") }
                if (v.hot) add("- The phone is running hot.")
                input.nextEvent?.let {
                    val whenText = if (it.startsInMinutes <= 0) "now" else "in ${it.startsInMinutes} min"
                    add("- Next event: ${clean(it.title)} at ${clean(it.startLabel)}, $whenText.")
                }
                input.place?.let {
                    val name = clean(it).replace('"', '\'')
                    // The street is the address service's word. In quotes of its own, like the name, a
                    // sentence in it reads as a quoted name and not as something said to the brain.
                    val street = input.placeAddress?.let { address -> clean(address).replace('"', '\'') }?.takeIf(String::isNotEmpty)
                    add("- The user is at a place they named \"$name\"" + (street?.let { s -> ", on \"$s\"." } ?: "."))
                }
                val triage = input.triage
                if (triage != null && triage.total > 0) {
                    add("- Notifications waiting: ${triage.total} (${kinds(triage)}).")
                } else {
                    input.waiting?.takeIf { it.count > 0 }?.let {
                        val from = if (it.apps.isEmpty()) "" else " (${it.apps.take(3).joinToString(", ") { app -> clean(app) }})"
                        add("- Notifications waiting: ${it.count}$from.")
                    }
                }
                input.nearby?.let { add("- ${it.fact}") }
                input.network?.let { add("- ${it.fact}") }
                input.heartbeat?.takeIf { it.pickups > 0 }?.let { add("- Pickups today: ${it.pickups}.") }
                input.screenTime?.takeIf { it.totalMinutes >= 1 }?.let {
                    val h = it.totalMinutes / 60
                    val m = it.totalMinutes % 60
                    val time = if (h > 0) "${h}h ${m}m" else "${m}m"
                    val top = it.topApps.firstOrNull()?.let { app -> ", mostly ${clean(app)}" } ?: ""
                    add("- Screen time today: $time$top.")
                }
            }
        if (lines.isEmpty()) return null
        return (listOf(HEADER) + lines).joinToString("\n")
    }

    private fun kinds(triage: Triage): String =
        buildList {
            val people = triage.of(NoteKind.PEOPLE)
            if (people.count > 0) add("${people.count} from people: ${people.apps.take(3).joinToString(", ") { clean(it) }}")
            triage.of(NoteKind.MAIL).count.takeIf { it > 0 }?.let { add("$it emails") }
            triage.of(NoteKind.EVENTS).count.takeIf { it > 0 }?.let { add("$it events") }
            triage.of(NoteKind.UPDATES).count.takeIf { it > 0 }?.let { add("$it updates") }
            triage.of(NoteKind.QUIET).count.takeIf { it > 0 }?.let { add("$it quiet") }
        }.joinToString("; ")

    /** Longest a calendar title or app name may run in the block. */
    const val MAX_FIELD = 80

    /**
     * Anyone who sends an invite writes a calendar title, and app authors write app names: a
     * newline in either could forge more lines (or instructions) in the block. One line each,
     * control characters gone, clamped (pre-push review, 2026-12-06).
     */
    fun clean(field: String): String {
        val flat = field.replace(Regex("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]+"), " ").replace(Regex("\\s+"), " ").trim()
        return if (flat.length <= MAX_FIELD) flat else flat.take(MAX_FIELD - 1).trimEnd() + "…"
    }
}

/** [block] ahead of whatever context the turn already has; null changes nothing. */
fun EnrichedContext.withTurnFacts(block: String?): EnrichedContext {
    if (block.isNullOrBlank()) return this
    val joined = if (context.isBlank()) block else "$block\n\n$context"
    return copy(context = joined, hasTurnFacts = true)
}
