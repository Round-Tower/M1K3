package app.m1k3.ai.domain.home

/** The system's memory signals, named apart from Android's trim-level ints so the policy stays pure. */
enum class MemorySignal {
    UI_HIDDEN,
    BACKGROUND,
    MODERATE,
    RUNNING_LOW,
    RUNNING_CRITICAL,
    COMPLETE,
    ;

    companion object {
        /**
         * From `ComponentCallbacks2.onTrimMemory`'s level (the platform's constants, which
         * are stable API: 5, 10, 15, 20, 40, 60, 80). RUNNING_MODERATE (5) asks for nothing.
         */
        fun fromTrimLevel(level: Int): MemorySignal? =
            when {
                level >= 80 -> COMPLETE
                level >= 60 -> MODERATE
                level >= 40 -> BACKGROUND
                level >= 20 -> UI_HIDDEN
                level >= 15 -> RUNNING_CRITICAL
                level >= 10 -> RUNNING_LOW
                else -> null
            }
    }
}

/**
 * When the brain sleeps: [IDLE_MS] after the last turn, or at once under real
 * memory pressure. Leaving the app is not pressure; the warm window is the point.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-06
 * Prior: none (new file).
 * Context: Kev, 2026-12-06: "load on ask, sleep idle". Android 14+ sends only UI_HIDDEN and
 * BACKGROUND, so on the Pixel the idle timer does the work.
 * Confidence: 0.85.
 */
object BrainIdlePolicy {
    const val IDLE_MS: Long = 10 * 60_000L

    fun sleepInMs(
        lastTurnEndedAtMs: Long,
        nowMs: Long,
    ): Long = (IDLE_MS - (nowMs - lastTurnEndedAtMs)).coerceIn(0L, IDLE_MS)

    fun sleepsOn(signal: MemorySignal): Boolean =
        when (signal) {
            MemorySignal.RUNNING_LOW, MemorySignal.RUNNING_CRITICAL, MemorySignal.COMPLETE -> true
            MemorySignal.UI_HIDDEN, MemorySignal.BACKGROUND, MemorySignal.MODERATE -> false
        }
}
