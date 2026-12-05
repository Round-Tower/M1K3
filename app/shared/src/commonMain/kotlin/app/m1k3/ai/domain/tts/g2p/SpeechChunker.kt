package app.m1k3.ai.domain.tts.g2p

// Signed: Kev + claude-sonnet-5.5, 2026-12-04, Confidence 0.8. A port of the Mac app's Swift
// (macos/Sources/M1K3Kokoro), written in a subagent of the session that reviewed it; the model
// is the one its commit trailer names. Prior: none (new file).
// Review: Kev + claude-fable-5.2, 2026-12-04. Run against the Swift sources compiled standalone:
// the same model tokens on 25 lines the port's author never saw. The audio is unheard.

/**
 * Splits long text into Kokoro-sized pieces BEFORE G2P, so nothing ever hits the model's
 * 510-phoneme-token context cap (which would otherwise truncate long answers silently).
 * Splits prefer sentence enders, then commas and clause marks, then word boundaries; pieces
 * pack greedily up to the budget. Ranges are UTF-16 offsets that tile the input losslessly.
 *
 * The token counter is injected: production passes the G2P assembly count, for example
 * `{ g2p.annotatedTokens(it).tokens.size }`. The +1 junction cost per merged piece is exactly
 * the inter-word space token the G2P emits at a join.
 *
 * Port of `macos/Sources/M1K3Kokoro/SpeechChunker.swift`. Swift walks `Character`s; this
 * walks grapheme clusters ([Graphemes]) so a chunk boundary can never fall inside a
 * surrogate pair or a letter with its combining mark, and separators match whole clusters.
 */
object SpeechChunker {
    /** Separator tiers, most natural first. A piece that exceeds the budget is re-split at the next tier. */
    private val separatorTiers: List<Set<String>> =
        listOf(
            setOf(".", "!", "?", "…"),
            setOf(",", ";", ":", "—"),
            setOf(" ", "\n", "\t", "\r"),
        )

    /**
     * UTF-16 ranges of [text], each guaranteed at most [maxTokens] by [tokenCount] (except a
     * single unsplittable word that is itself over budget), tiling the input losslessly.
     * Empty for whitespace-only input.
     */
    fun chunkRanges(
        text: String,
        tokenCount: (String) -> Int,
        maxTokens: Int,
    ): List<IntSpan> {
        val chars = Graphemes.split(text)
        if (chars.none { !it.isGraphemeWhitespace }) return emptyList()

        // Prefix sums: utf16Position[i] is the UTF-16 offset of chars[i].
        val utf16Position = IntArray(chars.size + 1)
        for ((index, char) in chars.withIndex()) {
            utf16Position[index + 1] = utf16Position[index] + char.length
        }

        val packer = Packer(text, chars, utf16Position, tokenCount, maxTokens)
        for (piece in split(IntSpan(0, chars.size), chars, tier = 0)) {
            packer.add(piece, nextTier = 1)
        }
        packer.finish()
        return packer.chunks.map { IntSpan(utf16Position[it.start], utf16Position[it.endExclusive]) }
    }

    /** Pieces of [range] ending after a separator run plus trailing whitespace. */
    private fun split(
        range: IntSpan,
        chars: List<String>,
        tier: Int,
    ): List<IntSpan> {
        val separators = separatorTiers[tier]
        val pieces = ArrayList<IntSpan>()
        var pieceStart = range.start
        var index = range.start
        while (index < range.endExclusive) {
            if (chars[index] in separators) {
                while (index < range.endExclusive && chars[index] in separators) index++
                while (index < range.endExclusive && chars[index].isGraphemeWhitespace) index++
                pieces.add(IntSpan(pieceStart, index))
                pieceStart = index
            } else {
                index++
            }
        }
        if (pieceStart < range.endExclusive) pieces.add(IntSpan(pieceStart, range.endExclusive))
        return pieces
    }

    /**
     * Greedy accumulator over cluster-index pieces. A piece that cannot fit even alone is
     * re-split at the next tier; past the last tier it ships as its own oversized chunk.
     */
    private class Packer(
        private val text: String,
        private val chars: List<String>,
        private val utf16Position: IntArray,
        private val tokenCount: (String) -> Int,
        private val maxTokens: Int,
    ) {
        val chunks = ArrayList<IntSpan>()
        private var current: IntSpan? = null
        private var currentCost = 0

        fun add(
            piece: IntSpan,
            nextTier: Int,
        ) {
            val cost = tokenCount(text.substring(utf16Position[piece.start], utf16Position[piece.endExclusive]))
            // +1 is an UPPER bound on the join cost: a word-to-word join emits exactly one
            // space token; a punctuation-led piece joins for free.
            val open = current
            val junction = if (open == null) 0 else 1
            if (currentCost + junction + cost <= maxTokens) {
                current = IntSpan(open?.start ?: piece.start, piece.endExclusive)
                currentCost += junction + cost
            } else if (cost <= maxTokens) {
                finish()
                current = piece
                currentCost = cost
            } else if (nextTier < separatorTiers.size) {
                val subPieces = split(piece, chars, nextTier)
                if (subPieces.size > 1) {
                    for (subPiece in subPieces) add(subPiece, nextTier + 1)
                } else {
                    add(piece, nextTier + 1)
                }
            } else {
                finish()
                chunks.add(piece)
            }
        }

        fun finish() {
            current?.let {
                chunks.add(it)
                current = null
                currentCost = 0
            }
        }
    }
}
