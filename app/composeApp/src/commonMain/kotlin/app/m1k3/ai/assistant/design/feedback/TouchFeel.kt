package app.m1k3.ai.assistant.design.feedback

import androidx.compose.foundation.clickable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import app.m1k3.ai.domain.sound.Touch

/*
 * How a screen makes a button felt and heard: wrap its click.
 *
 *     IconButton(onClick = feel { openSettings() })
 *     Switch(onCheckedChange = feelChange { on -> save(on) })
 *     Modifier.clickableFelt { openLicenses() }
 *
 * What a touch feels and sounds like is the domain's `TouchFeedback` table.
 * The platform provides the player ([LocalTouchFeedback]); with none provided
 * (a preview, a test, another platform) a click is just a click.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-05
 * Prior: none (new file).
 * Context: Kev, 2026-12-05: "we need haptics / earcons on every button to make
 * M1K3 feel alive". Compose has no one place to hook every click, so each
 * click is wrapped where it is declared.
 * Confidence: 0.7.
 */

/** Plays one touch. Provided by the platform at the app's root. */
val LocalTouchFeedback = staticCompositionLocalOf<(Touch) -> Unit> { {} }

/** [onClick], felt and heard first. */
@Composable
fun feel(
    touch: Touch = Touch.TAP,
    onClick: () -> Unit,
): () -> Unit {
    val play = LocalTouchFeedback.current
    return {
        play(touch)
        onClick()
    }
}

/** A value change (a switch, a slider's end), felt and heard first. */
@Composable
fun <T> feelChange(
    touch: Touch = Touch.TOGGLE,
    onChange: (T) -> Unit,
): (T) -> Unit {
    val play = LocalTouchFeedback.current
    return { value ->
        play(touch)
        onChange(value)
    }
}

/** `Modifier.clickable`, felt and heard. */
@Composable
fun Modifier.clickableFelt(
    enabled: Boolean = true,
    onClickLabel: String? = null,
    role: Role? = null,
    touch: Touch = Touch.TAP,
    onClick: () -> Unit,
): Modifier = clickable(enabled = enabled, onClickLabel = onClickLabel, role = role, onClick = feel(touch, onClick))
