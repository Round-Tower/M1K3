package app.m1k3.ai.domain.tts.g2p

import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Port of `SpokenNumbersTests.vocabularyResolves`: every word the rules emit is in the shipped dictionary. */
class SpokenNumbersVocabularyTest {
    @Test
    fun `every word the rules emit is in the shipped dictionary`() {
        val dictionary = BundledDictionary.dictionary
        // Every ordinal 0 to 120, every tens ordinal, and the scales.
        for (value in (0..120).map { it.toString() } + listOf("200", "1000", "1000000", "1000000000")) {
            val words = assertNotNull(SpokenNumbers.ordinal("${value}th"))
            for (word in words) {
                assertTrue(dictionary[word] != null, "$word (from ${value}th) is not in the dictionary")
            }
        }
        for (bottom in 2..10) {
            for (top in 1..12) {
                val words = assertNotNull(SpokenNumbers.fraction("$top/$bottom"))
                for (word in words) {
                    assertTrue(dictionary[word] != null, "$word (from $top/$bottom) is not in the dictionary")
                }
            }
        }
        val samples: List<List<String>?> =
            listOf(
                SpokenNumbers.ordinal("1st"),
                SpokenNumbers.ordinal("2nd"),
                SpokenNumbers.ordinal("3rd"),
                SpokenNumbers.ordinal("5th"),
                SpokenNumbers.ordinal("8th"),
                SpokenNumbers.ordinal("9th"),
                SpokenNumbers.ordinal("12th"),
                SpokenNumbers.ordinal("13th"),
                SpokenNumbers.ordinal("20th"),
                SpokenNumbers.ordinal("30th"),
                SpokenNumbers.ordinal("50th"),
                SpokenNumbers.ordinal("100th"),
                SpokenNumbers.ordinal("1000th"),
                SpokenNumbers.ordinal("1000000th"),
                SpokenNumbers.ordinal("0th"),
                SpokenNumbers.currency('£', "1.01")?.all,
                SpokenNumbers.currency('£', "2.50")?.all,
                SpokenNumbers.currency('£', "0.01")?.all,
                SpokenNumbers.currency('$', "1.01")?.all,
                SpokenNumbers.currency('$', "2")?.all,
                SpokenNumbers.currency('€', "1")?.all,
                SpokenNumbers.currency('€', "2.02")?.all,
                SpokenNumbers.colon("10:00"),
                SpokenNumbers.colon("10:05"),
                SpokenNumbers.fraction("1/2"),
                SpokenNumbers.fraction("3/2"),
                SpokenNumbers.fraction("2/3"),
                SpokenNumbers.fraction("3/4"),
                SpokenNumbers.fraction("2/5"),
                SpokenNumbers.fraction("5/6"),
                SpokenNumbers.fraction("1/7"),
                SpokenNumbers.fraction("3/7"),
                SpokenNumbers.fraction("3/8"),
                SpokenNumbers.fraction("4/9"),
                SpokenNumbers.fraction("7/10"),
                SpokenNumbers.fraction("1/16"),
                SpokenNumbers.version("v1.2.3"),
                listOf(SpokenNumbers.rangeWord, "minus", "out", "of", "an", "aye", "pee", "em"),
                SpokenNumbers.roman("VIII", previous = "Henry"),
                SpokenNumbers.euclid("I", "47"),
            )
        for (sample in samples) {
            val words = assertNotNull(sample)
            for (word in words.filter { it != "," }) {
                assertTrue(dictionary[word] != null, "$word is not in the dictionary")
            }
        }
    }
}
