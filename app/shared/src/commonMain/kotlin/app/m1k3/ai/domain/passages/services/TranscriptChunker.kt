package app.m1k3.ai.domain.passages.services

import app.m1k3.ai.domain.passages.Passage

/**
 * Cuts what was said in a recording into passages: whole sentences, about [MAX_WORDS] words together, and every word kept.
 *
 * People change the subject every sentence or two when they talk to a recorder. A passage of a minute's talk is about five
 * things at once, and near a question about none of them.
 *
 * **Measured** (app/docs/evals/2026-12-31-recordings): with [PassageChunker]'s 300 words a question found its answer 5 times in
 * 12 on the note this was chosen on and 6 in 12 on one it had not seen; cut this way, 12 and 11. No unrelated question found
 * anything either way.
 *
 * Signed: Kev + claude-opus-5-6, 2026-12-31
 * Prior: none (new file).
 * Confidence: 0.75. Two short synthetic notes, one embedder; no real rambling recording.
 */
class TranscriptChunker : PassageChunker(maxChunkTokens = MAX_WORDS, minChunkTokens = 1) {
    override fun chunk(
        sourceId: String,
        content: String,
    ): List<Passage> {
        val parts = mutableListOf<List<String>>()
        var part = emptyList<String>()
        for (sentence in sentences(content)) {
            if (part.isNotEmpty() && part.size + sentence.size > MAX_WORDS) {
                parts += part
                part = emptyList()
            }
            part = part + sentence
        }
        if (part.isNotEmpty()) parts += part
        return parts.mapIndexed { index, words ->
            Passage(
                id = "${sourceId}_passage_$index",
                sourceId = sourceId,
                sequence = index,
                content = words.joinToString(" "),
                tokenCount = words.size,
                totalPassagesInSource = parts.size,
            )
        }
    }

    /** A sentence longer than a passage, or speech with no full stops, is cut where a passage is full. */
    private fun sentences(content: String): List<List<String>> {
        val out = mutableListOf<List<String>>()
        var sentence = mutableListOf<String>()
        for (word in content.split(space).filter { it.isNotEmpty() }) {
            sentence += word
            if (word.last() in ".?!…" || sentence.size == MAX_WORDS) {
                out += sentence
                sentence = mutableListOf()
            }
        }
        if (sentence.isNotEmpty()) out += sentence
        return out
    }

    companion object {
        const val MAX_WORDS = 40

        private val space = Regex("\\s+")

        /** Whether a transcript of [words] words in [passages] passages was cut some coarser way than this. */
        fun coarse(
            words: Int,
            passages: Int,
        ): Boolean = words > passages * MAX_WORDS
    }
}
