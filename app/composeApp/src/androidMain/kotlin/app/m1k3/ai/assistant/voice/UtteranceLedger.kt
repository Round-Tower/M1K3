package app.m1k3.ai.assistant.voice

/**
 * Which spoken utterance is waiting to hear that it has ended. One at a time:
 * starting a new one cuts the old one off (the platform voice flushes its
 * queue), so the old one is told at once rather than left waiting, and late
 * news about it cannot end the new one.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.8. Written after a
 * code review found a cut-off `speak` never returned, which left the app
 * believing M1K3 was still talking (no sounds, no spoken replies) until it was
 * restarted. Prior: none (new file).
 */
class UtteranceLedger {
    private var count = 0
    private var waiting: Pair<String, () -> Unit>? = null

    /** Registers a new utterance, releasing the one before it. Returns the id to speak it under. */
    fun begin(onEnded: () -> Unit): String {
        val cutOff: (() -> Unit)?
        val id: String
        synchronized(this) {
            cutOff = waiting?.second
            count += 1
            id = "m1k3-voice-$count"
            waiting = id to onEnded
        }
        cutOff?.invoke()
        return id
    }

    /** The platform says [id] finished, failed or was stopped. A null id (older callbacks) means whatever is waiting. */
    fun ended(id: String?) {
        val told: (() -> Unit)?
        synchronized(this) {
            val current = waiting
            told = if (current != null && (id == null || id == current.first)) current.second else null
            if (told != null) waiting = null
        }
        told?.invoke()
    }
}
