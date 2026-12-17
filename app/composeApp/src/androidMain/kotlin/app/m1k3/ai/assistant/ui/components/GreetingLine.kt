package app.m1k3.ai.assistant.ui.components

import android.content.Context
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import android.view.View
import android.view.accessibility.AccessibilityManager
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.sp
import app.m1k3.ai.assistant.avatar.animationsOff
import app.m1k3.ai.assistant.design.components.pixelStyle
import app.m1k3.ai.assistant.design.tokens.LocalReadingMode
import app.m1k3.ai.assistant.design.tokens.MaColors
import app.m1k3.ai.assistant.design.tokens.replyBodyStyle
import app.m1k3.ai.assistant.utils.Logger
import app.m1k3.ai.domain.chat.Greeting
import app.m1k3.ai.domain.chat.HelloSweep
import app.m1k3.ai.domain.chat.ReadingMode
import kotlinx.coroutines.delay
import java.text.Bidi

/**
 * M1K3's hello in an empty chat, typed in letter by letter with the rhythm of somebody saying it
 * ([Greeting.pauses]), once: [onLanded] is called when the last letter is down, and a line that has
 * [landed] already (back from Settings, a turn of the phone) is simply there.
 *
 * It is typed only while it is [active], which is while it can be seen: a line hidden by the keyboard waits
 * where it was and carries on when it is back.
 *
 * It is set in the pixel face, like the wordmark over it (Kev, 2026-12-17: "can we just use pixel fonts for
 * these"): a hello is a short string M1K3 wrote itself, which is what that face is for. One exception: a
 * person who picked the dyslexia-friendly reading mode gets the hello in it too. The letters still to come
 * are there from the start, drawn clear, so a centred line does not slide sideways as it fills in. With the phone's
 * animations off, or a screen reader exploring the screen, the whole line is simply there. A screen reader
 * finds the whole line, never a letter at a time.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-16. Prior: none (new file).
 * Context: Kev, 2026-12-16: "a pass that makes M1K3 more alive - greeting on new chat".
 * Confidence: 0.6. Seen on the emulator; not by Kev, and not with TalkBack on.
 * Review: Kev + claude-fable-5.2, 2026-12-17 — the pixel face ([helloStyle]); it was the answer's face, on
 * my reading of his earlier "too heavy and unreadable", which was about pages of body text. Confidence 0.6:
 * seen on the emulator at the default font size.
 * Review: Kev + claude-fable-5.2, 2026-12-17 (later) — in the pixel face, on Android 13 and later, the line
 * arrives through dither instead of being typed ([SweptHello]; the rhythm and the rules are [HelloSweep]):
 * a front crosses it at the typed hello's rhythm and each letter condenses out of a Bayer pattern behind it.
 * Kev saw three ways filmed and left the pick to me ("Up to you pal! Looks good"). The typed hello is still
 * what an older phone, the dyslexia-friendly mode, a phone with animations off and a screen reader get, and
 * what anyone gets if the shader is refused, and what a line with a right-to-left name in it gets (its letters
 * do not run left to right, and the front must). Confidence 0.55: seen on the emulator, a line of one row.
 */
@Composable
fun GreetingLine(
    text: String,
    modifier: Modifier = Modifier,
    landed: Boolean = false,
    active: Boolean = true,
    onLanded: () -> Unit = {},
) {
    val context = LocalContext.current
    val still = remember(context) { animationsOff(context) || exploredByTouch(context) }
    // The pixel line arrives through dither where the phone can draw it; everything else is typed, below.
    // The shader is only made when it is wanted: a typed hello costs none.
    val swept = !still && LocalReadingMode.current != ReadingMode.DYSLEXIA && sweepsCleanly(text)
    val dither = remember(swept) { if (swept) helloDither() else null }
    if (dither != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        SweptHello(text, dither, modifier, landed, active, onLanded)
        return
    }
    // Keyed on [landed] as well as the words: tomorrow's line can read exactly as yesterday's did, and it is
    // still a new hello, to be typed in and counted.
    var shown by remember(text, landed) { mutableIntStateOf(if (still || landed) text.length else 0) }
    val done by rememberUpdatedState(onLanded)
    LaunchedEffect(text, active, landed) {
        if (!active || landed || text.isEmpty()) return@LaunchedEffect
        if (shown == 0) {
            delay(Greeting.LEAD_MS)
            shown = 1
        }
        val pauses = Greeting.pauses(text)
        while (shown < text.length) {
            delay(pauses.getOrElse(shown - 1) { 0L })
            shown++
        }
        done()
    }
    Text(
        text =
            buildAnnotatedString {
                append(text.take(shown))
                withStyle(SpanStyle(color = Color.Transparent)) { append(text.drop(shown)) }
            },
        style = helloStyle(LocalReadingMode.current),
        textAlign = TextAlign.Center,
        modifier =
            modifier
                .fillMaxWidth()
                .testTag("chat_hello")
                // The line as one thing, whole from the first letter: the text under it changes with every
                // letter typed, and none of that is news to a screen reader.
                .clearAndSetSemantics { if (active) contentDescription = text },
    )
}

/**
 * The hello arriving through dither ([HelloSweep]). The whole line is laid out from the start, so nothing
 * moves as it fills in; a shader over it shows a letter's pixels in the cells the dither has reached. It runs
 * only while [active], keeps its place while it is not, and calls [onLanded] once, when the last letter is
 * whole. A screen reader finds the whole line throughout, as with the typed hello.
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun SweptHello(
    text: String,
    dither: RuntimeShader,
    modifier: Modifier,
    landed: Boolean,
    active: Boolean,
    onLanded: () -> Unit,
) {
    val total = remember(text) { HelloSweep.totalMs(text) }
    // Keyed on [landed] as well as the words, as the typed hello is: the same line tomorrow is a new hello.
    val elapsed = remember(text, landed) { mutableLongStateOf(if (landed) total else 0L) }
    // Said once: the line can be hidden and shown again after it has landed and before [landed] says so.
    val said = remember(text, landed) { booleanArrayOf(false) }
    val done by rememberUpdatedState(onLanded)
    LaunchedEffect(text, active, landed) {
        if (!active || landed || text.isEmpty()) return@LaunchedEffect
        val from = elapsed.longValue
        var start = -1L
        while (elapsed.longValue < total) {
            withFrameNanos { now ->
                if (start < 0) start = now
                elapsed.longValue = minOf(total, from + (now - start) / 1_000_000L)
            }
        }
        if (!said[0]) {
            said[0] = true
            done()
        }
    }

    var laidOut by remember(text) { mutableStateOf<SweptLayout?>(null) }
    val style = helloStyle(LocalReadingMode.current)
    val cell = (with(LocalDensity.current) { style.fontSize.toPx() } / PIXELS_TO_THE_EM).coerceAtLeast(1f)
    Text(
        text = text,
        style = style,
        textAlign = TextAlign.Center,
        onTextLayout = { laidOut = SweptLayout.of(it, text) },
        modifier =
            modifier
                .fillMaxWidth()
                .testTag("chat_hello")
                .clearAndSetSemantics { if (active) contentDescription = text }
                // The clock is read here, in the layer, so a frame redraws the line and recomposes nothing.
                .graphicsLayer {
                    val now = elapsed.longValue
                    renderEffect = null
                    alpha = 1f
                    if (now >= total) return@graphicsLayer
                    val rows = laidOut
                    if (rows == null) {
                        // Not laid out yet: nothing, rather than a frame of the whole line.
                        alpha = 0f
                        return@graphicsLayer
                    }
                    val moment = HelloSweep.at(now, text)
                    dither.setFloatUniform("cell", cell)
                    dither.setFloatUniform("front", HelloSweep.along(moment.front, rows.letters))
                    dither.setFloatUniform("settled", HelloSweep.along(moment.settled, rows.letters))
                    dither.setFloatUniform("edge", rows.edge)
                    dither.setFloatUniform("rowTop", rows.tops)
                    dither.setFloatUniform("rowLeft", rows.lefts)
                    dither.setFloatUniform("rowBase", rows.baselines)
                    dither.setFloatUniform("rowStart", rows.starts)
                    renderEffect = RenderEffect.createRuntimeShaderEffect(dither, "content").asComposeRenderEffect()
                },
    )
}

/**
 * A laid-out hello as the shader needs it: its letters, and for each row where it starts down the screen, where
 * it starts across it, its baseline, and how far along the line it begins ([HelloSweep.rows]). The grid of
 * dither cells starts at each row's left edge and baseline, so a cell sits on a pixel of a letter.
 */
private class SweptLayout(
    val letters: List<HelloSweep.Letter>,
    val edge: Float,
    val tops: FloatArray,
    val lefts: FloatArray,
    val baselines: FloatArray,
    val starts: FloatArray,
) {
    companion object {
        fun of(
            layout: TextLayoutResult,
            text: String,
        ): SweptLayout {
            val letters =
                text.indices.map { index ->
                    val row = layout.getLineForOffset(index)
                    val left = layout.getHorizontalPosition(index, usePrimaryDirection = true)
                    val right =
                        if (index < text.lastIndex && layout.getLineForOffset(index + 1) == row) {
                            layout.getHorizontalPosition(index + 1, usePrimaryDirection = true)
                        } else {
                            layout.getLineRight(row)
                        }
                    // Left to right only ([sweepsCleanly]); a letter is never narrower than nothing.
                    HelloSweep.Letter(line = row, left = left, right = maxOf(left, right))
                }
            val rows = HelloSweep.rows(letters)

            // A row the shader has no room for is drawn with the last one it has; one that is not there never starts.
            fun perRow(of: (Int) -> Float) = FloatArray(ROWS_IN_SHADER) { if (it < layout.lineCount) of(it) else NO_ROW }
            return SweptLayout(
                letters = letters,
                edge = HelloSweep.edgeWidth(letters).coerceAtLeast(1f),
                tops = perRow { layout.getLineTop(it) },
                lefts = perRow { rows.getOrNull(it)?.left ?: 0f },
                baselines = perRow { layout.getLineBaseline(it) },
                starts = perRow { rows.getOrNull(it)?.start ?: 0f },
            )
        }
    }
}

/**
 * Whether [text] can arrive through the dither: only if all of it runs left to right, as the front does. The
 * hellos are written in English, but a person's name goes into the first of the day and can be in any script.
 */
internal fun sweepsCleanly(text: String): Boolean = !Bidi.requiresBidi(text.toCharArray(), 0, text.length)

/** The dither's shader, or null where there is none: before Android 13, or if the phone refuses to compile it. */
private fun helloDither(): RuntimeShader? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
    return runCatching { RuntimeShader(HELLO_DITHER_AGSL) }
        .onFailure { logger.w(it) { "hello dither refused; typing the hello" } }
        .getOrNull()
}

private val logger = Logger.withTag("GreetingLine")

/** Silkscreen is drawn on a grid of eight pixels to the em (its advances are all multiples of an eighth). */
private const val PIXELS_TO_THE_EM = 8f

/**
 * How many rows the shader knows the start of. A hello is seven words at most: one or two rows at the usual
 * size, more at the largest font sizes. Rows past these arrive with the last one.
 */
private const val ROWS_IN_SHADER = 8

/** The top of a row that is not there: further down than any pixel. */
private const val NO_ROW = 1.0e9f

/*
 * The line through an ordered dither. Each cell (one pixel of the pixel face) has a threshold from the 4x4
 * Bayer matrix, sixteen levels; a letter's pixels show in a cell once what has arrived there passes it. A
 * cell's place is how far along the line it is, the rows laid end to end: all of it has arrived behind
 * `settled`, and behind `front` it thins to nothing over `edge`. Past the layer's own edges there is no
 * content, so nothing is drawn there.
 */
private const val HELLO_DITHER_AGSL = """
uniform shader content;
uniform float cell;
uniform float front;
uniform float settled;
uniform float edge;
uniform float rowTop[8];
uniform float rowLeft[8];
uniform float rowBase[8];
uniform float rowStart[8];

float bayer2(float2 a) {
    a = floor(a);
    return fract(a.x / 2.0 + a.y * a.y * 0.75);
}

float bayer4(float2 a) {
    return bayer2(0.5 * a) * 0.25 + bayer2(a);
}

half4 main(float2 p) {
    half4 c = content.eval(p);
    float left = rowLeft[0];
    float base = rowBase[0];
    float start = rowStart[0];
    for (int i = 1; i < 8; i++) {
        if (p.y >= rowTop[i]) {
            left = rowLeft[i];
            base = rowBase[i];
            start = rowStart[i];
        }
    }
    float2 g = floor((p - float2(left, base)) / cell);
    float threshold = bayer4(mod(g, 4.0)) + 0.03125;
    float along = start + (g.x + 0.5) * cell;
    float arrived = along < settled ? 1.0 : clamp((front - along) / edge, 0.0, 1.0);
    return c * half(step(threshold, arrived));
}
"""

/** The pixel face at a size that reads as a line, not a title; the dyslexia-friendly mode keeps its own face. */
@Composable
private fun helloStyle(mode: ReadingMode): TextStyle =
    if (mode == ReadingMode.DYSLEXIA) {
        replyBodyStyle(mode).copy(color = MaColors.textPrimary())
    } else {
        pixelStyle(size = HELLO_SP.sp, color = MaColors.textPrimary()).copy(lineHeight = (HELLO_SP * 1.5f).sp)
    }

private const val HELLO_SP = 14

/**
 * Reads the hello out through a screen reader, once, as it lands. Not a live region: that would read the
 * line again every time it came back from behind the keyboard.
 */
// announceForAccessibility is deprecated from API 36 in favour of live regions, which repeat (above).
@Suppress("DEPRECATION")
fun announceHello(
    view: View,
    line: String,
) = view.announceForAccessibility(line)

/** A screen reader is exploring the screen (TalkBack): a line is put down whole, not performed. */
private fun exploredByTouch(context: Context): Boolean =
    (context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager)?.isTouchExplorationEnabled == true
