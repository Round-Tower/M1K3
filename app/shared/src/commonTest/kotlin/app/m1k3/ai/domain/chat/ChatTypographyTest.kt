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
 */
class ChatTypographyTest {
    @Test
    fun `until Kev picks, chat text is set exactly as it was`() {
        val today = ChatTypography.default

        assertEquals(ChatTypography.TODAY, today)
        assertEquals(16f, today.bodySizeSp)
        assertEquals(24f, today.lineHeightSp)
        assertEquals(0.5f, today.trackingSp)
        assertEquals(8f, today.paragraphGapDp)
    }

    @Test
    fun `the candidates are three different settings with names to pick by`() {
        val candidates = ChatTypography.candidates

        assertEquals(3, candidates.size)
        assertEquals(3, candidates.toSet().size)
        assertEquals(3, candidates.map { it.name }.toSet().size)
        assertTrue(ChatTypography.TODAY in candidates, "today's setting is one of the three, to compare against")
    }

    @Test
    fun `no candidate sets lines tighter than today or text smaller`() {
        // Long answers on a phone: a candidate may loosen the lines, never crowd them.
        val today = ChatTypography.TODAY
        for (candidate in ChatTypography.candidates) {
            assertTrue(candidate.bodySizeSp >= today.bodySizeSp, candidate.name)
            assertTrue(candidate.lineHeightSp >= today.lineHeightSp, candidate.name)
            assertTrue(candidate.lineHeightSp / candidate.bodySizeSp >= 1.4f, candidate.name)
        }
    }
}
