package app.m1k3.ai.domain.tts.g2p

// Signed: Kev + claude-sonnet-5.5, 2026-12-04, Confidence 0.8. A port of the Mac app's Swift
// (macos/Sources/M1K3Kokoro), written in a subagent of the session that reviewed it; the model
// is the one its commit trailer names. Prior: none (new file).
// Review: Kev + claude-fable-5.2, 2026-12-04. Run against the Swift sources compiled standalone:
// the same model tokens on 25 lines the port's author never saw. The audio is unheard.

/**
 * The last stop before silence: en-GB letter-to-sound rules for pronounceable
 * out-of-vocabulary words ("Kev", "Ardmore", "Kokoro"). Deliberately LAST in the fallback
 * chain, so it can only replace what would have been silence. ASCII letters only: anything
 * else still falls through to the silent skip.
 *
 * The rules are the compact classics: start clusters (kn/wr/wh/gn), digraphs, vowel teams,
 * r-controlled vowels, magic-e, soft c/g, doubled-consonant collapse and short-vowel
 * defaults, with primary stress on the first vowel. Known limit: `th` is always voiceless.
 *
 * Port of `macos/Sources/M1K3Kokoro/LetterToSound.swift`. After the ASCII guard the word is
 * plain `Char`s, so Swift `Character` and Kotlin `Char` coincide here.
 */
object LetterToSound {
    /** Kokoro tokens for an OOV word, or null when the word carries characters the rules don't cover. */
    fun tokens(word: String): List<Int>? = ipa(word)?.let { KokoroPhonemeMap.tokens(it) }

    /** The IPA guess. Public because the rules ARE the tested surface. */
    fun ipa(raw: String): String? {
        val word = raw.lowercase().replace("'", "")
        if (word.isEmpty() || !word.all { it.code < 128 && it.isLetter() }) return null
        val chars = word.toMutableList()
        applyFinalE(chars)

        val phonemes = ArrayList<String>()
        var index = 0
        while (index < chars.size) {
            index = consume(chars, index, phonemes)
        }
        if (phonemes.isEmpty()) return null
        return stressed(phonemes).joinToString("")
    }

    // MARK: Final-e handling

    private val longVowels = mapOf('a' to 'A', 'e' to 'E', 'i' to 'I', 'o' to 'O', 'u' to 'U', 'y' to 'I')

    /**
     * Magic-e (V-C-e lengthens the vowel, drops the e) or plain silent final e. Sentinel
     * uppercase letters mark the lengthened vowel for the scanner.
     */
    private fun applyFinalE(chars: MutableList<Char>) {
        if (chars.size < 3 || chars.last() != 'e') return
        val consonant = chars[chars.size - 2]
        if (consonant in "aeiou") return // "ee"/"oe" are teams, not magic
        val vowel = chars[chars.size - 3]
        // The magic vowel must stand ALONE: a vowel before it makes a team ("moose", "moyle")
        // that the scanner owns. y counts as a magic vowel (gyre).
        val standsAlone = chars.size < 4 || chars[chars.size - 4] !in "aeiouy"
        if (vowel in "aeiouy" && consonant !in "wxy" && standsAlone) {
            chars[chars.size - 3] = longVowels[vowel] ?: vowel
        }
        // Soft c/g must be decided HERE, before the e is deleted: single()'s lookahead can
        // never see a character that no longer exists (the face-is-not-fake bug).
        if (consonant == 'c') chars[chars.size - 2] = 'C'
        if (consonant == 'g') chars[chars.size - 2] = 'G'
        chars.removeAt(chars.size - 1)
    }

    // MARK: Grapheme scanning

    private val startClusters = mapOf("kn" to "n", "wr" to "ɹ", "wh" to "w", "gn" to "n")

    private val trigraphs = mapOf("tch" to "ʧ", "igh" to "aɪ")

    private val digraphs =
        mapOf(
            "ch" to "ʧ",
            "sh" to "ʃ",
            "th" to "θ",
            "ph" to "f",
            "ck" to "k",
            "ng" to "ŋ",
            "qu" to "kw",
            "dg" to "ʤ",
            "ee" to "iː",
            "ea" to "iː",
            "oo" to "uː",
            "ou" to "aʊ",
            "ai" to "eɪ",
            "ay" to "eɪ",
            "oa" to "əʊ",
            "oi" to "ɔɪ",
            "oy" to "ɔɪ",
            "au" to "ɔː",
            "aw" to "ɔː",
            "oe" to "əʊ",
            "ue" to "uː",
            "ar" to "ɑː",
            "or" to "ɔː",
            "ir" to "ɜː",
            "ur" to "ɜː",
        )

    private fun slice(
        chars: List<Char>,
        from: Int,
        until: Int,
    ): String = chars.subList(from, until).joinToString("")

    /** Consume one grapheme at [index], append its phoneme(s), return the next index. */
    private fun consume(
        chars: List<Char>,
        index: Int,
        phonemes: MutableList<String>,
    ): Int {
        val remaining = chars.size - index

        fun isFinal(len: Int) = index + len == chars.size

        if (index == 0 && remaining >= 2) {
            startClusters[slice(chars, 0, 2)]?.let {
                phonemes.add(it)
                return index + 2
            }
        }
        if (remaining >= 3) {
            trigraphs[slice(chars, index, index + 3)]?.let {
                phonemes.add(it)
                return index + 3
            }
        }
        if (remaining >= 2) {
            val pair = slice(chars, index, index + 2)
            // Position-sensitive teams first.
            if (pair == "ow") {
                phonemes.add(if (isFinal(2)) "əʊ" else "aʊ")
                return index + 2
            }
            if (pair == "er") {
                phonemes.add(if (isFinal(2)) "ə" else "ɜː")
                return index + 2
            }
            if (pair == "ie") {
                phonemes.add(if (isFinal(2)) "aɪ" else "iː")
                return index + 2
            }
            digraphs[pair]?.let {
                phonemes.add(it)
                return index + 2
            }
            // Doubled consonant: one sound.
            if (chars[index] == chars[index + 1] && chars[index] !in "aeiou") {
                phonemes.add(single(chars[index], chars.getOrNull(index + 2), index == 0, isFinal(2)))
                return index + 2
            }
        }
        phonemes.add(single(chars[index], chars.getOrNull(index + 1), index == 0, isFinal(1)))
        return index + 1
    }

    /** One letter's sound, context-aware (soft c/g, positional y). */
    private fun single(
        char: Char,
        next: Char?,
        atStart: Boolean,
        atEnd: Boolean,
    ): String =
        when (char) {
            'a' -> {
                "æ"
            }

            'e' -> {
                "ɛ"
            }

            'i' -> {
                "ɪ"
            }

            'o' -> {
                "ɒ"
            }

            'u' -> {
                "ʌ"
            }

            'A' -> {
                "eɪ"
            }

            'E' -> {
                "iː"
            }

            'I' -> {
                "aɪ"
            }

            'O' -> {
                "əʊ"
            }

            'U' -> {
                "uː"
            }

            'y' -> {
                if (atStart) {
                    "j"
                } else if (atEnd) {
                    "i"
                } else {
                    "ɪ"
                }
            }

            // "EI" are the magic-e sentinels: a lengthened front vowel still softens.
            'c' -> {
                if (next != null && next in "eiyEI") "s" else "k"
            }

            'g' -> {
                if (next != null && next in "eiyEI") "ʤ" else "g"
            }

            // Softness decided by applyFinalE before the e was dropped (-ce/-ge).
            'C' -> {
                "s"
            }

            'G' -> {
                "ʤ"
            }

            'j' -> {
                "ʤ"
            }

            'q' -> {
                "k"
            }

            'r' -> {
                "ɹ"
            }

            'x' -> {
                "ks"
            }

            else -> {
                char.toString()
            }
        }

    /** The set of phoneme strings that count as vowels for stress placement. */
    private val vowelPhonemes =
        setOf(
            "æ",
            "ɛ",
            "ɪ",
            "ɒ",
            "ʌ",
            "ʊ",
            "ə",
            "i",
            "u",
            "iː",
            "uː",
            "ɑː",
            "ɔː",
            "ɜː",
            "eɪ",
            "aɪ",
            "əʊ",
            "aʊ",
            "ɔɪ",
        )

    /** Primary stress before the first vowel, the natural default for names. */
    private fun stressed(phonemes: List<String>): List<String> {
        val first = phonemes.indexOfFirst { it in vowelPhonemes }
        if (first < 0) return phonemes
        return phonemes.toMutableList().apply { add(first, "ˈ") }
    }
}
