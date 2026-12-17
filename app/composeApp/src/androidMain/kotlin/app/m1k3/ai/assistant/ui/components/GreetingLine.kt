package app.m1k3.ai.assistant.ui.components

import android.content.Context
import android.view.View
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.SpanStyle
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
import app.m1k3.ai.domain.chat.Greeting
import app.m1k3.ai.domain.chat.ReadingMode
import kotlinx.coroutines.delay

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
