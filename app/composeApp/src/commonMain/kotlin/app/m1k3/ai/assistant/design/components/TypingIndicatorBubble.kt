package app.m1k3.ai.assistant.design.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.m1k3.ai.assistant.design.tokens.MaTypography
import org.jetbrains.compose.ui.tooling.preview.Preview
import app.m1k3.ai.assistant.design.preview.PreviewFixtures
import app.m1k3.ai.assistant.design.theme.MaTheme
import app.m1k3.ai.assistant.design.tokens.MaColors
import app.m1k3.ai.assistant.design.tokens.MaRadius
import app.m1k3.ai.assistant.design.tokens.MaSpacing

/**
 * Typing indicator bubble showing animated dots while AI is generating a response.
 *
 * Displays three animated dots with sequential pulsing animation to indicate
 * that the AI is "typing" or generating a response.
 *
 * Design:
 * - Appears in chat as a left-aligned bubble (AI side)
 * - Three dots pulse sequentially with smooth animation
 * - Uses Ma design system colors and spacing
 * - Consistent with MaChatBubble visual style
 *
 * @param modifier Optional modifier for the bubble
 */
@Composable
fun TypingIndicatorBubble(
    modifier: Modifier = Modifier,
    /**
     * A few words beside the dots for a wait that is long on purpose ("Thinking it through…"),
     * shown once the wait has lasted [LABEL_AFTER_MS] so a quick answer does not flash it.
     * Kev + claude-opus-5.5, 2026-12-15: with "Think before answering" on, the first word took
     * ten seconds on the emulator and three dots were all there was to see.
     */
    label: String? = null,
) {
    var labelShown by androidx.compose.runtime.remember(label) { androidx.compose.runtime.mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(label) {
        if (label != null) {
            kotlinx.coroutines.delay(LABEL_AFTER_MS)
            labelShown = true
        }
    }

    // Create infinite animation for the dots
    val infiniteTransition = rememberInfiniteTransition()

    // Animate each dot with sequential delay
    val dot1Alpha by infiniteTransition.animateFloat(
        initialValue = 0.3f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        )
    )

    val dot2Alpha by infiniteTransition.animateFloat(
        initialValue = 0.3f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(600, delayMillis = 200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        )
    )

    val dot3Alpha by infiniteTransition.animateFloat(
        initialValue = 0.3f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(600, delayMillis = 400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        )
    )

    // AI message bubble (left-aligned)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = MaSpacing.md, end = MaSpacing.xxl),  // More padding on right (AI bubble left-aligned)
        contentAlignment = Alignment.CenterStart
    ) {
        // No box behind the dots: an answer has none, and the Life field shows through
        // (Kev, 2026-12-15: "the background of the loading pixels should be transparent").
        Surface(
            modifier = Modifier
                .wrapContentSize(),
            color = Color.Transparent,
        ) {
            Row(
                modifier = Modifier
                    .padding(horizontal = MaSpacing.lg, vertical = MaSpacing.md),
                horizontalArrangement = Arrangement.spacedBy(MaSpacing.sm),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Dot 1
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .alpha(dot1Alpha)
                        .background(
                            color = MaColors.textSecondary(),
                        )
                )

                // Dot 2
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .alpha(dot2Alpha)
                        .background(
                            color = MaColors.textSecondary(),
                        )
                )

                // Dot 3
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .alpha(dot3Alpha)
                        .background(
                            color = MaColors.textSecondary(),
                        )
                )

                if (label != null && labelShown) {
                    androidx.compose.material3.Text(
                        text = label,
                        style = MaTypography.bodySmall,
                        color = MaColors.textSecondary(),
                        modifier = Modifier.padding(start = MaSpacing.xs),
                    )
                }
            }
        }
    }
}

/** How long a wait lasts before its label shows. */
private const val LABEL_AFTER_MS = 1_500L

// ============================================================
// Previews
// ============================================================

@Preview
@Composable
private fun TypingIndicatorBubblePreview() {
    MaTheme {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaColors.bgPrimary())
                .padding(MaSpacing.base),
            verticalArrangement = Arrangement.spacedBy(MaSpacing.base)
        ) {
            TypingIndicatorBubble(
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Preview
@Composable
private fun TypingIndicatorBubbleInContextPreview() {
    MaTheme {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaColors.bgPrimary())
                .padding(MaSpacing.base),
            verticalArrangement = Arrangement.spacedBy(MaSpacing.base)
        ) {
            // User message
            MaChatBubbleUser(
                text = "Hello! Tell me about machine learning.",
                timestamp = PreviewFixtures.sampleUserMessageTimestamp,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(MaSpacing.sm))

            // AI typing indicator
            TypingIndicatorBubble(
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Preview
@Composable
private fun TypingIndicatorBubbleMultiplePreview() {
    MaTheme {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaColors.bgPrimary())
                .padding(MaSpacing.base),
            verticalArrangement = Arrangement.spacedBy(MaSpacing.lg)
        ) {
            // First conversation turn
            MaChatBubbleUser(
                text = "What is AI?",
                timestamp = PreviewFixtures.sampleUserMessageTimestamp,
                modifier = Modifier.fillMaxWidth()
            )

            TypingIndicatorBubble(
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(MaSpacing.sm))

            // Second conversation turn
            MaChatBubbleUser(
                text = "Tell me more about neural networks.",
                timestamp = PreviewFixtures.sampleUserMessageTimestamp + 2000,
                modifier = Modifier.fillMaxWidth()
            )

            TypingIndicatorBubble(
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
