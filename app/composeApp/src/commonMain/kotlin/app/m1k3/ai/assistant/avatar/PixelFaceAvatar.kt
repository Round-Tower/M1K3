package app.m1k3.ai.assistant.avatar

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.State
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import app.m1k3.ai.assistant.design.tokens.MaColors
import app.m1k3.ai.domain.avatar.PixelFace

/**
 * M1K3's face — a Compose Canvas render of [PixelFace]'s 13×11 grid: white
 * dots on black, blinking and glancing idly, a settled ⌣ smile. Replaces
 * the 64×64 DotMatrixAvatar hero (deleted alongside this file); see
 * [PixelFace]'s header for why this is a reduction, not a like-for-like port.
 *
 * The face's SHAPE never changes with [AvatarState] — that was the old
 * system's 8-emotion authoring surface, cut. What state DOES carry is a
 * soft activity tint (listening/thinking/generating/speaking), the same
 * signal the old chase-ring gave, expressed here as a colour on the dots
 * themselves plus a faint glow rather than a separate perimeter animation.
 *
 * Time-driven cells are read inside the [Canvas] draw lambda (deferred to
 * the draw phase, same pattern as `breathe` below) so the 60fps clock never
 * forces a recomposition of this composable — only a redraw.
 *
 * Signed: kev + claude-fable-5, 2026-08-22, confidence 0.85, context: finding
 * 7 of the Android UX pass. Prior: DotMatrixAvatar (this file's predecessor,
 * kev + claude, 2026-04-19); PixelFace.swift (M1K3ScreensaverCore).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-04 — the dots are ink at rest and take
 * the iPhone app's mood colours while working; the orange is gone (it was never
 * on the Mac or iPhone app). Confidence 0.75: the hues are system colours on
 * iOS and fixed here, so they will not match exactly.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-05 — each pixel is a rounded square
 * ([PixelFace.block], the Mac screensaver's numbers) instead of a round dot.
 * Kev, on his Pixel: "the pixel face is too circular". The halo is square to
 * match. Confidence 0.7 until Kev has seen it on the phone.
 *
 * Review: Kev + claude-opus-5.5, 2026-12-06 — [animate] = false draws one still
 * frame: no frame clock, no breathing. M1K3 Home is in front all day, and the Mac
 * measured an always-on backdrop at about 46% CPU whatever it drew; the home face
 * moves only for a moment after you arrive or touch it. Confidence 0.8.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-17 — the mood colours moved out to [faceInk], shared with the 3D
 * face ([PixelFaceSolidAvatar]), which stands in for this one in the chat and in voice mode. Nothing drawn
 * here changes. Confidence unchanged.
 * Review: Kev + claude-opus-5.5, 2026-12-17 — the mouth talks while M1K3 speaks (PixelFace.litCells(speaking)),
 * as on the Mac and iPhone. Kev: "the 3D face doesn't have a proper mouth talking animation like iOS".
 */
@Composable
fun PixelFaceAvatar(
    state: AvatarState,
    modifier: Modifier = Modifier,
    animate: Boolean = true,
) {
    val elapsedSeconds = remember { mutableStateOf(0.0) }
    LaunchedEffect(animate) {
        if (!animate) return@LaunchedEffect
        var startNanos = -1L
        while (true) {
            withFrameNanos { frameNanos ->
                if (startNanos < 0) startNanos = frameNanos
                elapsedSeconds.value = (frameNanos - startNanos) / 1_000_000_000.0
            }
        }
    }

    // Read in the layer below (draw phase), never here: a read in composition would
    // recompose every frame. A still face composes no transition at all.
    val breathe: State<Float> = if (animate) breathingScale() else remember { mutableFloatStateOf(1f) }

    val isActive = state.activity.isActive
    val activityTint = faceInk(state.activity)

    Canvas(
        modifier =
            modifier.graphicsLayer {
                scaleX = breathe.value
                scaleY = breathe.value
            },
    ) {
        // A still face shows its rest pose (time 0: eyes open, looking ahead), not wherever the
        // clock stopped, which could be mid-blink or mid-glance (pre-push review, 2026-12-06).
        // The mouth talks while M1K3 speaks (PixelFace.mouthOpen), as on the Mac and iPhone (2026-12-17).
        // Held still (reduce motion), the mouth rests too: it does not jump open each time M1K3 speaks.
        val litCells = PixelFace.litCells(if (animate) elapsedSeconds.value else 0.0, animate && state.activity == AvatarActivity.SPEAKING)

        val cellSize = minOf(size.width / PixelFace.COLS, size.height / PixelFace.ROWS)
        val gridWidth = cellSize * PixelFace.COLS
        val gridHeight = cellSize * PixelFace.ROWS
        val originX = (size.width - gridWidth) / 2f
        val originY = (size.height - gridHeight) / 2f
        // Each pixel is the Mac's rounded square ([PixelFace.block]), with a soft
        // halo a quarter of a block wider on every side while M1K3 is working.
        val block = PixelFace.block(cellSize)
        val halo = block.side * 0.25f

        for (cell in litCells) {
            val cx = originX + cell.col * cellSize + cellSize / 2f
            val cy = originY + cell.row * cellSize + cellSize / 2f
            if (isActive) {
                drawRoundRect(
                    color = activityTint.copy(alpha = 0.22f),
                    topLeft = Offset(cx - block.side / 2f - halo, cy - block.side / 2f - halo),
                    size = Size(block.side + halo * 2f, block.side + halo * 2f),
                    cornerRadius = CornerRadius(block.side * 0.4f),
                )
            }
            drawRoundRect(
                color = if (isActive) activityTint else MaColors.Ink,
                topLeft = Offset(cx - block.side / 2f, cy - block.side / 2f),
                size = Size(block.side, block.side),
                cornerRadius = CornerRadius(block.corner),
            )
        }
    }
}

/**
 * The colour the face is lit in, flat or solid. The iPhone app's mapping (AvatarState.swift +
 * AvatarEmotion+SwiftUI.swift): listening and thinking read as thinking, generating as excited, speaking as
 * happy, an error as angry. At rest the face is plain ink.
 */
internal fun faceInk(activity: AvatarActivity): Color =
    when (activity) {
        AvatarActivity.LISTENING -> MaColors.MoodThinking
        AvatarActivity.THINKING -> MaColors.MoodThinking
        AvatarActivity.GENERATING -> MaColors.MoodExcited
        AvatarActivity.SPEAKING -> MaColors.MoodHappy
        AvatarActivity.ERROR -> MaColors.MoodAngry
        AvatarActivity.IDLE -> MaColors.Ink
    }

/** The face's slow breath (1.00 → 1.02 over four seconds), as a State to read in the draw phase. */
@Composable
private fun breathingScale(): State<Float> =
    rememberInfiniteTransition(label = "pixelface").animateFloat(
        initialValue = 1.00f,
        targetValue = 1.02f,
        animationSpec =
            infiniteRepeatable(
                animation = tween(4000, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
        label = "breathe",
    )
