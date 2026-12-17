package app.m1k3.ai.assistant.avatar

import androidx.compose.ui.geometry.Rect
import app.m1k3.ai.domain.avatar.PixelFace
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** What the Life field is told to keep clear of when the 3D pixel face is on screen: the matrix, not its box. */
class PixelFaceSolidBoundsTest {
    @Test
    fun `in the chat's tall box the matrix sits in the middle, as wide as it is drawn and in its own shape`() {
        val box = Rect(left = 24f, top = 200f, right = 1056f, bottom = 1448f)
        val matrix = pixelFaceSolidBounds(box)
        assertEquals(box.center.x, matrix.center.x, 1e-2f)
        assertEquals(box.center.y, matrix.center.y, 1e-2f)
        assertEquals(box.width * 0.9f, matrix.width, 1e-1f)
        assertEquals(PixelFace.COLS.toFloat() / PixelFace.ROWS, matrix.width / matrix.height, 1e-3f)
        assertTrue(matrix.top > box.top && matrix.bottom < box.bottom, "the box is taller than the face: the field shows above and below")
    }

    @Test
    fun `in a box of the face's own shape, as voice mode gives it, the matrix is that box less its margin`() {
        val box = Rect(left = 0f, top = 0f, right = 1300f, bottom = 1100f)
        val matrix = pixelFaceSolidBounds(box)
        assertEquals(1170f, matrix.width, 1e-1f)
        assertEquals(990f, matrix.height, 1e-1f)
        assertEquals(65f, matrix.left, 1e-1f)
    }
}
