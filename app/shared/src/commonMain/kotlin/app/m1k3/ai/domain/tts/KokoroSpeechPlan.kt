package app.m1k3.ai.domain.tts

import app.m1k3.ai.domain.tts.g2p.KokoroG2P
import app.m1k3.ai.domain.tts.g2p.KokoroVoiceStyle
import app.m1k3.ai.domain.tts.g2p.SpeechChunker

/**
 * Text to the pieces Kokoro speaks one after another. Each piece ends where a
 * person would pause (sentence end first, then a comma, then a space), so the
 * first one can be playing while the next is still being made.
 *
 * The Mac packs pieces up to the model's limit of 510 tokens; a phone's CPU
 * takes longer per piece, so the pieces here are shorter ([PHONE_CHUNK_TOKENS]).
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.6. The piece size is
 * a first choice, not a measured one. Prior: none (new file).
 */
object KokoroSpeechPlan {
    /** About two sentences. */
    const val PHONE_CHUNK_TOKENS = 160

    data class Utterance(
        /** The stretch of the original text this piece speaks. */
        val text: String,
        /** What the model reads: the phoneme tokens with the pad token at each end. */
        val inputIds: List<Int>,
        /** Which row of the voice file styles a piece of this length. */
        val styleRow: Int,
    )

    fun utterances(
        text: String,
        g2p: KokoroG2P,
        chunkTokens: Int = PHONE_CHUNK_TOKENS,
    ): List<Utterance> {
        val budget = chunkTokens.coerceIn(1, KokoroG2P.MAX_TOKENS)
        val ranges = SpeechChunker.chunkRanges(text, tokenCount = { g2p.annotatedTokens(it).tokens.size }, maxTokens = budget)
        return ranges.mapNotNull { range ->
            val piece = text.substring(range.start, range.endExclusive)
            // Capped: one unbreakable word longer than the limit must not overrun the model.
            val tokens = g2p.phonemeTokens(piece)
            if (tokens.isEmpty()) {
                null
            } else {
                Utterance(text = piece, inputIds = g2p.modelTokens(piece), styleRow = KokoroVoiceStyle.rowIndex(tokens.size))
            }
        }
    }
}
