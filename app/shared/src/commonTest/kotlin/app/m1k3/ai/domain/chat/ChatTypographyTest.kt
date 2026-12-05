package app.m1k3.ai.domain.chat

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-05
 * Prior: none (new file).
 * Context: Kev, 2026-12-05: "the default text, we need to look at the typography of the app".
 * The table exists so three settings can be drawn side by side for him to pick from. These pin
 * that nothing changes until he does.
 * Confidence: 0.85.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-05 (later) — Kev saw the three side by side: "all look
 * good. I think in parity with the iPhone on text". The default is the iPhone's setting now, and
 * the first test pins that instead of "nothing changes".
 */
class ChatTypographyTest {
    @Test
    fun `chat text is set as the iPhone sets it`() {
        val picked = ChatTypography.default

        assertEquals(ChatTypography.IPHONE, picked)
        assertEquals(17f, picked.bodySizeSp)
        assertEquals(24f, picked.lineHeightSp)
        assertEquals(0f, picked.trackingSp)
        assertEquals(8f, picked.paragraphGapDp)
    }

    @Test
    fun `no setting crowds its lines`() {
        // Long answers on a phone: a line is at least 1.4 times the text's size.
        for (type in listOf(ChatTypography.IPHONE, ChatTypography.DYSLEXIA)) {
            assertTrue(type.lineHeightSp / type.bodySizeSp >= 1.4f, type.name)
        }
    }
}
