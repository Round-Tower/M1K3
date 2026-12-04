package app.m1k3.ai.domain.tts.g2p

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Port of `KokoroG2PSpokenTests.swift` (#838 end to end against the shipped dictionary)
 * and `SpellOutLettersTests.swift`.
 */
class KokoroG2PSpokenTest {
    private val g2p get() = BundledDictionary.g2p

    private fun speaks(
        written: String,
        spoken: String,
    ) {
        val got = g2p.phonemeTokens(written)
        val want = g2p.phonemeTokens(spoken)
        assertTrue(want.isNotEmpty(), "the expected reading of '$spoken' is silent")
        assertEquals(want, got, "\"$written\" should speak as \"$spoken\"")
    }

    /** The caption words, as the substrings of the original text they cover. */
    private fun captionWords(text: String): List<String> =
        g2p.annotatedTokens(text).words.map { text.substring(it.textRange.start, it.textRange.endExclusive) }

    private fun contains(
        haystack: List<Int>,
        needle: List<Int>,
    ): Boolean {
        if (needle.isEmpty() || haystack.size < needle.size) return false
        return (0..haystack.size - needle.size).any { haystack.subList(it, it + needle.size) == needle }
    }

    @Test
    fun ordinals() {
        speaks("the 3rd time", "the third time")
        speaks("her 21st birthday", "her twenty first birthday")
        assertEquals(listOf("the", "3rd", "time"), captionWords("the 3rd time"))
    }

    @Test
    fun `a minus sign is spoken, a hyphen inside a word is not a minus`() {
        speaks("It was -5 outside", "It was minus five outside")
        speaks("It was −5 outside", "It was minus five outside")
        speaks("(-12)", "(minus twelve)")
        speaks("-5°C", "minus five celsius")
        speaks("10−3", "ten minus three")
        assertEquals(listOf("It", "was", "-5", "outside"), captionWords("It was -5 outside"))
    }

    @Test
    fun currency() {
        speaks("It costs £5.", "It costs five pounds.")
        speaks("$20 each", "twenty dollars each")
        speaks("€3.50", "three euros fifty")
        speaks("only $0.99", "only ninety nine cents")
        speaks("£5 million", "five million pounds")
        assertEquals(listOf("It", "costs", "£5"), captionWords("It costs £5."))
        assertEquals(2, captionWords("£5 million").size)
    }

    @Test
    fun `times and verse references`() {
        speaks("at 10:30", "at ten thirty")
        speaks("at 10:05", "at ten oh five")
        speaks("at 10:00", "at ten o'clock")
        speaks("John 3:16", "John three sixteen")
        assertEquals(listOf("at", "10:30"), captionWords("at 10:30"))
        // A colon after a word is still a pause.
        speaks("Note: 5", "Note: five")
    }

    @Test
    fun `counts versus years`() {
        speaks("1500 people", "one thousand five hundred people")
        speaks("2048 tokens", "two thousand and forty eight tokens")
        speaks("In 1984 the", "In nineteen eighty four the")
        speaks("It was 1984.", "It was nineteen eighty four.")
    }

    @Test
    fun `ranges say to, a date chain stays as it was`() {
        speaks("1990–2000", "nineteen ninety to two thousand")
        speaks("1990 – 2000", "nineteen ninety to two thousand")
        speaks("pages 4-7", "pages four to seven")
        assertEquals(listOf("pages", "4", "-", "7"), captionWords("pages 4-7"))
        // An ISO date is a dash chain, not a range: it reads as it did before.
        speaks("2026-11-15", "twenty twenty six eleven fifteen")
        val date = g2p.phonemeTokens("2026-11-15")
        val to = g2p.phonemeTokens("to")
        assertTrue(date.isNotEmpty())
        assertFalse(contains(date, to), "a date chain must not say 'to'")
    }

    @Test
    fun fractions() {
        speaks("1/2 a cup", "a half a cup")
        speaks("3/4 done", "three quarters done")
        assertEquals(listOf("3/4", "done"), captionWords("3/4 done"))
    }

    @Test
    fun `long digit strings are grouped with pauses`() {
        speaks("1234567890123", "one two three, four five six, seven eight nine, zero one two, three")
        assertEquals(listOf("1234567890123"), captionWords("1234567890123"))
    }

    @Test
    fun `Roman numerals after a cue`() {
        speaks("Henry VIII", "Henry the eighth")
        speaks("Psalm XXIII", "Psalm twenty three")
        speaks("Book IV", "Book four")
        speaks("Elements I.47", "Elements book one, proposition forty seven")
        assertEquals(listOf("Elements", "I.47"), captionWords("Elements I.47"))
        // The pronoun is untouched, even after a cue word: no Roman reading anywhere.
        for (text in listOf("Then I went", "the book I read", "Thanks John I will", "Chapter I begins")) {
            assertFalse(G2PSource.ROMAN in g2p.annotatedTokens(text).sources, "$text read a numeral")
        }
        speaks("Henry I.", "Henry the first.")
    }

    @Test
    fun versions() {
        speaks("v1.2.3", "version one point two point three")
        speaks("update to 1.2.3", "update to one point two point three")
        assertEquals(listOf("v1.2.3"), captionWords("v1.2.3"))
        // A decimal stays a decimal.
        speaks("2.5", "two point five")
    }

    @Test
    fun `review fold money, times, ratings, dates, names and counts in ordinary speech`() {
        speaks("a $1 billion deal", "a one billion dollars deal")
        speaks("£1 million", "one million pounds")
        speaks("£2.50 million", "two point five zero million pounds")
        speaks("at 10:30am", "at ten thirty aye em")
        speaks("rated 4.5/5", "rated four point five out of five")
        speaks("a perfect 10/10", "a perfect ten out of ten")
        speaks("The context is 2048.", "The context is two thousand and forty eight.")
        speaks("1500 MB", "one thousand five hundred MB")
        speaks("It was 1984.", "It was nineteen eighty four.")
        for (text in listOf("Malcolm X", "Charles V. Smith", "Section X")) {
            assertFalse(G2PSource.ROMAN in g2p.annotatedTokens(text).sources, "$text read a numeral")
        }
        // A dotted date is not a version: no "point" spoken.
        val point = g2p.phonemeTokens("point")
        assertFalse(contains(g2p.phonemeTokens("15.11.2026"), point))
        // Phone numbers, product names and hyphenated words never say "to".
        val to = g2p.phonemeTokens("to")
        for (text in listOf("(555) 123-4567", "1-800-FLOWERS", "x86-64", "COVID-19", "well-known")) {
            assertFalse(contains(g2p.phonemeTokens(text), to), "$text said 'to'")
        }
        speaks("COVID-19", "COVID nineteen")
    }

    @Test
    fun `every rule keeps the karaoke contract, word ranges tile the written words`() {
        val text = "On 3rd May, -5 at 10:30 cost £5 for 1500 people, pages 4-7, 3/4 of Henry VIII v1.2.3."
        assertEquals(
            listOf(
                "On",
                "3rd",
                "May",
                "-5",
                "at",
                "10:30",
                "cost",
                "£5",
                "for",
                "1500",
                "people",
                "pages",
                "4",
                "-",
                "7",
                "3/4",
                "of",
                "Henry",
                "VIII",
                "v1.2.3",
            ),
            captionWords(text),
        )
        for (word in g2p.annotatedTokens(text).words) {
            assertTrue(!word.tokenRange.isEmpty, "a word went silent")
        }
    }

    // MARK: SpellOutLettersTests

    private fun spelledSeparators(text: String) = g2p.phonemeTokens(text).count { it == KokoroG2P.SPACE }

    /** Letters that add NOTHING to a spelled-out run, the silent-drop bug. */
    private fun silentLetters(alphabet: String): String {
        val digitOnly = g2p.phonemeTokens("1").size
        return alphabet.filter { g2p.phonemeTokens("1$it").size <= digitOnly }
    }

    @Test
    fun `every letter of the alphabet survives spell-out`() {
        val missing = silentLetters("abcdefghijklmnopqrstuvwxyz")
        assertTrue(missing.isEmpty(), "letters that produce NO phonemes: $missing")
    }

    @Test
    fun `uppercase spells out identically`() {
        val missing = silentLetters("ABCDEFGHIJKLMNOPQRSTUVWXYZ")
        assertTrue(missing.isEmpty(), "uppercase letters producing NO phonemes: $missing")
    }

    @Test
    fun `W is two words, double you, never a bare double`() {
        assertEquals(2, spelledSeparators("1w"))
    }

    @Test
    fun `the name is a NAME now, M1K3 speaks as Mike`() {
        assertEquals(g2p.phonemeTokens("mike"), g2p.phonemeTokens("M1K3"))
    }

    @Test
    fun `the introduction's spelled name speaks all four characters and isn't Mike`() {
        // Mac `SpokenName.spelled`; written as words so the house lexicon can't turn them into Mike.
        val spelled = "em one kay three"
        val words = spelled.split(" ")
        assertEquals(4, words.size)
        for (word in words) {
            assertTrue(g2p.phonemeTokens(word).isNotEmpty(), "silent word in the spelled name: $word")
        }
        assertEquals(3, spelledSeparators(spelled))
        assertTrue(g2p.phonemeTokens(spelled) != g2p.phonemeTokens("mike"))
    }

    @Test
    fun `mixed alphanumerics that are NOT the name still spell out in full`() {
        assertEquals(3, spelledSeparators("B2X9"))
    }

    @Test
    fun `an all-caps acronym keeps every letter, MCP used to be silence`() {
        val tokens = g2p.phonemeTokens("MCP")
        assertTrue(tokens.isNotEmpty(), "MCP produced no audio at all")
        assertEquals(2, tokens.count { it == KokoroG2P.SPACE })
    }
}
