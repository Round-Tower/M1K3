package app.m1k3.ai.domain.avatar

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The pixel face as a matrix of cubes: the motion is the Mac's (`AvatarView.animateBody`,
 * `FaceExpression.displacement` and `intensity`), pinned here by its numbers, and the projection is checked
 * by what a person would see (square on, a cube's front is a centred square; a cube off to the left shows its
 * right side; nothing leaves the box).
 */
class PixelFaceSolidTest {
    private val squareOn = PixelFaceSolid.Stance.of(PixelFaceSolid.Pose(0f, 0f, 0f, 0f, 0f, 0f))
    private val quad = FloatArray(8)

    @Test
    fun `at the start the face is square on but for the start of a nod`() {
        val pose = PixelFaceSolid.pose(time = 0.0, active = false)
        assertEquals(0f, pose.yaw)
        assertEquals(0f, pose.roll)
        assertEquals(sin(1.0).toFloat() * 0.045f, pose.pitch, 1e-6f)
        assertEquals(0f, pose.breath)
    }

    @Test
    fun `the drift stays inside the Mac's bounds and is a little livelier while M1K3 works`() {
        var time = 0.0
        while (time < 600.0) {
            val rest = PixelFaceSolid.pose(time, active = false)
            val busy = PixelFaceSolid.pose(time, active = true)
            assertTrue(abs(rest.yaw) <= 0.07f + 1e-6f)
            assertTrue(abs(rest.pitch) <= 0.045f + 1e-6f)
            assertTrue(abs(rest.roll) <= 0.025f + 1e-6f)
            assertTrue(abs(rest.shiftX) <= 0.008f + 1e-6f && abs(rest.shiftY) <= 0.008f + 1e-6f)
            assertTrue(abs(rest.breath) <= 0.012f + 1e-6f && abs(busy.breath) <= 0.018f + 1e-6f)
            assertEquals(rest.yaw * 1.3f, busy.yaw, 1e-6f)
            assertEquals(rest.pitch * 1.3f, busy.pitch, 1e-6f)
            time += 0.37
        }
    }

    @Test
    fun `a turned face keeps its shape`() {
        for (time in listOf(0.0, 1.7, 3.5, 20.25, 311.0)) {
            val stance = PixelFaceSolid.Stance.of(PixelFaceSolid.pose(time, active = true))
            val axes = listOf(stance.axis(0), stance.axis(1), stance.axis(2))
            for (a in 0..2) {
                for (b in 0..2) {
                    val dot = axes[a][0] * axes[b][0] + axes[a][1] * axes[b][1] + axes[a][2] * axes[b][2]
                    assertEquals(if (a == b) 1f else 0f, dot, 1e-5f)
                }
            }
        }
    }

    @Test
    fun `a turn alone swings the face's front round the upright, towards the camera's right`() {
        val turned = PixelFaceSolid.Stance.of(PixelFaceSolid.Pose(yaw = 0.3f, pitch = 0f, roll = 0f, shiftX = 0f, shiftY = 0f, breath = 0f))
        val front = turned.axis(2)
        assertEquals(sin(0.3f), front[0], 1e-6f)
        assertEquals(0f, front[1], 1e-6f)
        assertEquals(cos(0.3f), front[2], 1e-6f)
        assertEquals(1f, turned.axis(1)[1], 1e-6f)
    }

    @Test
    fun `the tilt is applied first, then the nod, then the turn, as RealityKit multiplies them`() {
        val yaw = 0.07f
        val pitch = -0.04f
        val roll = 0.02f
        val stance = PixelFaceSolid.Stance.of(PixelFaceSolid.Pose(yaw, pitch, roll, 0f, 0f, 0f))

        // Each rotation on its own, written out the long way, applied to a point in that order.
        fun turnedByHand(point: FloatArray): FloatArray {
            val (x0, y0, z0) = point
            val x1 = x0 * cos(roll) - y0 * sin(roll)
            val y1 = x0 * sin(roll) + y0 * cos(roll)
            val y2 = y1 * cos(pitch) - z0 * sin(pitch)
            val z2 = y1 * sin(pitch) + z0 * cos(pitch)
            val x3 = x1 * cos(yaw) + z2 * sin(yaw)
            val z3 = -x1 * sin(yaw) + z2 * cos(yaw)
            return floatArrayOf(x3, y2, z3)
        }
        for (axis in 0..2) {
            val expected = turnedByHand(FloatArray(3) { if (it == axis) 1f else 0f })
            val actual = stance.axis(axis)
            for (part in 0..2) assertEquals(expected[part], actual[part], 1e-6f, "axis $axis part $part")
        }
    }

    @Test
    fun `a dim cube is the backdrop's brightness and a lit one is full, each shimmering by six per cent at most`() {
        var time = 0.0
        while (time < 30.0) {
            val dim = PixelFaceSolid.intensity(lit = false, col = 2, row = 9, time = time)
            val lit = PixelFaceSolid.intensity(lit = true, col = 4, row = 3, time = time)
            assertTrue(dim in 0.06f * 0.94f - 1e-6f..0.06f * 1.06f + 1e-6f)
            assertTrue(lit in 0.94f - 1e-6f..1f)
            time += 0.21
        }
    }

    @Test
    fun `a lit cube swells past a dim one, as an LED blooms`() {
        assertEquals(0.068f / 2f, PixelFaceSolid.halfSide(intensity = 0f), 1e-6f)
        assertEquals(0.068f * 1.15f / 2f, PixelFaceSolid.halfSide(intensity = 1f), 1e-6f)
    }

    @Test
    fun `square on, the middle cube's front is a centred square a touch bigger than life`() {
        val half = PixelFaceSolid.halfSide(0f)
        val seen = PixelFaceSolid.face(squareOn, col = 6, row = 5, half = half, side = PixelFaceSolid.Side.FRONT, unit = 1000f, into = quad)
        assertTrue(seen)
        // The front sits half a cube nearer the camera than the matrix's plane, so it is drawn larger.
        val reach = half * 1000f * 2.6f / (2.6f - half)
        val xs = listOf(quad[0], quad[2], quad[4], quad[6])
        val ys = listOf(quad[1], quad[3], quad[5], quad[7])
        assertEquals(-reach, xs.min(), 1e-3f)
        assertEquals(reach, xs.max(), 1e-3f)
        assertEquals(-reach, ys.min(), 1e-3f)
        assertEquals(reach, ys.max(), 1e-3f)
        // Round the square, not across it: each corner differs from the next in one coordinate only.
        for (corner in 0 until 4) {
            val next = (corner + 1) % 4
            val sameX = abs(quad[corner * 2] - quad[next * 2]) < 1e-3f
            val sameY = abs(quad[corner * 2 + 1] - quad[next * 2 + 1]) < 1e-3f
            assertTrue(sameX != sameY, "corner $corner to $next")
        }
    }

    @Test
    fun `a side stops short of the front's rounded corners`() {
        val half = PixelFaceSolid.halfSide(1f)
        val trim = half * 0.6f
        val whole = FloatArray(8)

        // How far a side runs along the front's edge: down the screen for a left or right side, across for a top.
        fun run(
            side: PixelFaceSolid.Side,
            col: Int,
            row: Int,
            part: Int,
            trimmed: Float,
            into: FloatArray,
        ): Float {
            assertTrue(PixelFaceSolid.face(squareOn, col, row, half, side, 1000f, into, trim = trimmed))
            val along = (0 until 4).map { into[it * 2 + part] }
            return along.max() - along.min()
        }
        val full = run(PixelFaceSolid.Side.RIGHT, 0, 5, part = 1, trimmed = 0f, into = whole)
        val short = run(PixelFaceSolid.Side.RIGHT, 0, 5, part = 1, trimmed = trim, into = quad)
        assertEquals((half - trim) / half, short / full, 0.01f)
        // Its depth, front to back, is not trimmed: the other coordinate runs as far as before.
        assertEquals(
            (0 until 4).maxOf { whole[it * 2] } - (0 until 4).minOf { whole[it * 2] },
            (0 until 4).maxOf { quad[it * 2] } - (0 until 4).minOf { quad[it * 2] },
            1e-3f,
        )
        val top = run(PixelFaceSolid.Side.TOP, 6, 10, part = 0, trimmed = trim, into = quad)
        val topFull = run(PixelFaceSolid.Side.TOP, 6, 10, part = 0, trimmed = 0f, into = whole)
        assertEquals((half - trim) / half, top / topFull, 0.01f)
        // A front is never trimmed: it is rounded by the one who draws it.
        PixelFaceSolid.face(squareOn, 6, 5, half, PixelFaceSolid.Side.FRONT, 1000f, whole)
        PixelFaceSolid.face(squareOn, 6, 5, half, PixelFaceSolid.Side.FRONT, 1000f, quad, trim = trim)
        for (index in 0 until 8) assertEquals(whole[index], quad[index])
    }

    @Test
    fun `square on, no cube shows its back and the middle cube shows no side`() {
        val half = PixelFaceSolid.halfSide(0f)
        for (row in 0 until PixelFace.ROWS) {
            for (col in 0 until PixelFace.COLS) {
                assertFalse(PixelFaceSolid.face(squareOn, col, row, half, PixelFaceSolid.Side.BACK, 1000f, quad))
                assertTrue(PixelFaceSolid.face(squareOn, col, row, half, PixelFaceSolid.Side.FRONT, 1000f, quad))
            }
        }
        for (side in listOf(PixelFaceSolid.Side.LEFT, PixelFaceSolid.Side.RIGHT, PixelFaceSolid.Side.TOP, PixelFaceSolid.Side.BOTTOM)) {
            assertFalse(PixelFaceSolid.face(squareOn, 6, 5, half, side, 1000f, quad), "$side")
        }
    }

    @Test
    fun `a cube off to one side shows the camera the side that faces the middle`() {
        val half = PixelFaceSolid.halfSide(0f)
        // Far left column: its right side is seen, its left is not. Top row: its underside is seen.
        assertTrue(PixelFaceSolid.face(squareOn, 0, 5, half, PixelFaceSolid.Side.RIGHT, 1000f, quad))
        assertFalse(PixelFaceSolid.face(squareOn, 0, 5, half, PixelFaceSolid.Side.LEFT, 1000f, quad))
        assertTrue(PixelFaceSolid.face(squareOn, 12, 5, half, PixelFaceSolid.Side.LEFT, 1000f, quad))
        assertTrue(PixelFaceSolid.face(squareOn, 6, 0, half, PixelFaceSolid.Side.BOTTOM, 1000f, quad))
        assertTrue(PixelFaceSolid.face(squareOn, 6, 10, half, PixelFaceSolid.Side.TOP, 1000f, quad))
    }

    @Test
    fun `the top row is drawn above the middle and the left column to its left`() {
        val half = PixelFaceSolid.halfSide(0f)
        PixelFaceSolid.face(squareOn, 0, 0, half, PixelFaceSolid.Side.FRONT, 1000f, quad)
        assertTrue(quad[0] < 0f && quad[1] < 0f, "the first cell is up and to the left: canvas y grows downwards")
        PixelFaceSolid.face(squareOn, 12, 10, half, PixelFaceSolid.Side.FRONT, 1000f, quad)
        assertTrue(quad[0] > 0f && quad[1] > 0f)
    }

    @Test
    fun `a breath towards the camera makes the face bigger`() {
        val half = PixelFaceSolid.halfSide(0f)
        val near = PixelFaceSolid.Stance.of(PixelFaceSolid.Pose(0f, 0f, 0f, 0f, 0f, breath = 0.018f))
        PixelFaceSolid.face(squareOn, 0, 5, half, PixelFaceSolid.Side.FRONT, 1000f, quad)
        val restLeft = quad[0]
        PixelFaceSolid.face(near, 0, 5, half, PixelFaceSolid.Side.FRONT, 1000f, quad)
        assertTrue(quad[0] < restLeft, "the left column moves further left as the face comes nearer")
    }

    @Test
    fun `no cube's front ever reaches its neighbour's, so fronts are drawn last and in any order`() {
        val full = PixelFaceSolid.halfSide(1f)
        val other = FloatArray(8)

        // A side can show past the gutter at the edge of a turned face (it is a sliver behind the neighbour's
        // front), so sides go down first. The least and the most of one coordinate (0 across, 1 down) of a front.
        fun span(
            stance: PixelFaceSolid.Stance,
            col: Int,
            row: Int,
            part: Int,
        ): Pair<Float, Float> {
            var least = Float.MAX_VALUE
            var most = -Float.MAX_VALUE
            assertTrue(PixelFaceSolid.face(stance, col, row, full, PixelFaceSolid.Side.FRONT, 1000f, other))
            for (corner in 0 until 4) {
                least = minOf(least, other[corner * 2 + part])
                most = maxOf(most, other[corner * 2 + part])
            }
            return least to most
        }
        var time = 0.0
        while (time < 120.0) {
            val stance = PixelFaceSolid.Stance.of(PixelFaceSolid.pose(time, active = true))
            // The tilt leans a whole row or column a little, so neighbours are compared where they meet: along
            // the middle row and the middle column, and at the four edges.
            for (row in listOf(0, 5, 10)) {
                for (col in 0 until PixelFace.COLS - 1) {
                    assertTrue(span(stance, col, row, 0).second < span(stance, col + 1, row, 0).first, "across at $time")
                }
            }
            for (col in listOf(0, 6, 12)) {
                for (row in 0 until PixelFace.ROWS - 1) {
                    assertTrue(span(stance, col, row, 1).second < span(stance, col, row + 1, 1).first, "down at $time")
                }
            }
            time += 0.9
        }
    }

    @Test
    fun `nothing the face draws leaves its box, at rest or at work`() {
        // A wide box (the height decides the size) and a tall one (the chat's: the width does).
        for ((width, height) in listOf(900f to 700f, 1032f to 1248f)) {
            checkInsideBox(width, height)
        }
    }

    private fun checkInsideBox(
        width: Float,
        height: Float,
    ) {
        val unit = PixelFaceSolid.unit(width, height)
        for (active in listOf(false, true)) {
            var time = 0.0
            while (time < 120.0) {
                val stance = PixelFaceSolid.Stance.of(PixelFaceSolid.pose(time, active))
                for (row in 0 until PixelFace.ROWS) {
                    for (col in 0 until PixelFace.COLS) {
                        for (side in PixelFaceSolid.Side.entries) {
                            if (!PixelFaceSolid.face(stance, col, row, PixelFaceSolid.halfSide(1f), side, unit, quad)) continue
                            for (corner in 0 until 4) {
                                assertTrue(abs(quad[corner * 2]) <= width / 2f, "x at $time")
                                assertTrue(abs(quad[corner * 2 + 1]) <= height / 2f, "y at $time")
                            }
                        }
                    }
                }
                time += 0.9
            }
        }
    }

    @Test
    fun `it is drawn thirty times a second, on whichever of the display's frames that falls`() {
        assertFalse(PixelFaceSolid.frameDue(sinceLastNanos = 20_000_000L))
        assertTrue(PixelFaceSolid.frameDue(sinceLastNanos = 33_400_000L))
        // A display's frames are a hair under a round number: two at 60 Hz, three at 90 and four at 120 are
        // each a thirtieth of a second and must count as one, or the face runs at 20 or 24 and stutters.
        assertTrue(PixelFaceSolid.frameDue(sinceLastNanos = 2 * 16_666_666L))
        assertTrue(PixelFaceSolid.frameDue(sinceLastNanos = 3 * 11_111_111L))
        assertTrue(PixelFaceSolid.frameDue(sinceLastNanos = 4 * 8_333_333L))
        // One frame short of that is too soon.
        assertFalse(PixelFaceSolid.frameDue(sinceLastNanos = 16_666_666L))
        assertFalse(PixelFaceSolid.frameDue(sinceLastNanos = 2 * 11_111_111L))
        assertFalse(PixelFaceSolid.frameDue(sinceLastNanos = 3 * 8_333_333L))
    }

    @Test
    fun `the matrix takes nine tenths of the tighter side of its box and keeps its shape`() {
        // A tall box (the chat's): the width decides. A wide one: the height does.
        assertEquals(900f, PixelFaceSolid.matrixWidth(width = 1000f, height = 1300f), 1e-2f)
        assertEquals(900f * 11f / 13f, PixelFaceSolid.matrixHeight(width = 1000f, height = 1300f), 1e-2f)
        assertEquals(990f, PixelFaceSolid.matrixHeight(width = 2000f, height = 1100f), 1e-2f)
        assertEquals(990f * 13f / 11f, PixelFaceSolid.matrixWidth(width = 2000f, height = 1100f), 1e-2f)
    }
}
