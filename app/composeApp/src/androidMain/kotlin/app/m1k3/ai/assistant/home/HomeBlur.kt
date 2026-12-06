package app.m1k3.ai.assistant.home

import android.app.Activity
import android.os.Build
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import java.util.function.Consumer
import kotlin.math.roundToInt

/*
 * The blur behind the app list and the panels. The phone's wallpaper is another window's pixels,
 * so the system blurs it for us (blur-behind, Android 12+); Life is ours, and blurs in the layout.
 * It moves in a few steps, not every frame: each step is a window update.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: none (new file).
 * Context: Kev, 2026-12-06: "I think we could use Blurs more - maybe for the apps list but minimal."
 * One blur, in one place: what is behind softens as something comes over it. No blurred cards.
 * Confidence: 0.6 (seen on an emulator; a live wallpaper under blur on the Pixel is a device check).
 */

/**
 * Softens what is behind the window by [amount] (0…1) while [throughWindow] is true, and says
 * whether this phone can blur at all (it cannot below Android 12, in battery saver, or when the
 * owner has switched blurs off), so the caller knows to keep its shade solid.
 */
@Composable
internal fun behindBlur(
    throughWindow: Boolean,
    amount: () -> Float,
): Boolean {
    val window = (LocalContext.current as? Activity)?.window
    if (window == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
    val manager = window.windowManager
    var can by remember(manager) { mutableStateOf(manager.isCrossWindowBlurEnabled) }
    DisposableEffect(manager) {
        val listener = Consumer<Boolean> { can = it }
        manager.addCrossWindowBlurEnabledListener(listener)
        onDispose { manager.removeCrossWindowBlurEnabledListener(listener) }
    }
    LaunchedEffect(window, can, throughWindow) {
        fun set(radius: Int) {
            // The blur rides the system's dim layer, and a dim of nothing is not drawn at all
            // (the compositor listed it "invisible" with its blur set; emulator, API 36), so the
            // faintest dim goes with it.
            val flags = WindowManager.LayoutParams.FLAG_BLUR_BEHIND or WindowManager.LayoutParams.FLAG_DIM_BEHIND
            if (radius > 0) window.addFlags(flags) else window.clearFlags(flags)
            window.attributes =
                window.attributes.also {
                    it.blurBehindRadius = radius
                    it.dimAmount = if (radius > 0) FAINT_DIM else 0f
                }
        }
        if (!can || !throughWindow) {
            set(0)
            return@LaunchedEffect
        }
        snapshotFlow { (amount().coerceIn(0f, 1f) * BLUR_STEPS).roundToInt() }
            .collect { step -> set(step * MAX_BLUR_PX / BLUR_STEPS) }
    }
    return can
}

private const val BLUR_STEPS = 6
private const val FAINT_DIM = 0.02f

/** The most the wallpaper blurs, in pixels: enough to read a list over a busy map, no more. */
private const val MAX_BLUR_PX = 72

/** A panel softens the backdrop less than the full-screen app list does. */
internal const val SHEET_BLUR = 0.6f

/** The most Life blurs behind the app list. */
internal const val LIFE_BLUR_DP = 14f

/** The app list's shade over a blurred backdrop, and with no blur to lean on. */
internal const val GLASS_SHADE = 0.62f
internal const val SOLID_SHADE = 0.93f
