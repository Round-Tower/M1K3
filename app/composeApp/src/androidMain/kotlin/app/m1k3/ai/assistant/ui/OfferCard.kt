package app.m1k3.ai.assistant.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.m1k3.ai.assistant.design.components.pixelStyle
import app.m1k3.ai.assistant.design.feedback.feel
import app.m1k3.ai.assistant.design.tokens.MaColors
import app.m1k3.ai.assistant.design.tokens.MaRadius
import app.m1k3.ai.assistant.design.tokens.MaSpacing
import app.m1k3.ai.assistant.design.tokens.MaTypography
import app.m1k3.ai.domain.sound.Touch

/*
 * One of M1K3's offers, as a card in M1K3's own dress: the title in the pixel font (a short
 * string M1K3 wrote, which is what that font is for), a hairline border on near-black, and the
 * two answers in the house text buttons. Both offers on an empty chat wear it: to be the
 * phone's home, and to be its assistant.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-07
 * Prior: none (new file; the card's layout was HomeNudgeCard's, in stock Material colours).
 * Context: Kev, 2026-12-07, on the assistant offer's first cut: "amazing but the styling needs
 * to be more onbrand".
 * Confidence: 0.6. It follows the design doctrine's rule for the pixel font and the tokens the
 * home's sheets use; whether it reads as M1K3 is Kev's eye.
 */

/** Near-black, and solid: the card sits over the chat's face, which must not show through the words. */
internal val OfferSurface = Color(0xFF0D0D0D)

@Composable
internal fun OfferCard(
    visible: Boolean,
    title: String,
    detail: String,
    no: String,
    yes: String,
    onNo: () -> Unit,
    onYes: () -> Unit,
    tag: String,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + expandVertically(),
        exit = fadeOut() + shrinkVertically(),
        modifier = modifier,
    ) {
        val shape = RoundedCornerShape(MaRadius.lg)
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(OfferSurface)
                    .border(1.dp, MaColors.BorderMedium, shape)
                    .padding(start = MaSpacing.lg, end = MaSpacing.sm, top = MaSpacing.base, bottom = 4.dp)
                    .testTag(tag),
        ) {
            Text(
                title,
                style = pixelStyle(15.sp, color = MaColors.Ink, letterSpacing = 0.5.sp),
                modifier = Modifier.semantics { heading() },
            )
            Text(
                detail,
                style = MaTypography.bodyMedium,
                color = MaColors.textSecondary(),
                modifier = Modifier.padding(top = 6.dp, end = MaSpacing.base),
            )
            // The card is still on screen while it fades out: a second tap then is not a second answer.
            val live by rememberUpdatedState(visible)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = feel(Touch.TAP) { if (live) onNo() }) { Text(no, color = MaColors.textMuted()) }
                TextButton(onClick = feel(Touch.PICK) { if (live) onYes() }) { Text(yes, color = MaColors.accent(), fontWeight = FontWeight.SemiBold) }
            }
        }
    }
}
