package app.m1k3.ai.domain.home

import app.m1k3.ai.domain.ai.BrainConfig
import app.m1k3.ai.domain.ai.M1K3Tier

/**
 * Whether the brain is in memory, as M1K3 Home can tell from outside the process that holds it.
 *
 * The home never loads a model, so it could not say whether an ask would be answered at once or
 * after a load. The brain's process leaves its own process id under [AWAKE_PID_KEY] while the
 * brain is loaded, and takes it away when the brain sleeps. The home believes the marker only
 * while that very process is alive: a process the system killed leaves its marker behind, and
 * the app coming back as a new process has no brain loaded yet.
 *
 * No seconds are promised. The last load's time is a warm read; after a reboot the same load
 * reads 2.6 GB cold, and a number that is sometimes three times out is worse than none.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-07
 * Prior: none (new file).
 * Context: Kev, 2026-12-07: "Go for the Context Intelligence". Shaped by a challenger read the
 * same day: reuse the home's existing peek at the main settings file, put the process id in the
 * marker, show no seconds.
 * Confidence: 0.8 for the rule (pure, tested). Unseen on a phone: whether Android always lists
 * the main process to `:home`, which the row degrades from safely (it reads asleep).
 */
object BrainPresence {
    /** In the main process's settings: its process id while the brain is loaded, absent otherwise. */
    const val AWAKE_PID_KEY = "brain_awake_pid"

    enum class State { AWAKE, ASLEEP }

    /** [mainPids] are the live processes that could hold the brain (the app's main process). */
    fun state(
        markerPid: Int?,
        mainPids: Set<Int>,
    ): State = if (markerPid != null && markerPid in mainPids) State.AWAKE else State.ASLEEP

    /** The saved marker as a process id; anything else is no marker. */
    fun pidFrom(saved: String?): Int? = saved?.toIntOrNull()?.takeIf { it > 0 }

    fun tierKeyOf(tier: M1K3Tier): String = BrainConfig.keyOf(tier)

    /**
     * The home's "Brain" row: which brain, and what an ask will meet. Null when no brain has been
     * chosen yet ([tierKey] is absent or not one this build knows): there is nothing to say.
     */
    fun line(
        tierKey: String?,
        state: State,
    ): String? {
        val tier = M1K3Tier.all().firstOrNull { BrainConfig.keyOf(it) == tierKey } ?: return null
        val name = tier.displayName.substringBefore(' ')
        return when (state) {
            State.AWAKE -> "$name, awake"
            State.ASLEEP -> "$name, asleep: it wakes when you ask"
        }
    }
}
