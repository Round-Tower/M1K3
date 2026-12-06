package app.m1k3.ai.domain.home

/** What M1K3 Home may sense beyond the phone's own vitals. */
enum class Sense { USAGE, NOTIFICATIONS, CALENDAR, PLACE, NEARBY, NETWORK }

enum class SenseState { OFF, NEEDS_GRANT, ON }

/**
 * A sense reads only when switched on in M1K3 AND granted by the system. The
 * switch comes first; the system's grant is asked only after it. A grant on its
 * own (left over, or given elsewhere) does not switch a sense on.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-06
 * Prior: none (new file).
 * Context: Kev picked usage, notifications and calendar for M1K3 Home (2026-12-06), each off until
 * he switches it on, summaries only, never saved to memory, never sent to the web. The rule is the
 * Mac's (macos/docs/CONTEXT_TOOLS_PLAN.md). Confidence: 0.9.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — a fourth sense, PLACE (approximate location, for
 * "usually here"), under the same rule: off until switched on, then the system's grant. Kev asked
 * for location in the second pass; that it is approximate-only is my choice. Confidence unchanged.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 (third pass) — two more, NEARBY (Bluetooth) and
 * NETWORK (the local network), for Kev's "BLE intellegence, local network intellegence". Same
 * rule, and both look only when asked (Around.kt). Confidence unchanged.
 */
object SenseConsent {
    fun state(
        switchedOn: Boolean,
        granted: Boolean,
    ): SenseState =
        when {
            !switchedOn -> SenseState.OFF
            !granted -> SenseState.NEEDS_GRANT
            else -> SenseState.ON
        }

    fun reads(state: SenseState): Boolean = state == SenseState.ON
}
