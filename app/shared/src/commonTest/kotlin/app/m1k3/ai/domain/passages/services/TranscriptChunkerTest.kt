package app.m1k3.ai.domain.passages.services

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Signed: Kev + claude-opus-5-6, 2026-12-31. Prior: none (new file). Confidence 0.9. */
class TranscriptChunkerTest {
    private val chunker = TranscriptChunker()

    private fun sentence(
        about: String,
        words: Int,
    ) = List(words) { "$about$it" }.joinToString(" ") + "."

    @Test
    fun `sentences stay whole and ride together while there is room`() {
        val text = listOf(sentence("milk", 10), sentence("bed", 20), sentence("car", 15), sentence("cake", 5)).joinToString(" ")
        val passages = chunker.chunk("s", text)
        assertEquals(listOf(30, 20), passages.map { it.tokenCount })
        assertTrue(passages[1].content.startsWith("car0"))
        assertEquals(listOf("s_passage_0", "s_passage_1"), passages.map { it.id })
        assertTrue(passages.all { it.totalPassagesInSource == 2 })
    }

    @Test
    fun `no word is lost or moved, however it was said`() {
        for (text in listOf("Yes.", "no full stops " + List(130) { "w$it" }.joinToString(" "), sentence("long", 95) + " Bye.", "One.\n\nTwo?   Three!")) {
            val passages = chunker.chunk("s", text)
            assertEquals(text.split(Regex("\\s+")), passages.flatMap { it.content.split(" ") })
            assertTrue(passages.all { it.tokenCount in 1..TranscriptChunker.MAX_WORDS })
            assertFalse(TranscriptChunker.coarse(text.split(Regex("\\s+")).size, passages.size))
        }
        assertEquals(emptyList(), chunker.chunk("s", "  "))
    }

    @Test
    fun `a transcript cut the old way is known by its size`() {
        assertTrue(TranscriptChunker.coarse(words = 185, passages = 1))
        assertFalse(TranscriptChunker.coarse(words = 12, passages = 1))
    }
}
