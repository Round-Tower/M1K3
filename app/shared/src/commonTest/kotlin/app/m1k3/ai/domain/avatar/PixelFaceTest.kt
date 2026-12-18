package app.m1k3.ai.domain.avatar

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * Pinning tests for [PixelFace], ported 1:1 from the Mac's PixelFaceTests
 * (macos/Tests/M1K3ScreensaverCoreTests/M1K3ScreensaverCoreTests.swift) so
 * both surfaces are provably drawing the same face.
 *
 * Review: Kev + claude-opus-5.5, 2026-12-17 — the talking mouth (Kev: "the 3D face doesn't have a proper mouth
 * talking animation like iOS"). Prior: Unknown (the file was unsigned).
 */
class PixelFaceTest {
    @Test
    fun `grid matches the Mac screensaver face`() {
        assertEquals(13, PixelFace.COLS)
        assertEquals(11, PixelFace.ROWS)
        assertEquals(FaceCell(col = 4, row = 3), PixelFace.leftEye)
        assertEquals(FaceCell(col = 8, row = 3), PixelFace.rightEye)
    }

    @Test
    fun `at rest both pupils are lit as single cells`() {
        // t=0: not blinking, no glance -> round pupils at their homes.
        assertFalse(PixelFace.isBlinking(0.0))
        assertEquals(0, PixelFace.glanceOffset(0.0))
        val cells = PixelFace.litCells(0.0)
        assertTrue(cells.contains(FaceCell(col = 4, row = 3)))
        assertTrue(cells.contains(FaceCell(col = 8, row = 3)))
        // No closed-eye line neighbours when open.
        assertFalse(cells.contains(FaceCell(col = 3, row = 3)))
        assertFalse(cells.contains(FaceCell(col = 5, row = 3)))
    }

    @Test
    fun `blink closes each eye to a three cell line`() {
        // Tail of the first blink period.
        val t = 4.2 - 0.05
        assertTrue(PixelFace.isBlinking(t))
        val cells = PixelFace.litCells(t)
        for (dc in -1..1) {
            assertTrue(cells.contains(FaceCell(col = 4 + dc, row = 3)))
            assertTrue(cells.contains(FaceCell(col = 8 + dc, row = 3)))
        }
    }

    @Test
    fun `glance shifts both pupils the same way`() {
        // Tail of the first glance period (phase >= period - duration), and not
        // a blink moment -> both pupils dart the same way.
        val t = 5.2
        assertFalse(PixelFace.isBlinking(t))
        val dx = PixelFace.glanceOffset(t)
        assertNotEquals(0, dx)
        val cells = PixelFace.litCells(t)
        assertTrue(cells.contains(FaceCell(col = 4 + dx, row = 3)))
        assertTrue(cells.contains(FaceCell(col = 8 + dx, row = 3)))
    }

    @Test
    fun `smile turns up at the corners`() {
        val cells = PixelFace.litCells(0.0)
        // A ⌣ curve: corners highest (row 6), middle lowest (row 8).
        assertTrue(cells.contains(FaceCell(col = 3, row = PixelFace.MOUTH_ROW - 1)))
        assertTrue(cells.contains(FaceCell(col = 9, row = PixelFace.MOUTH_ROW - 1)))
        assertTrue(cells.contains(FaceCell(col = 6, row = PixelFace.MOUTH_ROW + 1)))
        // The full mouth spans cols 3...9, stepping up one row per cell toward
        // the corners (distance from centre column 6 sets the row).
        for (col in 3..9) {
            val dc = kotlin.math.abs(col - 6)
            val onRow =
                when (dc) {
                    3 -> PixelFace.MOUTH_ROW - 1
                    2 -> PixelFace.MOUTH_ROW
                    else -> PixelFace.MOUTH_ROW + 1
                }
            assertTrue(cells.contains(FaceCell(col = col, row = onRow)))
        }
    }

    @Test
    fun `a pixel is a rounded square the Mac's size, not a dot`() {
        // Kev, 2026-12-05, of the face on his Pixel: "too circular". The Mac's screensaver draws
        // each cell as a block 72% of the cell wide with corners 28% of the block.
        val block = PixelFace.block(cellSize = 100f)

        assertEquals(72f, block.side, 0.001f)
        assertEquals(72f * 0.28f, block.corner, 0.001f)
        assertTrue(block.corner < block.side / 2f, "corners of half the side would make a circle")
    }

    @Test
    fun `lit cells stay inside the grid`() {
        for (step in 0 until 200) {
            val t = step * 0.1
            for (cell in PixelFace.litCells(t)) {
                assertTrue(cell.col in 0 until PixelFace.COLS)
                assertTrue(cell.row in 0 until PixelFace.ROWS)
            }
        }
    }

    // Kev, 2026-12-17, testing voice mode: "the 3D face doesn't have a proper mouth talking animation like iOS".
    // The Mac and iPhone open the mouth below its curve while M1K3 speaks
    // (FaceExpression.mouthRows: 1 + round(1.5 * (0.5 + 0.5 * sin(t * 9)))).
    @Test
    fun `speaking opens the mouth below the smile, and it moves`() {
        val rest = PixelFace.litCells(0.3)
        val opens = (0 until 40).map { PixelFace.litCells(it * 0.05, speaking = true) }

        for (cells in opens) {
            assertTrue(cells.containsAll(rest.filter { it.row >= PixelFace.MOUTH_ROW - 1 }), "the smile stays")
            assertTrue(cells.size > rest.size, "it opens")
            assertTrue(cells.all { it.row in 0 until PixelFace.ROWS && it.col in 0 until PixelFace.COLS }, "inside the grid")
        }
        assertTrue(opens.map { it.size }.toSet().size > 1, "it opens and closes as M1K3 talks")
    }

    // The Mac's rhythm, in the rows this grid has: its smile dips to row 8 of 11, so two rows fit below it, and a
    // third would be cut off by the chin (code review, 2026-12-17). Every row the mouth opens is drawn.
    @Test
    fun `the open mouth keeps the Mac's rhythm in the rows below the smile`() {
        for (t in listOf(0.0, 0.1, 0.17, 0.35, 0.52)) {
            val open = PixelFace.mouthOpen(t)
            assertTrue(open in 1..2, "$open at $t")
        }
        assertEquals(2, PixelFace.mouthOpen(kotlin.math.PI / 18))
        assertEquals(1, PixelFace.mouthOpen(3 * kotlin.math.PI / 18))
    }

    @Test
    fun `the middle of the mouth opens by exactly as many rows as it says`() {
        for (t in listOf(0.0, kotlin.math.PI / 18, 3 * kotlin.math.PI / 18, 0.35)) {
            val rest = PixelFace.litCells(t).count { it.col == 6 }
            val talking = PixelFace.litCells(t, speaking = true).count { it.col == 6 }
            assertEquals(rest + PixelFace.mouthOpen(t), talking, "at $t")
        }
    }

    @Test
    fun `not speaking, the face is the screensaver's, unchanged`() {
        for (t in listOf(0.0, 1.3, 4.25, 7.0)) {
            assertEquals(PixelFace.litCells(t), PixelFace.litCells(t, speaking = false))
        }
    }
}
