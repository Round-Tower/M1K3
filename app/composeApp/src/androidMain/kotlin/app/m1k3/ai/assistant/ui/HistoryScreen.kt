package app.m1k3.ai.assistant.ui

import android.content.Context
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.m1k3.ai.assistant.design.feedback.clickableFelt
import app.m1k3.ai.assistant.design.feedback.feel
import app.m1k3.ai.assistant.design.tokens.MaColors
import app.m1k3.ai.assistant.design.tokens.MaSpacing
import app.m1k3.ai.assistant.history.ChatShare
import app.m1k3.ai.assistant.history.ConversationInfo
import app.m1k3.ai.assistant.history.ExportFormat
import app.m1k3.ai.assistant.history.HistoryViewModel
import app.m1k3.ai.assistant.history.SearchResult
import app.m1k3.ai.assistant.history.collectAsState
import app.m1k3.ai.assistant.ui.components.RoomEmpty
import app.m1k3.ai.assistant.ui.components.RoomGroup
import app.m1k3.ai.assistant.ui.components.RoomRow
import app.m1k3.ai.assistant.ui.components.RoomSearchField
import app.m1k3.ai.assistant.ui.components.RoomSectionTitle
import app.m1k3.ai.domain.history.HistoryList
import app.m1k3.ai.domain.history.toDisplayTitle
import app.m1k3.ai.domain.sound.Touch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.androidx.compose.koinViewModel
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date

/**
 * Conversations: every chat that is kept, under the day it was last spoken in. A tap opens the
 * chat and carries it on; the row's menu shares it as a file or deletes it; the field searches
 * what was said.
 *
 * The look is Settings' (#955): the platform's container (rounded cards on the system surface,
 * system type), M1K3's own layer in the words and the pixel line of an empty list. Everything the
 * screen says is decided in [HistoryList], which is tested; this file draws.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-07, Confidence 0.7 (walked on the emulator; Kev's Pixel
 * read is in QA_2_0). Kev: "the chat history needs some work... the screens have likely drifted
 * from the past". Replaces boxed cards with a caret, "1 hours ago", a "% match" on search results
 * (an engineering noun) and an Export that printed the chat to the system log and shared nothing.
 * Prior: Unknown (the file was unsigned).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    projectId: String,
    onBackClick: () -> Unit = {},
    onConversationClick: (Long) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val viewModel = koinViewModel<HistoryViewModel>()
    val state by viewModel.collectAsState()
    // Saved across a turn of the phone: the question stays up, and so does what it is about.
    var deletingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var sharing by remember { mutableStateOf(false) }

    LaunchedEffect(projectId) { viewModel.loadConversations(projectId) }

    fun share(
        chat: ConversationInfo,
        shape: HistoryList.Shape,
    ) {
        if (sharing) return
        sharing = true
        scope.launch {
            val file =
                try {
                    withContext(Dispatchers.IO) {
                        val format = if (shape == HistoryList.Shape.JSON) ExportFormat.JSON else ExportFormat.MARKDOWN
                        viewModel.exportConversation(chat.id, format)?.let { ChatShare.write(context, chat.title, shape, it) }
                    }
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e // the screen was left mid-share: a stop, not a failed share
                } catch (_: Exception) {
                    null
                } finally {
                    sharing = false
                }
            if (file != null) {
                try {
                    context.startActivity(ChatShare.intent(context, file, shape, chat.title.toDisplayTitle()))
                } catch (_: Exception) {
                    // No app to share to: nothing to do.
                }
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text(HistoryList.TITLE) },
            navigationIcon = {
                IconButton(onClick = feel(onClick = onBackClick)) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            },
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = MaSpacing.base, end = MaSpacing.base, bottom = MaSpacing.xxl),
        ) {
            item(key = "search") {
                RoomSearchField(
                    query = state.searchQuery,
                    hint = HistoryList.SEARCH_HINT,
                    onQueryChange = viewModel::searchConversations,
                    modifier = Modifier.padding(top = MaSpacing.sm).testTag("history_search"),
                )
            }
            state.error?.let { message ->
                item(key = "error") { ErrorRow(message = message, onDismiss = viewModel::clearError) }
            }
            val results = state.searchResults
            // Read once for the whole list: a row and its heading never disagree at midnight.
            val starts = dayStarts()
            when {
                state.isLoading -> {
                    item(key = "loading") {
                        Box(modifier = Modifier.fillMaxWidth().padding(MaSpacing.xxl), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                }

                results != null && results.isEmpty() -> {
                    item(key = "none") { RoomEmpty(HistoryList.NO_RESULTS, HistoryList.NO_RESULTS_DETAIL) }
                }

                results != null -> {
                    item(key = "results") { RoomSectionTitle(HistoryList.RESULTS) }
                    itemsIndexed(results, key = { _, result -> "found-${result.id}" }) { index, result ->
                        RoomRow(first = index == 0, last = index == results.lastIndex) {
                            FoundRow(
                                result = result,
                                whenText = HistoryList.foundWhen(HistoryList.dayOf(result.timestamp, starts), whenText(context, result.timestamp, starts)),
                                onClick = { result.conversationId?.let(onConversationClick) },
                            )
                        }
                    }
                }

                state.conversations.isEmpty() -> {
                    item(key = "empty") { RoomEmpty(HistoryList.EMPTY, HistoryList.EMPTY_DETAIL) }
                }

                else -> {
                    HistoryList.sections(state.conversations, starts) { it.lastMessageAt }.forEach { section ->
                        item(key = "day-${section.day.name}") { RoomSectionTitle(section.day.title) }
                        itemsIndexed(section.rows, key = { _, chat -> chat.id }) { index, chat ->
                            RoomRow(first = index == 0, last = index == section.rows.lastIndex) {
                                ChatRow(
                                    chat = chat,
                                    whenText = whenText(context, chat.lastMessageAt, starts),
                                    busy = sharing,
                                    onOpen = { onConversationClick(chat.id) },
                                    onShare = { shape -> share(chat, shape) },
                                    onDelete = { deletingId = chat.id },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    state.conversations.firstOrNull { it.id == deletingId }?.let { chat ->
        AlertDialog(
            onDismissRequest = { deletingId = null },
            title = { Text(HistoryList.DELETE_TITLE) },
            text = { Text(HistoryList.deleteBody(chat.title, chat.messageCount)) },
            confirmButton = {
                TextButton(
                    modifier = Modifier.testTag("history_delete_confirm"),
                    onClick =
                        feel(Touch.REMOVE) {
                            viewModel.deleteConversation(chat.id)
                            deletingId = null
                            // A copy shared earlier may be this chat's: it goes with it.
                            scope.launch(Dispatchers.IO) { ChatShare.clear(context) }
                        },
                ) { Text(HistoryList.DELETE, color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = feel(onClick = { deletingId = null })) { Text(HistoryList.CANCEL) } },
        )
    }
}

/** One chat: its first words, how long it is and when it was last spoken in, and its menu. */
@Composable
private fun ChatRow(
    chat: ConversationInfo,
    whenText: String,
    busy: Boolean,
    onOpen: () -> Unit,
    onShare: (HistoryList.Shape) -> Unit,
    onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .clickableFelt(role = Role.Button, onClick = onOpen)
                .padding(start = MaSpacing.base, top = MaSpacing.md, bottom = MaSpacing.md, end = MaSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = chat.title.toDisplayTitle(),
                style = MaterialTheme.typography.bodyLarge,
                color = MaColors.TextPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = HistoryList.detail(chat.messageCount, whenText),
                style = MaterialTheme.typography.bodySmall,
                color = MaColors.TextMuted,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Box {
            IconButton(onClick = feel(onClick = { menu = true }), modifier = Modifier.testTag("history_more")) {
                Icon(Icons.Default.MoreVert, contentDescription = HistoryList.more(chat.title), tint = MaColors.TextSecondary)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(HistoryList.SHARE_TEXT) },
                    enabled = !busy,
                    onClick =
                        feel {
                            menu = false
                            onShare(HistoryList.Shape.TEXT)
                        },
                )
                DropdownMenuItem(
                    text = { Text(HistoryList.SHARE_JSON) },
                    enabled = !busy,
                    onClick =
                        feel {
                            menu = false
                            onShare(HistoryList.Shape.JSON)
                        },
                )
                // Not while a share is being written: the copy would land after the delete had
                // cleared the folder, and outlive the chat it was made from (pre-push review).
                DropdownMenuItem(
                    text = { Text(HistoryList.DELETE, color = MaterialTheme.colorScheme.error) },
                    enabled = !busy,
                    onClick =
                        feel {
                            menu = false
                            onDelete()
                        },
                )
            }
        }
    }
}

/** One line a search found: who said it, the line, and when. */
@Composable
private fun FoundRow(
    result: SearchResult,
    whenText: String,
    onClick: () -> Unit,
) {
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickableFelt(enabled = result.conversationId != null, role = Role.Button, onClick = onClick)
                .padding(horizontal = MaSpacing.base, vertical = MaSpacing.md),
    ) {
        Text(
            text = "${HistoryList.speaker(result.role)} · $whenText",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaColors.TextSecondary,
        )
        Text(
            text = result.content,
            style = MaterialTheme.typography.bodyMedium,
            color = MaColors.TextPrimary,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

@Composable
private fun ErrorRow(
    message: String,
    onDismiss: () -> Unit,
) {
    RoomGroup(title = null, modifier = Modifier.padding(top = MaSpacing.md)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = MaSpacing.base, end = MaSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.weight(1f).padding(vertical = MaSpacing.md),
            )
            IconButton(onClick = feel(onClick = onDismiss)) {
                Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = MaColors.TextSecondary)
            }
        }
    }
}

/** The midnights that part the list's days, from the phone's own calendar and zone (never counted in hours). */
private fun dayStarts(): HistoryList.DayStarts {
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)

    fun startOf(day: LocalDate) = day.atStartOfDay(zone).toInstant().toEpochMilli()
    return HistoryList.DayStarts(today = startOf(today), yesterday = startOf(today.minusDays(1)), week = startOf(today.minusDays(6)))
}

/** When a chat was last spoken in, as the phone words it: the time for today and yesterday, the weekday this week, else the date. */
private fun whenText(
    context: Context,
    at: Long,
    starts: HistoryList.DayStarts,
): String =
    when (HistoryList.dayOf(at, starts)) {
        HistoryList.Day.TODAY, HistoryList.Day.YESTERDAY -> {
            DateFormat.getTimeFormat(context).format(Date(at))
        }

        HistoryList.Day.THIS_WEEK -> {
            DateUtils.formatDateTime(context, at, DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY)
        }

        HistoryList.Day.EARLIER -> {
            DateUtils.formatDateTime(context, at, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH)
        }
    }
