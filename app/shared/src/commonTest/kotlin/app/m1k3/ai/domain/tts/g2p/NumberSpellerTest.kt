package app.m1k3.ai.domain.tts.g2p

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Port of `NumberSpellerTests.swift` (every case, every pinned word list). */
class NumberSpellerTest {
    @Test
    fun `single digits`() {
        assertEquals(listOf("zero"), NumberSpeller.integerWords("0"))
        assertEquals(listOf("five"), NumberSpeller.integerWords("5"))
        assertEquals(listOf("nine"), NumberSpeller.integerWords("9"))
    }

    @Test
    fun `teens and tens`() {
        assertEquals(listOf("fifteen"), NumberSpeller.integerWords("15"))
        assertEquals(listOf("forty", "two"), NumberSpeller.integerWords("42"))
        assertEquals(listOf("ninety"), NumberSpeller.integerWords("90"))
        assertEquals(listOf("ten"), NumberSpeller.integerWords("10"))
    }

    @Test
    fun `hundreds use the GB and`() {
        assertEquals(listOf("one", "hundred", "and", "twenty", "three"), NumberSpeller.integerWords("123"))
        assertEquals(listOf("one", "hundred"), NumberSpeller.integerWords("100"))
        assertEquals(listOf("two", "hundred", "and", "five"), NumberSpeller.integerWords("205"))
    }

    @Test
    fun `thousands and millions`() {
        assertEquals(listOf("twelve", "thousand"), NumberSpeller.integerWords("12000"))
        assertEquals(listOf("three", "million"), NumberSpeller.integerWords("3000000"))
        assertEquals(listOf("one", "million", "and", "one"), NumberSpeller.integerWords("1000001"))
    }

    @Test
    fun `more than twelve digits read digit by digit grouped in threes with a pause`() {
        assertEquals(
            listOf(
                "one",
                "two",
                "three",
                ",",
                "four",
                "five",
                "six",
                ",",
                "seven",
                "eight",
                "nine",
                ",",
                "zero",
                "one",
                "two",
                ",",
                "three",
            ),
            NumberSpeller.integerWords("1234567890123"),
        )
    }

    @Test
    fun `years read as pairs`() {
        assertEquals(listOf("twenty", "twenty", "six"), NumberSpeller.integerWords("2026"))
        assertEquals(listOf("nineteen", "eighty", "four"), NumberSpeller.integerWords("1984"))
        assertEquals(listOf("twenty", "oh", "seven"), NumberSpeller.integerWords("2007"))
    }

    @Test
    fun `round years read naturally not as pairs`() {
        assertEquals(listOf("two", "thousand"), NumberSpeller.integerWords("2000"))
        assertEquals(listOf("nineteen", "hundred"), NumberSpeller.integerWords("1900"))
        assertEquals(listOf("one", "thousand"), NumberSpeller.integerWords("1000"))
    }

    @Test
    fun `four digit numbers outside the year band read as quantities`() {
        assertEquals(listOf("four", "thousand", "five", "hundred"), NumberSpeller.integerWords("4500"))
    }

    @Test
    fun `decimals speak the fraction digit by digit`() {
        assertEquals(listOf("three", "point", "five"), NumberSpeller.numberWords("3.5"))
        assertEquals(listOf("zero", "point", "two", "five"), NumberSpeller.numberWords("0.25"))
    }

    @Test
    fun `grouping commas are stripped`() {
        assertEquals(listOf("one", "thousand"), NumberSpeller.numberWords("1,000"))
    }

    @Test
    fun `plain integers route through integerWords`() {
        assertEquals(listOf("fifteen"), NumberSpeller.numberWords("15"))
    }

    @Test
    fun `non-numbers return null`() {
        assertNull(NumberSpeller.numberWords("M1K3"))
        assertNull(NumberSpeller.numberWords(""))
        assertNull(NumberSpeller.numberWords("1.2.3"))
    }

    @Test
    fun `digitWord maps single digit characters`() {
        assertEquals("zero", NumberSpeller.digitWord('0'))
        assertEquals("seven", NumberSpeller.digitWord('7'))
        assertNull(NumberSpeller.digitWord('x'))
        // A grapheme cluster is a digit only when it is exactly one ASCII digit.
        assertEquals("seven", NumberSpeller.digitWord("7"))
        assertNull(NumberSpeller.digitWord("7́"))
        assertNull(NumberSpeller.digitWord("٧")) // Arabic-Indic seven is not ASCII
    }

    @Test
    fun `every emitted word belongs to the closed dictionary-safe set`() {
        val vocabulary =
            setOf(
                "zero",
                "one",
                "two",
                "three",
                "four",
                "five",
                "six",
                "seven",
                "eight",
                "nine",
                "ten",
                "eleven",
                "twelve",
                "thirteen",
                "fourteen",
                "fifteen",
                "sixteen",
                "seventeen",
                "eighteen",
                "nineteen",
                "twenty",
                "thirty",
                "forty",
                "fifty",
                "sixty",
                "seventy",
                "eighty",
                "ninety",
                "hundred",
                "thousand",
                "million",
                "billion",
                "point",
                "and",
                "oh",
                ",", // the pause between digit groups, a punctuation token, not a word
            )
        val samples =
            listOf(
                "0",
                "7",
                "15",
                "42",
                "99",
                "100",
                "123",
                "205",
                "999",
                "1000",
                "1984",
                "2007",
                "2026",
                "4500",
                "12000",
                "999999",
                "3000000",
                "1000001",
                "999999999999",
                "1234567890123",
            )
        for (sample in samples) {
            for (word in NumberSpeller.integerWords(sample)) {
                assertTrue(word in vocabulary, "$word from $sample not in closed set")
            }
        }
        for (word in NumberSpeller.numberWords("12,345.678").orEmpty()) {
            assertTrue(word in vocabulary, word)
        }
    }
}
