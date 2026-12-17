package app.m1k3.ai.domain.avatar

import kotlin.math.cos
import kotlin.math.sin

/**
 * The pixel face as a solid: a matrix of cubes, one to a cell of [PixelFace], lit or dim, seen by a camera
 * straight ahead of it. The whole matrix drifts as one body (a turn, a nod and a tilt at rates that never
 * line up), shivers a little, breathes in depth; a lit cube swells and shimmers like an LED.
 *
 * It is the iPhone's and the Mac's face (`macos/M1K3App/AvatarView.swift`: the layout, `animateBody`;
 * `macos/Sources/M1K3Avatar/FaceExpression.swift`: `intensity`, `displacement`), and the motion's numbers
 * are theirs. How big it is drawn is not: their camera leaves the matrix about a third of its view's height,
 * and here it is fitted to its box with a tenth to spare ([unit]), as their visionOS face is. So the same
 * shiver is more pixels on a phone than on a Mac. Which cells are lit is not decided here: that stays
 * [PixelFace.litCells].
 *
 * Pure: time in, numbers out. It also does the camera's work ([face] turns a cube's side into four points on
 * a flat canvas), so that Android can draw the face with no 3D engine. The fox needs one, its memory gate
 * ([Companion3DPolicy]) is what puts the pixel face on screen in the first place, and the stand-in must not
 * need what the fox was refused.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-17.
 * Prior: AvatarView.swift and FaceExpression.swift (Kev + claude-sonnet-4-6, 2026-06-08, and their later
 * reviews) for the motion and its numbers. None for the projection.
 * Context: Kev, 2026-12-17: "I do think the pixel face needs to move to 3D - like iOS / Mac, with an idle
 * animation".
 * Confidence: 0.8 for the rules (tested); 0.5 that Apple's amplitudes are right on a phone held in a hand.
 */
object PixelFaceSolid {
    /** The distance between two cubes' centres. Everything here is in these units; a canvas scales them ([unit]). */
    const val SPACING = 0.1f

    /** A dim cube's side: a third of the spacing is gutter, so each cube reads as its own peg. */
    const val CUBE = 0.068f

    /** A cube's front is rounded by this share of its side. */
    const val CORNER = 0.3f

    /** A dim cube's brightness: the whole matrix shows faintly behind the features. */
    const val BACKGROUND = 0.06f

    /** How far the camera stands from the matrix. */
    const val CAMERA = 2.6f

    private const val LIT_SWELL = 0.15f
    private const val HEADROOM = 0.9f
    private const val FRAME_NANOS = 1_000_000_000L / 30

    /** A display's frames come a hair early or late: this much short of a thirtieth of a second still counts. */
    private const val FRAME_SLACK_NANOS = 2_000_000L

    /** Where the whole face is at one moment: angles in radians, the rest in [SPACING]'s units. */
    data class Pose(
        val yaw: Float,
        val pitch: Float,
        val roll: Float,
        val shiftX: Float,
        val shiftY: Float,
        /** Every cube's distance towards the camera, the same for all: eyes and mouth stay in register. */
        val breath: Float,
    )

    /** The face's pose [time] seconds in. A little livelier, and breathing faster, while M1K3 is [active]. */
    fun pose(
        time: Double,
        active: Boolean,
    ): Pose {
        val gain = if (active) 1.3f else 1f
        return Pose(
            yaw = sin(time * 0.45).toFloat() * 0.07f * gain,
            pitch = sin(time * 0.33 + 1.0).toFloat() * 0.045f * gain,
            roll = sin(time * 0.27).toFloat() * 0.025f * gain,
            // Two sines to an axis, 6 Hz at most: a shiver that is smooth at thirty frames a second.
            shiftX = (sin(time * 6.0) + sin(time * 4.3)).toFloat() * 0.004f,
            shiftY = (sin(time * 5.0 + 2.0) + sin(time * 3.7)).toFloat() * 0.004f,
            breath = (if (active) 0.018f else 0.012f) * sin(time * (if (active) 2.4 else 1.4)).toFloat(),
        )
    }

    /** A cube's brightness, 0 to 1: full if [lit], the backdrop's if not, each cell shimmering out of step. */
    fun intensity(
        lit: Boolean,
        col: Int,
        row: Int,
        time: Double,
    ): Float {
        val phase = (col * 12.9898 + row * 78.233).rem(6.2831853)
        val flicker = 1f + 0.06f * sin(time * 7 + phase).toFloat()
        return ((if (lit) 1f else BACKGROUND) * flicker).coerceIn(0f, 1f)
    }

    /** Half a cube's side at a brightness: a lit cube swells, the stand-in for an LED's bloom. */
    fun halfSide(intensity: Float): Float = CUBE * (1f + LIT_SWELL * intensity) / 2f

    /** One side of a cube, as the camera names them when the face is square on. */
    enum class Side(
        internal val axis: Int,
        internal val sign: Float,
    ) {
        LEFT(0, -1f),
        RIGHT(0, 1f),
        BOTTOM(1, -1f),
        TOP(1, 1f),
        BACK(2, -1f),
        FRONT(2, 1f),
    }

    /**
     * A [Pose] worked out once a frame: where each of a cube's three axes points after the turn (yaw about the
     * upright, then the nod, then the tilt, as RealityKit multiplies them).
     */
    class Stance private constructor(
        val pose: Pose,
        private val axes: FloatArray,
    ) {
        /** Where a cube's axis points: 0 is its right, 1 its top, 2 its front. A copy. */
        fun axis(index: Int): FloatArray = axes.copyOfRange(index * 3, index * 3 + 3)

        internal fun at(
            axis: Int,
            part: Int,
        ): Float = axes[axis * 3 + part]

        companion object {
            fun of(pose: Pose): Stance {
                val cy = cos(pose.yaw)
                val sy = sin(pose.yaw)
                val cp = cos(pose.pitch)
                val sp = sin(pose.pitch)
                val cr = cos(pose.roll)
                val sr = sin(pose.roll)
                return Stance(
                    pose,
                    floatArrayOf(
                        cy * cr + sy * sp * sr,
                        cp * sr,
                        -sy * cr + cy * sp * sr,
                        -cy * sr + sy * sp * cr,
                        cp * cr,
                        sy * sr + cy * sp * cr,
                        sy * cp,
                        -sp,
                        cy * cp,
                    ),
                )
            }
        }
    }

    /**
     * One [side] of a cell's cube as the camera sees it: four corners in order round the side, written [into]
     * as x0, y0 ... x3, y3, in pixels from the middle of the canvas with y growing downwards. False, and nothing
     * written, when that side faces away. [half] is [halfSide]; [unit] is [unit].
     *
     * [trim] shortens a side (never a front or a back) at both ends of the edge it shares with the front, so
     * that it stops where the front's rounded corners begin instead of showing past them.
     *
     * Draw every cube's sides first and the fronts over them, in any order: the fronts all stand in one plane
     * nearest the camera and never reach each other (tested), and a side is only ever hidden by a front.
     */
    fun face(
        stance: Stance,
        col: Int,
        row: Int,
        half: Float,
        side: Side,
        unit: Float,
        into: FloatArray,
        trim: Float = 0f,
    ): Boolean {
        val a = side.axis
        val x = centre(stance, col, row, 0) + side.sign * half * stance.at(a, 0)
        val y = centre(stance, col, row, 1) + side.sign * half * stance.at(a, 1)
        val z = centre(stance, col, row, 2) + side.sign * half * stance.at(a, 2)
        // Seen only when it looks towards the camera, which stands at (0, 0, CAMERA).
        val facing = side.sign * (stance.at(a, 0) * -x + stance.at(a, 1) * -y + stance.at(a, 2) * (CAMERA - z))
        if (facing <= 0f) return false
        val u = (a + 1) % 3
        val v = (a + 2) % 3
        // Of a side's two directions, one runs front to back (axis 2) and the other along the front's edge.
        val reachU = if (a != 2 && u != 2) half - trim else half
        val reachV = if (a != 2 && v != 2) half - trim else half
        for (corner in 0 until 4) {
            val alongU = if (corner < 2) reachU else -reachU
            val alongV = if (corner == 0 || corner == 3) reachV else -reachV
            val cornerX = x + alongU * stance.at(u, 0) + alongV * stance.at(v, 0)
            val cornerY = y + alongU * stance.at(u, 1) + alongV * stance.at(v, 1)
            val cornerZ = z + alongU * stance.at(u, 2) + alongV * stance.at(v, 2)
            val scale = unit * CAMERA / (CAMERA - cornerZ)
            into[corner * 2] = cornerX * scale
            into[corner * 2 + 1] = -cornerY * scale
        }
        return true
    }

    /** Pixels to one unit, for a canvas of this size: the matrix fits with room for the drift and the swell. */
    fun unit(
        width: Float,
        height: Float,
    ): Float = minOf(width / (PixelFace.COLS * SPACING), height / (PixelFace.ROWS * SPACING)) * HEADROOM

    /** How wide the matrix itself is in a box of this size: what a backdrop should keep clear of. */
    fun matrixWidth(
        width: Float,
        height: Float,
    ): Float = PixelFace.COLS * SPACING * unit(width, height)

    /** How tall the matrix itself is in a box of this size. */
    fun matrixHeight(
        width: Float,
        height: Float,
    ): Float = PixelFace.ROWS * SPACING * unit(width, height)

    /**
     * Whether the next frame is due: thirty a second, as on the Mac, whatever the display refreshes at. With
     * a little slack, because two of a 60 Hz display's frames (or four at 120) are a nanosecond or two short
     * of a thirtieth of a second, and waiting for the one after would run the face at 20 (or 24), unevenly.
     */
    fun frameDue(sinceLastNanos: Long): Boolean = sinceLastNanos >= FRAME_NANOS - FRAME_SLACK_NANOS

    /** A cell's cube's centre after the turn: [part] 0 is across, 1 is up, 2 is towards the camera. */
    private fun centre(
        stance: Stance,
        col: Int,
        row: Int,
        part: Int,
    ): Float {
        val x = (col - (PixelFace.COLS - 1) / 2f) * SPACING
        val y = -(row - (PixelFace.ROWS - 1) / 2f) * SPACING
        val shift =
            when (part) {
                0 -> stance.pose.shiftX
                1 -> stance.pose.shiftY
                else -> 0f
            }
        return x * stance.at(0, part) + y * stance.at(1, part) + stance.pose.breath * stance.at(2, part) + shift
    }
}
