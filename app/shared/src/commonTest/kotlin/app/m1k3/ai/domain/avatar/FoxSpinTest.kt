package app.m1k3.ai.domain.avatar

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Signed: Kev + claude-opus-5.5, 2026-12-05
 * Prior: none (new file)
 * Context: Kev: "max the fox rotatable" and "we'll take your recommendations": a sideways drag turns
 * the fox, a flick spins it on, and left alone it turns back to face the person.
 * Confidence: 0.75 on the rules; the feel (degrees per dp, friction) is a phone check.
 */
class FoxSpinTest {
    private fun FoxSpin.run(
        seconds: Float,
        step: Float = 1f / 60f,
    ): FoxSpin {
        var s = this
        var t = 0f
        while (t < seconds) {
            s = s.advance(step)
            t += step
        }
        return s
    }

    @Test
    fun `a drag turns the fox with the finger`() {
        val spun = FoxSpin().grab().dragged(100f)

        assertEquals(100f * FoxSpin.DEGREES_PER_DP, spun.degrees, 1e-3f)
    }

    @Test
    fun `while held it stays where the finger put it`() {
        val held = FoxSpin().grab().dragged(50f)

        assertEquals(held.degrees, held.run(1f).degrees, 1e-3f)
    }

    @Test
    fun `a flick keeps it turning, slowing to a stop`() {
        val flicked = FoxSpin().grab().released(600f)
        val soon = flicked.run(0.2f)
        val later = soon.run(1.5f)

        assertTrue(soon.degrees > 0f)
        assertTrue(later.degrees > soon.degrees, "still coasting")
        assertTrue(abs(later.velocity) < abs(soon.velocity), "slowing")
        assertEquals(0f, later.run(3f).velocity, "stops")
    }

    @Test
    fun `left alone it turns back to face the person`() {
        val turned = FoxSpin().grab().dragged(200f).released(0f)
        val back = turned.run(FoxSpin.RETURN_AFTER_SECONDS + 3f)

        assertEquals(0f, back.degrees)
        assertFalse(back.moving)
    }

    @Test
    fun `it turns back the short way round`() {
        // 350 degrees round is 10 short of facing front: it goes on 10, it does not unwind 350.
        val nearly = FoxSpin(degrees = 350f)
        val next = nearly.run(FoxSpin.RETURN_AFTER_SECONDS + 0.2f)

        assertTrue(next.degrees > 350f || next.degrees in 0f..10f, "went the short way: ${next.degrees}")
    }

    @Test
    fun `a front-facing, still fox asks for no frames`() {
        assertFalse(FoxSpin().moving)
        // A finger resting on it changes nothing on screen: each move asks for its own frame.
        assertFalse(FoxSpin().grab().moving)
        assertTrue(FoxSpin().grab().isHeld)
        assertTrue(FoxSpin(degrees = 30f).moving, "it still has to turn back")
    }

    @Test
    fun `a flick is capped, so a wild one turns fast but never strobes`() {
        val wild = FoxSpin().grab().released(50_000f)

        assertEquals(FoxSpin.MAX_DEGREES_PER_SECOND, wild.velocity)
        assertEquals(-FoxSpin.MAX_DEGREES_PER_SECOND, FoxSpin().grab().released(-50_000f).velocity)
    }

    @Test
    fun `a broken reading from the finger is ignored`() {
        val spin = FoxSpin().grab().dragged(Float.NaN).released(Float.POSITIVE_INFINITY)

        assertEquals(0f, spin.degrees)
        assertEquals(0f, spin.velocity)
        assertFalse(spin.moving)
    }

    @Test
    fun `a long drag backwards still turns back the short way`() {
        val back = FoxSpin().grab().dragged(-400f / FoxSpin.DEGREES_PER_DP).released(0f)
        // -400 degrees is 40 short of the front, the other way round.
        val next = back.run(FoxSpin.RETURN_AFTER_SECONDS + 0.2f)

        assertTrue(next.degrees in 320f..360f, "went the short way: ${next.degrees}")
        assertEquals(0f, back.run(FoxSpin.RETURN_AFTER_SECONDS + 5f).degrees)
    }

    @Test
    fun `only a hard flick is zoomies`() {
        assertTrue(FoxSpin.isZoomies(FoxSpin.ZOOMIES_DP_PER_SECOND + 1f))
        assertTrue(FoxSpin.isZoomies(-FoxSpin.ZOOMIES_DP_PER_SECOND - 1f))
        assertFalse(FoxSpin.isZoomies(300f))
    }
}
