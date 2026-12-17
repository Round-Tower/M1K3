package app.m1k3.ai.assistant.ui

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.navigationevent.NavigationEvent

/*
 * How one of M1K3's screens gives way to another (chat, Settings, voice, the lists): a short
 * fade with a small step in the direction of travel. The navigation library's default is a
 * 700 ms cross-fade.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: none (new file).
 * Context: Kev, 2026-12-06: "We need to improve animations and loading too, to make the app a joy
 * to use".
 * Confidence: 0.6 (the timings are by eye on the emulator; the Pixel is the judge).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-17 — the back swipe has its own change ([backEnter], [backExit]).
 * Kev: "the back animation from screens needs to be improved.. they scale down and fade out, which looks
 * like jank". That was not ours: the navigation library (2.10) gives the back gesture a default of its own,
 * the leaving screen shrunk to 0.7 (`DefaultNavTransitions.predictivePopExitTransition`), and on a phone
 * with gesture navigation every back is that gesture. Now the leaving screen goes off the way it is pushed,
 * whole and opaque, with the finger, and the arrow and a back key do the same without one (they had
 * cross-faded, the two screens' words through each other). Confidence 0.6: read frame by frame from
 * recordings of the emulator.
 */
internal object ScreenChange {
    const val IN_MS = 240
    const val OUT_MS = 140

    /** The share of the screen's width the new screen travels. */
    private const val STEP = 14

    /** Going forward to a new screen. (Going back is [backEnter] and [backExit].) */
    fun enter(): EnterTransition =
        fadeIn(tween(IN_MS, easing = FastOutSlowInEasing)) + slideInHorizontally(tween(IN_MS, easing = FastOutSlowInEasing)) { width -> width / STEP }

    fun exit(): ExitTransition = fadeOut(tween(OUT_MS))

    /** How long going back takes when no finger sets the pace (the arrow, a back key, a swipe let go). */
    const val BACK_MS = 220

    /**
     * Going back: the screen being left goes off the side it is pushed toward, at full size and strength,
     * so the one under it is uncovered and never seen through it. A swipe says which side ([swipeEdge], the
     * library's `NavigationEvent.EDGE_*`); the arrow and a back key send it off to the right, the way it
     * came. By a swipe it is linear, so that while the finger is down the screen is where the finger is.
     */
    fun backExit(swipeEdge: Int = NavigationEvent.EDGE_NONE): ExitTransition {
        val easing = if (swipeEdge == NavigationEvent.EDGE_NONE) FastOutSlowInEasing else LinearEasing
        return slideOutHorizontally(tween(BACK_MS, easing = easing)) { width -> if (swipeEdge == NavigationEvent.EDGE_RIGHT) -width else width }
    }

    /** The screen uncovered by going back: already there, coming up from a little dim. It does not move. */
    fun backEnter(): EnterTransition = fadeIn(tween(BACK_MS, easing = LinearEasing), initialAlpha = BACK_DIM)

    private const val BACK_DIM = 0.55f
}
