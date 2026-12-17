package app.m1k3.ai.domain.avatar

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-opus-5.5, 2026-12-05
 * Prior: none (new file).
 * Context: Kev: "it seems the pixelation draws over the avatar too". The Life field starts from the
 * pixel face in the middle of the screen and wraps everywhere, and the fox is a see-through
 * wireframe, so cells showed through the face (and the CRT's scanlines striped them). The field
 * now keeps clear of the face: dark behind it, fading back in toward the face's edge.
 * Confidence: 0.75; the feather width is a first guess for a phone.
 */
class LifeClearingTest {
    private val clearing = LifeClearing(centreX = 0.5f, centreY = 0.3f, radiusX = 0.4f, radiusY = 0.2f)

    @Test
    fun `nothing shows behind the middle of the face`() {
        assertEquals(0f, clearing.visibility(0.5f, 0.3f))
        assertEquals(0f, clearing.visibility(0.55f, 0.32f))
    }

    @Test
    fun `everything shows away from the face`() {
        assertEquals(1f, clearing.visibility(0.5f, 0.9f))
        assertEquals(1f, clearing.visibility(0.02f, 0.02f))
    }

    @Test
    fun `light comes back gradually toward the face's edge`() {
        val steps = (0..10).map { clearing.visibility(0.5f + it * 0.04f, 0.3f) }

        assertTrue(steps.zipWithNext().all { (a, b) -> b >= a }, "never brighter nearer the middle: $steps")
        assertTrue(steps.any { it > 0f && it < 1f }, "a soft edge, not a hard one: $steps")
        assertEquals(1f, steps.last(), 1e-4f, "full light at the ellipse's edge")
    }

    @Test
    fun `a face's box on screen becomes a clearing in the field's own fractions`() {
        // A 1000 x 2000 field placed at y = 100 on screen; the face is 800 x 600 starting at (100, 300).
        val c =
            LifeClearing.around(
                left = 100f,
                top = 300f,
                right = 900f,
                bottom = 900f,
                fieldLeft = 0f,
                fieldTop = 100f,
                fieldWidth = 1000f,
                fieldHeight = 2000f,
            )!!

        assertEquals(0.5f, c.centreX, 1e-4f)
        assertEquals(0.25f, c.centreY, 1e-4f)
        assertEquals(0.4f, c.radiusX, 1e-4f)
        assertEquals(0.15f, c.radiusY, 1e-4f)
    }

    @Test
    fun `no clearing for an empty box or an empty field`() {
        assertNull(LifeClearing.around(10f, 10f, 10f, 50f, 0f, 0f, 100f, 100f))
        assertNull(LifeClearing.around(10f, 10f, 50f, 50f, 0f, 0f, 0f, 100f))
    }

    @Test
    fun `a clearing with no feather has a hard edge, not a broken one`() {
        // Review pass, 2026-12-05: a zero feather divided by zero (NaN light).
        val hard = clearing.copy(feather = 0f)

        assertEquals(0f, hard.visibility(0.5f, 0.3f))
        assertEquals(1f, hard.visibility(0.5f, 0.9f))
    }

    // The 3D pixel face fills its box to the corners (a matrix of cubes), where the fox stands inside an oval.
    private val boxed =
        LifeClearing.outside(
            left = 100f, top = 200f, right = 500f, bottom = 600f,
            fieldLeft = 0f, fieldTop = 0f, fieldWidth = 1000f, fieldHeight = 2000f,
        )!!

    @Test
    fun `a boxed clearing hides everything inside the box, right into its corners`() {
        assertEquals(0f, boxed.visibility(0.3f, 0.2f))
        assertEquals(0f, boxed.visibility(0.101f, 0.101f))
        assertEquals(0f, boxed.visibility(0.499f, 0.299f))
    }

    @Test
    fun `beyond a boxed clearing the light comes back over a band, then all of it`() {
        // The box is 400 by 400 on a 1000 by 2000 field: half a side is 200, and the band is a share of that.
        val band = 200f * LifeClearing.BOX_BAND
        val justOut = boxed.visibility((500f + band * 0.25f) / 1000f, 0.2f)
        val halfway = boxed.visibility((500f + band * 0.5f) / 1000f, 0.2f)
        assertTrue(justOut > 0f && justOut < halfway && halfway < 1f)
        assertEquals(0.5f, halfway, 0.01f)
        assertEquals(1f, boxed.visibility((500f + band * 1.01f) / 1000f, 0.2f))
        assertEquals(1f, boxed.visibility(0.3f, (600f + band * 1.01f) / 2000f))
    }

    @Test
    fun `no boxed clearing for an empty box either`() {
        assertEquals(null, LifeClearing.outside(10f, 10f, 10f, 40f, 0f, 0f, 100f, 100f))
    }
}
