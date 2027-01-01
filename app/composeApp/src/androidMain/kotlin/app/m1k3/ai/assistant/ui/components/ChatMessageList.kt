package app.m1k3.ai.assistant.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.m1k3.ai.assistant.chat.ChatMessage
import app.m1k3.ai.assistant.chat.isQuietChat
import app.m1k3.ai.assistant.chat.GenerationState
import app.m1k3.ai.assistant.design.components.TypingIndicatorBubble
import app.m1k3.ai.assistant.design.preview.PreviewFixtures
import app.m1k3.ai.assistant.design.theme.MaTheme
import app.m1k3.ai.assistant.ui.ChatBubble
import app.m1k3.ai.domain.recorder.RecorderCopy
import app.m1k3.ai.domain.tools.services.ToolFilter
import app.m1k3.ai.domain.tools.web.WebGrounding
import org.jetbrains.compose.ui.tooling.preview.Preview

/**
 * Scrollable list of chat messages with typing indicator.
 *
 * Features:
 * - Lazy loading for performance with large conversations
 * - Typing indicator during AI generation
 * - Proper spacing and padding for overlays (header, input bar)
 * - Content size animation for smooth updates
 *
 * @param messages List of chat messages to display
 * @param isGenerating Whether AI is currently generating a response
 * @param listState LazyList state for scroll control
 * @param modifier Optional modifier for customization
 */
@Composable
fun ChatMessageList(
    messages: List<ChatMessage>,
    isGenerating: Boolean,
    listState: LazyListState,
    onSpeak: ((String) -> Unit)? = null,
    generationState: GenerationState = GenerationState.Idle,
    /** Puts a "Search the web for …" draft in the composer; null hides the chip. */
    onSearchWeb: ((String) -> Unit)? = null,
    webSearchOn: Boolean = false,
    /** Reads the tapped source and answers again from it; null hides the "Read <site>" chip. */
    onReadPage: ((String) -> Unit)? = null,
    /** Sends a follow-up chip's words as the next message ([app.m1k3.ai.domain.chat.FollowUp]); null shows none. */
    onFollowUp: ((String) -> Unit)? = null,
    /** Opens the recorder at the sentence an answer came from, and plays it; null shows no "Hear it". */
    onHear: ((app.m1k3.ai.domain.recorder.Moment) -> Unit)? = null,
    /** Whether that recording is still here: one can be deleted after the answer that came from it. */
    canHear: (app.m1k3.ai.domain.recorder.Moment) -> Boolean = { true },
    /** Said beside the dots while the first word is awaited, for a wait that is long on purpose; null says nothing. */
    waitingLabel: String? = null,
    modifier: Modifier = Modifier,
) {
    // The one-tap search under the last answer, when it said it has no live data
    // (WebGrounding.searchOffer; Kev's Pixel, 2026-12-05, Kev + claude-opus-5.5), or when it
    // answered a question about the world from memory (2026-12-15: his log's three real searches
    // were each typed after such an answer), or when a search was held back because another app wrote
    // the text (2026-12-17: ask first). A draft every time; a tool's answer is offered none.
    val worldReader = remember { ToolFilter() }
    // A chat that has had the fixed crisis reply is offered nothing under an answer: no search, read or follow-up.
    val lastAnswer = messages.lastOrNull()?.takeIf { !it.isUser && !isGenerating && !messages.isQuietChat() }
    val lastQuestion = messages.lastOrNull { it.isUser }?.text
    val canSearch = webSearchOn && onSearchWeb != null
    // Read once per answer, not on every keystroke in the composer (code review, 2026-12-15).
    val searchOffer =
        remember(lastAnswer, lastQuestion, canSearch) {
            lastAnswer?.let { answer ->
                WebGrounding.searchOffer(
                    question = lastQuestion,
                    answer = answer.text,
                    answerUsedWeb = answer.toolResults.any { it.toolId == "web_search" },
                    webOn = canSearch,
                    // Nor when it read the person's own documents: the answer was theirs, not the world's (2026-12-31).
                    worldQuestion = answer.toolResults.isEmpty() && answer.ragSources == null && lastQuestion?.let(worldReader::asksAboutTheWorld) == true,
                    withheld = answer.searchWithheld,
                    readFromText = answer.readFromText,
                )
            }
        }
    // "Read <site>" under a web answer: its first source, read only on this tap (ADR 0006,
    // addendum 2026-12-15; Kev + claude-opus-5.5). The view model checks the address again.
    val canRead = onReadPage != null
    val readOffer =
        remember(lastAnswer, webSearchOn, canRead) {
            lastAnswer?.takeIf { canRead }?.let { answer ->
                WebGrounding.readOffer(
                    answer = answer.text,
                    answerUsedWeb = answer.toolResults.any { it.toolId == "web_search" },
                    webOn = webSearchOn,
                )
            }
        }
    val heard = remember(lastAnswer?.moment) { lastAnswer?.moment?.takeIf(canHear) }
    LazyColumn(
        state = listState,
        modifier =
            modifier
                .testTag("message_list")
                .fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        // top: ChatScreen now owns a real Scaffold/TopAppBar, which already
        // insets the list correctly — this is just breathing room below it
        // (was 180.dp, compensating for the old floating avatar toolbar).
        // bottom: clearance for the floating input+context "island" overlay.
        contentPadding =
            PaddingValues(
                top = 12.dp,
                bottom = 200.dp,
            ),
    ) {
        // The face and the wordmark are ChatScreen's backdrop now, not a list
        // item: the list is only ever messages. An old persisted status row is
        // skipped until the user has spoken, as before.
        val preConversation = messages.none { it.isUser }
        items(if (preConversation) messages.filter { !it.isStatusMessage } else messages) { message ->
            val isLastAiMessage = !message.isUser && message == messages.lastOrNull { !it.isUser }
            val streamingState = generationState as? GenerationState.Streaming
            // A message that has just been said eases in; one from before (or scrolled back to) is
            // simply there. Decided once, when the row is first drawn.
            // Signed (this entrance): Kev + claude-fable-5.2, 2026-12-06. Prior: Unknown.
            // Context: Kev: "improve animations and loading". Confidence 0.6: by eye on the emulator.
            val fresh = remember { System.currentTimeMillis() - message.timestamp in 0..FRESH_MS }
            val entered = remember { Animatable(if (fresh) 0f else 1f) }
            LaunchedEffect(Unit) { if (fresh) entered.animateTo(1f, tween(ENTER_MS, easing = LinearOutSlowInEasing)) }
            Box(
                Modifier.graphicsLayer {
                    alpha = entered.value
                    translationY = (1f - entered.value) * ENTER_RISE_DP * density
                },
            ) {
                ChatBubble(
                    message = message,
                    onSpeak = onSpeak,
                    isStreaming = isLastAiMessage && streamingState != null,
                    isThinking = isLastAiMessage && (streamingState?.isThinking == true),
                )
            }
        }

        // Beside whatever else is offered, not instead of it: it is how the answer is checked.
        val moment = heard
        if (moment != null && onHear != null) {
            item(key = "hear-it") {
                SuggestionChip(
                    onClick = { onHear(moment) },
                    label = { Text(RecorderCopy.hearIt(moment)) },
                    icon = { Icon(Icons.Default.PlayArrow, contentDescription = null) },
                    modifier = Modifier.padding(horizontal = 16.dp).testTag("hear_it").semantics { contentDescription = RecorderCopy.hearItSays(moment) },
                )
            }
        }

        if (searchOffer != null && onSearchWeb != null) {
            item(key = "search-offer") {
                SuggestionChip(
                    onClick = { onSearchWeb(searchOffer) },
                    label = { Text("Search the web for this?") },
                    icon = { Icon(Icons.Default.Search, contentDescription = null) },
                    modifier = Modifier.padding(horizontal = 16.dp).testTag("search_offer"),
                )
            }
        }

        if (readOffer != null && onReadPage != null) {
            item(key = "read-offer") {
                SuggestionChip(
                    onClick = { onReadPage(readOffer) },
                    // The site is named, so the person knows which one this phone is about to visit.
                    label = { Text("Read ${WebGrounding.host(readOffer)} for more") },
                    icon = { Icon(Icons.Default.Search, contentDescription = null) },
                    modifier = Modifier.padding(horizontal = 16.dp).testTag("read_offer"),
                )
            }
        }

        // The one next message, under the last answer, in the person's words: a tap sends it. Only when no
        // search or read is offered (one chip at a time), and never while a turn is running.
        val followUp = lastAnswer?.followUp?.takeIf { searchOffer == null && readOffer == null }
        if (followUp != null && onFollowUp != null) {
            item(key = "follow-up") {
                FollowUpChip(
                    text = followUp,
                    onSend = { onFollowUp(followUp) },
                    modifier = Modifier.padding(horizontal = 16.dp).testTag("follow_up"),
                )
            }
        }

        // Typing indicator while AI is generating
        if (isGenerating) {
            item {
                TypingIndicatorBubble(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .testTag("typing_indicator")
                            .padding(),
                    // Only until the first word: once the answer is arriving it speaks for itself.
                    label = waitingLabel.takeIf { generationState is GenerationState.Thinking },
                )
            }
        }
    }
}

// ============================================================
// Previews
// ============================================================

@Preview
@Composable
private fun ChatMessageListEmptyPreview() {
    MaTheme {
        ChatMessageList(
            messages = emptyList(),
            isGenerating = false,
            listState = rememberLazyListState(),
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Preview
@Composable
private fun ChatMessageListWithMessagesPreview() {
    MaTheme {
        ChatMessageList(
            messages =
                listOf(
                    ChatMessage(
                        text = "Hello! How are you?",
                        isUser = true,
                        timestamp = System.currentTimeMillis(),
                    ),
                    ChatMessage(
                        text = "I'm doing great! How can I help you?",
                        isUser = false,
                        timestamp = System.currentTimeMillis(),
                    ),
                ),
            isGenerating = false,
            listState = rememberLazyListState(),
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Preview
@Composable
private fun ChatMessageListGeneratingPreview() {
    MaTheme {
        ChatMessageList(
            messages =
                listOf(
                    ChatMessage(
                        text = "Tell me about machine learning",
                        isUser = true,
                        timestamp = System.currentTimeMillis(),
                    ),
                ),
            isGenerating = true,
            listState = rememberLazyListState(),
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/** A message counts as just said for this long after its time. */
private const val FRESH_MS = 1_500L
private const val ENTER_MS = 260
private const val ENTER_RISE_DP = 10f

/**
 * A follow-up ([app.m1k3.ai.domain.chat.FollowUp]): the person's next message, offered as a chip. A tap sends
 * it (it is their own words: fewer keystrokes is the point, unlike the search chip, which only drafts). Read
 * by TalkBack as "Ask: <words>". Shared by the chat and the voice screen.
 * Kev + claude-opus-5.5, 2026-12-18. Prior: Unknown.
 */
@Composable
fun FollowUpChip(
    text: String,
    onSend: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SuggestionChip(
        onClick = app.m1k3.ai.assistant.design.feedback.feel(touch = app.m1k3.ai.domain.sound.Touch.SEND, onClick = onSend),
        // Whole, however large the text is set: a tap sends every word, so every word shows.
        label = { Text(text) },
        icon = { Icon(Icons.AutoMirrored.Filled.Reply, contentDescription = null) },
        // It lands a few seconds after the answer: said when it does, politely.
        modifier =
            modifier.semantics {
                contentDescription = "Ask: $text"
                liveRegion = LiveRegionMode.Polite
            },
    )
}
