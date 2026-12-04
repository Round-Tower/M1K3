package app.m1k3.ai.domain.tts.g2p

// Signed: Kev + claude-sonnet-5.5, 2026-12-04, Confidence 0.8. A port of the Mac app's Swift
// (macos/Sources/M1K3Kokoro), written in a subagent of the session that reviewed it; the model
// is the one its commit trailer names. Prior: none (new file).
// Review: Kev + claude-fable-5.2, 2026-12-04. Run against the Swift sources compiled standalone:
// the same model tokens on 25 lines the port's author never saw. The audio is unheard.

/**
 * IPA character to Kokoro vocab token id, for pronunciations authored by hand (the house
 * lexicon and the letter-to-sound fallback). The bundled misaki dictionary ships only
 * word-to-ids, so this table was DERIVED from textbook en-GB anchor words read out of that
 * dictionary. Diphthongs are single tokens (eɪ=24, aɪ=25, əʊ=33, aʊ=39, ɔɪ=41); long vowels are
 * vowel + ː (158), exactly as the dictionary encodes them.
 *
 * Port of `macos/Sources/M1K3Kokoro/KokoroPhonemeMap.swift`. Every entry is Basic
 * Multilingual Plane with no combining marks, so the Swift `Character` walk and this
 * cluster walk agree; the parser still goes by grapheme cluster, so a stray combining mark
 * fails closed (unmapped) exactly as on the Mac.
 */
object KokoroPhonemeMap {
    /** Multi-character phonemes first: the parser is longest-match. */
    private val diphthongs = mapOf("eɪ" to 24, "aɪ" to 25, "əʊ" to 33, "aʊ" to 39, "ɔɪ" to 41)

    private val singles =
        mapOf(
            // Stress + length
            "ˈ" to 156,
            "ˌ" to 157,
            "ː" to 158,
            // Consonants
            "b" to 44,
            "d" to 46,
            "f" to 48,
            "g" to 92,
            "h" to 50,
            "j" to 52,
            "k" to 53,
            "l" to 54,
            "m" to 55,
            "n" to 56,
            "p" to 58,
            "s" to 61,
            "t" to 62,
            "v" to 64,
            "w" to 65,
            "z" to 68,
            "ŋ" to 112,
            "ɹ" to 123,
            "r" to 123,
            "ʃ" to 131,
            "ʒ" to 147,
            "ʧ" to 133,
            "ʤ" to 82,
            "θ" to 119,
            "ð" to 81,
            // Vowels
            "æ" to 43,
            "ɛ" to 86,
            "ɪ" to 102,
            "ɒ" to 71,
            "ʌ" to 138,
            "ʊ" to 135,
            "ə" to 83,
            "i" to 51,
            "u" to 63,
            "ɑ" to 69,
            "ɔ" to 76,
            "ɜ" to 87,
        )

    /**
     * Token sequence for an IPA string, longest-match. null if ANY character is unmapped (a
     * half-pronounced word is worse than the fallback chain's next step, so this fails closed)
     * or the string is empty.
     */
    fun tokens(ipa: String): List<Int>? {
        val result = ArrayList<Int>()
        val chars = Graphemes.split(ipa)
        var index = 0
        while (index < chars.size) {
            if (index + 1 < chars.size) {
                val diphthong = diphthongs[chars[index] + chars[index + 1]]
                if (diphthong != null) {
                    result.add(diphthong)
                    index += 2
                    continue
                }
            }
            result.add(singles[chars[index]] ?: return null)
            index++
        }
        return result.ifEmpty { null }
    }
}
