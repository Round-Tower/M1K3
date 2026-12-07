package app.m1k3.ai.assistant.ui

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import app.m1k3.ai.assistant.design.feedback.feel
import app.m1k3.ai.assistant.design.tokens.MaColors
import app.m1k3.ai.assistant.design.tokens.MaRadius
import app.m1k3.ai.assistant.design.tokens.MaSpacing
import app.m1k3.ai.assistant.memory.MemoriesViewModel
import app.m1k3.ai.assistant.ui.components.RoomEmpty
import app.m1k3.ai.assistant.ui.components.RoomRow
import app.m1k3.ai.assistant.ui.components.RoomSearchField
import app.m1k3.ai.assistant.ui.components.RoomSectionTitle
import app.m1k3.ai.domain.memory.KeptMemory
import app.m1k3.ai.domain.memory.MemoriesCopy
import app.m1k3.ai.domain.memory.MemoryBook
import app.m1k3.ai.domain.sound.Touch
import kotlinx.coroutines.Dispatchers
import org.koin.compose.koinInject
import org.koin.core.parameter.parametersOf

/**
 * Memories: what the person asked M1K3 to remember, in their words. They can add one here, and
 * forget any of them; nothing is kept that they did not ask for.
 *
 * The look is Settings' and Conversations' (the room kit). The words are [MemoriesCopy].
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 — rewritten. The screen was a search box over a
 * table nothing on the phone wrote to, under "memories build up as you chat" (Kev: "no memories
 * either.."). Prior: Unknown (the file was unsigned). Confidence 0.7: walked on the emulator;
 * Kev's Pixel read is in QA_2_0.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MemoriesScreen(
    onBack: () -> Unit = {},
    modifier: Modifier = Modifier,
    /** The short name of the brain in use when it keeps memories but does not answer with them ([MemoryRide]); null when it does. */
    unusedBy: String? = null,
) {
    val book: MemoryBook = koinInject { parametersOf("default") }
    val scope = rememberCoroutineScope()
    val viewModel = remember { MemoriesViewModel(book, scope, Dispatchers.IO) }
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    var forgettingId by rememberSaveable { mutableStateOf<String?>(null) }
    // Kept by the screen, not the view model: what is being typed survives a turn of the phone.
    var draft by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(Unit) { viewModel.load() }

    Column(modifier = modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(MemoriesCopy.TITLE) },
            navigationIcon = {
                IconButton(onClick = feel(onClick = onBack)) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            },
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = MaSpacing.base, end = MaSpacing.base, bottom = MaSpacing.xxl),
        ) {
            item(key = "intro") {
                Text(
                    text = MemoriesCopy.INTRO,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaColors.TextSecondary,
                    modifier = Modifier.padding(start = MaSpacing.xs, end = MaSpacing.xs, top = MaSpacing.xs, bottom = MaSpacing.md),
                )
            }
            if (unusedBy != null) {
                item(key = "unused") {
                    Text(
                        text = MemoriesCopy.unusedBy(unusedBy),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaColors.TextPrimary,
                        modifier = Modifier.padding(start = MaSpacing.xs, end = MaSpacing.xs, bottom = MaSpacing.md).testTag("memories_unused"),
                    )
                }
            }
            item(key = "add") {
                AddField(
                    draft = draft,
                    canAdd = MemoriesViewModel.canAdd(draft),
                    onDraftChange = { draft = MemoriesViewModel.draft(it) },
                    onAdd = {
                        viewModel.add(draft)
                        draft = ""
                        focus.clearFocus()
                    },
                )
            }
            if (state.failed) {
                item(key = "failed") {
                    Text(
                        text = MemoriesCopy.FAILED,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(start = MaSpacing.xs, end = MaSpacing.xs, top = MaSpacing.md),
                    )
                }
            }
            if (state.offersFilter) {
                item(key = "filter") {
                    RoomSearchField(
                        query = state.query,
                        hint = MemoriesCopy.FILTER_HINT,
                        onQueryChange = viewModel::updateQuery,
                        modifier = Modifier.padding(top = MaSpacing.md).testTag("memories_filter"),
                    )
                }
            }
            val shown = state.shown
            when {
                // An unread book is not an empty one: say nothing until it has been read.
                !state.loaded -> {}

                state.memories.isEmpty() -> {
                    item(key = "empty") { RoomEmpty(MemoriesCopy.EMPTY, MemoriesCopy.EMPTY_DETAIL) }
                }

                shown.isEmpty() -> {
                    item(key = "none") { RoomEmpty(MemoriesCopy.NO_MATCH, MemoriesCopy.NO_MATCH_DETAIL) }
                }

                else -> {
                    item(key = "kept") { RoomSectionTitle(MemoriesCopy.KEPT) }
                    itemsIndexed(shown, key = { _, memory -> memory.id }) { index, memory ->
                        RoomRow(first = index == 0, last = index == shown.lastIndex) {
                            MemoryRow(
                                memory = memory,
                                savedLine =
                                    MemoriesCopy.savedLine(
                                        DateUtils.formatDateTime(
                                            context,
                                            memory.savedAt,
                                            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH,
                                        ),
                                    ),
                                onForget = { forgettingId = memory.id },
                            )
                        }
                    }
                }
            }
        }
    }

    state.memories.firstOrNull { it.id == forgettingId }?.let { memory ->
        AlertDialog(
            onDismissRequest = { forgettingId = null },
            title = { Text(MemoriesCopy.FORGET_TITLE) },
            text = { Text(MemoriesCopy.forgetBody(memory.text)) },
            confirmButton = {
                TextButton(
                    modifier = Modifier.testTag("memories_forget_confirm"),
                    onClick =
                        feel(Touch.REMOVE) {
                            viewModel.forget(memory.id)
                            forgettingId = null
                        },
                ) { Text(MemoriesCopy.FORGET, color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = feel(onClick = { forgettingId = null })) { Text(MemoriesCopy.CANCEL) } },
        )
    }
}

/** The bar a memory is typed into: one line of the person's words, kept when they tap Add or the keyboard's Done. */
@Composable
private fun AddField(
    draft: String,
    canAdd: Boolean,
    onDraftChange: (String) -> Unit,
    onAdd: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(MaRadius.xl),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth().testTag("memories_add"),
    ) {
        Row(
            modifier = Modifier.heightIn(min = 52.dp).padding(start = MaSpacing.base, end = MaSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicTextField(
                value = draft,
                onValueChange = onDraftChange,
                modifier = Modifier.weight(1f).padding(vertical = MaSpacing.md).semantics { contentDescription = MemoriesCopy.ADD_HINT },
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaColors.TextPrimary),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                maxLines = 4,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, capitalization = KeyboardCapitalization.Sentences),
                keyboardActions = KeyboardActions(onDone = { if (canAdd) onAdd() }),
                decorationBox = { field ->
                    if (draft.isEmpty()) {
                        Text(text = MemoriesCopy.ADD_HINT, style = MaterialTheme.typography.bodyLarge, color = MaColors.TextMuted)
                    }
                    field()
                },
            )
            IconButton(onClick = feel(onClick = onAdd), enabled = canAdd, modifier = Modifier.testTag("memories_add_button")) {
                Icon(
                    Icons.Default.Add,
                    contentDescription = MemoriesCopy.ADD,
                    tint = if (canAdd) MaterialTheme.colorScheme.primary else MaColors.TextMuted,
                )
            }
        }
    }
}

/** One memory: the person's words, when they were kept, and the way to forget them. */
@Composable
private fun MemoryRow(
    memory: KeptMemory,
    savedLine: String,
    onForget: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(
                    min = 64.dp,
                ).padding(start = MaSpacing.base, top = MaSpacing.md, bottom = MaSpacing.md, end = MaSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = memory.text, style = MaterialTheme.typography.bodyLarge, color = MaColors.TextPrimary)
            Text(
                text = savedLine,
                style = MaterialTheme.typography.bodySmall,
                color = MaColors.TextMuted,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        IconButton(onClick = feel(onClick = onForget)) {
            Icon(Icons.Default.DeleteOutline, contentDescription = MemoriesCopy.forgetLabel(memory.text), tint = MaColors.TextSecondary)
        }
    }
}
