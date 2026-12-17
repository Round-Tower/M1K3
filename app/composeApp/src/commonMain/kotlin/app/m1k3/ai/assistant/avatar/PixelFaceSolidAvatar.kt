package app.m1k3.ai.assistant.avatar

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.translate
import app.m1k3.ai.assistant.design.tokens.MaColors
import app.m1k3.ai.domain.avatar.PixelFace
import app.m1k3.ai.domain.avatar.PixelFaceSolid

/**
 * The pixel face in 3D, as on the iPhone and the Mac: a matrix of cubes, one to a cell, the features lit and
 * the rest dim, the whole of it turning, nodding and breathing ([PixelFaceSolid] is the motion and the
 * camera, unit-tested; [PixelFace] says which cells are lit, as it does for the flat face).
 *
 * It is drawn on a plain canvas: no 3D engine and no memory gate, because this is the face a phone gets when
 * the fox was refused one. Thirty frames a second, as on the Mac, whatever the display refreshes at.
 *
 * With [animate] off (text to read, reduce motion, battery saver) it holds the pose it had, eyes open and
 * ahead: a head that snapped back to square each time a letter was typed would be the opposite of still.
 * Only its colour still follows what M1K3 is doing.
 *
 * Two differences from Apple's, on purpose. A lit cube's sides are a shade darker than its front (theirs are
 * one flat colour; drawn flat, the depth did not read), and a dim cube shows its front only: its sides are a
 * few per cent of white on black, and leaving them out halves what is drawn. Their box's edges are rounded
 * all round; here a side is flat and stops half way into the front's rounded corners.
 *
 * Decorative: the host hides it from screen readers.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-17. Prior: none (new file); the flat face is [PixelFaceAvatar].
 * Context: Kev, 2026-12-17: "I do think the pixel face needs to move to 3D - like iOS / Mac, with an idle
 * animation".
 * Confidence: 0.6. Seen on the emulator, in the chat and in voice mode. Not on a phone: what it costs there
 * to draw is not measured. On the emulator's software GPU, behind the chat with the Life field: a median
 * frame of 17 ms and a steady 30 a second (the fox's preview on the same emulator: 40 ms).
 * Open: measure a frame on the Pixel 9a behind a chat. Whether Apple's shiver is too much at this size.
 * Review: Kev + claude-opus-5.5, 2026-12-17 — the mouth talks while M1K3 speaks (PixelFace.litCells(speaking)),
 * as on the Mac and iPhone. Kev: "the 3D face doesn't have a proper mouth talking animation like iOS".
 */
@Composable
fun PixelFaceSolidAvatar(
    state: AvatarState,
    modifier: Modifier = Modifier,
    animate: Boolean = true,
) {
    val seconds = remember { mutableDoubleStateOf(0.0) }
    LaunchedEffect(animate) {
        if (!animate) return@LaunchedEffect
        // The clock picks up where it stopped: the face carries on from the pose it was holding.
        val resumeFrom = seconds.doubleValue
        var start = -1L
        var drawn = -1L
        while (true) {
            withFrameNanos { now ->
                if (start < 0) start = now
                if (drawn < 0 || PixelFaceSolid.frameDue(now - drawn)) {
                    drawn = now
                    seconds.doubleValue = resumeFrom + (now - start) / 1_000_000_000.0
                }
            }
        }
    }

    val active = state.activity.isActive
    // Held still, the face keeps the gait it had as well as the pose: at work it turns a third further and
    // breathes to another beat, and a head that jumped to that while "still" (voice mode with reduce motion on,
    // every turn of the conversation) would not be still.
    val gait = remember { mutableStateOf(active) }
    if (animate) gait.value = active
    // The flat face's colours: the mood while M1K3 works, plain ink otherwise (an error included).
    val ink = if (active) faceInk(state.activity) else MaColors.Ink
    val path = remember { Path() }
    val quad = remember { FloatArray(8) }
    val lit = remember { BooleanArray(PixelFace.COLS * PixelFace.ROWS) }
    // The clock is read in the draw phase only: a frame is a redraw, never a recomposition.
    Canvas(modifier) {
        if (size.width <= 0f || size.height <= 0f) return@Canvas
        val time = seconds.doubleValue
        lit.fill(false)
        // The mouth talks while M1K3 speaks (PixelFace.mouthOpen), as on the Mac and iPhone. Held still (reduce
        // motion), it rests: a mouth that jumped open on every spoken turn would not be still (code review).
        val speaking = animate && state.activity == AvatarActivity.SPEAKING
        for (cell in PixelFace.litCells(if (animate) time else 0.0, speaking)) {
            if (cell.col in 0 until PixelFace.COLS && cell.row in 0 until PixelFace.ROWS) lit[cell.row * PixelFace.COLS + cell.col] = true
        }
        val stance = PixelFaceSolid.Stance.of(PixelFaceSolid.pose(time, gait.value))
        val unit = PixelFaceSolid.unit(size.width, size.height)
        translate(size.width / 2f, size.height / 2f) {
            // Sides first, fronts over them: a side at the edge of a turned face runs behind its neighbour's front.
            for (index in lit.indices) {
                if (!lit[index]) continue
                val col = index % PixelFace.COLS
                val row = index / PixelFace.COLS
                val intensity = PixelFaceSolid.intensity(true, col, row, time)
                val half = PixelFaceSolid.halfSide(intensity)
                for (side in SIDES) {
                    // A side stops half way into the front's rounded corners: any further and its sharp end shows past
                    // the curve; any shorter and it reads as a tab stuck on the cube, not as the cube's side.
                    if (!PixelFaceSolid.face(stance, col, row, half, side, unit, quad, trim = half * PixelFaceSolid.CORNER)) continue
                    val across = side == PixelFaceSolid.Side.LEFT || side == PixelFaceSolid.Side.RIGHT
                    path.rewind()
                    path.addQuad(quad, rounded = false)
                    drawPath(path, ink.dimmedTo(intensity * (if (across) SIDE_SHADE else TOP_SHADE)))
                }
            }
            // The dim cubes: one colour and one shape for all of them. Their shimmer is six per cent of six per
            // cent, less than a screen can show, so it is not drawn (the Mac skips a change that small too).
            // One shape, not one each: on the emulator a frame took 17 ms this way and 23 to 44 ms the other.
            val dimHalf = PixelFaceSolid.halfSide(PixelFaceSolid.BACKGROUND)
            path.rewind()
            for (index in lit.indices) {
                if (lit[index]) continue
                if (PixelFaceSolid.face(
                        stance,
                        index % PixelFace.COLS,
                        index / PixelFace.COLS,
                        dimHalf,
                        PixelFaceSolid.Side.FRONT,
                        unit,
                        quad,
                    )
                ) {
                    path.addQuad(quad, rounded = true)
                }
            }
            drawPath(path, ink.dimmedTo(PixelFaceSolid.BACKGROUND))
            for (index in lit.indices) {
                if (!lit[index]) continue
                val col = index % PixelFace.COLS
                val row = index / PixelFace.COLS
                val intensity = PixelFaceSolid.intensity(true, col, row, time)
                if (!PixelFaceSolid.face(
                        stance,
                        col,
                        row,
                        PixelFaceSolid.halfSide(intensity),
                        PixelFaceSolid.Side.FRONT,
                        unit,
                        quad,
                    )
                ) {
                    continue
                }
                path.rewind()
                path.addQuad(quad, rounded = true)
                drawPath(path, ink.dimmedTo(intensity))
            }
        }
    }
}

/**
 * The matrix's own box inside the box the face was given (it keeps its shape, centred): what the Life field
 * behind it should keep clear of.
 */
fun pixelFaceSolidBounds(box: Rect): Rect {
    val width = PixelFaceSolid.matrixWidth(box.width, box.height)
    val height = PixelFaceSolid.matrixHeight(box.width, box.height)
    return Rect(box.center.x - width / 2f, box.center.y - height / 2f, box.center.x + width / 2f, box.center.y + height / 2f)
}

private val SIDES = arrayOf(PixelFaceSolid.Side.LEFT, PixelFaceSolid.Side.RIGHT, PixelFaceSolid.Side.BOTTOM, PixelFaceSolid.Side.TOP)

/** A lit cube's left and right sides, as a share of its front's brightness. */
private const val SIDE_SHADE = 0.5f

/** Its top and underside: between the front and the sides, so the three read as three planes. */
private const val TOP_SHADE = 0.72f

/** This colour at a brightness: towards black, and solid, as a cube is (a dim cube hides what is behind it). */
private fun Color.dimmedTo(brightness: Float): Color = Color(red * brightness, green * brightness, blue * brightness)

/**
 * Adds four corners (x0, y0 ... x3, y3) to this path as one closed shape; [rounded] turns each corner by
 * [PixelFaceSolid.CORNER] of its sides.
 */
private fun Path.addQuad(
    quad: FloatArray,
    rounded: Boolean,
) {
    for (corner in 0 until 4) {
        val x = quad[corner * 2]
        val y = quad[corner * 2 + 1]
        if (!rounded) {
            if (corner == 0) moveTo(x, y) else lineTo(x, y)
            continue
        }
        val before = (corner + 3) % 4
        val after = (corner + 1) % 4
        val inX = x + (quad[before * 2] - x) * PixelFaceSolid.CORNER
        val inY = y + (quad[before * 2 + 1] - y) * PixelFaceSolid.CORNER
        val outX = x + (quad[after * 2] - x) * PixelFaceSolid.CORNER
        val outY = y + (quad[after * 2 + 1] - y) * PixelFaceSolid.CORNER
        if (corner == 0) moveTo(inX, inY) else lineTo(inX, inY)
        quadraticTo(x, y, outX, outY)
    }
    close()
}
