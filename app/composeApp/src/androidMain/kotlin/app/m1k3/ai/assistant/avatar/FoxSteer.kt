package app.m1k3.ai.assistant.avatar

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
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
 */
class FoxSteer {
    var spin = FoxSpin()
        private set
    private var zoomPending = false

    /** The renderer's nudge: something moved, draw again. */
    internal var onChange: (() -> Unit)? = null

    fun grab() = update(spin.grab())

    fun drag(dp: Float) = update(spin.dragged(dp))

    fun release(dpPerSecond: Float) {
        if (FoxSpin.isZoomies(dpPerSecond)) zoomPending = true
        update(spin.released(dpPerSecond))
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
            detectHorizontalDragGestures(
                onDragStart = {
                    tracker.resetTracking()
                    steer.grab()
                },
                onDragEnd = { steer.release(tracker.calculateVelocity().x / density) },
                onDragCancel = { steer.release(0f) },
                onHorizontalDrag = { change, dx ->
                    tracker.addPosition(change.uptimeMillis, change.position)
                    change.consume()
                    steer.drag(dx / density)
                },
            )
        }
    }

/**
 * Debug builds: the fox shown whatever the memory reading says, to measure what it costs.
 * In memory only, never saved: if the forced fox gets the app killed, the next launch comes
 * back without it. One switch for the chat and voice mode.
 */
object FoxForce {
    var on by mutableStateOf(false)
}
