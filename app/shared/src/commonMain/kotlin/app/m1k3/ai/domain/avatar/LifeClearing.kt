package app.m1k3.ai.domain.avatar

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Where the Life field keeps clear of a face: an ellipse in the field's own
 * fractions (0 to 1 across and down). Behind the middle of the face no cell
 * shows; toward the ellipse's edge the cells fade back in over [feather] of
 * its radius, so the field meets the face softly instead of at a hard line.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-05
 * Prior: none (new file).
 * Context: Kev: "it seems the pixelation draws over the avatar too". The field
 * wraps everywhere and starts from the pixel face in the middle of the screen,
 * and the fox is a see-through wireframe, so cells showed through it.
 * Confidence: 0.75; [DEFAULT_FEATHER] is a first guess to judge on a phone.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-17 — a clearing can be [boxed] ([outside]). The 3D pixel face is a
 * matrix of cubes that fills its box to the corners, and an oval inside that box left the field's cells
 * showing between the corner cubes: two dim grids of different pitch, one over the other. Boxed, nothing
 * shows inside the box and the cells fade back in over a band beyond it. The oval is unchanged. Tested;
 * [BOX_BAND] is a first guess. Confidence 0.75.
 */
data class LifeClearing(
    val centreX: Float,
    val centreY: Float,
    val radiusX: Float,
    val radiusY: Float,
    val feather: Float = DEFAULT_FEATHER,
    /** A box, clear to its corners, where the default is the oval inside one. */
    val boxed: Boolean = false,
) {
    /** The share of a cell's light that shows at ([x], [y]): 0 behind the face, 1 clear of it. */
    fun visibility(
        x: Float,
        y: Float,
    ): Float {
        if (radiusX <= 0f || radiusY <= 0f) return 1f
        val dx = (x - centreX) / radiusX
        val dy = (y - centreY) / radiusY
        // 1 on the clearing's edge, 0 at its centre.
        val distance = if (boxed) maxOf(abs(dx), abs(dy)) else sqrt(dx * dx + dy * dy)
        // No feather: a hard edge (it would divide by zero). Review pass, 2026-12-05.
        if (feather <= 0f) return if (distance < 1f) 0f else 1f
        val inner = 1f - feather
        return ((distance - inner) / feather).coerceIn(0f, 1f)
    }

    companion object {
        /** The outer share of the radius over which cells fade back in. */
        const val DEFAULT_FEATHER = 0.4f

        /** Beyond a boxed clearing, the share of half the box's side over which cells fade back in. */
        const val BOX_BAND = 0.3f

        /**
         * The clearing for a face that fills its box, corners and all, from ([left], [top]) to ([right],
         * [bottom]): nothing shows inside the box, and beyond it the cells come back over [BOX_BAND]. The
         * field's placing is as in [around]. Null when either has no area.
         */
        fun outside(
            left: Float,
            top: Float,
            right: Float,
            bottom: Float,
            fieldLeft: Float,
            fieldTop: Float,
            fieldWidth: Float,
            fieldHeight: Float,
        ): LifeClearing? {
            val inBox = around(left, top, right, bottom, fieldLeft, fieldTop, fieldWidth, fieldHeight) ?: return null
            // Grown by the band, with the band as its feather: the fade starts exactly on the box's edge.
            return inBox.copy(
                radiusX = inBox.radiusX * (1f + BOX_BAND),
                radiusY = inBox.radiusY * (1f + BOX_BAND),
                feather = BOX_BAND / (1f + BOX_BAND),
                boxed = true,
            )
        }

        /**
         * The clearing for a face whose box on screen runs from ([left], [top]) to
         * ([right], [bottom]), for a field placed at ([fieldLeft], [fieldTop]) on the
         * same screen and [fieldWidth] by [fieldHeight] in size. Null when either has
         * no area.
         */
        fun around(
            left: Float,
            top: Float,
            right: Float,
            bottom: Float,
            fieldLeft: Float,
            fieldTop: Float,
            fieldWidth: Float,
            fieldHeight: Float,
        ): LifeClearing? {
            if (right <= left || bottom <= top || fieldWidth <= 0f || fieldHeight <= 0f) return null
            return LifeClearing(
                centreX = ((left + right) / 2f - fieldLeft) / fieldWidth,
                centreY = ((top + bottom) / 2f - fieldTop) / fieldHeight,
                radiusX = (right - left) / 2f / fieldWidth,
                radiusY = (bottom - top) / 2f / fieldHeight,
            )
        }
    }
}
