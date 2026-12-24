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
        assertEquals("And how about by train?", FollowUp.parse("  And how about by train?  \n", asked))
    }

    @Test
    fun `NONE in any case, with or without a full stop, is no follow-up`() {
        listOf("NONE", "none", "None.", " NONE \n").forEach { assertNull(FollowUp.parse(it, asked), it) }
    }

    @Test
    fun `only the first line counts - a brain that rambles on does not get its second line shown`() {
        assertEquals("And how about by train?", FollowUp.parse("And how about by train?\nOr maybe by bus.", asked))
    }

    @Test
    fun `a label, quotes, a bullet or the iOS trailer around it are taken off`() {
        assertEquals("And how about by train?", FollowUp.parse("Their next message: \"And how about by train?\"", asked))
        assertEquals("And how about by train?", FollowUp.parse("- And how about by train?", asked))
        assertEquals("And how about by train?", FollowUp.parse("FOLLOWUPS: [\"And how about by train?\"]", asked))
        assertEquals("And how about by train?", FollowUp.parse("“And how about by train?”", asked))
        assertEquals("And how about by train?", FollowUp.parse("**And how about by train?**", asked))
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
        val longest = ("abcdefghij ".repeat(12) + "q".repeat(18)) // 13 words, exactly the limit
        assertEquals(FollowUp.MAX_LENGTH, longest.length)
        assertEquals(longest, FollowUp.parse(longest, asked))
        assertNull(FollowUp.parse(longest + "z", asked))
        assertNull(FollowUp.parse("Hm", asked))
    }

    @Test
    fun `three words or fewer, or more than fourteen, is not a message worth a chip`() {
        assertNull(FollowUp.parse("Trains as well?", asked))
        assertEquals("What about the train from Heuston?", FollowUp.parse("What about the train from Heuston?", asked))
        assertNull(FollowUp.parse("Could you tell me every single thing about all the trains buses and ferries between them please", asked))
    }

    @Test
    fun `a line that is mostly the question again is not a follow-up`() {
        assertNull(FollowUp.parse("So how far is Cork from Dublin exactly?", asked))
    }

    @Test
    fun `a thinking block before the line is not read as the line`() {
        assertEquals("And how about by train?", FollowUp.parse("<think>they might ask about trains</think>\nAnd how about by train?", asked))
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

    @Test
    fun `a long question is shown to the brain in part, as a long answer is`() {
        val asked = "word ".repeat(2_000)
        val prompt = FollowUp.prompt(asked, "A short enough answer to that.")
        assertTrue(prompt.length < FollowUp.QUESTION_CHARS + 200, "${prompt.length} characters")
    }

    @Test
    fun `a suggestion with a web address in it is no chip`() {
        assertNull(FollowUp.parse("Open https://example.com and read it to me", "What is on today?"))
        assertNull(FollowUp.parse("Can you read www.example.com for me", "What is on today?"))
    }

    @Test
    fun `a thank you is no follow-up, whatever it thanks for, unless it goes on to ask`() {
        // "Thanks for the tips" was Big's own, on the emulator, 2026-12-24.
        listOf("Thanks for the tips", "Thank you for explaining that!", "Cheers, that was a help").forEach {
            assertNull(FollowUp.parse(it, "Give me three tips for a job interview"), it)
        }
        val asks = "Thanks, what should I wear to it?"
        assertEquals(asks, FollowUp.parse(asks, "Give me three tips for a job interview"))
    }
}
