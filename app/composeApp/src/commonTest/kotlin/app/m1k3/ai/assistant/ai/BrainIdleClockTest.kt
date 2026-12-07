package app.m1k3.ai.assistant.ai

import app.m1k3.ai.assistant.mocks.MockBaseLlmEngine
import app.m1k3.ai.domain.home.MemorySignal
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/*
 * Signed: Kev + claude-opus-5.5, 2026-12-06
 * Prior: none (new file; the clock lived in ChatScreenViewModel until the pre-push review).
 * Context: Kev: the brain loads when asked and sleeps after ten quiet minutes. The review found the
 * chat's own clock died with the chat: Back at its root cleared it and freed the brain at once, so
 * every "ask, read, Back" paid a cold load. The clock now outlives the chat. Android also freezes a
 * cached process: a timer that fires late was frozen and leaves the brain warm.
 * Confidence: 0.85.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BrainIdleClockTest {
    private fun TestScope.clock(
        signals: MutableSharedFlow<MemorySignal> = MutableSharedFlow(),
        wall: () -> Long = { testScheduler.currentTime },
    ) = BrainIdleClock(scope = backgroundScope, idleMs = 1_000L, wallClockMs = wall, memorySignals = signals)

    @Test
    fun `a quiet brain sleeps once the window passes`() =
        runTest {
            val engine = MockBaseLlmEngine()
            val clock = clock()
            clock.quiet(engine)
            advanceTimeBy(999)
            runCurrent()
            assertEquals(0, engine.sleepCallCount)
            advanceTimeBy(2)
            runCurrent()
            assertEquals(1, engine.sleepCallCount)
        }

    @Test
    fun `a turn stops the clock and the next quiet restarts it`() =
        runTest {
            val engine = MockBaseLlmEngine()
            val clock = clock()
            clock.quiet(engine)
            advanceTimeBy(800)
            clock.busy()
            advanceTimeBy(800)
            runCurrent()
            assertEquals(0, engine.sleepCallCount)
            clock.quiet(engine)
            advanceTimeBy(800)
            runCurrent()
            assertEquals(0, engine.sleepCallCount, "the window restarted at the second quiet")
            advanceTimeBy(300)
            runCurrent()
            assertEquals(1, engine.sleepCallCount)
        }

    @Test
    fun `the clock outlives the chat that started it`() =
        runTest {
            val engine = MockBaseLlmEngine()
            val clock = clock()
            clock.quiet(engine)
            // The chat is cleared (Back at its root): nothing is called, and nothing is freed early.
            advanceTimeBy(500)
            runCurrent()
            assertEquals(0, engine.sleepCallCount)
            advanceTimeBy(600)
            runCurrent()
            assertEquals(1, engine.sleepCallCount)
        }

    @Test
    fun `a timer that fires late from a frozen process leaves the brain warm`() =
        runTest {
            val engine = MockBaseLlmEngine()
            // The wall clock ran on five minutes while the process was frozen.
            val clock = clock(wall = { testScheduler.currentTime.let { if (it >= 1_000) it + 300_000 else it } })
            clock.quiet(engine)
            advanceTimeBy(1_100)
            runCurrent()
            assertEquals(0, engine.sleepCallCount)
        }

    @Test
    fun `memory pressure sleeps a quiet brain at once, never a busy one`() =
        runTest {
            val engine = MockBaseLlmEngine()
            val signals = MutableSharedFlow<MemorySignal>()
            val clock = clock(signals)
            runCurrent()
            clock.busy()
            signals.emit(MemorySignal.RUNNING_LOW)
            runCurrent()
            assertEquals(0, engine.sleepCallCount)

            clock.quiet(engine)
            signals.emit(MemorySignal.UI_HIDDEN)
            runCurrent()
            assertEquals(0, engine.sleepCallCount)
            signals.emit(MemorySignal.RUNNING_LOW)
            runCurrent()
            assertEquals(1, engine.sleepCallCount)
        }

    // Added 2026-12-07: the clock says when the brain is in memory, for the home's "awake" row.

    @Test
    fun `it says awake when the chat goes quiet on a loaded brain, and asleep when the window passes`() =
        runTest {
            val said = mutableListOf<Boolean>()
            val clock = BrainIdleClock(backgroundScope, 1_000L, { testScheduler.currentTime }, MutableSharedFlow(), onAwake = { said += it })
            clock.quiet(MockBaseLlmEngine())
            assertEquals(listOf(true), said)
            advanceTimeBy(1_001)
            runCurrent()
            assertEquals(listOf(true, false), said)
        }

    @Test
    fun `a turn on a slept brain wakes it, and it is said once however often the chat goes quiet`() =
        runTest {
            val said = mutableListOf<Boolean>()
            val clock = BrainIdleClock(backgroundScope, 1_000L, { testScheduler.currentTime }, MutableSharedFlow(), onAwake = { said += it })
            val engine = MockBaseLlmEngine()
            clock.quiet(engine)
            clock.quiet(engine)
            advanceTimeBy(1_001)
            runCurrent()
            clock.busy()
            clock.quiet(engine)
            assertEquals(listOf(true, false, true), said)
        }

    @Test
    fun `a brain that would not sleep is still awake`() =
        runTest {
            val said = mutableListOf<Boolean>()
            val clock = BrainIdleClock(backgroundScope, 1_000L, { testScheduler.currentTime }, MutableSharedFlow(), onAwake = { said += it })
            // A turn was running when the window passed: the model is still in memory.
            clock.quiet(MockBaseLlmEngine().apply { sleeps = false })
            advanceTimeBy(1_001)
            runCurrent()
            assertEquals(listOf(true), said)
        }

    @Test
    fun `a brain that would not load is not awake, and nothing is left to put to sleep`() =
        runTest {
            val said = mutableListOf<Boolean>()
            val clock = BrainIdleClock(backgroundScope, 1_000L, { testScheduler.currentTime }, MutableSharedFlow(), onAwake = { said += it })
            val engine = MockBaseLlmEngine()
            clock.quiet(engine)
            clock.lost()
            advanceTimeBy(1_001)
            runCurrent()
            assertEquals(listOf(true, false), said)
            assertEquals(0, engine.sleepCallCount)
            // A turn on the screen's retry does not call it awake again by itself.
            clock.busy()
            assertEquals(listOf(true, false), said)
        }

    @Test
    fun `a slept brain whose wake failed is not called awake when its turn ends`() =
        runTest {
            // From the pre-push review: the turn calls it awake as it starts, the wake fails, the
            // chat goes quiet again, and nothing ever said asleep (there was nothing to put to sleep).
            val said = mutableListOf<Boolean>()
            val clock = BrainIdleClock(backgroundScope, 1_000L, { testScheduler.currentTime }, MutableSharedFlow(), onAwake = { said += it })
            val engine = MockBaseLlmEngine()
            clock.quiet(engine)
            advanceTimeBy(1_001)
            runCurrent()
            clock.busy()
            engine.loadedNow = false
            engine.sleeps = false
            clock.quiet(engine)
            assertEquals(listOf(true, false, true, false), said)
        }

    @Test
    fun `memory pressure that sleeps the brain says asleep`() =
        runTest {
            val said = mutableListOf<Boolean>()
            val signals = MutableSharedFlow<MemorySignal>()
            val clock = BrainIdleClock(backgroundScope, 1_000L, { testScheduler.currentTime }, signals, onAwake = { said += it })
            runCurrent()
            clock.quiet(MockBaseLlmEngine())
            signals.emit(MemorySignal.RUNNING_LOW)
            runCurrent()
            assertEquals(listOf(true, false), said)
        }
}
