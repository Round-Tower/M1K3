package app.m1k3.ai.domain.recorder

import app.m1k3.ai.domain.read.ReadCompressor

/** Where in a recording something was said. [atMs] is null when its words have no times (a brain wrote them down). */
data class Moment(
    val startedAt: Long,
    val title: String,
    val atMs: Long?,
)

/**
 * Finds the sentence of a recording that an answer came from, so it can be heard and checked: what M1K3 writes down is a
 * draft, and the sound is the record (ADR 0013).
 *
 * By shared words, not by a model: the sentence with the most of the answer's and the question's words, and none at all when
 * fewer than [ENOUGH] are shared or none of them is new in the answer. A chip that plays the wrong thing is worse than no chip.
 *
 * Signed: Kev + claude-opus-5-6, 2026-12-31
 * Prior: none (new file).
 * Context: Kev: "start with EmbeddingGemma 2 and asking recordings".
 * Confidence: 0.7. The rules are tested; whether two shared words is the right bar on real talk has not been measured.
 * Review: Kev + claude-opus-5-6, 2026-12-31 (its pre-push review) — the answer must add a word of its own, a time is borrowed from no
 * further than three words back, and stretches overlap. Confidence 0.75.
 */
object RecordingMoments {
    /** A little before the sentence, so its first word is not clipped. */
    const val LEAD_MS = 700L

    /** The place of a word whose moment is not known, in a list of times. */
    const val UNKNOWN = -1

    /** How many different words that carry meaning a sentence must share. */
    const val ENOUGH = 2

    /** Speech written down with no full stops is looked at this many words at a time. */
    const val STRETCH_WORDS = 14

    /** One passage of a recording's transcript; [firstWord] is its first word's place in what was said (below zero: still the title). */
    data class Heard(
        val startedAt: Long,
        val title: String,
        val text: String,
        val firstWord: Int,
    )

    private val space = Regex("\\s+")

    fun words(text: String): List<String> = text.split(space).filter { it.isNotEmpty() }

    /** Every passage of one recording, in order, each knowing where it starts. They were filed with the title in front ([RecorderCopy.filed]). */
    fun passages(
        startedAt: Long,
        title: String,
        passages: List<String>,
    ): List<Heard> {
        var next = -words("$title.").size
        return passages.map { text -> Heard(startedAt, title, text, next).also { next += words(text).size } }
    }

    /** [times] gives a recording's word times, one a word of what was said, or null when it has none. */
    fun pick(
        question: String,
        answer: String,
        heard: List<Heard>,
        times: (startedAt: Long) -> List<Int>?,
    ): Moment? {
        val answered = ReadCompressor.terms(answer).toSet()
        val asked = ReadCompressor.terms(question).toSet()
        var best: Pair<Heard, IntRange>? = null
        var most = ENOUGH - 1
        for (passage in heard) {
            for (sentence in sentences(passage)) {
                val here = ReadCompressor.terms(words(passage.text).slice(sentence).joinToString(" ")).toSet()
                val shared = here.count { it in answered || it in asked }
                // Something the answer adds, not only the question said back: "I couldn't find the garden invoice" is from nowhere.
                if (shared > most && here.any { it in answered && it !in asked }) {
                    most = shared
                    best = passage to sentence
                }
            }
        }
        val (passage, sentence) = best ?: return null
        return Moment(passage.startedAt, passage.title, at(passage.firstWord + sentence.first, times(passage.startedAt), wordsIn(passage, heard)))
    }

    private fun wordsIn(
        passage: Heard,
        heard: List<Heard>,
    ): Int = heard.filter { it.startedAt == passage.startedAt }.maxOf { it.firstWord + words(it.text).size }

    private fun at(
        word: Int,
        times: List<Int>?,
        atLeast: Int,
    ): Long? {
        // Times for fewer words than were filed belong to some other writing-down of this recording.
        if (times == null || times.size < atLeast) return null
        val known = (word downTo (word - NEAR_WORDS).coerceAtLeast(0)).firstOrNull { times[it] != UNKNOWN } ?: return null
        return (times[known] - LEAD_MS).coerceAtLeast(0)
    }

    /** The places, in [passage]'s own words, of each sentence of what was said: the title is not one. */
    private fun sentences(passage: Heard): List<IntRange> {
        val all = words(passage.text)
        val out = mutableListOf<IntRange>()
        var from = (-passage.firstWord).coerceAtLeast(0)
        for (i in from until all.size) {
            val ends = all[i].last() in ".?!…"
            if (ends || i - from + 1 >= LONGEST || i == all.lastIndex) {
                if (i - from + 1 > STRETCH_WORDS * 2) {
                    // Half over each other, so what belongs together is together in one of them.
                    (from..i step STRETCH_WORDS / 2).mapTo(out) { it..minOf(it + STRETCH_WORDS - 1, i) }
                } else {
                    out += from..i
                }
                from = i + 1
            }
        }
        return out
    }

    private const val LONGEST = 60

    /** How far back a known time may stand in for a word's own. Further, and it is the wrong moment: better none. */
    private const val NEAR_WORDS = 3
}
