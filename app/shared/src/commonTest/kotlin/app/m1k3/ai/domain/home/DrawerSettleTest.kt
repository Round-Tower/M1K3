package app.m1k3.ai.domain.home

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: none (new file).
 * Context: M1K3 Home's app list follows the finger (Kev, 2026-12-06: "more seemless elagant
 * animations of screens"). When the finger lifts, a flick decides; without one, where it was let go.
 * Confidence: 0.8 (the numbers are for a Pixel to tune).
 */
class DrawerSettleTest {
    @Test
    fun `a flick up opens and a flick down closes, wherever it was let go`() {
        assertTrue(DrawerSettle.opens(progress = 0.1f, velocity = -1200f))
        assertFalse(DrawerSettle.opens(progress = 0.9f, velocity = 1200f))
    }

    @Test
    fun `let go gently, it goes to the nearer end`() {
        assertTrue(DrawerSettle.opens(progress = 0.6f, velocity = 100f))
        assertFalse(DrawerSettle.opens(progress = 0.3f, velocity = -100f))
    }
}
