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
 */
object SpokenTurn {
    /** Asked after the question on a spoken turn. Kept short: a turn clause, not a second persona. */
    const val CLAUSE = "(Said aloud: answer in two or three short sentences. No lists, links or headings.)"

    /** The most a spoken answer may run: about five short sentences, half a minute said. */
    const val MAX_TOKENS = 160

    /** The question as the model reads it on a spoken turn. */
    fun ask(question: String): String = "$question\n\n$CLAUSE"

    /** A turn's token budget, never raised: a spoken turn gets at most [MAX_TOKENS]. */
    fun cap(maxTokens: Int?): Int = maxTokens?.coerceAtMost(MAX_TOKENS) ?: MAX_TOKENS

    /**
     * [text] up to its last whole sentence, for an answer the cap cut off. A text that already ends
     * a sentence is left alone, and one with no whole sentence keeps what it has (a fragment beats
     * silence). A full stop counts only before a space, so "3.5" is not an end.
     */
    fun wholeSentences(text: String): String {
        val trimmed = text.trimEnd()
        if (trimmed.isEmpty() || trimmed.last() in ENDS || (trimmed.last() in CLOSERS && trimmed.dropLast(1).lastOrNull() in ENDS)) {
            return trimmed
        }
        val last = SENTENCE_END.findAll(trimmed).lastOrNull() ?: return trimmed
        return trimmed.substring(0, last.range.last + 1)
    }

    private val ENDS = setOf('.', '!', '?', '…')
    private val CLOSERS = setOf('"', '\'', ')', '”', '’')

    /** A sentence's end: its mark, any closing quote or bracket, then a space. */
    private val SENTENCE_END = Regex("""[.!?…]["')”’]?(?=\s)""")
}
