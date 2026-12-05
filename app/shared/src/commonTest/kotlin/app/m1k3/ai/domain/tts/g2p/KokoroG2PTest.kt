package app.m1k3.ai.domain.tts.g2p

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Port of `KokoroG2PTests.swift` and `KokoroG2PAnnotatedTests.swift`: the pure ASSEMBLY
 * logic with an injected mini-dictionary. Token values for hello/world/don't are the
 * real oracle sequences, so the headline case asserts the exact model input.
 */
class KokoroG2PTest {
    private val dict: Map<String, IntArray> =
        mapOf(
            "hello" to intArrayOf(50, 83, 54, 156, 83, 135),
            "world" to intArrayOf(65, 156, 87, 158, 54, 46),
            "don't" to intArrayOf(46, 156, 83, 135, 56, 62),
            "aa" to intArrayOf(101),
            "bb" to intArrayOf(102),
        )

    private fun g2p() = KokoroG2P(dict)

    private val manyHellos = List(200) { "hello" }.joinToString(" ")

    @Test
    fun `Hello world reproduces the exact oracle token sequence unwrapped and wrapped`() {
        val mapper = g2p()
        assertEquals(
            listOf(50, 83, 54, 156, 83, 135, 16, 65, 156, 87, 158, 54, 46, 4),
            mapper.phonemeTokens("Hello world."),
        )
        assertEquals(
            listOf(0, 50, 83, 54, 156, 83, 135, 16, 65, 156, 87, 158, 54, 46, 4, 0),
            mapper.modelTokens("Hello world."),
        )
    }

    @Test
    fun `words are separated by the space token, punctuation attaches with no leading space`() {
        assertEquals(listOf(101, 16, 102), g2p().phonemeTokens("aa bb"))
        assertEquals(listOf(101, 3, 16, 102, 5), g2p().phonemeTokens("aa, bb!"))
    }

    @Test
    fun `OOV words are skipped without leaving a double space`() {
        assertEquals(listOf(101, 16, 102), g2p().phonemeTokens("aa zzzqx bb"))
        assertEquals(listOf(101), g2p().phonemeTokens("zzzqx aa"))
    }

    @Test
    fun `contractions are looked up with their apostrophe intact`() {
        assertEquals(listOf(46, 156, 83, 135, 56, 62), g2p().phonemeTokens("don't"))
    }

    @Test
    fun `surrounding quotes and apostrophes are trimmed for lookup`() {
        assertEquals(listOf(50, 83, 54, 156, 83, 135), g2p().phonemeTokens("'hello'"))
    }

    @Test
    fun `leading punctuation and whitespace produce no leading space token`() {
        assertEquals(listOf(101), g2p().phonemeTokens("  aa"))
        assertEquals(listOf(3, 16, 101), g2p().phonemeTokens(", aa"))
    }

    @Test
    fun `empty and whitespace-only input yields just the pad wrap`() {
        assertEquals(emptyList(), g2p().phonemeTokens(""))
        assertEquals(listOf(0, 0), g2p().modelTokens("   "))
    }

    @Test
    fun `token count is capped at the model max 510, breaking on a word boundary`() {
        val toks = g2p().phonemeTokens(manyHellos)
        assertTrue(toks.size <= KokoroG2P.MAX_TOKENS)
        assertEquals(135, toks.last())
    }

    @Test
    fun `tokens match the un-annotated assembly exactly`() {
        val result = g2p().annotatedTokens("Hello world.")
        assertEquals(listOf(50, 83, 54, 156, 83, 135, 16, 65, 156, 87, 158, 54, 46, 4), result.tokens)
    }

    @Test
    fun `word text ranges index the ORIGINAL string, case preserved`() {
        val result = g2p().annotatedTokens("Hello world.")
        assertEquals(2, result.words.size)
        assertEquals(IntSpan(0, 5), result.words[0].textRange)
        assertEquals(IntSpan(6, 11), result.words[1].textRange)
    }

    @Test
    fun `token ranges cover each word's own phonemes, space and punctuation excluded`() {
        val result = g2p().annotatedTokens("Hello world.")
        assertEquals(IntSpan(0, 6), result.words[0].tokenRange)
        assertEquals(IntSpan(7, 13), result.words[1].tokenRange)
    }

    @Test
    fun `OOV words keep their text range with an empty token range`() {
        val result = g2p().annotatedTokens("aa zzzqx bb")
        assertEquals(listOf(101, 16, 102), result.tokens)
        assertEquals(3, result.words.size)
        assertEquals(IntSpan(0, 2), result.words[0].textRange)
        assertEquals(IntSpan(0, 1), result.words[0].tokenRange)
        assertEquals(IntSpan(3, 8), result.words[1].textRange)
        assertTrue(result.words[1].tokenRange.isEmpty)
        assertEquals(IntSpan(9, 11), result.words[2].textRange)
        assertEquals(IntSpan(2, 3), result.words[2].tokenRange)
    }

    @Test
    fun `punctuation lands in tokens but never in the word list`() {
        val result = g2p().annotatedTokens("aa, bb!")
        assertEquals(listOf(101, 3, 16, 102, 5), result.tokens)
        assertEquals(2, result.words.size)
        assertEquals(IntSpan(0, 1), result.words[0].tokenRange)
        assertEquals(IntSpan(3, 4), result.words[1].tokenRange)
    }

    @Test
    fun `quote-wrapped words, the run includes the trailing apostrophe and lookup still hits`() {
        val result = g2p().annotatedTokens("'hello'")
        assertEquals(listOf(50, 83, 54, 156, 83, 135), result.tokens)
        assertEquals(1, result.words.size)
        // The leading ' is skipped (unknown char); the trailing ' joins the word run.
        assertEquals(IntSpan(1, 7), result.words[0].textRange)
        assertEquals(IntSpan(0, 6), result.words[0].tokenRange)
    }

    @Test
    fun `annotated assembly is uncapped, chunking owns the 510 limit`() {
        val result = g2p().annotatedTokens(manyHellos)
        assertEquals(200 * 6 + 199, result.tokens.size)
        assertEquals(200, result.words.size)
    }

    @Test
    fun `offsets are UTF-16, an emoji counts as two units`() {
        val text = "🎉 aa"
        val result = g2p().annotatedTokens(text)
        assertEquals(1, result.words.size)
        assertEquals(IntSpan(3, 5), result.words[0].textRange)
        assertEquals("aa", text.substring(3, 5))
    }

    @Test
    fun `the capped wrapper agrees with the annotated tokens up to the cap`() {
        val capped = g2p().phonemeTokens(manyHellos)
        val full = g2p().annotatedTokens(manyHellos).tokens
        assertTrue(capped.size <= KokoroG2P.MAX_TOKENS)
        assertEquals(capped, full.take(capped.size))
    }

    @Test
    fun `an empty dictionary leaves every word silent, and silent is counted`() {
        assertEquals(listOf(G2PSource.SILENT), KokoroG2P(emptyMap()).annotatedTokens("zzzz").sources)
    }

    @Test
    fun `the pad and space constants are the model's`() {
        assertEquals(0, KokoroG2P.PAD)
        assertEquals(16, KokoroG2P.SPACE)
        assertEquals(510, KokoroG2P.MAX_TOKENS)
    }

    @Test
    fun `a decomposed accent keeps its letter, one word with exact UTF-16 range`() {
        val d = mapOf("café" to intArrayOf(7), "bb" to intArrayOf(102))
        val result = KokoroG2P(d).annotatedTokens("café bb")
        assertEquals(listOf(7, 16, 102), result.tokens)
        assertEquals(IntSpan(0, 5), result.words[0].textRange)
        assertEquals(IntSpan(6, 8), result.words[1].textRange)
    }

    @Test
    fun `a CRLF pair is whitespace and costs two UTF-16 units`() {
        val result = g2p().annotatedTokens("aa\r\nbb")
        assertEquals(listOf(101, 16, 102), result.tokens)
        assertEquals(IntSpan(4, 6), result.words[1].textRange)
    }
}
