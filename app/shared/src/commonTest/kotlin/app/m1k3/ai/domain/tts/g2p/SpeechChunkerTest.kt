package app.m1k3.ai.domain.tts.g2p

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Port of `SpeechChunkerTests.swift`. Ranges are UTF-16 offsets that tile the input
 * losslessly; the token counter is injected and the tests count letters.
 */
class SpeechChunkerTest {
    /** One "token" per letter: deterministic and dictionary-free. */
    private val letterCount: (String) -> Int = { text -> text.count { it.isLetter() } }

    private fun chunks(
        text: String,
        max: Int,
    ): List<IntSpan> = SpeechChunker.chunkRanges(text, letterCount, max)

    private fun substrings(
        text: String,
        ranges: List<IntSpan>,
    ): List<String> = ranges.map { text.substring(it.start, it.endExclusive) }

    @Test
    fun `a short text is a single chunk covering the whole string`() {
        val text = "One two. Three four."
        assertEquals(listOf(IntSpan(0, text.length)), chunks(text, 100))
    }

    @Test
    fun `sentences pack greedily up to the budget`() {
        val text = "One two. Three four. Five six."
        assertEquals(listOf("One two. Three four. ", "Five six."), substrings(text, chunks(text, 16)))
    }

    @Test
    fun `ranges tile the text losslessly, concatenation reproduces the input`() {
        val text = "One two. Three four. Five six. Seven eight nine ten!"
        for (max in listOf(8, 12, 20, 100)) {
            assertEquals(text, substrings(text, chunks(text, max)).joinToString(""), "max=$max")
        }
    }

    @Test
    fun `every chunk respects the budget, measured on the joined substring`() {
        val text = "Alpha beta gamma. Delta epsilon, zeta eta theta, iota kappa. Lambda mu!"
        for (max in listOf(10, 15, 25)) {
            for (piece in substrings(text, chunks(text, max))) {
                assertTrue(letterCount(piece) <= max, "piece '$piece' max=$max")
            }
        }
    }

    @Test
    fun `an oversized sentence splits at commas before word boundaries`() {
        val text = "aaa bbb, ccc ddd, eee fff."
        assertEquals(listOf("aaa bbb, ccc ddd, ", "eee fff."), substrings(text, chunks(text, 14)))
    }

    @Test
    fun `a wall of words with no punctuation still splits at word boundaries`() {
        val text = List(11) { "aa" }.joinToString(" ")
        val ranges = chunks(text, 9)
        assertTrue(ranges.size > 1)
        val pieces = substrings(text, ranges)
        assertEquals(text, pieces.joinToString(""))
        for (piece in pieces) {
            assertTrue(letterCount(piece) <= 9, "piece '$piece'")
            // No piece splits mid-word.
            assertTrue(piece.trim().split(" ").all { it == "aa" }, "piece '$piece'")
        }
    }

    @Test
    fun `offsets are UTF-16, emoji-laden text still tiles losslessly`() {
        val text = "Great 🎉 news today. More 🚀 to come. The end."
        val pieces = substrings(text, chunks(text, 12))
        assertEquals(text, pieces.joinToString(""))
        assertTrue(pieces.size > 1)
    }

    @Test
    fun `empty and whitespace-only inputs produce no chunks`() {
        assertTrue(chunks("", 10).isEmpty())
        assertTrue(chunks("   ", 10).isEmpty())
    }

    @Test
    fun `a chunk boundary never lands inside a surrogate pair or a combining sequence`() {
        // 40 words, each ending in a decomposed e-acute; a tiny budget forces many splits.
        val text = List(40) { "café" }.joinToString(" ")
        val pieces = substrings(text, chunks(text, 8))
        assertEquals(text, pieces.joinToString(""))
        for (piece in pieces) {
            assertTrue(!piece.first().isLowSurrogate())
            assertTrue(piece.first() != '́', "piece starts mid-cluster: '$piece'")
        }
    }
}
