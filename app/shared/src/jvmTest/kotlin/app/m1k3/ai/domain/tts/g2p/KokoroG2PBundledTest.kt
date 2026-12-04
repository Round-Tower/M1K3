package app.m1k3.ai.domain.tts.g2p

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/**
 * Port of `KokoroG2PBundledTests.swift` (the two parser tests are in commonTest),
 * `KokoroG2PSourceTests.swift`, `HouseLexiconTests.swift` and
 * `KokoroPhonemeMapTests.swift`, all against the shipped dictionary.
 */
class KokoroG2PBundledTest {
    private val g2p get() = BundledDictionary.g2p

    @Test
    fun `the bundled dictionary loads and reproduces the oracle tokens end-to-end`() {
        // misaki-gb: canonical single-token diphthongs (Q=33 for the o-u diphthong).
        assertEquals(
            listOf(50, 83, 54, 156, 33, 16, 65, 156, 87, 158, 54, 46, 4),
            g2p.phonemeTokens("Hello world."),
        )
        assertTrue(g2p.phonemeTokens("don't").isNotEmpty())
        assertTrue(BundledDictionary.dictionary.size > 190_000, "dictionary size ${BundledDictionary.dictionary.size}")
    }

    @Test
    fun `numbers, units and acronyms are spoken against the real dictionary`() {
        val weather = g2p.annotatedTokens("It is 15°C in 2026.")
        assertTrue(weather.words.all { !it.tokenRange.isEmpty })
        assertTrue(g2p.phonemeTokens("M1K3").isNotEmpty())
        assertTrue(g2p.phonemeTokens("3.5% today").isNotEmpty())
    }

    @Test
    fun `compound OOV words split against the real dictionary, the grandmaster fix`() {
        val result = g2p.annotatedTokens("grandmaster")
        assertTrue(result.tokens.isNotEmpty())
        assertEquals(1, result.words.size)
        assertTrue(!result.words[0].tokenRange.isEmpty)
    }

    @Test
    fun `OOV inflected forms speak against the real dictionary, the plays fix`() {
        for (
        word in listOf(
            "plays",
            "games",
            "cats",
            "runs",
            "makes",
            "words",
            "wanted",
            "walked",
            "played",
            "churches",
            "judges",
            "watched",
            "bridged",
        )
        ) {
            val result = g2p.annotatedTokens(word)
            assertTrue(result.tokens.isNotEmpty(), "$word is still silent")
            assertEquals(1, result.words.size)
            assertTrue(!result.words[0].tokenRange.isEmpty, "$word has an empty token span")
        }
    }

    // MARK: KokoroG2PSourceTests

    @Test
    fun `every caption word carries the fallback that resolved it`() {
        val result = g2p.annotatedTokens("Hello Kev grandmaster Abujas 3rd iOS")
        assertEquals(
            listOf(
                G2PSource.DICTIONARY,
                G2PSource.HOUSE,
                G2PSource.COMPOUND,
                G2PSource.INFLECTION,
                G2PSource.NUMBER,
                G2PSource.CASED,
            ),
            result.sources,
        )
        assertEquals(result.words.size, result.sources.size)
    }

    @Test
    fun `rules, spell-out, letter-to-sound and silence are told apart`() {
        assertEquals(listOf(G2PSource.DICTIONARY, G2PSource.ROMAN), g2p.annotatedTokens("Henry VIII").sources)
        assertEquals(listOf(G2PSource.SPELL_OUT), g2p.annotatedTokens("MCP").sources)
        assertEquals(listOf(G2PSource.SPELL_OUT), g2p.annotatedTokens("V2X7").sources)
        assertEquals(listOf(G2PSource.HOUSE), g2p.annotatedTokens("M1K3").sources)
        assertEquals(
            listOf(G2PSource.DICTIONARY, G2PSource.NUMBER, G2PSource.NUMBER, G2PSource.NUMBER),
            g2p.annotatedTokens("pages 4-7").sources,
        )
        assertEquals(listOf(G2PSource.LETTER_TO_SOUND), g2p.annotatedTokens("Snorvelquist").sources)
    }

    @Test
    fun `source counts add up to the word count`() {
        val result = g2p.annotatedTokens("Hello Kev, hello 3rd")
        val counts = result.sourceCounts
        assertEquals(2, counts[G2PSource.DICTIONARY])
        assertEquals(1, counts[G2PSource.HOUSE])
        assertEquals(1, counts[G2PSource.NUMBER])
        assertEquals(result.words.size, counts.values.sum())
    }

    // MARK: HouseLexiconTests

    @Test
    fun `every house entry is speakable through the bundled pipeline`() {
        for ((word, ipa) in HouseLexicon.entries) {
            val spoken = g2p.phonemeTokens(word)
            val expected = KokoroPhonemeMap.tokens(ipa) ?: error("$word: IPA $ipa doesn't fully map")
            assertEquals(expected, spoken, "$word spoke $spoken, lexicon says $expected")
        }
    }

    @Test
    fun `Kev is no longer silence, the bug that started this`() {
        assertEquals(listOf(53, 156, 86, 64), g2p.phonemeTokens("Kev"))
        assertTrue(g2p.phonemeTokens("Kevin").isNotEmpty())
        assertTrue(g2p.phonemeTokens("Ardmore").isNotEmpty())
        assertTrue(g2p.phonemeTokens("Kokoro").isNotEmpty())
    }

    @Test
    fun `M1K3 says its own name, Mike, exactly as the dictionary says it`() {
        assertEquals(g2p.phonemeTokens("mike"), g2p.phonemeTokens("M1K3"))
        assertEquals(g2p.phonemeTokens("mike") + listOf(61), g2p.phonemeTokens("M1K3's"))
        // Units never route through the lexicon.
        assertNotEquals(g2p.phonemeTokens("mike"), g2p.phonemeTokens("M1K3°C"))
    }

    @Test
    fun `Kev's takes the house base plus the voiced possessive`() {
        assertEquals(listOf(53, 156, 86, 64, 68), g2p.phonemeTokens("Kev's"))
    }

    @Test
    fun `a pronounceable name outside the lexicon speaks via letter-to-sound`() {
        assertTrue(g2p.phonemeTokens("Blorptastic").isNotEmpty())
        val result = g2p.annotatedTokens("Kev lives in Ardmore")
        assertEquals(4, result.words.size)
        assertTrue(result.words.all { !it.tokenRange.isEmpty })
    }

    // MARK: KokoroPhonemeMapTests

    private val anchors =
        listOf(
            "cat" to "kˈæt",
            "dog" to "dˈɒg",
            "ship" to "ʃˈɪp",
            "chip" to "ʧˈɪp",
            "jam" to "ʤˈæm",
            "thin" to "θˈɪn",
            "then" to "ðˈɛn",
            "sing" to "sˈɪŋ",
            "yes" to "jˈɛs",
            "wet" to "wˈɛt",
            "red" to "ɹˈɛd",
            "let" to "lˈɛt",
            "met" to "mˈɛt",
            "net" to "nˈɛt",
            "pet" to "pˈɛt",
            "ten" to "tˈɛn",
            "zoo" to "zˈuː",
            "book" to "bˈʊk",
            "food" to "fˈuːd",
            "bird" to "bˈɜːd",
            "car" to "kˈɑː",
            "door" to "dˈɔː",
            "day" to "dˈeɪ",
            "eye" to "ˈaɪ",
            "boy" to "bˈɔɪ",
            "now" to "nˈaʊ",
            "oh" to "ˈəʊ",
            "hot" to "hˈɒt",
            "hut" to "hˈʌt",
            "about" to "əbˈaʊt",
            "five" to "fˈaɪv",
            "one" to "wˈʌn",
            "you" to "juː",
            "gemma" to "ʤˈɛmə",
            "murphy" to "mˈɜːfi",
        )

    @Test
    fun `every authored IPA character round-trips through the real dictionary`() {
        for ((word, ipa) in anchors) {
            val dictionaryTokens = g2p.phonemeTokens(word)
            val mapTokens = KokoroPhonemeMap.tokens(ipa)
            assertEquals(dictionaryTokens, mapTokens, "$word: map($ipa) = $mapTokens vs dict $dictionaryTokens")
        }
    }
}
