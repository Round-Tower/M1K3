package app.m1k3.ai.assistant.design

import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.m1k3.ai.assistant.design.tokens.MaSpacing
import app.m1k3.ai.assistant.design.tokens.MaTypography
import app.m1k3.ai.assistant.design.tokens.chatBodyStyle
import app.m1k3.ai.domain.chat.ChatTypography
import kotlin.test.Test
import kotlin.test.assertEquals

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-05
 * Prior: none (new file).
 * Context: the review of the type table said its test pinned hand-copied numbers, not the claim.
 * The claim is that chat text is drawn exactly as before until Kev picks a setting.
 * Confidence: 0.9.
 */
class ChatTypeStyleTest {
    @Test
    fun `the default setting draws the style chat text had before the table`() {
        assertEquals(MaTypography.bodyLarge, chatBodyStyle(ChatTypography.default))
        assertEquals(MaSpacing.sm, ChatTypography.default.paragraphGapDp.dp)
    }

    @Test
    fun `a setting changes size, line height and letter spacing and nothing else`() {
        val roomier = chatBodyStyle(ChatTypography.ROOMIER)

        assertEquals(16.sp, roomier.fontSize)
        assertEquals(26.sp, roomier.lineHeight)
        assertEquals(0.2.sp, roomier.letterSpacing)
        assertEquals(MaTypography.bodyLarge.fontFamily, roomier.fontFamily)
        assertEquals(MaTypography.bodyLarge.fontWeight, roomier.fontWeight)
    }
}
