package app.m1k3.ai.assistant.design

import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.m1k3.ai.assistant.design.tokens.MaSpacing
import app.m1k3.ai.assistant.design.tokens.MaTypography
import app.m1k3.ai.assistant.design.tokens.chatBodyStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import app.m1k3.ai.assistant.design.components.appendBionic
import app.m1k3.ai.assistant.design.tokens.MaFontFamilyDyslexia
import app.m1k3.ai.assistant.design.tokens.replyBodyStyle
import app.m1k3.ai.domain.chat.ChatTypography
import app.m1k3.ai.domain.chat.ReadingMode
import kotlin.test.Test
import kotlin.test.assertEquals

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-05
 * Prior: none (new file).
 * Context: the review of the type table said its test pinned hand-copied numbers, not the claim.
 * The claim is that chat text is drawn exactly as before until Kev picks a setting.
 * Confidence: 0.9.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-05 (later) — Kev picked parity with the iPhone, so the
 * default no longer equals `bodyLarge`: the first test pins what it draws. The rest pin the four
 * reading modes he asked for in the same message ("our Default Serif font, dyslexia, bionic
 * reader"). These were written with the code, not before it.
 */
class ChatTypeStyleTest {
    @Test
    fun `chat text is bodyLarge with the iPhone's size, line and letter spacing`() {
        val default = chatBodyStyle()

        assertEquals(17.sp, default.fontSize)
        assertEquals(24.sp, default.lineHeight)
        assertEquals(0.sp, default.letterSpacing)
        assertEquals(MaTypography.bodyLarge.fontFamily, default.fontFamily)
        assertEquals(MaTypography.bodyLarge.fontWeight, default.fontWeight)
        assertEquals(MaSpacing.sm, ChatTypography.default.paragraphGapDp.dp)
    }

    @Test
    fun `Default and Bionic answers are drawn exactly as the person's own text`() {
        assertEquals(chatBodyStyle(), replyBodyStyle(ReadingMode.STANDARD))
        assertEquals(chatBodyStyle(), replyBodyStyle(ReadingMode.BIONIC))
    }

    @Test
    fun `Serif changes the face and nothing else`() {
        val serif = replyBodyStyle(ReadingMode.SERIF)

        assertEquals(FontFamily.Serif, serif.fontFamily)
        assertEquals(chatBodyStyle().copy(fontFamily = FontFamily.Serif), serif)
    }

    @Test
    fun `Dyslexia-friendly is OpenDyslexic, smaller, with looser lines and letters`() {
        val dyslexia = replyBodyStyle(ReadingMode.DYSLEXIA)

        assertEquals(MaFontFamilyDyslexia, dyslexia.fontFamily)
        assertEquals(15.sp, dyslexia.fontSize)
        assertEquals(33.sp, dyslexia.lineHeight)
        assertEquals(0.5.sp, dyslexia.letterSpacing)
    }

    @Test
    fun `bionic text keeps every character and bolds only word starts`() {
        val text = buildAnnotatedString { appendBionic("hello world!") }

        assertEquals("hello world!", text.text)
        val bold = text.spanStyles.filter { it.item.fontWeight == FontWeight.Bold }.map { it.start to it.end }
        assertEquals(listOf(0 to 2, 6 to 8), bold)
    }
}
