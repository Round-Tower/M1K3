package app.m1k3.ai.domain.chat

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FollowUpTest {
    private val asked = "How far is Cork from Dublin?"

    // The suggestion, as the brain writes it

    @Test
    fun `a plain line is the follow-up, trimmed`() {
        assertEquals("And by train?", FollowUp.parse("  And by train?  \n", asked))
    }

    @Test
    fun `NONE in any case, with or without a full stop, is no follow-up`() {
        listOf("NONE", "none", "None.", " NONE \n").forEach { assertNull(FollowUp.parse(it, asked), it) }
    }

    @Test
    fun `only the first line counts - a brain that rambles on does not get its second line shown`() {
        assertEquals("And by train?", FollowUp.parse("And by train?\nOr maybe by bus.", asked))
    }

    @Test
    fun `a label, quotes, a bullet or the iOS trailer around it are taken off`() {
        assertEquals("And by train?", FollowUp.parse("Their next message: \"And by train?\"", asked))
        assertEquals("And by train?", FollowUp.parse("- And by train?", asked))
        assertEquals("And by train?", FollowUp.parse("FOLLOWUPS: [\"And by train?\"]", asked))
        assertEquals("And by train?", FollowUp.parse("“And by train?”", asked))
        assertEquals("And by train?", FollowUp.parse("**And by train?**", asked))
    }

    @Test
    fun `a question from M1K3 to the person is not something they would send`() {
        listOf(
            "Would you like to know the driving time?",
            "Do you want me to check the trains?",
            "Shall I look up the bus times?",
            "Want me to find a hotel?",
            "Is there anything else I can help with?",
            "Can I help with anything else?",
        ).forEach { assertNull(FollowUp.parse(it, asked), it) }
    }

    @Test
    fun `the question said back is not a follow-up`() {
        assertNull(FollowUp.parse("How far is Cork from Dublin?", asked))
        assertNull(FollowUp.parse("how far is cork from dublin", asked))
    }

    @Test
    fun `a filler line is not worth a chip`() {
        listOf("Tell me more", "Tell me more.", "Thanks!", "Thank you", "OK", "Okay.", "Cool", "Got it").forEach {
            assertNull(FollowUp.parse(it, asked), it)
        }
    }

    @Test
    fun `too long or too short is dropped, never cut mid-thought`() {
        assertNull(FollowUp.parse("a".repeat(FollowUp.MAX_LENGTH + 1), asked))
        assertNull(FollowUp.parse("Hm", asked))
        assertEquals("b".repeat(FollowUp.MAX_LENGTH), FollowUp.parse("b".repeat(FollowUp.MAX_LENGTH), asked))
    }

    @Test
    fun `a thinking block before the line is not read as the line`() {
        assertEquals("And by train?", FollowUp.parse("<think>they might ask about trains</think>\nAnd by train?", asked))
    }

    // When to ask at all

    @Test
    fun `an answer worth following up is asked about`() {
        assertTrue(FollowUp.wanted(asked, "It's about 260 kilometres, roughly three hours by car on the M8."))
    }

    @Test
    fun `small talk is not followed up`() {
        listOf("hi", "Hello!", "thanks", "Thank you so much", "ok", "cool", "good night", "bye").forEach {
            assertFalse(FollowUp.wanted(it, "You're welcome! Anything else on your mind tonight?"), it)
        }
    }

    @Test
    fun `a blank or very short answer is not followed up`() {
        assertFalse(FollowUp.wanted(asked, ""))
        assertFalse(FollowUp.wanted(asked, "Yes."))
        assertFalse(FollowUp.wanted("", "It's about 260 kilometres."))
    }

    // What the brain is given

    @Test
    fun `the prompt holds the question and the answer, and a long answer only in part`() {
        val long = "word ".repeat(2000)
        val prompt = FollowUp.prompt(asked, long)
        assertTrue(asked in prompt)
        assertTrue(prompt.length < FollowUp.ANSWER_CHARS + asked.length + 400, "${prompt.length}")
    }

    @Test
    fun `the instructions ask for the person's own words and allow NONE`() {
        assertTrue("NONE" in FollowUp.INSTRUCTIONS)
        assertTrue("their" in FollowUp.INSTRUCTIONS.lowercase())
    }
}
