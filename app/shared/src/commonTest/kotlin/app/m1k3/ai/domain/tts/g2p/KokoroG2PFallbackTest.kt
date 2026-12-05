package app.m1k3.ai.domain.tts.g2p

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Port of `KokoroG2PFallbackTests.swift`: the OOV fallback chain with synthetic
 * single-token entries (digit runs, units, spell-out, compound split, inflection).
 */
class KokoroG2PFallbackTest {
    private val dict: Map<String, IntArray> =
        mapOf(
            "aa" to intArrayOf(101),
            "bb" to intArrayOf(102),
            "fifteen" to intArrayOf(21, 22),
            "three" to intArrayOf(23),
            "point" to intArrayOf(24),
            "five" to intArrayOf(25),
            "twenty" to intArrayOf(26),
            "six" to intArrayOf(27),
            "percent" to intArrayOf(28),
            "celsius" to intArrayOf(29),
            "fahrenheit" to intArrayOf(30),
            "degree" to intArrayOf(31),
            "m" to intArrayOf(41),
            "k" to intArrayOf(42),
            "u" to intArrayOf(43),
            "s" to intArrayOf(44),
            "a" to intArrayOf(45),
            "one" to intArrayOf(46),
            "zero" to intArrayOf(47),
            // Compound-split fixtures.
            "grand" to intArrayOf(60, 61),
            "master" to intArrayOf(62, 63),
            "key" to intArrayOf(64),
            "board" to intArrayOf(65),
            // Inflection fixtures: bases whose FINAL token sets the allomorph.
            "play" to intArrayOf(70),
            "cat" to intArrayOf(80, 62),
            "kiss" to intArrayOf(81, 61),
            "want" to intArrayOf(82, 62),
            "walk" to intArrayOf(83, 53),
            "rain" to intArrayOf(84),
            "try" to intArrayOf(85),
        )

    private fun g2p() = KokoroG2P(dict)

    @Test
    fun `a digit run becomes its spoken number words joined by spaces`() {
        val result = g2p().annotatedTokens("15")
        assertEquals(listOf(21, 22), result.tokens)
        assertEquals(listOf(G2PWord(IntSpan(0, 2), IntSpan(0, 2))), result.words)
    }

    @Test
    fun `digit runs join the sentence with normal word spacing`() {
        assertEquals(listOf(101, 16, 21, 22, 16, 102), g2p().phonemeTokens("aa 15 bb"))
    }

    @Test
    fun `a decimal literal is one word, integer part then point then fraction digits`() {
        val result = g2p().annotatedTokens("3.5")
        assertEquals(listOf(23, 16, 24, 16, 25), result.tokens)
        assertEquals(listOf(G2PWord(IntSpan(0, 3), IntSpan(0, 5))), result.words)
    }

    @Test
    fun `a year reads as pairs`() {
        assertEquals(listOf(26, 16, 26, 16, 27), g2p().phonemeTokens("2026"))
    }

    @Test
    fun `percent rides the number as one word`() {
        val result = g2p().annotatedTokens("15%")
        assertEquals(listOf(21, 22, 16, 28), result.tokens)
        assertEquals(listOf(G2PWord(IntSpan(0, 3), IntSpan(0, 4))), result.words)
    }

    @Test
    fun `degree-celsius rides the number as one word`() {
        val result = g2p().annotatedTokens("15°C")
        assertEquals(listOf(21, 22, 16, 29), result.tokens)
        assertEquals(listOf(G2PWord(IntSpan(0, 4), IntSpan(0, 4))), result.words)
    }

    @Test
    fun `degree-fahrenheit and lone degree map to their words`() {
        assertEquals(listOf(21, 22, 16, 30), g2p().phonemeTokens("15°F"))
        assertEquals(listOf(21, 22, 16, 31), g2p().phonemeTokens("15°"))
    }

    @Test
    fun `mixed alphanumerics spell out per character as one word`() {
        val result = g2p().annotatedTokens("M1S5")
        assertEquals(listOf(41, 16, 46, 16, 44, 16, 25), result.tokens)
        assertEquals(listOf(G2PWord(IntSpan(0, 4), IntSpan(0, 7))), result.words)
    }

    @Test
    fun `short all-caps OOV acronyms spell out`() {
        assertEquals(listOf(43, 16, 44, 16, 45), g2p().phonemeTokens("USA"))
    }

    @Test
    fun `no-vowel OOV words spell out`() {
        assertEquals(listOf(41, 16, 42, 16, 44), g2p().phonemeTokens("mks"))
    }

    @Test
    fun `pronounceable OOV words are guessed by letter-to-sound, not skipped`() {
        val result = g2p().annotatedTokens("aa blorptastic bb")
        assertEquals(3, result.words.size)
        assertTrue(!result.words[1].tokenRange.isEmpty)
        assertEquals(101, result.tokens.first())
        assertEquals(102, result.tokens.last())
    }

    @Test
    fun `a word letter-to-sound refuses (non-ASCII) still skips silently`() {
        val result = g2p().annotatedTokens("aa Zoë bb")
        assertEquals(listOf(101, 16, 102), result.tokens)
        assertEquals(3, result.words.size)
        assertTrue(result.words[1].tokenRange.isEmpty)
    }

    @Test
    fun `a compound OOV word splits into its known sub-words and is spoken`() {
        val result = g2p().annotatedTokens("grandmaster")
        assertEquals(listOf(60, 61, 16, 62, 63), result.tokens)
        assertEquals(listOf(G2PWord(IntSpan(0, 11), IntSpan(0, 5))), result.words)
    }

    @Test
    fun `compound split is case-insensitive and rides a sentence cleanly`() {
        assertEquals(listOf(101, 16, 64, 16, 65, 16, 102), g2p().phonemeTokens("aa Keyboard bb"))
    }

    @Test
    fun `a partial segmentation never half-speaks, it falls through to a whole-word guess`() {
        val result = g2p().annotatedTokens("masterful")
        assertEquals(1, result.words.size)
        assertTrue(!result.words[0].tokenRange.isEmpty)
        assertEquals(IntSpan(0, result.tokens.size), result.words[0].tokenRange)
    }

    @Test
    fun `single-letter dict keys can't make a compound into letter-soup`() {
        assertEquals(listOf(156, 43, 61, 53), g2p().phonemeTokens("ask"))
    }

    @Test
    fun `plural s appends voiced z on a voiced stem`() {
        val result = g2p().annotatedTokens("plays")
        assertEquals(listOf(70, 68), result.tokens)
        assertEquals(listOf(G2PWord(IntSpan(0, 5), IntSpan(0, 2))), result.words)
    }

    @Test
    fun `plural s appends voiceless s on a voiceless stem`() {
        assertEquals(listOf(80, 62, 61), g2p().phonemeTokens("cats"))
    }

    @Test
    fun `plural es appends syllabic iz on a sibilant stem`() {
        assertEquals(listOf(81, 61, 102, 68), g2p().phonemeTokens("kisses"))
    }

    @Test
    fun `plural ies restores the y base`() {
        assertEquals(listOf(85, 68), g2p().phonemeTokens("tries"))
    }

    @Test
    fun `past ed appends syllabic id after t or d`() {
        assertEquals(listOf(82, 62, 102, 46), g2p().phonemeTokens("wanted"))
    }

    @Test
    fun `past ed appends voiceless t on a voiceless stem`() {
        assertEquals(listOf(83, 53, 62), g2p().phonemeTokens("walked"))
    }

    @Test
    fun `past ed appends voiced d on a voiced stem`() {
        assertEquals(listOf(84, 46), g2p().phonemeTokens("rained"))
    }

    @Test
    fun `a compound plural composes split and inflection`() {
        assertEquals(listOf(64, 16, 65, 68), g2p().phonemeTokens("keyboards"))
    }

    @Test
    fun `an OOV word ending in s with no resolvable base is guessed WHOLE`() {
        assertEquals(LetterToSound.tokens("blorps"), g2p().phonemeTokens("blorps"))
    }

    @Test
    fun `long all-caps words are not spelled out, they get a word guess`() {
        assertEquals(LetterToSound.tokens("amazing"), g2p().phonemeTokens("AMAZING"))
    }

    @Test
    fun `an expansion that would blow the cap is dropped whole on the word boundary`() {
        val capped = g2p().phonemeTokens("15 3.5")
        assertEquals(listOf(21, 22, 16, 23, 16, 24, 16, 25), capped)
        val many = "15 ".repeat(300)
        assertTrue(g2p().phonemeTokens(many).size <= KokoroG2P.MAX_TOKENS)
    }

    @Test
    fun `words after an expanded run keep exact text ranges`() {
        val result = g2p().annotatedTokens("15°C aa")
        assertEquals(2, result.words.size)
        assertEquals(IntSpan(5, 7), result.words[1].textRange)
    }
}
