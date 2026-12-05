package app.m1k3.ai.assistant.design.components

import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.m1k3.ai.assistant.design.effects.glassmorphic
import app.m1k3.ai.assistant.design.preview.PreviewFixtures
import app.m1k3.ai.assistant.design.theme.MaTheme
import app.m1k3.ai.assistant.design.tokens.MaColors
import app.m1k3.ai.domain.chat.AnswerText
import app.m1k3.ai.domain.tools.web.WebGrounding
import app.m1k3.ai.assistant.design.tokens.MaRadius
import app.m1k3.ai.assistant.design.tokens.MaSpacing
import app.m1k3.ai.assistant.design.tokens.MaTypography
import app.m1k3.ai.assistant.design.tokens.LocalChatTypography
import app.m1k3.ai.assistant.design.tokens.chatBodyStyle
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.ui.tooling.preview.Preview
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/**
 * M1K3 Bubble Components
 *
 * Message bubbles for chat conversations:
 * - MaChatBubbleUser: accent-tinted user messages (right-aligned)
 * - MaChatBubbleAI: Glassmorphic AI messages (left-aligned)
 *
 * Features:
 * - Streaming text support (updates during generation)
 * - Inference statistics display for AI messages
 * - Error state styling
 * - Timestamp display
 * - AMOLED-optimized colors
 */

/**
 * The user's message: trailing, a soft tint of the accent, 18 dp corners and no
 * border or timestamp. The iPhone app's bubble (padding 14 by 10, accent at 20%).
 *
 * @param text Message content
 * @param timestamp Unix timestamp (milliseconds); read out by screen readers, not drawn
 * @param modifier Optional modifier
 */
@Composable
fun MaChatBubbleUser(
    text: String,
    timestamp: Long,
    modifier: Modifier = Modifier,
) {
    val bubbleShape = RoundedCornerShape(18.dp)

    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = MaSpacing.base),
        horizontalArrangement = Arrangement.End,
    ) {
        Text(
            text = text,
            style = chatBodyStyle(),
            color = MaColors.textPrimary(),
            modifier =
                Modifier
                    .widthIn(max = 320.dp)
                    .clip(bubbleShape)
                    .background(MaColors.accent().copy(alpha = 0.2f))
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .semantics { stateDescription = "Sent at ${formatTimestamp(timestamp)}" },
        )
    }
}

/**
 * AI message bubble
 *
 * Styled with glassmorphic liquid glass aesthetic.
 * Left-aligned with optional inference stats display.
 *
 * @param text Message content (supports streaming updates)
 * @param timestamp Unix timestamp (milliseconds)
 * @param inferenceStats Optional stats string (e.g., "42 tok/s • 256 tokens • 6.1s")
 * @param isError Whether message is an error (shows red accent)
 * @param ragSources Optional RAG sources (Phase 3)
 * @param modifier Optional modifier
 */
@Composable
fun MaChatBubbleAI(
    text: String,
    timestamp: Long,
    inferenceStats: String? = null,
    isError: Boolean = false,
    ragSources: String? = null,
    onSpeak: (() -> Unit)? = null,
    /** Renders an artifact (e.g. ArtifactView) — null for plain text responses */
    artifactContent: (@Composable () -> Unit)? = null,
    /** Renders the ThinkingPill above the bubble — passed as slot from androidMain ChatScreen */
    thinkingPill: (@Composable () -> Unit)? = null,
    /** Renders the ToolCallPill below thinking, above bubble — shows tool execution results */
    toolCallsPill: (@Composable () -> Unit)? = null,
    isStreaming: Boolean = false,
    modifier: Modifier = Modifier,
) {
    // Flat text straight on the backdrop, as on the iPhone app. Only an error
    // gets a surface, so it cannot be mistaken for an answer.
    val bubbleShape = RoundedCornerShape(18.dp)
    val borderColor = MaColors.Error.copy(alpha = 0.3f)
    val bgColor = MaColors.ErrorBg

    Row(
        modifier =
            modifier
                .fillMaxWidth(),
        horizontalArrangement = Arrangement.Start,
    ) {
        Column(
            horizontalAlignment = Alignment.Start,
            modifier =
                Modifier
                    .widthIn(max = 760.dp)
                    .padding(horizontal = MaSpacing.base),
        ) {
            // ThinkingPill slot — passed from ChatScreen (androidMain) so no platform crossing
            thinkingPill?.invoke()

            // ToolCallPill slot — shows tool execution results
            toolCallsPill?.invoke()

            Column(
                modifier =
                    if (isError) {
                        Modifier
                            .clip(bubbleShape)
                            .background(bgColor)
                            .border(width = 1.dp, color = borderColor, shape = bubbleShape)
                    } else {
                        // No clip on flat text: a rounded clip with no padding eats the first and last letters.
                        Modifier
                    },
            ) {
                Box(
                    modifier =
                        if (isError) Modifier.padding(horizontal = 14.dp, vertical = 10.dp) else Modifier,
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(MaSpacing.sm),
                    ) {
                        // What the person sees, with reasoning and artifact markup taken
                        // out. Copy takes this same string, never the raw one.
                        // The tool's sources come off the end of the STORED text, before anything
                        // is hidden from it (so hiding a tag cannot assemble a footer), and never
                        // while the answer is still streaming: a finished answer has had any list
                        // the model typed cut from it, a streaming one has not yet.
                        val answer = if (isStreaming) WebGrounding.Answer(text, emptyList()) else WebGrounding.split(text)
                        val displayText = AnswerText.displayed(text)
                        val bodyText = AnswerText.displayed(answer.body)
                        // Live markdown even while streaming — the parser treats unclosed
                        // markers as literal and self-corrects as tokens arrive, and
                        // on-device decode makes per-token parse cost negligible (iOS
                        // renders live the same way).
                        if (bodyText.isNotEmpty() || artifactContent == null) {
                            MarkdownText(text = bodyText, isError = isError)
                        }
                        if (answer.sources.isNotEmpty()) WebSources(answer.sources)
                        artifactContent?.invoke()

                        // Under a finished answer: speak and copy, at a full 48 dp touch
                        // target each (the iPhone app's action row; share, keep and
                        // ratings are not on Android yet). `inferenceStats` and the
                        // timestamp stay on the model and off the chat (doctrine 7).
                        if (!isStreaming && !isError && displayText.isNotBlank()) {
                            // LocalClipboard (its replacement) takes a platform ClipEntry, which
                            // common code cannot build; plain text is all this needs.
                            @Suppress("DEPRECATION")
                            val clipboard = LocalClipboardManager.current
                            Row(horizontalArrangement = Arrangement.spacedBy(MaSpacing.xs)) {
                                if (onSpeak != null) {
                                    AnswerAction(Icons.AutoMirrored.Outlined.VolumeUp, "Read aloud", onSpeak)
                                }
                                AnswerAction(Icons.Outlined.ContentCopy, "Copy") {
                                    clipboard.setText(AnnotatedString(displayText))
                                }
                            }
                        }

                        // RAG status indicator with collapsible sources
                        if (ragSources != null) {
                            var isExpanded by remember { mutableStateOf(false) }
                            val factCount = ragSources.lines().count { it.isNotBlank() }

                            Column(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(top = MaSpacing.sm),
                            ) {
                                // RAG badge - clickable to expand sources
                                Row(
                                    modifier =
                                        Modifier
                                            .clip(RoundedCornerShape(MaRadius.sm))
                                            .background(MaColors.accent().copy(alpha = 0.15f))
                                            .clickable { isExpanded = !isExpanded }
                                            .padding(horizontal = MaSpacing.sm, vertical = MaSpacing.xs),
                                    horizontalArrangement = Arrangement.spacedBy(MaSpacing.xs),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "• $factCount ${if (factCount == 1) "fact" else "facts"}",
                                        style = MaTypography.labelSmall,
                                        color = MaColors.textSecondary(),
                                    )
                                    Text(
                                        text = if (isExpanded) "▲" else "▼",
                                        style = MaTypography.labelSmall,
                                        color = MaColors.textDisabled(),
                                    )
                                }

                                // Expandable sources list
                                AnimatedVisibility(
                                    visible = isExpanded,
                                    enter = expandVertically(),
                                    exit = shrinkVertically(),
                                ) {
                                    Text(
                                        text = ragSources,
                                        style = MaTypography.labelSmall,
                                        color = MaColors.textSecondary(),
                                        modifier =
                                            Modifier.padding(
                                                start = MaSpacing.sm,
                                                top = MaSpacing.xs,
                                                end = MaSpacing.sm,
                                            ),
                                    )
                                }
                            }
                        }
                    }
                }
            } // close inner Column (clip/background/border)
        } // close outer Column (widthIn)
    } // close Row
} // close MaChatBubbleAI

/** One quiet icon under an answer, with a 48 dp touch target (Android's floor; the iPhone's is 44). */
/**
 * How a tapped web source is opened. The chat screen provides it (a private
 * page viewer on Android); with none, sources are shown and not tappable.
 */
val LocalOpenWebSource = staticCompositionLocalOf<((String) -> Unit)?> { null }

/**
 * The pages a web search answer came from: one row each, named by its site,
 * opened only by a tap. They come from the search tool's results
 * ([WebGrounding.split]), never from text the model wrote.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.7. Before this the
 * addresses ran together as one line of text. Prior: Unknown (the rest of this file).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-04 (later) — "never from text the
 * model wrote" was not true on three routes an independent security read
 * found (tools off, while streaming, two headings). The list is now cut at
 * every answer exit and the rows are read from the stored text of a finished
 * answer only. It still rests on that cut: the sources are text, not a field.
 */
@Composable
private fun WebSources(sources: List<String>) {
    val open = LocalOpenWebSource.current
    Column {
        Text(text = "Web sources", style = MaTypography.labelSmall, color = MaColors.TextMuted)
        sources.forEach { url ->
            val site = WebGrounding.host(url).ifEmpty { url }
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .then(
                            if (open != null) {
                                Modifier.clickable(role = Role.Button, onClickLabel = "Open $site in a private page") { open(url) }
                            } else {
                                Modifier
                            },
                        ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text = site, style = MaTypography.bodyLarge, color = MaColors.TextPrimary)
            }
        }
    }
}

@Composable
private fun AnswerAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    Box(
        modifier =
            Modifier
                .size(48.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = MaColors.textSecondary(),
            modifier = Modifier.size(18.dp),
        )
    }
}

/**
 * Format Unix timestamp to "HH:MM" format
 *
 * @param timestamp Unix timestamp in milliseconds
 * @return Formatted time string (e.g., "14:32")
 */
@OptIn(ExperimentalTime::class)
private fun formatTimestamp(timestamp: Long): String {
    val instant = Instant.fromEpochMilliseconds(timestamp)
    val localDateTime = instant.toLocalDateTime(TimeZone.currentSystemDefault())

    val hour = localDateTime.hour.toString().padStart(2, '0')
    val minute = localDateTime.minute.toString().padStart(2, '0')

    return "$hour:$minute"
}

/**
 * Usage Examples:
 * ```kotlin
 * // User message
 * MaChatBubbleUser(
 *     text = "What's the weather like?",
 *     timestamp = Clock.System.now().toEpochMilliseconds()
 * )
 *
 * // AI message
 * MaChatBubbleAI(
 *     text = "Based on current conditions...",
 *     timestamp = Clock.System.now().toEpochMilliseconds(),
 *     inferenceStats = "42 tok/s • 128 tokens • 3.0s"
 * )
 *
 * // Error message
 * MaChatBubbleAI(
 *     text = "⚠️ Model initialization failed",
 *     timestamp = Clock.System.now().toEpochMilliseconds(),
 *     isError = true
 * )
 *
 * // Streaming (updates in real-time)
 * var streamingText by remember { mutableStateOf("The sky is") }
 * MaChatBubbleAI(
 *     text = streamingText,  // Updates: "The sky is" → "The sky is blue"
 *     timestamp = Clock.System.now().toEpochMilliseconds()
 * )
 * ```
 */

// ============================================================
// Previews
// ============================================================

@Preview
@Composable
private fun MaChatBubbleUserPreview() {
    MaTheme {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .background(MaColors.bgPrimary())
                    .padding(MaSpacing.base),
        ) {
            MaChatBubbleUser(
                text = PreviewFixtures.sampleShortText,
                timestamp = PreviewFixtures.sampleUserMessageTimestamp,
            )
        }
    }
}

@Preview
@Composable
private fun MaChatBubbleUserLongTextPreview() {
    MaTheme {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .background(MaColors.bgPrimary())
                    .padding(MaSpacing.base),
        ) {
            MaChatBubbleUser(
                text = PreviewFixtures.sampleLongText,
                timestamp = PreviewFixtures.sampleUserMessageTimestamp,
            )
        }
    }
}

@Preview
@Composable
private fun MaChatBubbleAIPreview() {
    MaTheme {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .background(MaColors.bgPrimary())
                    .padding(MaSpacing.base),
        ) {
            MaChatBubbleAI(
                text = "Hi there! How can I help you today?",
                timestamp = PreviewFixtures.sampleAiMessageTimestamp,
            )
        }
    }
}

@Preview
@Composable
private fun MaChatBubbleAIWithStatsPreview() {
    MaTheme {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .background(MaColors.bgPrimary())
                    .padding(MaSpacing.base),
        ) {
            MaChatBubbleAI(
                text = "Machine learning is a subset of artificial intelligence where systems learn and improve from experience without being explicitly programmed.",
                timestamp = PreviewFixtures.sampleAiMessageTimestamp,
                inferenceStats = PreviewFixtures.sampleInferenceStatsLong,
            )
        }
    }
}

@Preview
@Composable
private fun MaChatBubbleAIWithRagPreview() {
    MaTheme {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .background(MaColors.bgPrimary())
                    .padding(MaSpacing.base),
        ) {
            MaChatBubbleAI(
                text = "Based on the knowledge base, machine learning algorithms can be categorized into supervised, unsupervised, and reinforcement learning.",
                timestamp = PreviewFixtures.sampleAiMessageTimestamp,
                inferenceStats = PreviewFixtures.sampleInferenceStatsMedium,
                ragSources = PreviewFixtures.sampleRagSourceMultiple,
            )
        }
    }
}

@Preview
@Composable
private fun MaChatBubbleAIErrorPreview() {
    MaTheme {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .background(MaColors.bgPrimary())
                    .padding(MaSpacing.base),
        ) {
            MaChatBubbleAI(
                text = "⚠️ Model initialization failed. Please try again.",
                timestamp = PreviewFixtures.sampleAiMessageTimestamp,
                isError = true,
            )
        }
    }
}

@Preview
@Composable
private fun MaChatBubbleConversationPreview() {
    MaTheme {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .background(MaColors.bgPrimary())
                    .padding(MaSpacing.base),
            verticalArrangement = Arrangement.spacedBy(MaSpacing.base),
        ) {
            Text(
                "Sample Conversation:",
                style = MaTypography.labelSmall,
                color = MaColors.textSecondary(),
                modifier = Modifier.padding(bottom = MaSpacing.sm),
            )

            MaChatBubbleUser(
                text = "Hello! What is machine learning?",
                timestamp = PreviewFixtures.sampleUserMessageTimestamp,
            )

            MaChatBubbleAI(
                text = "Machine learning is a subset of artificial intelligence where systems learn and improve from experience without being explicitly programmed.",
                timestamp = PreviewFixtures.sampleAiMessageTimestamp,
                inferenceStats = PreviewFixtures.sampleInferenceStatsLong,
                ragSources = PreviewFixtures.sampleRagSourceSingle,
            )

            MaChatBubbleUser(
                text = "Tell me more!",
                timestamp = PreviewFixtures.sampleUserMessageTimestamp + 2000,
            )

            MaChatBubbleAI(
                text = "There are three main types: supervised learning (with labeled data), unsupervised learning (finding patterns), and reinforcement learning (reward-based).",
                timestamp = PreviewFixtures.sampleAiMessageTimestamp + 2000,
                inferenceStats = PreviewFixtures.sampleInferenceStatsLong,
            )
        }
    }
}

// ============================================================
// Type specimens: the same exchange in each candidate setting
// ============================================================
// Signed: Kev + claude-fable-5.2, 2026-12-05, for the specimens only. Prior: Unknown.
// Kev: "the default text, we need to look at the typography of the app". Each of these draws
// one of ChatTypography.candidates so the three can be put side by side for him to pick.
// Drawn on a device with:
//   am start -n app.m1k3/androidx.compose.ui.tooling.PreviewActivity \
//     --es composable app.m1k3.ai.assistant.design.components.MaChatBubbleKt.ChatTypeSpecimenTodayPreview

@Composable
private fun ChatTypeSpecimen(type: app.m1k3.ai.domain.chat.ChatTypography) {
    MaTheme {
        androidx.compose.runtime.CompositionLocalProvider(LocalChatTypography provides type) {
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .background(MaColors.bgPrimary())
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(vertical = MaSpacing.base),
                verticalArrangement = Arrangement.spacedBy(MaSpacing.base),
            ) {
                Text(
                    text =
                        "${type.name}: ${type.bodySizeSp.toInt()} on ${type.lineHeightSp.toInt()}, " +
                            "letters +${type.trackingSp}, paragraphs ${type.paragraphGapDp.toInt()}",
                    style = MaTypography.labelMedium,
                    color = MaColors.textSecondary(),
                    modifier = Modifier.padding(horizontal = MaSpacing.base),
                )
                MaChatBubbleUser(
                    text = "How do I make a proper cup of tea? My sister says I do it wrong.",
                    timestamp = PreviewFixtures.sampleUserMessageTimestamp,
                )
                MaChatBubbleAI(
                    text =
                        """
                        Your sister may have a point. The usual mistake is water that has gone off the boil.

                        ## The short version

                        1. Boil fresh water and pour it **straight away**.
                        2. Leave the bag alone for four minutes. No squeezing.
                        3. Milk goes in last, so you can see the colour.

                        Black tea wants water at a full boil; green tea is the one that likes it cooler, around 80 degrees. If it still tastes thin, the fix is more tea, not more time: a longer steep only makes it bitter.
                        """.trimIndent(),
                    timestamp = PreviewFixtures.sampleAiMessageTimestamp,
                )
                MaChatBubbleUser(
                    text = "And loose leaf?",
                    timestamp = PreviewFixtures.sampleUserMessageTimestamp + 2000,
                )
                MaChatBubbleAI(
                    text = "Same water, a teaspoon a cup and one for the pot. Give it five minutes and strain it.",
                    timestamp = PreviewFixtures.sampleAiMessageTimestamp + 2000,
                )
            }
        }
    }
}

@androidx.compose.ui.tooling.preview.Preview
@Composable
fun ChatTypeSpecimenTodayPreview() = ChatTypeSpecimen(app.m1k3.ai.domain.chat.ChatTypography.TODAY)

@androidx.compose.ui.tooling.preview.Preview
@Composable
fun ChatTypeSpecimenIPhonePreview() = ChatTypeSpecimen(app.m1k3.ai.domain.chat.ChatTypography.IPHONE)

@androidx.compose.ui.tooling.preview.Preview
@Composable
fun ChatTypeSpecimenRoomierPreview() = ChatTypeSpecimen(app.m1k3.ai.domain.chat.ChatTypography.ROOMIER)
