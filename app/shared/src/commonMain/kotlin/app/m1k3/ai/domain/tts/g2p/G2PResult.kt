package app.m1k3.ai.domain.tts.g2p

// Signed: Kev + claude-sonnet-5.5, 2026-12-04, Confidence 0.8. A port of the Mac app's Swift
// (macos/Sources/M1K3Kokoro), written in a subagent of the session that reviewed it; the model
// is the one its commit trailer names. Prior: none (new file).
// Review: Kev + claude-fable-5.2, 2026-12-04. Run against the Swift sources compiled standalone:
// the same model tokens on 25 lines the port's author never saw. The audio is unheard.

/**
 * A half-open integer range `[start, endExclusive)`.
 *
 * Stands in for Swift's `Range<Int>`. Kotlin's `IntRange` is closed and treats every
 * empty range as equal, which would lose the position of an out-of-vocabulary word's
 * empty token span (`3 until 3` and `5 until 5` are different spans here, as in Swift).
 */
data class IntSpan(
    val start: Int,
    val endExclusive: Int,
) {
    val isEmpty: Boolean get() = endExclusive <= start
    val size: Int get() = if (endExclusive > start) endExclusive - start else 0
}

/**
 * One word as the G2P walker saw it: where it sits in the original text and which of the
 * assembled tokens are its own phonemes. Inter-word spaces and punctuation belong to the
 * token stream, never to a word's [tokenRange]. OOV words carry an empty [tokenRange] at
 * their stream position.
 *
 * Port of `G2PWord` in `macos/Sources/M1K3Kokoro/KokoroG2P.swift`.
 *
 * @property textRange UTF-16 offsets into the original input text (case preserved).
 * @property tokenRange Indices into [G2PResult.tokens]; empty for out-of-vocabulary words.
 */
data class G2PWord(
    val textRange: IntSpan,
    val tokenRange: IntSpan,
)

/**
 * Which link of the fallback chain spoke a word: the share that reaches [LETTER_TO_SOUND]
 * on a corpus is the hard-word rate, measured instead of guessed.
 *
 * Port of `G2PSource` in `KokoroG2P.swift` (cases keep their Swift meaning, in SCREAMING_CASE).
 */
enum class G2PSource {
    DICTIONARY,
    HOUSE,
    CASED,
    INFLECTION,
    COMPOUND,
    SPELL_OUT,
    LETTER_TO_SOUND,

    /** A digit run read by [NumberSpeller] / [SpokenNumbers] (ordinals, money, ranges). */
    NUMBER,

    /** A Roman numeral read after a cue ("Henry VIII"). */
    ROMAN,

    /** Nothing resolved: the word is silent. */
    SILENT,
}

/**
 * Token assembly plus the word boundaries that produced it.
 *
 * Port of `G2PResult` in `KokoroG2P.swift`.
 *
 * @property sources Parallel to [words]: the fallback that resolved each one (empty when the
 *   result was built by hand).
 */
data class G2PResult(
    val tokens: List<Int>,
    val words: List<G2PWord>,
    val sources: List<G2PSource> = emptyList(),
) {
    /** How many words each fallback spoke. */
    val sourceCounts: Map<G2PSource, Int>
        get() = sources.groupingBy { it }.eachCount()
}
