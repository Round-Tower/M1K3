package app.m1k3.ai.domain.tts.g2p

// Signed: Kev + claude-sonnet-5.5, 2026-12-04, Confidence 0.8. A port of the Mac app's Swift
// (macos/Sources/M1K3Kokoro), written in a subagent of the session that reviewed it; the model
// is the one its commit trailer names. Prior: none (new file).
// Review: Kev + claude-fable-5.2, 2026-12-04. Run against the Swift sources compiled standalone:
// the same model tokens on 25 lines the port's author never saw. The audio is unheard.

/**
 * Hand-authored en-GB pronunciations for the words M1K3 says constantly and the bundled
 * dictionary doesn't know: the maker's name, the places and products of this app's own
 * life. Identity words deserve EXACT pronunciations. IPA is parsed through
 * [KokoroPhonemeMap]; an entry whose IPA doesn't fully map is dropped at lookup (fail
 * closed). "M1K3" is said "Mike": the visual brand stays M1K3, the voice says the name the
 * leet always encoded.
 *
 * Port of `macos/Sources/M1K3Kokoro/HouseLexicon.swift`.
 */
object HouseLexicon {
    /** word (lowercase) to IPA. Consulted after the dictionary, before inflection. */
    val entries: Map<String, String> =
        mapOf(
            "kev" to "kˈɛv",
            "kevin" to "kˈɛvɪn",
            "ardmore" to "ˈɑːdmɔː",
            "kokoro" to "kəkˈɔːɹəʊ",
            "qwen" to "kwˈɛn",
            "aoife" to "ˈiːfə",
            "murphysig" to "mˈɜːfisˌɪg",
            "lexy" to "lˈɛksi",
            // The digit branch of the walker consults the house lexicon for exactly this pair.
            "m1k3" to "mˈaɪk",
            "m1k3's" to "mˈaɪks",
        )

    /** Tokens for a word, if it's ours. null for everyone else. */
    fun tokens(word: String): List<Int>? = entries[word]?.let { KokoroPhonemeMap.tokens(it) }
}
