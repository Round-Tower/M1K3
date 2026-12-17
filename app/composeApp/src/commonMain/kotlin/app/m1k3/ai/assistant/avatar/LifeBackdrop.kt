package app.m1k3.ai.assistant.avatar

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import app.m1k3.ai.assistant.design.tokens.MaColors
import app.m1k3.ai.domain.avatar.LifeClearing
import app.m1k3.ai.domain.avatar.LifeField
import app.m1k3.ai.domain.avatar.LifeMood
import app.m1k3.ai.domain.avatar.LifePatterns
import app.m1k3.ai.domain.avatar.LifeRun
import kotlinx.coroutines.delay
import kotlin.math.ceil
import kotlin.random.Random

/**
 * The window's backdrop: Conway's Game of Life in dim white pixels, starting
 * from M1K3's own face and never settling. It runs slowly at rest, faster and
 * a little brighter while M1K3 thinks, and in between while it speaks; cells
 * that just went dark leave a moment of afterglow, like phosphor.
 *
 * The rules, the tempo and the brightness are [LifeField], [LifeRun] and
 * [LifeMood] (unit-tested); this only ticks and draws. A generation is a few
 * thousand additions, and the canvas redraws at most nine times a second.
 * Decorative: screen readers skip it. [animate] off holds the field still
 * (reduce motion, battery saver).
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.5. A first cut of
 * Kev's idea from the same day; whether it helps or distracts behind a chat
 * is his call on a phone. Prior: none (new file).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-04 (later, from the code review) —
 * the loop stops while the app is in the background (it is a timer, so it was
 * ticking unseen), and the opening hold runs once instead of restarting on
 * every mood change. Confidence 0.55.
 *
 * Review: Kev + claude-opus-5.5, 2026-12-05 — keeps clear of a face
 * ([keepClearOf], the face's box on screen; [LifeClearing] is the rule). Kev:
 * "it seems the pixelation draws over the avatar too": the field wraps
 * everywhere, the fox is a see-through wireframe, and the cells showed through it.
 * Cells behind the face are not drawn at all. Confidence 0.6 until seen on a phone.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — a touch can feed the field ([seed]): M1K3 Home
 * drops a glider where a finger lands (Kev: "Conways Game background" for the launcher). The
 * chat and voice screens pass none and are unchanged. Confidence 0.6.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-17 — [keepClearToCorners], for the 3D pixel face: its matrix of
 * cubes fills its box, and the oval left cells showing between the corner cubes ([LifeClearing.outside]).
 * Other callers pass nothing and are unchanged. Confidence 0.6: seen on the emulator.
 */
@Composable
fun LifeBackdrop(
    mood: LifeMood,
    modifier: Modifier = Modifier,
    animate: Boolean = true,
    /** Scales the brightness down, for when there is text over the field. */
    dim: Float = 1f,
    /** A face's box on screen (root coordinates): no cells show behind it. */
    keepClearOf: Rect? = null,
    /** [keepClearOf] is filled to its corners (the 3D pixel face's matrix), where a fox stands in an oval. */
    keepClearToCorners: Boolean = false,
    /** A touch that feeds the field: a glider lands there each time its tick changes. */
    seed: LifeSeed? = null,
) {
    var placed by remember { mutableStateOf(Rect.Zero) }
    BoxWithConstraints(
        modifier =
            modifier
                .fillMaxSize()
                .clearAndSetSemantics { }
                .onGloballyPositioned { placed = it.boundsInRoot() },
    ) {
        val widthPx = constraints.maxWidth
        val heightPx = constraints.maxHeight
        if (widthPx <= 0 || heightPx <= 0) return@BoxWithConstraints
        val cell = widthPx / COLUMNS.toFloat()
        val rows = ceil(heightPx / cell).toInt().coerceAtLeast(1)

        var run by remember(rows) { mutableStateOf(LifeRun(LifeField.opening(COLUMNS, rows))) }
        // The loop is a timer, not a frame callback, so it would tick on with the
        // app in the background: stop it when the screen is not at least started.
        val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
        val running = animate && lifecycleState.isAtLeast(Lifecycle.State.STARTED)
        // The face it starts from is worth a look before it dissolves. Held once:
        // a mood change restarts the loop below, and must not restart the hold.
        var held by remember(rows) { mutableStateOf(false) }
        LaunchedEffect(rows, running) {
            if (running && !held) {
                delay(OPENING_HOLD_MS)
                held = true
            }
        }
        LaunchedEffect(rows, mood, running, held) {
            if (!running || !held) return@LaunchedEffect
            val random = Random(run.generation + 1)
            while (true) {
                delay((1000f / mood.generationsPerSecond).toLong())
                run = run.advance(mood, random)
            }
        }

        LaunchedEffect(rows, seed?.tick) {
            val touch = seed ?: return@LaunchedEffect
            val col = (touch.x * COLUMNS).toInt() - 1
            val row = (touch.y * rows).toInt() - 1
            run = run.copy(field = run.field.stamped(LifePatterns.glider, col, row))
        }

        val brightness by animateFloatAsState(mood.brightness * dim, tween(600), label = "lifeBrightness")
        val clearing =
            keepClearOf?.let {
                if (keepClearToCorners) {
                    LifeClearing.outside(it.left, it.top, it.right, it.bottom, placed.left, placed.top, widthPx.toFloat(), heightPx.toFloat())
                } else {
                    LifeClearing.around(it.left, it.top, it.right, it.bottom, placed.left, placed.top, widthPx.toFloat(), heightPx.toFloat())
                }
            }
        Canvas(modifier = Modifier.fillMaxSize()) {
            val gap = cell * GAP_FRACTION
            val square = Size(cell - gap, cell - gap)
            val now = run
            for (row in 0 until rows) {
                for (col in 0 until COLUMNS) {
                    val lit =
                        when {
                            now.field.isAlive(col, row) -> brightness
                            now.justDied(col, row) -> brightness * AFTERGLOW
                            else -> continue
                        }
                    val shows =
                        clearing?.visibility((col + 0.5f) * cell / size.width, (row + 0.5f) * cell / size.height) ?: 1f
                    if (shows <= 0f) continue
                    val alpha = lit * shows
                    drawRect(
                        color = MaColors.Ink.copy(alpha = alpha),
                        topLeft = Offset(col * cell + gap / 2, row * cell + gap / 2),
                        size = square,
                    )
                }
            }
        }
    }
}

/** Where a finger fed the field, as fractions of its width and height. A new [tick] is a new touch. */
data class LifeSeed(
    val tick: Int,
    val x: Float,
    val y: Float,
)

/** What the avatar is doing, as the field shows it. */
fun AvatarActivity.lifeMood(): LifeMood =
    when (this) {
        AvatarActivity.THINKING, AvatarActivity.LISTENING -> LifeMood.THINKING
        AvatarActivity.GENERATING, AvatarActivity.SPEAKING -> LifeMood.SPEAKING
        AvatarActivity.IDLE, AvatarActivity.ERROR -> LifeMood.REST
    }

/** Cells across the screen: 27 is twice the face's 13 and one for the middle. */
private const val COLUMNS = 27

/** The dark line between cells, as a share of a cell. */
private const val GAP_FRACTION = 0.14f

/** A cell that just went dark keeps this share of its light for one generation. */
private const val AFTERGLOW = 0.35f

private const val OPENING_HOLD_MS = 1_200L
