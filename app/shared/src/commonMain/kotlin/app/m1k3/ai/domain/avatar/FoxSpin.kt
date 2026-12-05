package app.m1k3.ai.domain.avatar

import kotlin.math.abs
import kotlin.math.exp

/**
 * The fox on a turntable: a sideways drag turns it with the finger, a flick keeps it
 * turning and slowing, and once it has been still for [RETURN_AFTER_SECONDS] it turns
 * back to face the person, the short way round. [degrees] is the turn away from its
 * resting three-quarter view. Distances are in dp, so the feel is the same on any
 * screen. Immutable.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-05
 * Prior: none (new file)
 * Context: Kev: "max the fox rotatable" and "we'll take your recommendations".
 * Confidence: 0.75 on the rules; the feel (degrees per dp, friction, return) is a phone check.
 *
 * Review: Kev + claude-opus-5.5, 2026-12-05 (pre-push review) — a resting finger no longer counts as
 * motion, a flick is capped at three turns a second, and a non-finite reading is ignored (a NaN turn
 * would have hidden the fox and kept the loop running). Confidence 0.8.
 */
data class FoxSpin(
    val degrees: Float = 0f,
    val velocity: Float = 0f,
    private val held: Boolean = false,
    private val stillFor: Float = 0f,
) {
    /**
     * Whether the fox still has turning to do, so the renderer keeps drawing. A finger resting
     * on it is not motion: each move of the finger asks for its own frame, and a hold that is
     * never let go (a gesture cut off) must not keep the loop running.
     */
    val moving: Boolean get() = velocity != 0f || degrees != 0f

    /** A finger is on it. */
    val isHeld: Boolean get() = held

    /** A finger is down on it: it stops where it is. */
    fun grab(): FoxSpin = copy(held = true, velocity = 0f, stillFor = 0f)

    /** The finger moved [dp] sideways (right is positive). */
    fun dragged(dp: Float): FoxSpin = if (!dp.isFinite()) this else copy(degrees = degrees + dp * DEGREES_PER_DP, stillFor = 0f)

    /** The finger lifted, moving [dpPerSecond] sideways. */
    fun released(dpPerSecond: Float): FoxSpin =
        copy(
            held = false,
            // A broken reading is no flick, and a wild one is capped: past about three turns a
            // second the frames alias and the fox seems to strobe or turn backwards.
            velocity =
                if (dpPerSecond.isFinite()) {
                    coast((dpPerSecond * DEGREES_PER_DP).coerceIn(-MAX_DEGREES_PER_SECOND, MAX_DEGREES_PER_SECOND))
                } else {
                    0f
                },
            stillFor = 0f,
        )

    /** One frame on. */
    fun advance(dtSeconds: Float): FoxSpin {
        if (held) return this
        val dt = dtSeconds.coerceIn(0f, FoxClock.MAX_STEP_SECONDS)
        if (velocity != 0f) {
            return copy(
                degrees = wrap(degrees + velocity * dt),
                velocity = coast(velocity * exp(-FRICTION_PER_SECOND * dt)),
                stillFor = 0f,
            )
        }
        if (degrees == 0f) return this
        val still = stillFor + dt
        if (still < RETURN_AFTER_SECONDS) return copy(stillFor = still)
        // Back to the front the short way: from 350 it goes on to 360, it does not unwind.
        val offset = shortest(degrees)
        val next = offset * exp(-RETURN_RATE_PER_SECOND * dt)
        return copy(degrees = if (abs(next) < SNAP_DEGREES) 0f else wrap(next), stillFor = still)
    }

    companion object {
        /** How far the fox turns per dp of drag: a thumb's sweep across the phone is about a full turn. */
        const val DEGREES_PER_DP = 1.0f

        /** The fastest turn a flick gives: three turns a second. */
        const val MAX_DEGREES_PER_SECOND = 1080f

        /** How quickly a flick dies away (per second, exponential). */
        const val FRICTION_PER_SECOND = 2.2f

        /** Below this a coasting turn stops. */
        const val STOP_DEGREES_PER_SECOND = 6f

        /** Left still this long, it turns back to face the person. */
        const val RETURN_AFTER_SECONDS = 4f

        /** How quickly it turns back (per second, exponential). */
        const val RETURN_RATE_PER_SECOND = 2.5f

        /** Close enough to the front to be there. */
        const val SNAP_DEGREES = 0.5f

        /** A flick this fast (dp a second) gets the zoomies. */
        const val ZOOMIES_DP_PER_SECOND = 2500f

        fun isZoomies(dpPerSecond: Float): Boolean = dpPerSecond.isFinite() && abs(dpPerSecond) > ZOOMIES_DP_PER_SECOND

        private fun coast(v: Float) = if (abs(v) < STOP_DEGREES_PER_SECOND) 0f else v

        /** Into [0, 360). */
        private fun wrap(d: Float): Float = ((d % 360f) + 360f) % 360f

        /** The same turn as an offset in (-180, 180]. */
        private fun shortest(d: Float): Float {
            val w = wrap(d)
            return if (w > 180f) w - 360f else w
        }
    }
}
