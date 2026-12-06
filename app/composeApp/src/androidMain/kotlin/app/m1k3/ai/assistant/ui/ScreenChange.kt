package app.m1k3.ai.assistant.ui

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally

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
 */
internal object ScreenChange {
    const val IN_MS = 240
    const val OUT_MS = 140

    /** The share of the screen's width the new screen travels. */
    private const val STEP = 14

    fun enter(forward: Boolean): EnterTransition =
        fadeIn(tween(IN_MS, easing = FastOutSlowInEasing)) +
            slideInHorizontally(tween(IN_MS, easing = FastOutSlowInEasing)) { width -> if (forward) width / STEP else -width / STEP }

    fun exit(): ExitTransition = fadeOut(tween(OUT_MS))
}
