package app.m1k3.ai.assistant.stt

import app.m1k3.ai.domain.stt.SttEngine
import app.m1k3.ai.domain.stt.SttState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * One microphone for a screen, that picks who listens as each listen begins: [ears] when it gives an engine, else [phone].
 * So ears that arrive, leave or fail change the next listen and never the one under way, and whoever is watching [state]
 * is not left watching an engine that has been put aside.
 *
 * Signed: Kev + claude-opus-5-6, 2026-12-31
 * Prior: none (new file).
 * Context: the first cut swapped the screen's engine when the ears failed, which threw away the words of the listen that
 * had just told it so (the pre-push review).
 * Confidence: 0.75. Like the engines it holds, it is used from the main thread only.
 */
class ChoosingSttEngine(
    private val ears: () -> SttEngine?,
    private val phone: SttEngine,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) : SttEngine {
    private val _state = MutableStateFlow<SttState>(SttState.Idle)
    override val state: StateFlow<SttState> = _state.asStateFlow()

    private val _level = MutableStateFlow(0f)
    override val level: StateFlow<Float> = _level.asStateFlow()

    private val _mayUseNetwork = MutableStateFlow(false)
    override val mayUseNetwork: StateFlow<Boolean> = _mayUseNetwork.asStateFlow()

    private var current: SttEngine = phone
    private var following: Job? = null

    override fun isAvailable(): Boolean = phone.isAvailable() || ears() != null

    override fun startListening() {
        if (_state.value is SttState.Listening || _state.value is SttState.Processing) return
        val next = ears() ?: phone
        if (next !== current) {
            current.cancel()
            current = next
        }
        following?.cancel()
        next.startListening()
        // Before this returns: a caller that starts and then watches must not see the last listen's result again.
        _mayUseNetwork.value = next.mayUseNetwork.value
        _state.value = next.state.value
        following =
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                launch { next.level.collect { _level.value = it } }
                launch { next.mayUseNetwork.collect { _mayUseNetwork.value = it } }
                next.state.collect { _state.value = it }
            }
    }

    override fun stopListening() = current.stopListening()

    override fun cancel() {
        following?.cancel()
        current.cancel()
        _level.value = 0f
        _state.value = SttState.Idle
    }

    override fun release() {
        cancel()
        current.release()
        if (current !== phone) phone.release()
    }
}
