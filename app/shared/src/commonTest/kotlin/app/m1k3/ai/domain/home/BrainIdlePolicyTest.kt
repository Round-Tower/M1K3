package app.m1k3.ai.domain.home

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-opus-5.5, 2026-12-06
 * Prior: none (new file).
 * Context: Kev, 2026-12-06: the brain loads when he asks, stays warm about ten minutes, then sleeps.
 * Android 14+ delivers only the UI-hidden and background trim levels; neither sleeps the brain (it
 * would undo the warm window every time he goes home). The older pressure levels do.
 * Confidence: 0.85.
 */
class BrainIdlePolicyTest {
    @Test
    fun `the brain stays warm ten minutes after the last turn`() {
        assertEquals(10 * 60_000L, BrainIdlePolicy.IDLE_MS)
        assertEquals(BrainIdlePolicy.IDLE_MS, BrainIdlePolicy.sleepInMs(lastTurnEndedAtMs = 1_000, nowMs = 1_000))
        assertEquals(60_000L, BrainIdlePolicy.sleepInMs(lastTurnEndedAtMs = 0, nowMs = 9 * 60_000L))
    }

    @Test
    fun `a window already spent sleeps at once`() {
        assertEquals(0L, BrainIdlePolicy.sleepInMs(lastTurnEndedAtMs = 0, nowMs = 60 * 60_000L))
    }

    @Test
    fun `leaving the app does not sleep the brain`() {
        assertFalse(BrainIdlePolicy.sleepsOn(MemorySignal.UI_HIDDEN))
        assertFalse(BrainIdlePolicy.sleepsOn(MemorySignal.BACKGROUND))
        assertFalse(BrainIdlePolicy.sleepsOn(MemorySignal.MODERATE))
    }

    @Test
    fun `real memory pressure sleeps it`() {
        assertTrue(BrainIdlePolicy.sleepsOn(MemorySignal.RUNNING_LOW))
        assertTrue(BrainIdlePolicy.sleepsOn(MemorySignal.RUNNING_CRITICAL))
        assertTrue(BrainIdlePolicy.sleepsOn(MemorySignal.COMPLETE))
    }

    @Test
    fun `trim levels map to signals`() {
        assertEquals(MemorySignal.COMPLETE, MemorySignal.fromTrimLevel(80))
        assertEquals(MemorySignal.MODERATE, MemorySignal.fromTrimLevel(60))
        assertEquals(MemorySignal.BACKGROUND, MemorySignal.fromTrimLevel(40))
        assertEquals(MemorySignal.UI_HIDDEN, MemorySignal.fromTrimLevel(20))
        assertEquals(MemorySignal.RUNNING_CRITICAL, MemorySignal.fromTrimLevel(15))
        assertEquals(MemorySignal.RUNNING_LOW, MemorySignal.fromTrimLevel(10))
        assertEquals(null, MemorySignal.fromTrimLevel(5))
    }
}
