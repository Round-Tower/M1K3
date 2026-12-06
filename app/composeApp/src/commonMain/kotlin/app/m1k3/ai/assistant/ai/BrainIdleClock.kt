package app.m1k3.ai.assistant.ai

import app.m1k3.ai.assistant.utils.Logger
import app.m1k3.ai.domain.home.BrainIdlePolicy
import app.m1k3.ai.domain.home.MemorySignal
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/**
 * When the brain sleeps: [idleMs] after the chat goes quiet, or at once under
 * real memory pressure. App-scoped, so the window outlives the chat that opened
 * it (Back at the chat's root must not free the brain). A timer that fires late
 * was frozen with its process and leaves the brain warm ([BrainIdlePolicy.sleepsAfterWait]).
 *
 * Called from the main thread only ([scope] is main-bound on the app), so its
 * state needs no lock.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-06
 * Prior: none (new file; moved out of ChatScreenViewModel after the pre-push review).
 * Context: M1K3 Home, Kev's "load on ask, sleep idle". Confidence: 0.85.
 */
class BrainIdleClock(
    private val scope: CoroutineScope,
    private val idleMs: Long = BrainIdlePolicy.IDLE_MS,
    private val wallClockMs: () -> Long,
    memorySignals: Flow<MemorySignal>,
) {
    private val logger = Logger.withTag("BrainIdleClock")
    private var timer: Job? = null
    private var engine: BaseLlmEngine? = null
    private var busy = false

    init {
        scope.launch {
            memorySignals.collect { signal ->
                val quietEngine = engine.takeIf { !busy }
                if (BrainIdlePolicy.sleepsOn(signal) && quietEngine?.sleep() == true) {
                    logger.i { "Brain asleep on memory pressure ($signal)" }
                }
            }
        }
    }

    /** A turn started: no sleeping under it. */
    fun busy() {
        busy = true
        timer?.cancel()
    }

    /** The chat is quiet with [engine] loaded: the window starts now. */
    fun quiet(engine: BaseLlmEngine) {
        busy = false
        this.engine = engine
        timer?.cancel()
        val armedAt = wallClockMs()
        timer =
            scope.launch {
                delay(idleMs)
                if (!BrainIdlePolicy.sleepsAfterWait(armedAt, wallClockMs(), idleMs)) {
                    logger.i { "Idle timer woke late (the process was frozen): the brain stays warm" }
                } else if (engine.sleep()) {
                    logger.i { "Brain asleep after ${idleMs / 1000}s idle" }
                }
            }
    }
}
