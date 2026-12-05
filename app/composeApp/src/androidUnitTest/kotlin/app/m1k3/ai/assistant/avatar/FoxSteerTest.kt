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
    fun `with no 3D fox moving, touches are not saved up for later`() {
        // The pixel face, reduce motion, or a fox still loading: nothing to turn.
        val steer = FoxSteer()
        steer.grab()
        steer.drag(100f)
        steer.release(FoxSpin.ZOOMIES_DP_PER_SECOND * 2)

        assertEquals(0f, steer.spin.degrees)
        assertFalse(steer.spin.moving)
        assertFalse(steer.takeZoom())
    }

    @Test
    fun `a drag cut off without an end lets go`() {
        val steer = FoxSteer().apply { accepting = true }
        steer.grab()
        steer.drag(30f)

        steer.letGo()

        assertFalse(steer.spin.isHeld)
        assertEquals(0f, steer.spin.velocity)
    }

    @Test
    fun `letting go does not stop a spin already coasting`() {
        val steer = FoxSteer().apply { accepting = true }
        steer.grab()
        steer.release(600f)
        val coasting = steer.spin.velocity

        steer.letGo()

        assertEquals(coasting, steer.spin.velocity)
    }

    @Test
    fun `every touch wakes the renderer`() {
        val steer = FoxSteer().apply { accepting = true }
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
        val steer = FoxSteer().apply { accepting = true }
        steer.grab()
        steer.release(FoxSpin.ZOOMIES_DP_PER_SECOND * 2)

        assertTrue(steer.takeZoom())
        assertFalse(steer.takeZoom(), "taken once, then cleared")
    }

    @Test
    fun `a gentle flick only spins`() {
        val steer = FoxSteer().apply { accepting = true }
        steer.grab()
        steer.release(400f)

        assertFalse(steer.takeZoom())
        steer.advance(0.1f)
        assertTrue(steer.spin.degrees > 0f)
    }

    // #945's follow-up: one rule for the forced fox, read by chat and voice mode alike.
    @Test
    fun `the forced fox is a debug build's switch only`() {
        assertTrue(FoxForce.applies(on = true, debuggable = true))
        assertFalse(FoxForce.applies(on = true, debuggable = false), "a release build never forces it")
        assertFalse(FoxForce.applies(on = false, debuggable = true))
    }
}
