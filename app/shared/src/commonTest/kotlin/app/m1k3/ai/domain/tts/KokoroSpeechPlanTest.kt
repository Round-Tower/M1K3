package app.m1k3.ai.domain.tts

import app.m1k3.ai.domain.tts.g2p.KokoroG2P
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class KokoroSpeechPlanTest {
    /** No dictionary: every word is spelled out by the letter-to-sound rules, which is enough to count tokens. */
    private val g2p = KokoroG2P(emptyMap())

    @Test
    fun `nothing to say is no utterances`() {
        assertTrue(KokoroSpeechPlan.utterances("", g2p).isEmpty())
        assertTrue(KokoroSpeechPlan.utterances("  \n ", g2p).isEmpty())
    }

    @Test
    fun `an utterance is wrapped in the pad token and picks its style row by length`() {
        val one = KokoroSpeechPlan.utterances("Hello there.", g2p).single()

        assertEquals(0, one.inputIds.first())
        assertEquals(0, one.inputIds.last())
        assertEquals(g2p.phonemeTokens("Hello there."), one.inputIds.drop(1).dropLast(1))
        assertEquals(one.inputIds.size - 2, one.styleRow)
        assertEquals("Hello there.", one.text)
    }

    @Test
    fun `a long answer is spoken in pieces that end at sentence ends`() {
        val text = "The first sentence is here. The second one follows it! Does the third ask something? The fourth ends it."
        val pieces = KokoroSpeechPlan.utterances(text, g2p, chunkTokens = 30)

        assertTrue(pieces.size >= 3, "pieces: ${pieces.map { it.text }}")
        assertEquals(text, pieces.joinToString("") { it.text })
        assertTrue(pieces.dropLast(1).all { it.text.trimEnd().last() in ".!?" }, "pieces: ${pieces.map { it.text }}")
    }

    @Test
    fun `no piece is longer than the model reads`() {
        val text = List(400) { "hello there old friend" }.joinToString(" ")
        val pieces = KokoroSpeechPlan.utterances(text, g2p)

        assertTrue(pieces.size > 1)
        assertTrue(pieces.all { it.inputIds.size <= KokoroG2P.MAX_TOKENS + 2 })
        assertTrue(pieces.all { it.styleRow in 0..509 })
    }

    @Test
    fun `a piece with nothing sayable in it is skipped`() {
        val pieces = KokoroSpeechPlan.utterances("Yes. 😀😀 No.", g2p, chunkTokens = 6)

        assertTrue(pieces.isNotEmpty())
        assertTrue(pieces.all { it.inputIds.size > 2 })
    }

    @Test
    fun `a budget above the model's limit is brought down to it`() {
        val text = List(400) { "hello there old friend" }.joinToString(" ")
        val pieces = KokoroSpeechPlan.utterances(text, g2p, chunkTokens = 9_999)

        assertTrue(pieces.all { it.inputIds.size <= KokoroG2P.MAX_TOKENS + 2 })
    }
}
