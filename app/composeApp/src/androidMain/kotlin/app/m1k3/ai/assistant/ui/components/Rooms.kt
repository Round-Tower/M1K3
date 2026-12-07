package app.m1k3.ai.assistant.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.m1k3.ai.assistant.design.components.pixelStyle
import app.m1k3.ai.assistant.design.feedback.feel
import app.m1k3.ai.assistant.design.tokens.MaColors
import app.m1k3.ai.assistant.design.tokens.MaRadius
import app.m1k3.ai.assistant.design.tokens.MaSpacing

/**
 * The kit for a workspace room (Conversations, Memories): a search field, a titled card of rows,
 * and the line a room shows when it is empty. It draws what Settings draws (#955): rounded cards
 * on the system's surface, system type, the system accent. M1K3's own layer is the pixel line on
 * an empty room and the words; retro never dresses a control (macos/docs/DESIGN_DOCTRINE.md).
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-07, Confidence 0.7 (read on the emulator; Kev's Pixel
 * read is owed). Kev: "the chat history needs some work... the screens have likely drifted".
 * Prior: none (new file). Open: Settings keeps its own private copy of the group card; folding
 * the two into one waits until the PRs that touch SettingsScreen.kt have landed.
 */

/** The search field at the top of a room: one rounded bar, a clear button once there are words in it. */
@Composable
fun RoomSearchField(
    query: String,
    hint: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    onSearch: (() -> Unit)? = null,
) {
    Surface(
        shape = RoundedCornerShape(MaRadius.xl),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.heightIn(min = 52.dp).padding(start = MaSpacing.base, end = MaSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MaSpacing.md),
        ) {
            Icon(Icons.Default.Search, contentDescription = null, tint = MaColors.TextSecondary, modifier = Modifier.size(22.dp))
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                // Once there are words in it the hint is gone: the field still says what it is.
                modifier = Modifier.weight(1f).semantics { contentDescription = hint },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaColors.TextPrimary),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch?.invoke() }),
                decorationBox = { field ->
                    if (query.isEmpty()) {
                        Text(text = hint, style = MaterialTheme.typography.bodyLarge, color = MaColors.TextMuted)
                    }
                    field()
                },
            )
            if (query.isNotEmpty()) {
                IconButton(onClick = feel(onClick = { onQueryChange("") })) {
                    Icon(Icons.Default.Clear, contentDescription = "Clear", tint = MaColors.TextSecondary)
                }
            }
        }
    }
}

/** The title over a card of rows. */
@Composable
fun RoomSectionTitle(
    title: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaColors.TextSecondary,
        modifier = modifier.padding(start = MaSpacing.xs, top = MaSpacing.lg, bottom = MaSpacing.sm).semantics { heading() },
    )
}

/** A titled card of rows, drawn in one go: for a handful of rows. A long list uses [RoomRow]. */
@Composable
fun RoomGroup(
    title: String?,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        if (title != null) RoomSectionTitle(title)
        Surface(
            shape = RoundedCornerShape(MaRadius.xl),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(content = content)
        }
    }
}

/**
 * One row of a card that a lazy list draws row by row: the [first] row carries the card's top
 * corners, the [last] its bottom ones, and every row but the first a divider above it. Together
 * they read as [RoomGroup]'s card, and a list of hundreds composes only what is on screen.
 */
@Composable
fun RoomRow(
    first: Boolean,
    last: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val top = if (first) MaRadius.xl else 0.dp
    val bottom = if (last) MaRadius.xl else 0.dp
    Surface(
        shape = RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column {
            if (!first) RoomDivider()
            content()
        }
    }
}

@Composable
fun RoomDivider() {
    HorizontalDivider(modifier = Modifier.padding(start = MaSpacing.base), color = MaColors.BorderSubtle)
}

/** An empty room: one pixel line of M1K3's, and a plain one under it. */
@Composable
fun RoomEmpty(
    headline: String,
    detail: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = MaSpacing.lg, vertical = MaSpacing.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(MaSpacing.sm),
    ) {
        Text(text = headline, style = pixelStyle(size = 16.sp), textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
        Text(text = detail, style = MaterialTheme.typography.bodyMedium, color = MaColors.TextSecondary, textAlign = TextAlign.Center)
    }
}
