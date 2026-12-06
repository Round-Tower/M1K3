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
    fun `the brain stays warm ten minutes`() {
        assertEquals(10 * 60_000L, BrainIdlePolicy.IDLE_MS)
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

    // Emulator, 2026-12-06: Android freezes a cached process, so the idle timer of a chat sent to the
    // background fired only when something thawed it (minutes late). On a phone that thaw is the next
    // ask: sleeping then frees the brain just as it is wanted. A late timer leaves the brain warm; the
    // system reclaims a frozen process itself.
    @Test
    fun `a timer that fired on time sleeps the brain`() {
        assertTrue(BrainIdlePolicy.sleepsAfterWait(armedAtMs = 0, nowMs = 600_000, idleMs = 600_000))
        assertTrue(BrainIdlePolicy.sleepsAfterWait(armedAtMs = 0, nowMs = 650_000, idleMs = 600_000))
    }

    @Test
    fun `a timer that fired late was frozen and leaves the brain warm`() {
        assertFalse(BrainIdlePolicy.sleepsAfterWait(armedAtMs = 0, nowMs = 727_000, idleMs = 600_000))
    }
}
