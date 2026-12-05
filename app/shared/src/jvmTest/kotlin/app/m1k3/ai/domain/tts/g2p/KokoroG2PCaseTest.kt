package app.m1k3.ai.domain.tts.g2p

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Port of `KokoroG2PCaseTests.swift`: the case rescue through the real dictionary. */
class KokoroG2PCaseTest {
    private val g2p get() = BundledDictionary.g2p
    private val dictionary get() = BundledDictionary.dictionary

    /** The tokens the walker gave the word that covers [word] inside [sentence]. */
    private fun spoken(
        word: String,
        sentence: String,
    ): List<Int> {
        val result = g2p.annotatedTokens(sentence)
        val match = result.words.firstOrNull { sentence.substring(it.textRange.start, it.textRange.endExclusive) == word }
        assertNotNull(match, "no word $word in $sentence")
        return result.tokens.subList(match.tokenRange.start, match.tokenRange.endExclusive)
    }

    private fun entry(key: String): List<Int> = dictionary[key]?.toList() ?: error("$key left the dictionary")

    @Test
    fun `I'm I'll I'd and I've come from the dictionary, at the start and in the middle`() {
        for (word in listOf("I'm", "I'll", "I'd", "I've")) {
            val entry = entry(word)
            assertNull(dictionary[word.lowercase()], "$word has a lowercase twin now; this test proves nothing")
            assertEquals(entry, spoken(word, "$word here."), "$word at the start")
            assertEquals(entry, spoken(word, "Well, $word here."), "$word in the middle")
        }
    }

    @Test
    fun `a capitalised key with no lowercase twin is found as written`() {
        for (word in listOf("Alzheimer's", "Abuja", "iOS", "Lloyd's", "ASEAN")) {
            val entry = entry(word)
            assertNull(dictionary[word.lowercase()])
            assertEquals(entry, spoken(word, "About $word today."), word)
        }
    }

    @Test
    fun `a word typed in the wrong case still reaches its title-case key`() {
        assertEquals(entry("Abuja"), spoken("abuja", "to abuja"))
        assertEquals(entry("Alzheimer's"), spoken("ALZHEIMER'S", "ALZHEIMER'S RESEARCH"))
        assertEquals(entry("I'm"), spoken("i'm", "yes i'm fine"))
    }

    @Test
    fun `a word that hits in lowercase today keeps exactly today's tokens, capitalised or not`() {
        // "Polish" has its own capitalised entry that differs; the lowercase hit wins.
        assertTrue(!dictionary["Polish"]!!.contentEquals(dictionary["polish"]!!))
        for ((word, key) in listOf(
            "Polish" to "polish",
            "Reading" to "reading",
            "AI" to "ai",
            "NASA" to "nasa",
            "Hello" to "hello",
            "OK" to "ok",
        )) {
            assertEquals(entry(key), spoken(word, "$word now."), word)
        }
    }

    @Test
    fun `house words still win over the dictionary at any case`() {
        assertEquals(HouseLexicon.tokens("kev"), spoken("Kev", "Hi Kev."))
        assertEquals(HouseLexicon.tokens("kokoro"), spoken("Kokoro", "Kokoro speaks."))
    }

    @Test
    fun `an inflected capitalised-only word resolves its base by title case`() {
        val base = entry("Abuja")
        assertTrue(dictionary["Abujas"] == null && dictionary["abujas"] == null)
        assertEquals(base + listOf(68), spoken("Abujas", "two Abujas"))
    }

    @Test
    fun `a capitalised-only key beats the inflection guess it used to get`() {
        for (word in listOf("Phillips", "Thebes")) {
            val entry = entry(word)
            assertNull(dictionary[word.lowercase()])
            assertTrue(dictionary[word.lowercase().dropLast(1)] != null, "$word no longer has an inflection base")
            assertEquals(entry, spoken(word, "From $word now."), word)
        }
    }

    @Test
    fun `a quoted word is rescued too`() {
        assertEquals(entry("Abuja"), spoken("abuja'", "say 'abuja' twice"))
        assertEquals(entry("I'm"), spoken("I'm'", "he said 'I'm' only"))
    }

    @Test
    fun `karaoke ranges are unchanged, one word per run and every rescued word non-empty`() {
        val result = g2p.annotatedTokens("I'm sure I'll see Abuja, and I've read about Alzheimer's.")
        assertEquals(10, result.words.size)
        assertTrue(result.words.all { !it.tokenRange.isEmpty })
    }

    @Test
    fun `the dictionary bytes the Android app ships parse to the same entries as the Mac file`() {
        // Spot pins read from the Swift side's own tests: hello world.
        assertContentEquals(intArrayOf(50, 83, 54, 156, 33), dictionary["hello"])
    }
}
