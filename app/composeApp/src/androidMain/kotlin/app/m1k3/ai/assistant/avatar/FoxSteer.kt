package app.m1k3.ai.assistant.avatar

import android.content.Context
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import app.m1k3.ai.assistant.utils.DevBuild
import app.m1k3.ai.domain.avatar.FoxSpin

/**
 * The finger's side of the fox's turntable ([FoxSpin]): a gesture writes to it, the fox's
 * renderer reads it once a frame. Everything runs on the main thread (pointer input and
 * Choreographer callbacks), so it needs no locking.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-05
 * Prior: none (new file)
 * Context: Kev: "max the fox rotatable" and "we'll take your recommendations": drag to turn it,
 * flick to spin it, a hard flick for zoomies.
 * Confidence: 0.75: the rules are tested in FoxSpin; the gesture and its feel are a phone check.
 *
 * Review: Kev + claude-opus-5.5, 2026-12-05 (pre-push review) — touches count only while a 3D fox is
 * loaded and moving ([accepting]), and a drag cut off mid-gesture lets go ([letGo]); before, it left
 * the fox held and the render loop drawing for good. Confidence 0.8.
 * Review: Kev + claude-opus-5.5, 2026-12-05 (#945's follow-ups) — [FoxForce.forced] is the one rule for
 * the forced fox (on, and a debuggable build); chat had ANDed the debug engine menu and voice nothing.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 — [FoxForce.forced] reads DevBuild.isDev: the engine menu
 * that holds the switch is on the optimized build now, and a row that did nothing there would mislead.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-10 — the engine rows are in every build now, so the chat
 * shows the fox switch on [FoxForce.forced]'s own flag (a developer's build), not on the rows.
 */
class FoxSteer {
    var spin = FoxSpin()
        private set
    private var zoomPending = false

    /** The renderer's nudge: something moved, draw again. */
    internal var onChange: (() -> Unit)? = null

    /**
     * Set by the renderer: a 3D fox is loaded and moving. Otherwise (the pixel face, reduce
     * motion, a fox still loading) a touch changes nothing, so it cannot be saved up and play
     * out by itself when the fox appears.
     */
    internal var accepting = false
        set(value) {
            field = value
            if (!value) {
                spin = FoxSpin(degrees = spin.degrees)
                zoomPending = false
            }
        }

    fun grab() {
        if (accepting) update(spin.grab())
    }

    fun drag(dp: Float) {
        if (accepting) update(spin.dragged(dp))
    }

    fun release(dpPerSecond: Float) {
        if (!accepting) return
        if (FoxSpin.isZoomies(dpPerSecond)) zoomPending = true
        update(spin.released(dpPerSecond))
    }

    /** The gesture ended without an end (its handler went away mid-drag): let go where it is. */
    fun letGo() {
        if (spin.isHeld) update(spin.released(0f))
    }

    /** One frame on (the renderer's clock). */
    fun advance(dtSeconds: Float) {
        spin = spin.advance(dtSeconds)
    }

    /** Whether a hard flick asked for zoomies since the last frame; asking clears it. */
    fun takeZoom(): Boolean = zoomPending.also { zoomPending = false }

    private fun update(next: FoxSpin) {
        spin = next
        onChange?.invoke()
    }
}

/**
 * A sideways drag anywhere on this element turns the fox. Vertical scrolling under it is
 * untouched: a list that scrolls consumes the drag first, and this only ever takes a drag
 * that crossed the touch slop sideways.
 */
fun Modifier.foxSteering(
    steer: FoxSteer?,
    enabled: Boolean,
): Modifier =
    if (steer == null || !enabled) {
        this
    } else {
        pointerInput(steer) {
            val tracker = VelocityTracker()
            // A drag whose handler goes away mid-gesture (the element switched off, the screen
            // changed) gets neither end callback: let go here, or the fox stays held.
            try {
                detectHorizontalDragGestures(
                    onDragStart = {
                        tracker.resetTracking()
                        steer.grab()
                    },
                    onDragEnd = { steer.release(tracker.calculateVelocity().x / density) },
                    onDragCancel = { steer.release(0f) },
                    onHorizontalDrag = { change, dx ->
                        tracker.addPosition(change.uptimeMillis, change.position)
                        if (steer.accepting) change.consume()
                        steer.drag(dx / density)
                    },
                )
            } finally {
                steer.letGo()
            }
        }
    }

/**
 * Debug builds: the fox shown whatever the memory reading says, to measure what it costs.
 * In memory only, never saved: if the forced fox gets the app killed, the next launch comes
 * back without it. One switch for the chat and voice mode, and one rule ([forced]): a release
 * build never forces it, whichever screen asks.
 */
object FoxForce {
    var on by mutableStateOf(false)

    /**
     * Whether the fox is forced on this build: the switch is on and this is a developer's build.
     * The switch sits under the engine rows in the brain menu and is shown on this same flag; a
     * store release has the engine rows (since 2026-12-10) but neither shows nor honours it.
     */
    fun forced(context: Context): Boolean =
        applies(
            on,
            DevBuild
                .isDev(context),
        )

    internal fun applies(
        on: Boolean,
        debuggable: Boolean,
    ): Boolean = on && debuggable
}
