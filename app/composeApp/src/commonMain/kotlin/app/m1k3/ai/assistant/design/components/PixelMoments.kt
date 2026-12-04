package app.m1k3.ai.assistant.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.m1k3.ai.assistant.design.tokens.MaColors
import app.m1k3.ai.assistant.design.tokens.MaFontFamilyBrand
import app.m1k3.ai.assistant.design.tokens.MaTypography
import app.m1k3.ai.domain.chat.BrainArrival
import app.m1k3.ai.domain.chat.BrainWordmark
import kotlinx.coroutines.delay

/*
 * M1K3's own layer, in the pixel font: the wordmark with its brain tag, a line
 * that types on, and the brain-download row. Ports of the iPhone app's
 * `ChatScreen.wordmark`, `PixelFont.swift` and `BrainArrivalRow.swift`.
 *
 * The house rule (macos/docs/DESIGN_DOCTRINE.md, principles 1 and 2): the pixel
 * font is for short strings M1K3 wrote itself, never for a control and never
 * for the user's words. Nothing here is tappable.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.7. The sizes and
 * timings are the iPhone's; how they read in Silkscreen on a Pixel is a hand
 * check. Prior: none (new file).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-04 (later, from the code review) —
 * the download row speaks as one thing, with real progress and a polite live
 * region. Confidence unchanged.
 */

/** The pixel font at [size]. Twelve is the floor: below it Silkscreen stops reading. */
fun pixelStyle(
    size: TextUnit,
    color: Color = MaColors.Ink,
    letterSpacing: TextUnit = 0.sp,
): TextStyle =
    TextStyle(
        fontFamily = MaFontFamilyBrand,
        fontSize = size,
        color = color,
        letterSpacing = letterSpacing,
    )

/** [text] typed on one letter per [stepMs], after [startDelayMs]. Restarts when the text changes. */
@Composable
fun rememberTypedText(
    text: String,
    stepMs: Long,
    startDelayMs: Long = 0,
    animate: Boolean = true,
): String {
    var step by remember(text) { mutableIntStateOf(if (animate) 0 else text.length) }
    LaunchedEffect(text, animate) {
        if (!animate) {
            step = text.length
            return@LaunchedEffect
        }
        delay(startDelayMs)
        while (step < text.length) {
            step += 1
            delay(stepMs)
        }
    }
    return BrainWordmark.typed(text, step)
}

/**
 * "LIL M1K3": the wordmark, with the brain's tag typing on beside it. [tag] is
 * null when the brain that answers is not on this device, or not known yet.
 */
@Composable
fun M1K3Wordmark(
    tag: String?,
    modifier: Modifier = Modifier,
    size: TextUnit = 28.sp,
    animate: Boolean = true,
) {
    val spoken = if (tag == null) "M1K3" else "$tag M1K3"
    Row(
        modifier = modifier.clearAndSetSemantics { contentDescription = spoken },
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (tag != null) {
            val typed = rememberTypedText(tag, stepMs = 110, startDelayMs = 350, animate = animate)
            val cursor = if (typed.length < tag.length) "▮" else ""
            Text(
                text = typed + cursor,
                style = pixelStyle(size = (size.value / 2).coerceAtLeast(12f).sp, color = MaColors.Ink.copy(alpha = 0.7f)),
            )
        }
        Text(text = "M1K3", style = pixelStyle(size = size, letterSpacing = 2.sp))
    }
}

/**
 * The download moment: a bar of pixel blocks, one narration line at a time
 * typed on in the pixel font, and a facts line in the system font carrying the
 * numbers. Shown under the face, on first run and in the chat.
 *
 * @param facts the numbers ("42% · 276 MB of 532 MB"), or null while there are none.
 */
@Composable
fun BrainArrivalRow(
    phase: BrainArrival.Phase,
    name: String,
    sees: Boolean,
    facts: String?,
    modifier: Modifier = Modifier,
    animate: Boolean = true,
) {
    val lines = remember(phase::class, name, sees) { BrainArrival.lines(phase, name, sees) }
    var index by remember(lines) { mutableIntStateOf(0) }
    LaunchedEffect(lines) {
        while (lines.size > 1) {
            delay(BrainArrival.LINE_PERIOD_MS)
            index = (index + 1) % lines.size
        }
    }
    val line = lines[index.coerceIn(0, lines.lastIndex)]
    val typed = rememberTypedText(line, stepMs = BrainArrival.TYPING_STEP_MS, animate = animate)
    val lit =
        when (phase) {
            is BrainArrival.Phase.Fetching -> BrainArrival.litBlocks(phase.fraction)
            BrainArrival.Phase.Waking -> BrainArrival.BLOCK_COUNT - 1
            BrainArrival.Phase.Arrived -> BrainArrival.BLOCK_COUNT
        }

    val fraction =
        when (phase) {
            is BrainArrival.Phase.Fetching -> phase.fraction.toFloat().coerceIn(0f, 1f)
            BrainArrival.Phase.Waking -> null
            BrainArrival.Phase.Arrived -> 1f
        }
    Column(
        // One spoken thing: the whole line (not the half-typed one), the numbers,
        // and progress as progress. Polite, so "Lil is ready" is announced.
        modifier =
            modifier.clearAndSetSemantics {
                contentDescription = listOfNotNull(line, facts).joinToString(", ")
                liveRegion = LiveRegionMode.Polite
                progressBarRangeInfo = fraction?.let { ProgressBarRangeInfo(it, 0f..1f) } ?: ProgressBarRangeInfo.Indeterminate
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Fixed height: the line under it must not jump as letters arrive.
        Text(
            text = typed.ifEmpty { " " },
            style = pixelStyle(size = 14.sp),
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            repeat(BrainArrival.BLOCK_COUNT) { block ->
                Box(
                    Modifier
                        .size(9.dp)
                        .background(MaColors.White.copy(alpha = if (block < lit) 0.95f else 0.16f)),
                )
            }
        }
        Text(
            text = facts ?: " ",
            style = MaTypography.labelMedium,
            color = MaColors.textSecondary(),
            maxLines = 1,
        )
    }
}

/** The facts line for a download: "42% · 276 MB of 532 MB". */
fun brainArrivalFacts(
    fraction: Double,
    downloadedMb: Long,
    totalMb: Long,
): String =
    if (totalMb > 0) {
        "${BrainArrival.percentLabel(fraction)} · $downloadedMb MB of $totalMb MB"
    } else {
        BrainArrival.percentLabel(fraction)
    }
