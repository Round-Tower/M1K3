package app.m1k3.ai.domain.avatar

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.floor

/**
 * A cell in the face matrix (origin top-left; col increases right, row down).
 */
data class FaceCell(
    val col: Int,
    val row: Int,
)

/**
 * M1K3's calm, resting face — a 13×11 pixel matrix mirroring the Mac
 * screensaver's `PixelFace` (macos/Sources/M1K3ScreensaverCore/PixelFace.swift)
 * EXACTLY, so the same character shows up on every M1K3 surface. Pure and
 * deterministic (time in, cells out) — no drawing context, no per-emotion
 * shape. One settled mood: open eyes that blink and glance idly, and a
 * gentle ⌣ smile.
 *
 * Ported rather than shared via any binary link — this module has no Apple
 * dependency and needs none; the grid math is a dozen lines of arithmetic.
 *
 * Signed: kev + claude-fable-5, 2026-08-22, confidence 0.85. Context: the
 * Android UX pass replaces the 64×64 DotMatrix hero (a 539-line, 8-emotion
 * region-art DSL that read as garbled at the hero's actual on-screen size)
 * with this. Reduction, not a like-for-like port — one calm face, matching
 * the Mac's own screensaver choice that a resting mood is enough.
 * Prior: PixelFace.swift (M1K3ScreensaverCore, Kev + claude-opus-4-8, 2026-08-20).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-05 — gains [block], the shape of one
 * pixel. Android drew each cell as a round dot; Kev, on his Pixel: "too
 * circular". The numbers are the Mac screensaver's (`M1K3ScreenSaverView.drawFace`:
 * a block 72% of the cell, corners 28% of the block). Confidence 0.85.
 *
 * Review: Kev + claude-opus-5.5, 2026-12-17 — the mouth talks: while M1K3 speaks it opens one to three rows below
 * the smile ([mouthOpen]), the Mac and iPhone's rhythm (FaceExpression.mouthRows). Kev, testing voice mode: "the 3D
 * face doesn't have a proper mouth talking animation like iOS". At rest the face is unchanged. Confidence 0.8.
 */
object PixelFace {
    const val COLS = 13
    const val ROWS = 11

    /** One pixel of the face: a square of [side] with corners rounded by [corner]. */
    data class Block(
        val side: Float,
        val corner: Float,
    )

    private const val BLOCK_OF_CELL = 0.72f
    private const val CORNER_OF_BLOCK = 0.28f

    /** The pixel drawn in a grid cell [cellSize] wide: the Mac's rounded square, not a dot. */
    fun block(cellSize: Float): Block {
        val side = cellSize * BLOCK_OF_CELL
        return Block(side = side, corner = side * CORNER_OF_BLOCK)
    }

    val leftEye = FaceCell(col = 4, row = 3)
    val rightEye = FaceCell(col = 8, row = 3)
    const val MOUTH_ROW = 7

    // Blink: closed for a blink flick at the tail of each period.
    private const val BLINK_PERIOD = 4.2
    private const val BLINK_DURATION = 0.16

    // Glance: a one-cell sideways dart, briefly, on its own slow cycle.
    private const val GLANCE_PERIOD = 5.3
    private const val GLANCE_DURATION = 0.5

    /** True while the eyes are mid-blink (closed). */
    fun isBlinking(time: Double): Boolean {
        val t = time.rem(BLINK_PERIOD)
        return t >= BLINK_PERIOD - BLINK_DURATION
    }

    /**
     * The idle glance offset in cols: 0 at rest, ±1 during a brief dart. The
     * direction alternates each glance so the eyes don't always look the same way.
     */
    fun glanceOffset(time: Double): Int {
        // Fire in the TAIL of each period (like the blink) so t=0 is centred rest,
        // not mid-glance — the face opens looking straight ahead.
        val phase = time.rem(GLANCE_PERIOD)
        if (phase < GLANCE_PERIOD - GLANCE_DURATION) return 0
        val index = floor(time / GLANCE_PERIOD).toInt()
        return if (index % 2 == 0) 1 else -1
    }

    /**
     * Every lit cell of the face at [time] — the two eyes (or the closed blink
     * lines) plus the resting smile. What the renderer glows.
     */
    fun litCells(
        time: Double,
        /** M1K3 is speaking: the mouth opens and closes below the smile ([mouthOpen]). */
        speaking: Boolean = false,
    ): Set<FaceCell> {
        val cells = eyeCells(time).toMutableSet()
        val smile = smileCells()
        cells += smile
        if (speaking) {
            val open = mouthOpen(time)
            for (cell in smile) {
                for (extra in 1..open) {
                    val row = cell.row + extra
                    if (row < ROWS) cells += FaceCell(col = cell.col, row = row)
                }
            }
        }
        return cells
    }

    /**
     * How many rows the mouth opens below the smile at [time] while speaking: one or two, swinging about one and a
     * half times a second, as the Mac and iPhone do (`1 + round(1.5 * (0.5 + 0.5 * sin(t * 9)))`, one to three
     * there). This smile dips to row 8 of 11, so two rows fit under it: a third was cut off by the chin, and the
     * middle of the mouth looked the same at two and three (code review, 2026-12-17).
     */
    fun mouthOpen(time: Double): Int = 1 + (0.5 + 0.5 * kotlin.math.sin(time * 9)).roundToInt()

    // ── eyes ─────────────────────────────────────────────────────────────

    private fun eyeCells(time: Double): Set<FaceCell> {
        if (isBlinking(time)) {
            // Closed: a flat 3-cell line at each eye's row.
            val closed = mutableSetOf<FaceCell>()
            for (anchor in listOf(leftEye, rightEye)) {
                for (dc in -1..1) {
                    closed += FaceCell(col = anchor.col + dc, row = anchor.row)
                }
            }
            return closed
        }
        // Open: a single pupil per eye, shifted by the idle glance.
        val dx = glanceOffset(time)
        return setOf(
            FaceCell(col = leftEye.col + dx, row = leftEye.row),
            FaceCell(col = rightEye.col + dx, row = rightEye.row),
        )
    }

    // ── mouth (a settled smile: corners turned up one row) ─────────────────

    private fun smileCells(): Set<FaceCell> {
        // A gentle ⌣: the middle dips to the mouth row, stepping up one row for
        // each cell out to the corners — a connected, warm upturn. Distance from
        // the centre column (6) sets the row.
        val mouth = mutableSetOf<FaceCell>()
        for (col in 3..9) {
            val dc = abs(col - 6)
            val row =
                when (dc) {
                    3 -> MOUTH_ROW - 1

                    // cols 3, 9 — corners highest
                    2 -> MOUTH_ROW

                    // cols 4, 8
                    else -> MOUTH_ROW + 1 // cols 5, 6, 7 — middle lowest
                }
            mouth += FaceCell(col = col, row = row)
        }
        return mouth
    }
}
