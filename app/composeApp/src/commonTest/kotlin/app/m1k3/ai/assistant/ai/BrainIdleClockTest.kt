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
}
