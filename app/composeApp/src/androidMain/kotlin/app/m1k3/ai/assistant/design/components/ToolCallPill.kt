package app.m1k3.ai.assistant.design.components

import androidx.compose.animation.core.EaseInOut
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import app.m1k3.ai.assistant.chat.ToolExecutionResult
import app.m1k3.ai.assistant.design.tokens.MaColors
import app.m1k3.ai.assistant.design.tokens.MaSpacing
import app.m1k3.ai.domain.chat.TurnNotes

/**
 * The line over an answer that says what M1K3 did to get it: "Searched the web", "Checked the
 * battery". One quiet row: an icon and plain words, no box, no emoji and no tool id. It does not
 * open: what the tool said is the answer under it, and a search's pages are the chips under that.
 *
 * (The name is from when this was a boxed, collapsible "pill" with a green tick.)
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 — redrawn. Kev, with a screenshot from his Pixel:
 * "sources and tool turns need UI updates in line with our recent changes". It was a filled box
 * with an emoji tick, the tool's id in title case ("Web Search") and a caret that opened to the
 * id again and 120 characters of raw output. The words are [TurnNotes]', which are tested.
 * Prior: Unknown (the file was unsigned). Confidence 0.7: read on the emulator; Kev's Pixel read
 * is in QA_2_0.
 */
@Composable
fun ToolCallPill(
    toolResults: List<ToolExecutionResult>,
    isExecuting: Boolean,
    modifier: Modifier = Modifier,
) {
    if (toolResults.isEmpty() && !isExecuting) return

    val failed = !isExecuting && toolResults.any { !it.isSuccess }
    val words =
        if (isExecuting) {
            TurnNotes.doing(toolResults.singleOrNull()?.toolId)
        } else {
            TurnNotes.line(toolResults.map { TurnNotes.Ran(it.toolId, it.isSuccess) }).orEmpty()
        }
    val icon =
        when {
            failed -> Icons.Default.ErrorOutline
            toolResults.size == 1 -> iconFor(toolResults[0].toolId)
            else -> Icons.Default.Bolt
        }
    val tint = if (failed) MaterialTheme.colorScheme.error else MaColors.TextSecondary

    // While a tool runs the line breathes; done, it is still, and no animation is made at all:
    // a frame loop behind every finished tool line would run for as long as the chat is open
    // (pre-push review).
    val shownAlpha = if (isExecuting) breathing() else 1f

    Row(
        modifier =
            modifier
                .heightIn(min = 28.dp)
                .alpha(shownAlpha)
                // One thing to hear, not an icon and then words.
                .clearAndSetSemantics { contentDescription = words },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MaSpacing.sm),
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        Text(text = words, style = MaterialTheme.typography.labelLarge, color = tint)
    }
}

/** The slow pulse of a line whose tool is still running. Composed only while one is. */
@Composable
private fun breathing(): Float {
    val pulse = rememberInfiniteTransition(label = "tool-line")
    val alpha by pulse.animateFloat(
        initialValue = 0.5f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900, easing = EaseInOut), RepeatMode.Reverse),
        label = "tool-line-alpha",
    )
    return alpha
}

/** The picture for what a tool does. One the phone gains later gets the plain bolt until it is given its own. */
private fun iconFor(toolId: String): ImageVector =
    when (toolId) {
        "web_search" -> Icons.Default.TravelExplore
        "get_battery_level" -> Icons.Default.BatteryStd
        "get_current_time" -> Icons.Default.Schedule
        "get_volume", "set_volume" -> Icons.AutoMirrored.Filled.VolumeUp
        "toggle_flashlight" -> Icons.Default.FlashlightOn
        "open_camera" -> Icons.Default.PhotoCamera
        "open_browser" -> Icons.Default.OpenInBrowser
        "open_settings" -> Icons.Default.Settings
        "open_maps" -> Icons.Default.Map
        "set_alarm" -> Icons.Default.Alarm
        "set_timer" -> Icons.Default.Timer
        else -> Icons.Default.Bolt
    }
