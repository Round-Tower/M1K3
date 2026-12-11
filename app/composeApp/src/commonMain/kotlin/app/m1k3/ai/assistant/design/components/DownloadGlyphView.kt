package app.m1k3.ai.assistant.design.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.m1k3.ai.assistant.design.tokens.MaColors
import app.m1k3.ai.domain.chat.BrainArrival
import app.m1k3.ai.domain.download.DownloadGlyph
import app.m1k3.ai.domain.download.DownloadKind
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin

/*
 * A download, drawn: the pixel picture of the thing being fetched (DownloadGlyph), filling cell by
 * cell as the file arrives, and DownloadArrival, which sets that picture beside a pixel title, the
 * bar of blocks and a typed status line.
 *
 * One family with BrainArrivalRow (PixelMoments.kt): the same white at the same two strengths (a lit
 * cell at 0.95, an empty socket at 0.16), square corners, and a cell that fills three quarters of
 * its pitch, as the bar's 9 dp block does of its 12. The pixel font is used for what M1K3 wrote
 * itself (the title, the status line); nothing here is tappable. No face and no avatar: this sits
 * inside offers (Kev, 2026-12-07).
 *
 * Motion is the caller's to allow, as everywhere in this layer: pass animate = false when the
 * phone's animations are off (`animationsOff(context)` on Android) and nothing pulses or sweeps;
 * the fill alone shows progress.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-11. Prior: none (new file). Confidence 0.5: it compiles
 * and the order of the cells is tested (DownloadGlyphTest); it had been seen on no screen when this
 * was written, so sizes, timings and how each picture reads at 28 to 72 dp are a look still owed
 * (the previews in DownloadGlyphPreviews.kt are for that).
 * Context: Kev, 2026-12-11: "downloads should be handled via the user accepting them, with a nice
 * animation for each required".
 */

object DownloadGlyphDefaults {
    /** The picture's side when the caller gives no size. It reads from about 28 dp to 72 dp. */
    val Size = 44.dp

    /** BrainArrivalRow's two strengths of white: a lit block, and the socket of one not lit yet. */
    const val LIT_ALPHA = 0.95f
    const val SOCKET_ALPHA = 0.16f

    /** A cell fills this much of its pitch: the bar's 9 dp block in its 12 dp step. */
    const val BLOCK_OF_PITCH = 0.75f

    /** The newest cells breathe between this and full white while the file is arriving. */
    const val FRESH_LOW_ALPHA = 0.45f

    /** With no percent yet and no motion allowed, the whole picture stands a little above a socket. */
    const val WAITING_STILL_ALPHA = 0.28f
}

/**
 * The picture for [kind], lit as far as [percent] of the file is here.
 *
 * @param percent 0 to 100, or null while there is no number yet: the picture then waits (a slow
 *   sweep rising through it) instead of filling.
 * @param landed the file is whole: every cell lit, with one soft pulse as it lands.
 * @param animate false when the phone's animations are off: the fill still shows progress.
 * @param description what a screen reader is told; null when a parent already speaks for it.
 */
@Composable
fun DownloadGlyphView(
    kind: DownloadKind,
    percent: Int?,
    modifier: Modifier = Modifier,
    landed: Boolean = false,
    animate: Boolean = true,
    description: String? = DownloadGlyph.spoken(percent, landed),
) {
    val cells = remember(kind) { DownloadGlyph.cells(kind) }
    val lit =
        remember(kind, percent, landed) {
            when {
                landed -> cells.toSet()
                percent == null -> emptySet()
                else -> DownloadGlyph.lit(kind, percent).toSet()
            }
        }
    val fresh =
        remember(kind, percent, landed) {
            if (landed ||
                percent == null
            ) {
                emptySet()
            } else {
                DownloadGlyph.fresh(kind, percent).toSet()
            }
        }
    val waiting = percent == null && !landed
    val arriving = !landed && percent != null && percent in 1..99

    // Only something that moves keeps a clock: a still picture costs no frames.
    val breath = if (animate && arriving) breathing() else null
    val sweep = if (animate && waiting) sweeping() else null

    val landing = remember { Animatable(if (landed) 1f else 0f) }
    LaunchedEffect(landed, animate) {
        if (landed && animate && landing.value < 1f) {
            landing.animateTo(1f, tween(durationMillis = 700))
        } else {
            landing.snapTo(if (landed) 1f else 0f)
        }
    }

    val spoken =
        if (description == null) {
            Modifier
        } else {
            Modifier.clearAndSetSemantics {
                contentDescription = description
                progressBarRangeInfo =
                    when {
                        landed -> ProgressBarRangeInfo(1f, 0f..1f)
                        percent == null -> ProgressBarRangeInfo.Indeterminate
                        else -> ProgressBarRangeInfo(percent.coerceIn(0, 100) / 100f, 0f..1f)
                    }
            }
        }

    Canvas(modifier = modifier.size(DownloadGlyphDefaults.Size).then(spoken)) {
        val pitch = min(size.width, size.height) / DownloadGlyph.SIZE
        val left = (size.width - pitch * DownloadGlyph.SIZE) / 2f
        val top = (size.height - pitch * DownloadGlyph.SIZE) / 2f
        // One soft pulse on landing: every cell swells toward its neighbours and settles.
        val swell = if (landed) sin(PI * landing.value).toFloat() else 0f
        val block = pitch * (DownloadGlyphDefaults.BLOCK_OF_PITCH + 0.2f * swell)
        val inset = (pitch - block) / 2f
        // The waiting sweep's row: from under the picture to over it, then again.
        val sweepRow = sweep?.let { (DownloadGlyph.SIZE + 2) - it.value * (DownloadGlyph.SIZE + 5) }

        for (cell in cells) {
            val alpha =
                when {
                    cell in fresh && breath != null -> {
                        DownloadGlyphDefaults.FRESH_LOW_ALPHA + (1f - DownloadGlyphDefaults.FRESH_LOW_ALPHA) * breath.value
                    }

                    cell in lit -> {
                        DownloadGlyphDefaults.LIT_ALPHA
                    }

                    sweepRow != null -> {
                        val near = (1f - abs(cell.y - sweepRow) / 2.5f).coerceIn(0f, 1f)
                        DownloadGlyphDefaults.SOCKET_ALPHA + 0.5f * near
                    }

                    waiting -> {
                        DownloadGlyphDefaults.WAITING_STILL_ALPHA
                    }

                    else -> {
                        DownloadGlyphDefaults.SOCKET_ALPHA
                    }
                }
            drawRect(
                color = MaColors.White.copy(alpha = alpha),
                topLeft = Offset(left + cell.x * pitch + inset, top + cell.y * pitch + inset),
                size = Size(block, block),
            )
        }
    }
}

/** The newest cells' breath: 0 to 1 and back, a little under a second each way. */
@Composable
private fun breathing(): State<Float> =
    rememberInfiniteTransition(label = "download-glyph-breath").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 850), RepeatMode.Reverse),
        label = "breath",
    )

/** The waiting sweep's place: 0 to 1, bottom to top, once every two seconds. */
@Composable
private fun sweeping(): State<Float> =
    rememberInfiniteTransition(label = "download-glyph-sweep").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 2_000, easing = LinearEasing), RepeatMode.Restart),
        label = "sweep",
    )

/**
 * A download as one row: its picture, and beside it a pixel title, the bar of blocks and a status
 * line that types on. Spoken as one thing, with real progress, politely (as BrainArrivalRow is).
 *
 * @param title what is arriving, in M1K3's words ("NOTES SEARCH").
 * @param line the status in M1K3's words ("about 334 MB, from Hugging Face"); it types on when it
 *   changes, so it must not carry a number that ticks: a line that changes every percent never
 *   finishes typing (seen on the emulator, 2026-12-11). The ticking number is [count].
 * @param count the number that ticks ("12%"), set after the bar and never typed. A screen reader
 *   gets it from the row's progress, not from here: read aloud at every percent it would never stop.
 */
@Composable
fun DownloadArrival(
    kind: DownloadKind,
    title: String,
    line: String,
    percent: Int?,
    modifier: Modifier = Modifier,
    landed: Boolean = false,
    animate: Boolean = true,
    count: String? = null,
) {
    val typed = rememberTypedText(line, stepMs = BrainArrival.TYPING_STEP_MS, animate = animate)
    val litBlocks =
        when {
            landed -> BrainArrival.BLOCK_COUNT
            percent == null -> 0
            else -> BrainArrival.litBlocks(percent / 100.0)
        }
    Row(
        modifier =
            modifier.clearAndSetSemantics {
                contentDescription = listOf(title, line).filter { it.isNotBlank() }.joinToString(", ")
                liveRegion = LiveRegionMode.Polite
                progressBarRangeInfo =
                    when {
                        landed -> ProgressBarRangeInfo(1f, 0f..1f)
                        percent == null -> ProgressBarRangeInfo.Indeterminate
                        else -> ProgressBarRangeInfo(percent.coerceIn(0, 100) / 100f, 0f..1f)
                    }
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        DownloadGlyphView(kind = kind, percent = percent, landed = landed, animate = animate, description = null)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(text = title, style = pixelStyle(size = 14.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PixelBar(lit = litBlocks)
                if (count != null) Text(text = count, style = pixelStyle(size = 12.sp), maxLines = 1)
            }
            // Fixed height: the row must not jump as letters arrive.
            Text(
                text = typed.ifEmpty { " " },
                style = pixelStyle(size = 12.sp, color = MaColors.Ink.copy(alpha = 0.7f)),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * BrainArrivalRow's bar of twenty blocks, a size down so it fits beside a picture (7.5 dp blocks
 * with 2.5 dp between them: the same three-to-one). BrainArrivalRow draws its own inline; the two
 * want to be one composable.
 */
@Composable
private fun PixelBar(lit: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(2.5.dp)) {
        repeat(BrainArrival.BLOCK_COUNT) { block ->
            Box(
                Modifier
                    .size(7.5.dp)
                    .background(
                        MaColors.White.copy(
                            alpha =
                                if (block <
                                    lit
                                ) {
                                    DownloadGlyphDefaults.LIT_ALPHA
                                } else {
                                    DownloadGlyphDefaults.SOCKET_ALPHA
                                },
                        ),
                    ),
            )
        }
    }
}
