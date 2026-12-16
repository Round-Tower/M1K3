package app.m1k3.ai.domain.chat

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-opus-5.5, 2026-12-15. Prior: none (new file).
 * Context: Kev: "chat output style - so the model can speak more fluently to the user". The pick
 * rides the question, as a voice turn's does, and never the 60-word persona: one sentence there
 * changed every answer (docs/evals/2026-12-15-memory-turn, run B). Confidence: 0.8.
 */
class AnswerStyleTest {
    @Test
    fun `balanced asks the question as it was asked`() {
        assertEquals("Why is the sky blue?", AnswerStyle.BALANCED.ask("Why is the sky blue?"))
        assertNull(AnswerStyle.BALANCED.cap(null))
        assertEquals(900, AnswerStyle.BALANCED.cap(900))
    }

    @Test
    fun `short and detailed say so under the question, never in it`() {
        for (style in listOf(AnswerStyle.SHORT, AnswerStyle.DETAILED)) {
            val asked = style.ask("Why is the sky blue?")
            assertTrue(asked.startsWith("Why is the sky blue?\n\n("), asked)
            assertTrue(asked.endsWith(")"), asked)
        }
    }

    @Test
    fun `short is held to a short answer and the others are not`() {
        assertEquals(AnswerStyle.SHORT_MAX_TOKENS, AnswerStyle.SHORT.cap(null))
        assertEquals(AnswerStyle.SHORT_MAX_TOKENS, AnswerStyle.SHORT.cap(2048))
        assertEquals(64, AnswerStyle.SHORT.cap(64))
        assertNull(AnswerStyle.DETAILED.cap(null))
    }

    @Test
    fun `the saved pick is read back, and anything else is balanced`() {
        for (style in AnswerStyle.entries) assertEquals(style, AnswerStyle.fromKey(style.key))
        assertEquals(AnswerStyle.BALANCED, AnswerStyle.fromKey(null))
        assertEquals(AnswerStyle.BALANCED, AnswerStyle.fromKey("verbose"))
        assertEquals(AnswerStyle.entries.size, AnswerStyle.entries.map { it.key }.toSet().size)
    }

    // An eval run sets the length each question is asked at, so the person's own pick neither
    // skews a run nor is changed by one.
    @Test
    fun `a run's own length wins over the saved pick, and nothing is saved`() {
        try {
            AnswerStyle.override = AnswerStyle.DETAILED
            assertEquals(AnswerStyle.DETAILED, AnswerStyle.picked("short"))
            AnswerStyle.override = null
            assertEquals(AnswerStyle.SHORT, AnswerStyle.picked("short"))
            assertEquals(AnswerStyle.BALANCED, AnswerStyle.picked(null))
        } finally {
            AnswerStyle.override = null
        }
    }

    // Read in the first length run: "hey" under Detailed came back "Give me a topic and an
    // example, and we can break it down". A few words with no question mark are a greeting or a remark, not a question
    // to size; Short's cap still holds them.
    @Test
    fun `a message of a few words is asked as it is`() {
        for (style in AnswerStyle.entries) {
            assertEquals("hey", style.ask("hey"))
            assertEquals("Ugh, long day.", style.ask("Ugh, long day."))
        }
        assertTrue(AnswerStyle.DETAILED.ask("Why is the sky blue?").contains("("))
        // A short follow-up is still a question.
        assertTrue(AnswerStyle.DETAILED.ask("And at sunset?").contains("("))
    }
}
