package app.m1k3.ai.domain.voice

/**
 * A turn whose answer will be said aloud (voice mode). The question carries a short turn clause
 * asking for a few spoken sentences: on the user's turn, not in the system prompt, so the primed
 * system prefix is reused. Its token budget is capped ([cap]), and an answer the cap cut off ends
 * on its last whole sentence ([wholeSentences]), so the voice never stops mid-word.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-05
 * Prior: none (new file)
 * Context: a voice turn on Kev's Pixel ran 250 tokens, about 19 s to write and a minute to say. The
 * Mac's persona notes the same gap as open ("a spoken-shape turn clause for the voice path").
 * Confidence: 0.75: the rules are tested; whether Big keeps to the clause is read off the phone's
 * turn lines (`M1K3Turn … · spoken`).
 * Review: Kev + claude-opus-5.5, 2026-12-05 (pre-push review) — [cap] capped nothing in the app: its
 * config sends 0 ("engine decides"). [ranIntoCap] reads chars too (chunked engines under-count), and
 * [wholeSentences] skips abbreviations and list numbers and counts a bolded end. Confidence 0.8.
 * Review: Kev + claude-fable-5.2, 2026-12-17 — the cap is not given to a turn that is thought out
 * first (ChatWithToolsUseCase): on Kev's Pixel the thinking spent all 160 tokens and the voice said
 * nothing. Such a turn keeps the clause and is not cut back. The rules here are unchanged.
 */
object SpokenTurn {
    /** Asked after the question on a spoken turn. Kept short: a turn clause, not a second persona. */
    const val CLAUSE = "(Said aloud: answer in two or three short sentences. No lists, links or headings.)"

    /** The most a spoken answer may run: about five short sentences, half a minute said. */
    const val MAX_TOKENS = 160

    /** The question as the model reads it on a spoken turn. */
    fun ask(question: String): String = "$question\n\n$CLAUSE"

    /**
     * A turn's token budget, never raised: a spoken turn gets at most [MAX_TOKENS]. Zero or less
     * means "the engine decides" (GenerationConfigBuilder), which is no cap at all, so it is capped.
     */
    fun cap(maxTokens: Int?): Int = maxTokens?.takeIf { it > 0 }?.coerceAtMost(MAX_TOKENS) ?: MAX_TOKENS

    /**
     * Whether an answer of [tokens] / [chars] probably ran into [cap]. The count is the engine's
     * callbacks, and an engine that streams chunks (LiteRT, Gemini Nano) under-counts, so a long
     * answer counts too: about three characters a token is a short spoken answer's floor.
     */
    fun ranIntoCap(
        tokens: Int,
        chars: Int,
        cap: Int,
    ): Boolean = tokens >= cap * 9 / 10 || chars >= cap * 3

    /**
     * [text] up to its last whole sentence, for an answer the cap cut off. A text that already ends
     * a sentence is left alone, and one with no whole sentence keeps what it has (a fragment beats
     * silence). A full stop counts only before a space, so "3.5" is not an end.
     */
    fun wholeSentences(text: String): String {
        val trimmed = text.trimEnd()
        if (trimmed.isEmpty() || ENDS_TEXT.containsMatchIn(trimmed)) return trimmed
        val last = SENTENCE_END.findAll(trimmed).lastOrNull { isEnd(trimmed, it) } ?: return trimmed
        return trimmed.substring(0, last.range.last + 1)
    }

    /**
     * Whether a mark found by [SENTENCE_END] really ends a sentence: not an abbreviation's full stop
     * ("Dr.", "St.", "e.g.") and not a list number at the start of a line ("2.").
     */
    private fun isEnd(
        text: String,
        mark: MatchResult,
    ): Boolean {
        if (text[mark.range.first] != '.') return true
        val lineStart = text.lastIndexOf('\n', mark.range.first) + 1
        val word = text.substring(lineStart, mark.range.first).substringAfterLast(' ').trimStart('(', '"', '*', '_')
        if (word.isNotEmpty() && word.all { it.isDigit() } && text.substring(lineStart, mark.range.first).trim() == word) return false
        return word.lowercase().trimEnd('.') !in ABBREVIATIONS
    }

    /** Words whose full stop is not a sentence's end. "etc." and "no." are left out: they often end one. */
    private val ABBREVIATIONS =
        setOf("dr", "mr", "mrs", "ms", "st", "mt", "vs", "approx", "e.g", "i.e", "eg", "ie", "jr", "sr", "prof", "fig")

    /** A text that already ends a sentence: its mark, then any closing quotes, brackets or emphasis. */
    private val ENDS_TEXT = Regex("""[.!?…。！？]["')”’*_\]]*$""")

    /** A sentence's end: its mark and any closers, then a space; or a CJK mark, which needs none. */
    private val SENTENCE_END = Regex("""[.!?…]["')”’*_\]]*(?=\s)|[。！？]""")
}
