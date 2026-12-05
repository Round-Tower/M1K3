package app.m1k3.ai.domain.tts.g2p

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Port of `SpokenNumbersTests.swift`, minus `vocabularyResolves` (it needs the real
 * dictionary, so it lives in `SpokenNumbersVocabularyTest` under jvmTest).
 */
class SpokenNumbersTest {
    @Test
    fun `ordinals 1st 2nd 3rd 21st 112th 1000th`() {
        assertEquals(listOf("first"), SpokenNumbers.ordinal("1st"))
        assertEquals(listOf("second"), SpokenNumbers.ordinal("2nd"))
        assertEquals(listOf("third"), SpokenNumbers.ordinal("3rd"))
        assertEquals(listOf("fourth"), SpokenNumbers.ordinal("4TH"))
        assertEquals(listOf("twelfth"), SpokenNumbers.ordinal("12th"))
        assertEquals(listOf("twenty", "first"), SpokenNumbers.ordinal("21st"))
        assertEquals(listOf("fortieth"), SpokenNumbers.ordinal("40th"))
        assertEquals(listOf("one", "hundred", "and", "twelfth"), SpokenNumbers.ordinal("112th"))
        assertEquals(listOf("one", "thousandth"), SpokenNumbers.ordinal("1000th"))
        // Not ordinals: a bare suffix, a wrong-looking shape, letters before digits.
        assertNull(SpokenNumbers.ordinal("th"))
        assertNull(SpokenNumbers.ordinal("3x"))
        assertNull(SpokenNumbers.ordinal("a3rd"))
    }

    @Test
    fun `a year-shaped ordinal is a count`() {
        assertEquals(listOf("one", "thousand", "five", "hundredth"), SpokenNumbers.ordinal("1500th"))
    }

    @Test
    fun `currency pounds dollars euros pence cents`() {
        fun all(
            symbol: Char,
            literal: String,
        ) = SpokenNumbers.currency(symbol, literal)?.all
        assertEquals(listOf("five", "pounds"), all('£', "5"))
        assertEquals(listOf("one", "pound"), all('£', "1"))
        assertEquals(listOf("twenty", "dollars"), all('$', "20"))
        assertEquals(listOf("three", "euros", "fifty"), all('€', "3.50"))
        assertEquals(listOf("two", "dollars", "ninety", "nine"), all('$', "2.99"))
        assertEquals(listOf("ninety", "nine", "cents"), all('$', "0.99"))
        assertEquals(listOf("fifty", "pence"), all('£', "0.50"))
        assertEquals(listOf("one", "penny"), all('£', "0.01"))
        assertEquals(listOf("one", "cent"), all('€', "0.01"))
        assertEquals(listOf("five", "pounds"), all('£', "5.00"))
        assertEquals(listOf("one", "point", "five", "pounds"), all('£', "1.5"))
        assertEquals(listOf("one", "thousand", "pounds"), all('£', "1,000"))
        // An amount is never a year: $2048 is a count.
        assertEquals(listOf("two", "thousand", "and", "forty", "eight", "dollars"), all('$', "2048"))
        assertNull(all('£', "abc"))
        assertNull(all('¤', "5"))
    }

    @Test
    fun `currency before a scale word defers its unit`() {
        val five = assertNotNull(SpokenNumbers.currency('£', "5"))
        assertEquals(listOf("five"), five.amount)
        assertEquals(listOf("pounds"), five.unit)
        assertTrue(SpokenNumbers.isScaleWord("million"))
        assertFalse(SpokenNumbers.isScaleWord("bn"))
    }

    @Test
    fun `clock and reference colons`() {
        assertEquals(listOf("ten", "thirty"), SpokenNumbers.colon("10:30"))
        assertEquals(listOf("ten", "oh", "five"), SpokenNumbers.colon("10:05"))
        assertEquals(listOf("ten", "o'clock"), SpokenNumbers.colon("10:00"))
        assertEquals(listOf("three", "sixteen"), SpokenNumbers.colon("3:16"))
        assertEquals(listOf("three", "five"), SpokenNumbers.colon("3:5"))
        // A big left side is not a clock: no o'clock.
        assertEquals(listOf("one", "hundred", "zero"), SpokenNumbers.colon("100:00"))
        assertNull(SpokenNumbers.colon("10:30:15"))
        assertNull(SpokenNumbers.colon("10:"))
    }

    @Test
    fun `fractions`() {
        assertEquals(listOf("a", "half"), SpokenNumbers.fraction("1/2"))
        assertEquals(listOf("three", "out", "of", "two"), SpokenNumbers.fraction("3/2"))
        assertEquals(listOf("a", "quarter"), SpokenNumbers.fraction("1/4"))
        assertEquals(listOf("three", "quarters"), SpokenNumbers.fraction("3/4"))
        assertEquals(listOf("two", "thirds"), SpokenNumbers.fraction("2/3"))
        assertEquals(listOf("a", "fifth"), SpokenNumbers.fraction("1/5"))
        assertEquals(listOf("a", "seventh"), SpokenNumbers.fraction("1/7"))
        // "sevenths" is not in the dictionary, so a plural seventh says "over".
        assertEquals(listOf("three", "over", "seven"), SpokenNumbers.fraction("3/7"))
        assertEquals(listOf("nine", "out", "of", "ten"), SpokenNumbers.fraction("9/10"))
        assertEquals(listOf("five", "over", "sixteen"), SpokenNumbers.fraction("5/16"))
        assertEquals(listOf("twenty", "four", "seven"), SpokenNumbers.fraction("24/7"))
        assertEquals(listOf("one", "over", "zero"), SpokenNumbers.fraction("1/0"))
        assertNull(SpokenNumbers.fraction("1/2/3"))
    }

    @Test
    fun `ranges say to`() {
        assertEquals("to", SpokenNumbers.rangeWord)
    }

    @Test
    fun `versions`() {
        assertEquals(listOf("version", "one", "point", "two", "point", "three"), SpokenNumbers.version("v1.2.3"))
        assertEquals(listOf("one", "point", "two", "point", "three"), SpokenNumbers.version("1.2.3"))
        assertEquals(listOf("version", "two"), SpokenNumbers.version("v2"))
        assertEquals(listOf("version", "two", "point", "one"), SpokenNumbers.version("v2.1"))
        assertEquals(listOf("one", "point", "two", "point", "ten"), SpokenNumbers.version("1.2.10"))
        // A plain decimal is a number, not a version; an uppercase V is not "version".
        assertNull(SpokenNumbers.version("2.5"))
        assertNull(SpokenNumbers.version("V8"))
        assertNull(SpokenNumbers.version("v"))
        assertNull(SpokenNumbers.version("v1..2"))
    }

    @Test
    fun `Roman numeral values canonical forms only`() {
        assertEquals(1, SpokenNumbers.romanValue("I"))
        assertEquals(4, SpokenNumbers.romanValue("IV"))
        assertEquals(8, SpokenNumbers.romanValue("VIII"))
        assertEquals(23, SpokenNumbers.romanValue("XXIII"))
        assertEquals(14, SpokenNumbers.romanValue("XIV"))
        assertEquals(1984, SpokenNumbers.romanValue("MCMLXXXIV"))
        assertNull(SpokenNumbers.romanValue("IIII"))
        assertNull(SpokenNumbers.romanValue("IIV"))
        assertNull(SpokenNumbers.romanValue("VX"))
        assertNull(SpokenNumbers.romanValue("iv"))
        assertNull(SpokenNumbers.romanValue(""))
    }

    @Test
    fun `Roman numerals read only after a cue word`() {
        assertEquals(listOf("the", "eighth"), SpokenNumbers.roman("VIII", previous = "Henry"))
        assertEquals(listOf("the", "second"), SpokenNumbers.roman("II", previous = "Elizabeth"))
        assertEquals(listOf("the", "first"), SpokenNumbers.roman("I", previous = "Mary"))
        assertEquals(listOf("twenty", "three"), SpokenNumbers.roman("XXIII", previous = "Psalm"))
        assertEquals(listOf("four"), SpokenNumbers.roman("IV", previous = "Book"))
        assertEquals(listOf("two"), SpokenNumbers.roman("II", previous = "War"))
        assertEquals(listOf("fifty", "seven"), SpokenNumbers.roman("LVII", previous = "Bowl"))
        assertEquals(listOf("book", "one"), SpokenNumbers.roman("I", previous = "Elements"))
        // No cue, no reading: the pronoun, acronyms and vitamins stay as they are.
        assertNull(SpokenNumbers.roman("I", previous = "Then"))
        assertNull(SpokenNumbers.roman("I", previous = null))
        assertNull(SpokenNumbers.roman("CD", previous = "the"))
        assertNull(SpokenNumbers.roman("D", previous = "Vitamin"))
        // A lone C, D, L or M after a cardinal cue is a label, not a number: "Appendix C".
        assertNull(SpokenNumbers.roman("C", previous = "Appendix"))
        assertNull(SpokenNumbers.roman("D", previous = "Part"))
        assertEquals(listOf("five"), SpokenNumbers.roman("V", previous = "Part"))
        // Lowercase is never a numeral.
        assertNull(SpokenNumbers.roman("iv", previous = "Book"))
    }

    @Test
    fun `a lone I stays the pronoun unless a capitalised cue leads and no lowercase word follows`() {
        assertNull(SpokenNumbers.roman("I", previous = "book", next = "read"))
        assertNull(SpokenNumbers.roman("I", previous = "John", next = "will"))
        assertNull(SpokenNumbers.roman("I", previous = "Henry", next = "was"))
        assertEquals(listOf("the", "first"), SpokenNumbers.roman("I", previous = "Henry", next = null))
        assertEquals(listOf("one"), SpokenNumbers.roman("I", previous = "Part", next = "Introduction"))
        // Longer numerals are never the pronoun.
        assertEquals(listOf("four"), SpokenNumbers.roman("IV", previous = "book", next = "says"))
    }

    @Test
    fun `Euclid references`() {
        assertEquals(
            listOf("book", "one", ",", "proposition", "forty", "seven"),
            SpokenNumbers.euclid(book = "I", proposition = "47"),
        )
        assertNull(SpokenNumbers.euclid(book = "IIII", proposition = "47"))
    }

    @Test
    fun `a year reading needs a year's context, without one only a plausible year reads as one`() {
        // Counts: a lowercase content word or an all-caps unit follows, or it is past any near year.
        assertFalse(SpokenNumbers.readsAsYear(1500, previous = null, next = "people"))
        assertFalse(SpokenNumbers.readsAsYear(2048, previous = "about", next = "tokens"))
        assertFalse(SpokenNumbers.readsAsYear(1500, previous = null, next = "MB"))
        assertFalse(SpokenNumbers.readsAsYear(1600, previous = null, next = "MHz"))
        assertFalse(SpokenNumbers.readsAsYear(2048, previous = "is", next = null))
        assertFalse(SpokenNumbers.readsAsYear(2048, previous = null, next = "is"))
        // Years: an era follows, a year cue or preposition leads, or a plausible year stands alone.
        assertTrue(SpokenNumbers.readsAsYear(1984, previous = "in", next = null))
        assertTrue(SpokenNumbers.readsAsYear(1984, previous = null, next = "the"))
        assertTrue(SpokenNumbers.readsAsYear(1984, previous = "was", next = null))
        assertTrue(SpokenNumbers.readsAsYear(2099, previous = null, next = "BC"))
        assertTrue(SpokenNumbers.readsAsYear(2048, previous = "in", next = null))
        assertTrue(SpokenNumbers.readsAsYear(1990, previous = "March", next = "saw"))
        assertTrue(SpokenNumbers.readsAsYear(1066, previous = null, next = "William"))
    }

    @Test
    fun `review fold money before a scale word is plural and keeps its decimals`() {
        assertEquals(listOf("one", "pounds"), SpokenNumbers.currency('£', "1", scaled = true)?.all)
        assertEquals(
            listOf("two", "point", "five", "zero", "dollars"),
            SpokenNumbers.currency('$', "2.50", scaled = true)?.all,
        )
        assertEquals(emptyList(), SpokenNumbers.currency('$', "2.50", scaled = true)?.tail)
    }

    @Test
    fun `review fold scores and ratings read out of, a fraction of one reads a or an`() {
        assertEquals(listOf("ten", "out", "of", "ten"), SpokenNumbers.fraction("10/10"))
        assertEquals(listOf("five", "out", "of", "five"), SpokenNumbers.fraction("5/5"))
        assertEquals(listOf("two", "out", "of", "two"), SpokenNumbers.fraction("2/2"))
        assertEquals(listOf("seven", "out", "of", "ten"), SpokenNumbers.fraction("7/10"))
        assertEquals(listOf("four", "out", "of", "five"), SpokenNumbers.fraction("4/5"))
        assertEquals(listOf("four", "point", "five", "out", "of", "five"), SpokenNumbers.fraction("4.5/5"))
        assertEquals(listOf("an", "eighth"), SpokenNumbers.fraction("1/8"))
        assertEquals(listOf("a", "tenth"), SpokenNumbers.fraction("1/10"))
        assertEquals(listOf("three", "eighths"), SpokenNumbers.fraction("3/8"))
        assertEquals(listOf("two", "thirds"), SpokenNumbers.fraction("2/3"))
    }

    @Test
    fun `review fold a clock time takes am and pm`() {
        assertEquals(listOf("ten", "thirty", "aye", "em"), SpokenNumbers.colon("10:30am"))
        assertEquals(listOf("nine", "fifteen", "pee", "em"), SpokenNumbers.colon("9:15PM"))
        assertEquals(listOf("ten", "aye", "em"), SpokenNumbers.colon("10:00am"))
        assertNull(SpokenNumbers.colon("10:30xy"))
    }

    @Test
    fun `review fold a bare dotted triple is a version only when every part is short`() {
        assertNull(SpokenNumbers.version("15.11.2026"))
        assertNull(SpokenNumbers.version("192.168.1.1"))
        assertNotNull(SpokenNumbers.version("1.2.10"))
        assertNotNull(SpokenNumbers.version("v15.11.2026"))
    }

    @Test
    fun `review fold Malcolm X placeholders and initials are not numerals`() {
        assertNull(SpokenNumbers.roman("X", previous = "Malcolm"))
        assertNull(SpokenNumbers.roman("X", previous = "Section"))
        assertNull(SpokenNumbers.roman("X", previous = "Level"))
        assertNull(SpokenNumbers.roman("MD", previous = "Robert"))
        assertNull(SpokenNumbers.roman("V", previous = "Charles", followedByInitialStop = true))
        assertEquals(listOf("the", "fifth"), SpokenNumbers.roman("V", previous = "Charles"))
        assertEquals(listOf("the", "fourteenth"), SpokenNumbers.roman("XIV", previous = "Louis"))
        assertEquals(listOf("one"), SpokenNumbers.roman("I", previous = "Part", next = "of"))
        assertNull(SpokenNumbers.roman("I", previous = "Chapter", next = "begins"))
    }

    @Test
    fun `integerWords can skip the year reading`() {
        assertEquals(listOf("fifteen", "hundred"), NumberSpeller.integerWords("1500"))
        assertEquals(
            listOf("one", "thousand", "five", "hundred"),
            NumberSpeller.integerWords("1500", yearReading = false),
        )
        assertEquals(
            listOf("two", "thousand", "and", "forty", "eight"),
            NumberSpeller.numberWords("2048", yearReading = false),
        )
    }
}
