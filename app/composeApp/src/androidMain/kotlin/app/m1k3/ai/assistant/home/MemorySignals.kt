package app.m1k3.ai.assistant.home

import app.m1k3.ai.domain.home.MemorySignal
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * The process's memory signals, from [app.m1k3.ai.assistant.M1K3Application.onTrimMemory]
 * to the chat's brain idle watcher. Dropped when nobody listens: a signal is about now.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-06
 * Prior: none (new file).
 * Context: M1K3 Home, "load on ask, sleep idle". Confidence: 0.85.
 */
object MemorySignals {
    private val signals = MutableSharedFlow<MemorySignal>(extraBufferCapacity = 4)

    val flow: SharedFlow<MemorySignal> = signals.asSharedFlow()

    fun onTrimMemory(level: Int) {
        MemorySignal.fromTrimLevel(level)?.let { signals.tryEmit(it) }
    }
}
