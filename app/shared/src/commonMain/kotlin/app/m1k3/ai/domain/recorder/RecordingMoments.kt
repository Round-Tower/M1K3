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
 * fewer than [ENOUGH] are shared. A chip that plays the wrong thing is worse than no chip.
 *
 * Signed: Kev + claude-opus-5-6, 2026-12-31
 * Prior: none (new file).
 * Context: Kev: "start with EmbeddingGemma 2 and asking recordings".
 * Confidence: 0.7. The rules are tested; whether two shared words is the right bar on real talk has not been measured.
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
                if (shared > most) {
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
        val known = (word downTo 0).firstOrNull { times[it] != UNKNOWN } ?: return null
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
                    (from..i step STRETCH_WORDS).mapTo(out) { it..minOf(it + STRETCH_WORDS - 1, i) }
                } else {
                    out += from..i
                }
                from = i + 1
            }
        }
        return out
    }

    private const val LONGEST = 60
}
