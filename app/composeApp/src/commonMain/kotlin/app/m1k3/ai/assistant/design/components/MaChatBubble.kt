package app.m1k3.ai.assistant.design.components

import app.m1k3.ai.assistant.design.feedback.clickableFelt
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import app.m1k3.ai.domain.chat.markdown.MarkdownParser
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
import app.m1k3.ai.domain.chat.TurnNotes
import app.m1k3.ai.domain.chat.artifact.ArtifactOpenPolicy
import app.m1k3.ai.domain.chat.artifact.CodeArtifact
import app.m1k3.ai.domain.chat.artifact.CodeBlockDetector
import app.m1k3.ai.domain.tools.web.WebGrounding
import app.m1k3.ai.assistant.design.tokens.MaRadius
import app.m1k3.ai.assistant.design.tokens.MaSpacing
import app.m1k3.ai.assistant.design.tokens.MaTypography
import app.m1k3.ai.assistant.design.tokens.LocalReadingMode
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
    // A link in the person's own message is theirs: always tappable (LinkOpenPolicy). The words stay as typed.
    val open = LocalOpenWebSource.current
    val linkColor = MaColors.accent()
    val typed =
        remember(text, open != null, linkColor) {
            if (open == null) {
                AnnotatedString(text)
            } else {
                buildAnnotatedString {
                    append(text)
                    for (span in MarkdownParser().linksIn(text)) {
                        addLink(
                            LinkAnnotation.Clickable(
                                tag = span.url,
                                styles = TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)),
                                linkInteractionListener = { open(span.url) },
                            ),
                            span.start,
                            span.end,
                        )
                    }
                }
            }
        }

    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(horizontal = MaSpacing.base),
        horizontalArrangement = Arrangement.End,
    ) {
        Text(
            text = typed,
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
    /** A link in this answer may be tapped: its turn held nothing from outside ([app.m1k3.ai.domain.chat.LinkOpenPolicy]). */
    linksTappable: Boolean = false,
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
                        val answer = remember(text, isStreaming) { if (isStreaming) WebGrounding.Answer(text, emptyList()) else WebGrounding.split(text) }
                        val displayText = remember(text) { AnswerText.displayed(text) }
                        // A page the answer carries outside a code block (an <artifact> tag, hidden from the words
                        // above) is a compact card that opens the page sheet. Found from the text each time, so
                        // every path, and a chat reloaded from History, shows it; none while streaming or on an error.
                        val pages =
                            if (isStreaming || isError) emptyList() else remember(text) { ArtifactOpenPolicy.pageCards(AnswerText.withoutReasoning(text)) }
                        // An answer that IS a document is drawn as its card: the page's markup comes out of the words
                        // (prose before and after stays), or the chat showed a wall of raw tags beside the card.
                        val bodyText =
                            remember(answer, pages) {
                                val words = AnswerText.displayed(answer.body)
                                if (pages.any { it.origin == CodeArtifact.Origin.Document }) CodeBlockDetector.withoutDocument(words) else words
                            }
                        // Live markdown even while streaming — the parser treats unclosed
                        // markers as literal and self-corrects as tokens arrive, and
                        // on-device decode makes per-token parse cost negligible (iOS
                        // renders live the same way).
                        if (bodyText.isNotEmpty() || pages.isEmpty()) {
                            MarkdownText(text = bodyText, isError = isError, linksTappable = linksTappable)
                        }
                        if (answer.sources.isNotEmpty()) WebSources(answer.sources)
                        pages.forEach { PageCard(it) }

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

                        // Which of the person's documents this answer read: their titles, never
                        // their ids, and never a count of "facts" (TurnNotes, 2026-12-07).
                        TurnNotes.shown(ragSources)?.let { line ->
                            Row(
                                modifier = Modifier.padding(top = MaSpacing.xs),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(MaSpacing.sm),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Description,
                                    contentDescription = null,
                                    tint = MaColors.TextMuted,
                                    modifier = Modifier.size(16.dp),
                                )
                                Text(text = line, style = MaTypography.labelMedium, color = MaColors.textSecondary())
                            }
                        }
                    }
                }
            } // close inner Column (clip/background/border)
        } // close outer Column (widthIn)
    } // close Row
} // close MaChatBubbleAI

/**
 * A page in an answer, as a compact card ("Page", Open) that opens the page sheet: no WebView is made inside the
 * scrolling chat list. With no sheet to open it into ([LocalOpenArtifact] is null) it is not tappable.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-16. Prior: none (new function; a fixed 320 dp WebView sat here before).
 * Confidence: 0.7 (read in code, not yet on a device).
 */
@Composable
private fun PageCard(page: CodeArtifact) {
    val open = LocalOpenArtifact.current
    val shape = RoundedCornerShape(MaRadius.sm)
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .border(1.dp, MaColors.BorderSubtle, shape)
                .then(
                    if (open != null) Modifier.clickableFelt(role = Role.Button, onClickLabel = "Open ${page.displayTitle}") { open(page) } else Modifier,
                )
                .padding(horizontal = MaSpacing.md, vertical = MaSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MaSpacing.sm),
    ) {
        Icon(imageVector = Icons.Outlined.Description, contentDescription = null, tint = MaColors.TextSecondary, modifier = Modifier.size(20.dp))
        Text(
            text = page.displayTitle,
            style = MaTypography.labelLarge,
            color = MaColors.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (open != null) Text(text = "Open", style = MaTypography.labelLarge, color = MaColors.accent())
    }
}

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
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 — drawn as chips that wrap (Kev, with a screenshot
 * from his Pixel: "sources and tool turns need UI updates in line with our recent changes"):
 * three sites had been three full-width rows of bare text. Where they come from, and that a tap
 * is the only thing that opens one, are unchanged. Confidence 0.7 (read on the emulator).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WebSources(sources: List<String>) {
    val open = LocalOpenWebSource.current
    Column(verticalArrangement = Arrangement.spacedBy(MaSpacing.xs)) {
        Text(text = "Sources", style = MaTypography.labelMedium, color = MaColors.TextMuted, modifier = Modifier.semantics { heading() })
        // Chips that wrap: three sites took three full rows of bare text. Each keeps a 48 dp
        // target (Android's floor) around a smaller pill.
        FlowRow(horizontalArrangement = Arrangement.spacedBy(MaSpacing.sm)) {
            sources.forEach { url ->
                val site = WebGrounding.host(url).ifEmpty { url }
                Box(
                    modifier =
                        Modifier
                            .heightIn(min = 48.dp)
                            .then(
                                if (open != null) {
                                    Modifier
                                        .clip(RoundedCornerShape(50))
                                        .clickableFelt(role = Role.Button, onClickLabel = "Open $site in a private page") { open(url) }
                                } else {
                                    Modifier
                                },
                            ),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        modifier =
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .border(1.dp, MaColors.BorderSubtle, RoundedCornerShape(50))
                                .padding(horizontal = MaSpacing.md, vertical = MaSpacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(MaSpacing.xs),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Language,
                            contentDescription = null,
                            tint = MaColors.TextSecondary,
                            modifier = Modifier.size(16.dp),
                        )
                        // One line: a long site name is cut with an ellipsis, not wrapped inside its pill.
                        Text(text = site, style = MaTypography.labelLarge, color = MaColors.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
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
                .clickableFelt(role = Role.Button, onClick = onClick),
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
// Reading-mode specimens: the same exchange in each mode
// ============================================================
// Signed: Kev + claude-fable-5.2, 2026-12-05, for the specimens only. Prior: Unknown.
// First these drew three candidate type settings for Kev to pick from (he picked the iPhone's).
// Now each draws one ReadingMode, so the four can be seen without a brain loaded:
//   am start -n app.m1k3/androidx.compose.ui.tooling.PreviewActivity \
//     --es composable app.m1k3.ai.assistant.design.components.MaChatBubbleKt.ReadingSpecimenBionicPreview

@Composable
private fun ReadingSpecimen(mode: app.m1k3.ai.domain.chat.ReadingMode) {
    MaTheme {
        androidx.compose.runtime.CompositionLocalProvider(LocalReadingMode provides mode) {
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
                    text = "${mode.displayName}: ${mode.detail}",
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

                        Black tea wants water at a full boil; green tea likes it cooler, around 80 degrees. Try `4 min` first.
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
fun ReadingSpecimenDefaultPreview() = ReadingSpecimen(app.m1k3.ai.domain.chat.ReadingMode.STANDARD)

@androidx.compose.ui.tooling.preview.Preview
@Composable
fun ReadingSpecimenSerifPreview() = ReadingSpecimen(app.m1k3.ai.domain.chat.ReadingMode.SERIF)

@androidx.compose.ui.tooling.preview.Preview
@Composable
fun ReadingSpecimenDyslexiaPreview() = ReadingSpecimen(app.m1k3.ai.domain.chat.ReadingMode.DYSLEXIA)

@androidx.compose.ui.tooling.preview.Preview
@Composable
fun ReadingSpecimenBionicPreview() = ReadingSpecimen(app.m1k3.ai.domain.chat.ReadingMode.BIONIC)
