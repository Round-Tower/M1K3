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
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 — the clock says when the brain comes into memory
 * and when it has put it to sleep ([onAwake]), for the home's "Brain" row, and it is told when a
 * load failed ([lost]). It does not hear a release: a brain switched away from is followed by
 * the next one's quiet or its failure, and the row's other half (is that process alive) covers
 * a process that died. Confidence 0.8.
 */
class BrainIdleClock(
    private val scope: CoroutineScope,
    private val idleMs: Long = BrainIdlePolicy.IDLE_MS,
    private val wallClockMs: () -> Long,
    memorySignals: Flow<MemorySignal>,
    /**
     * Told when the brain comes into memory (true) and when this clock puts it to sleep (false),
     * once per change: M1K3 Home's "Brain" row reads what this leaves behind (BrainPresence).
     */
    private val onAwake: (Boolean) -> Unit = {},
) {
    private val logger = Logger.withTag("BrainIdleClock")
    private var timer: Job? = null
    private var engine: BaseLlmEngine? = null
    private var busy = false
    private var awake = false

    private fun say(nowAwake: Boolean) {
        if (awake == nowAwake) return
        awake = nowAwake
        onAwake(nowAwake)
    }

    init {
        scope.launch {
            memorySignals.collect { signal ->
                val quietEngine = engine.takeIf { !busy }
                if (BrainIdlePolicy.sleepsOn(signal) && quietEngine?.sleep() == true) {
                    say(false)
                    logger.i { "Brain asleep on memory pressure ($signal)" }
                }
            }
        }
    }

    /** A turn started: no sleeping under it. */
    fun busy() {
        busy = true
        // A turn loads a slept brain before it answers.
        if (engine != null) say(true)
        timer?.cancel()
    }

    /** The brain would not load: there is none in memory, and nothing for the window to sleep. */
    fun lost() {
        busy = false
        engine = null
        timer?.cancel()
        say(false)
    }

    /** The chat is quiet with [engine] loaded: the window starts now. */
    fun quiet(engine: BaseLlmEngine) {
        busy = false
        this.engine = engine
        // The engine's own word: a turn whose wake failed ends quiet too, with nothing in memory.
        say(engine.isLoaded)
        timer?.cancel()
        val armedAt = wallClockMs()
        timer =
            scope.launch {
                delay(idleMs)
                if (!BrainIdlePolicy.sleepsAfterWait(armedAt, wallClockMs(), idleMs)) {
                    logger.i { "Idle timer woke late (the process was frozen): the brain stays warm" }
                } else if (engine.sleep()) {
                    say(false)
                    logger.i { "Brain asleep after ${idleMs / 1000}s idle" }
                } else if (!engine.isLoaded) {
                    // Nothing to put to sleep: it was never there (a wake that failed).
                    say(false)
                }
            }
    }
}
