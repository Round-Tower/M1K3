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

    /** How late a timer may fire and still count as on time. Later than this, the process was frozen. */
    const val FROZEN_GRACE_MS: Long = 60_000L

    /**
     * Whether an idle timer armed at [armedAtMs] for [idleMs] should sleep the brain when it
     * fires at [nowMs]. Android freezes a cached process, so a chat in the background fires
     * its timer only on a thaw, usually the next ask: sleeping then would free the brain
     * just as it is wanted. A late timer leaves it warm; the system reclaims frozen
     * processes itself (found on the emulator, 2026-12-06).
     */
    fun sleepsAfterWait(
        armedAtMs: Long,
        nowMs: Long,
        idleMs: Long,
    ): Boolean = nowMs - armedAtMs <= idleMs + FROZEN_GRACE_MS

    fun sleepsOn(signal: MemorySignal): Boolean =
        when (signal) {
            MemorySignal.RUNNING_LOW, MemorySignal.RUNNING_CRITICAL, MemorySignal.COMPLETE -> true
            MemorySignal.UI_HIDDEN, MemorySignal.BACKGROUND, MemorySignal.MODERATE -> false
        }
}
