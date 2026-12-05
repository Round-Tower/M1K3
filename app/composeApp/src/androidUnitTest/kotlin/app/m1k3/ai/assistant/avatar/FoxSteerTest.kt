package app.m1k3.ai.assistant.avatar

import app.m1k3.ai.domain.avatar.FoxSpin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Signed: Kev + claude-opus-5.5, 2026-12-05
 * Prior: none (new file)
 * Context: the finger's side of the fox's turntable: every touch wakes the renderer, and a hard
 * flick asks for zoomies exactly once.
 * Confidence: 0.85
 */
class FoxSteerTest {
    @Test
    fun `every touch wakes the renderer`() {
        val steer = FoxSteer()
        var nudges = 0
        steer.onChange = { nudges++ }

        steer.grab()
        steer.drag(10f)
        steer.release(0f)

        assertEquals(3, nudges)
        assertEquals(10f * FoxSpin.DEGREES_PER_DP, steer.spin.degrees, 1e-3f)
    }

    @Test
    fun `a hard flick asks for zoomies once`() {
        val steer = FoxSteer()
        steer.grab()
        steer.release(FoxSpin.ZOOMIES_DP_PER_SECOND * 2)

        assertTrue(steer.takeZoom())
        assertFalse(steer.takeZoom(), "taken once, then cleared")
    }

    @Test
    fun `a gentle flick only spins`() {
        val steer = FoxSteer()
        steer.grab()
        steer.release(400f)

        assertFalse(steer.takeZoom())
        steer.advance(0.1f)
        assertTrue(steer.spin.degrees > 0f)
    }
}
