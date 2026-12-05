package app.m1k3.ai.assistant.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import app.m1k3.ai.assistant.chat.ChatMessage
import app.m1k3.ai.assistant.design.components.TypingIndicatorBubble
import app.m1k3.ai.assistant.design.preview.PreviewFixtures
import app.m1k3.ai.assistant.design.theme.MaTheme
import app.m1k3.ai.assistant.ui.ChatBubble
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
    generationState: app.m1k3.ai.assistant.chat.GenerationState = app.m1k3.ai.assistant.chat.GenerationState.Idle,
    /** Puts a "Search the web for …" draft in the composer; null hides the chip. */
    onSearchWeb: ((String) -> Unit)? = null,
    webSearchOn: Boolean = false,
    modifier: Modifier = Modifier,
) {
    // The one-tap search under the last answer, when it said it has no live data
    // (WebGrounding.searchOffer; Kev's Pixel, 2026-12-05, Kev + claude-opus-5.5).
    val lastAnswer = messages.lastOrNull()?.takeIf { !it.isUser && !isGenerating }
    val searchOffer =
        lastAnswer?.let { answer ->
            WebGrounding.searchOffer(
                question = messages.lastOrNull { it.isUser }?.text,
                answer = answer.text,
                answerUsedWeb = answer.toolResults.any { it.toolId == "web_search" },
                webOn = webSearchOn && onSearchWeb != null,
            )
        }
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
            val streamingState = generationState as? app.m1k3.ai.assistant.chat.GenerationState.Streaming
            ChatBubble(
                message = message,
                onSpeak = onSpeak,
                isStreaming = isLastAiMessage && streamingState != null,
                isThinking = isLastAiMessage && (streamingState?.isThinking == true),
            )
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

        // Typing indicator while AI is generating
        if (isGenerating) {
            item {
                TypingIndicatorBubble(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .testTag("typing_indicator")
                            .padding(),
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
