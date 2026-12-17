package app.m1k3.ai.domain.read

import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max

/*
 * Signed: Kev + claude-opus-5.5, 2026-12-17. Prior: ports the Mac's ReadCompressor.swift
 * (Kev + claude-opus-5.5, 2026-11-14, Confidence 0.7: the passage size, the lead rule and the neighbour fill
 * are starting points the blind set scores; one review the same day folded the length-sum budget check and
 * the CJK sentence marks in).
 * Context: Kev, 17 Dec: Android reads documents (the Mac's measured read route, 50/53 on its blind set with
 * the 12B). The read route's second stage: a cleaned text fitted to a character budget so a long paste still
 * reaches a small window with room for the answer. EXTRACTIVE (the strategy the Mac ships): passages of up to
 * ~600 characters (paragraph, then line, then sentence, then hard cut), BM25 against the question over crudely
 * stemmed words, the lead passage when it is short, the best hits and the passage after each, rendered in the
 * document's order with "[...]" where something was left out; a question that shares no word with the text
 * gets passages spread evenly across it (van der Corput). HEAD and FILLED ride along: the Mac's tests pin both.
 * No embedder on purpose: this runs the same on the Mac, the phone's hashing store and a clip with no index.
 * Confidence: 0.75. DEVIATIONS from Swift, all toward a stricter budget: lengths are UTF-16 units where Swift
 * counts graphemes, so a text that fits here fits there; a hard slice never splits a surrogate pair; the
 * even spread rounds half UP as Swift does (Kotlin's `round` is half to even, which would move a pick);
 * words split on `Char.isLetterOrDigit` (Swift's `isNumber` also takes fractions and numerals, and a letter
 * outside the BMP reads as a separator). Open: CJK has no spaces, so BM25 reads a run as one word and such text
 * falls to the even spread, as on the Mac.
 * Review: Kev + claude-opus-5.5, 2026-12-17 — a word stays open across combining marks, spacing marks, enclosing marks, letter and other numerals and surrogate halves, so "हिन्दी" and a decomposed "café" are one term each.
 */
object ReadCompressor {
    enum class Strategy {
        /** The start of the text, cut at a word, marked. */
        HEAD,

        /** The passages that answer the question, their neighbours, and the lead; the strategy the Mac ships. */
        EXTRACTIVE,

        /** EXTRACTIVE, then the rest of the budget spent on passages spread across the text: more coverage, more prefill. */
        FILLED,
    }

    /**
     * What the brain will read.
     * @property cut True when anything was left out.
     */
    data class Fit(
        val text: String,
        val cut: Boolean,
        val keptPassages: Int,
        val totalPassages: Int,
    )

    const val GAP_MARKER = "[\u2026]"
    internal const val PASSAGE_SEPARATOR = "\n\n"

    /** Passages are packed up to this many characters; longer units are split. */
    internal const val PASSAGE_TARGET = 600

    /** The lead passage rides along only when it costs at most this share of the budget (1 in 4). */
    private const val LEAD_SHARE = 4

    fun fit(
        text: String,
        question: String,
        budget: Int,
        strategy: Strategy,
    ): Fit {
        if (text.length <= budget) return Fit(text, cut = false, keptPassages = 1, totalPassages = 1)
        if (budget <= GAP_MARKER.length + PASSAGE_SEPARATOR.length) {
            return Fit("", cut = true, keptPassages = 0, totalPassages = 1)
        }
        return when (strategy) {
            Strategy.HEAD -> {
                Fit(headCut(text, budget), cut = true, keptPassages = 1, totalPassages = 1)
            }

            Strategy.EXTRACTIVE, Strategy.FILLED -> {
                extractive(passages(text), question, budget, fill = strategy == Strategy.FILLED)
            }
        }
    }

    // MARK: - Head

    /** The start of [text], cut at the last whitespace (when one is near) and marked. */
    internal fun headCut(
        text: String,
        budget: Int,
    ): String {
        val suffix = PASSAGE_SEPARATOR + GAP_MARKER
        val room = budget - suffix.length
        if (room <= 0) return ""
        var head = text.takeWhole(room)
        val space = head.indexOfLast { it.isWhitespace() }
        if (space >= 0 && head.length - space < 200) head = head.substring(0, space)
        val trimmed = head.trim()
        return if (trimmed.isEmpty()) "" else trimmed + suffix
    }

    // MARK: - Passages

    private val paragraphBreak = Regex("\n[ \\t]*\n")

    /**
     * Paragraphs packed into passages of up to [PASSAGE_TARGET] characters. A paragraph longer than that is
     * split by lines, then sentences, then hard at the target.
     */
    internal fun passages(text: String): List<String> {
        val paragraphs = paragraphBreak.split(text).map { it.trim() }.filter { it.isNotEmpty() }
        return pack(paragraphs.flatMap(::splitToFit), PASSAGE_SEPARATOR)
    }

    private fun splitToFit(paragraph: String): List<String> {
        if (paragraph.length <= PASSAGE_TARGET) return listOf(paragraph)
        val lines = paragraph.split("\n").filter { it.isNotEmpty() }
        if (lines.size > 1) return pack(lines.flatMap(::splitToFit), "\n")
        val sentences = sentences(paragraph)
        if (sentences.size > 1) return pack(sentences.flatMap(::splitToFit), " ")
        // One run-on with no sentence ends: hard slices, never through half a surrogate pair.
        val slices = ArrayList<String>()
        var rest = paragraph
        while (rest.isNotEmpty()) {
            val slice = rest.takeWhole(PASSAGE_TARGET)
            slices += slice
            rest = rest.substring(slice.length)
        }
        return slices
    }

    /** Greedy packing in order: units joined while the joined piece stays within the target. */
    private fun pack(
        units: List<String>,
        joiner: String,
    ): List<String> {
        val packed = ArrayList<String>()
        var current = ""
        for (unit in units) {
            if (current.isEmpty()) {
                current = unit
            } else if (current.length + joiner.length + unit.length <= PASSAGE_TARGET) {
                current += joiner + unit
            } else {
                packed += current
                current = unit
            }
        }
        if (current.isNotEmpty()) packed += current
        return packed
    }

    private const val SENTENCE_ENDS = ".!?"
    private const val CJK_SENTENCE_ENDS = "\u3002\uFF01\uFF1F"

    /** Sentences: a cut after `.`, `!` or `?` followed by whitespace, or straight after `\u3002\uFF01\uFF1F`. */
    internal fun sentences(text: String): List<String> {
        val sentences = ArrayList<String>()
        val current = StringBuilder()
        var previousEnds = false

        fun flush() {
            val trimmed = current.toString().trim { it.isHorizontalSpace() }
            if (trimmed.isNotEmpty()) sentences += trimmed
            current.clear()
            previousEnds = false
        }
        for (character in text) {
            if (previousEnds && character.isWhitespace()) {
                flush()
                continue
            }
            current.append(character)
            previousEnds = character in SENTENCE_ENDS
            // CJK runs on without a space: the mark itself ends the sentence.
            if (character in CJK_SENTENCE_ENDS) flush()
        }
        flush()
        return sentences
    }

    // MARK: - Extractive

    private fun extractive(
        passages: List<String>,
        question: String,
        budget: Int,
        fill: Boolean,
    ): Fit {
        val total = passages.size
        val scores = Bm25.scores(terms(question), passages.map(::terms))
        val lengths = passages.map { it.length }
        val chosen = HashSet<Int>()

        // The rendered length from the passages' lengths alone, so a huge paste with many hits costs one
        // count per passage, not a re-render per candidate.
        fun tryAdd(index: Int) {
            if (index !in passages.indices || index in chosen) return
            chosen += index
            if (renderedLength(lengths, chosen) > budget) chosen -= index
        }

        passages.firstOrNull()?.let { if (it.length <= budget / LEAD_SHARE) tryAdd(0) }

        // Best first; a tie keeps the document's order.
        val hits = scores.indices.filter { scores[it] > 0 }.sortedWith(compareBy({ -scores[it] }, { it }))
        if (hits.isEmpty()) {
            // Nothing in common with the question: an even spread over the whole text.
            val average = max(1, passages.sumOf { it.length } / max(1, total))
            val slots = max(1, budget / (average + PASSAGE_SEPARATOR.length + GAP_MARKER.length))
            val picks =
                if (slots >= total) {
                    (0 until total).toList()
                } else {
                    (0 until slots).map { slot ->
                        if (slots == 1) 0 else floor(slot.toDouble() * (total - 1) / (slots - 1) + 0.5).toInt()
                    }
                }
            picks.forEach(::tryAdd)
        } else {
            hits.forEach(::tryAdd)
            for (hit in hits) if (hit in chosen) tryAdd(hit + 1)
        }
        if (fill) spreadOrder(total).forEach(::tryAdd)

        if (chosen.isEmpty()) {
            // Even the best passage is over the budget: its start, marked.
            val best = hits.firstOrNull()?.let { passages[it] } ?: passages.firstOrNull() ?: ""
            val text = headCut(best, budget - GAP_MARKER.length - PASSAGE_SEPARATOR.length)
            val lead = if (hits.firstOrNull() == 0) "" else GAP_MARKER + PASSAGE_SEPARATOR
            return Fit(
                text = if (text.isEmpty()) "" else lead + text,
                cut = true,
                keptPassages = if (text.isEmpty()) 0 else 1,
                totalPassages = total,
            )
        }
        return Fit(render(passages, chosen), cut = chosen.size < total, keptPassages = chosen.size, totalPassages = total)
    }

    /**
     * Every index of [count] once, in an order that covers the whole range evenly at any point it is
     * stopped: 0, the middle, the quarters, the eighths... (van der Corput, base 2).
     */
    internal fun spreadOrder(count: Int): List<Int> {
        if (count <= 0) return emptyList()
        val seen = HashSet<Int>()
        val order = ArrayList<Int>()
        var step = 0
        while (order.size < count && step < count * 64) {
            var fraction = 0.0
            var denominator = 1.0
            var bits = step
            while (bits > 0) {
                denominator *= 2
                fraction += (bits and 1) / denominator
                bits = bits shr 1
            }
            val index = minOf(count - 1, (fraction * count).toInt())
            if (seen.add(index)) order += index
            step++
        }
        for (index in 0 until count) if (index !in seen) order += index
        return order
    }

    /** `render(passages, chosen).length`, from the lengths. */
    internal fun renderedLength(
        lengths: List<Int>,
        chosen: Set<Int>,
    ): Int {
        val ordered = chosen.sorted()
        var parts = 0
        var characters = 0
        var previous: Int? = null
        for (index in ordered) {
            val skipped = previous?.let { index > it + 1 } ?: (index > 0)
            if (skipped) {
                parts += 1
                characters += GAP_MARKER.length
            }
            parts += 1
            characters += lengths[index]
            previous = index
        }
        if (ordered.isNotEmpty() && ordered.last() < lengths.size - 1) {
            parts += 1
            characters += GAP_MARKER.length
        }
        return characters + max(0, parts - 1) * PASSAGE_SEPARATOR.length
    }

    /** The chosen passages in document order, `[...]` wherever a run of passages is left out. */
    internal fun render(
        passages: List<String>,
        chosen: Set<Int>,
    ): String {
        val ordered = chosen.sorted()
        val parts = ArrayList<String>()
        var previous: Int? = null
        for (index in ordered) {
            val skipped = previous?.let { index > it + 1 } ?: (index > 0)
            if (skipped) parts += GAP_MARKER
            parts += passages[index]
            previous = index
        }
        if (ordered.isNotEmpty() && ordered.last() < passages.size - 1) parts += GAP_MARKER
        return parts.joinToString(PASSAGE_SEPARATOR)
    }

    // MARK: - Words

    private val stopwords =
        setOf(
            "a",
            "an",
            "the",
            "is",
            "are",
            "was",
            "were",
            "be",
            "been",
            "to",
            "of",
            "and",
            "or",
            "in",
            "on",
            "at",
            "for",
            "with",
            "what",
            "which",
            "who",
            "whom",
            "when",
            "where",
            "why",
            "how",
            "much",
            "many",
            "does",
            "do",
            "did",
            "it",
            "its",
            "this",
            "that",
            "these",
            "those",
            "i",
            "you",
            "he",
            "she",
            "we",
            "they",
            "my",
            "your",
            "our",
            "their",
            "from",
            "by",
            "as",
            "about",
            "can",
            "could",
            "would",
            "should",
            "will",
            "me",
            "tell",
            "please",
            "there",
            "any",
            "some",
            "if",
            "than",
            "then",
            "so",
            "not",
            "no",
            "yes",
            "has",
            "have",
            "had",
            "say",
            "said",
            "text",
            "doc",
            "document",
            "get",
        )

    /** Lowercased word stems of [text], stopwords out. */
    internal fun terms(text: String): List<String> {
        val words = ArrayList<String>()
        val word = StringBuilder()
        for (character in text.lowercase()) {
            if (character.isLetterOrDigit() || (word.isNotEmpty() && character.continuesWord())) {
                word.append(character)
            } else if (word.isNotEmpty()) {
                words += word.toString()
                word.clear()
            }
        }
        if (word.isNotEmpty()) words += word.toString()
        return words.filter { it !in stopwords }.map(::stem)
    }

    /** What may follow a word's first character: marks (Hindi vowel signs, a decomposed accent), numerals, surrogate halves. */
    private fun Char.continuesWord(): Boolean =
        isSurrogate() ||
            when (category) {
                CharCategory.NON_SPACING_MARK,
                CharCategory.COMBINING_SPACING_MARK,
                CharCategory.ENCLOSING_MARK,
                CharCategory.LETTER_NUMBER,
                CharCategory.OTHER_NUMBER,
                -> true

                else -> false
            }

    /** Crude and identical on both sides: "parking" to "park", "costs" to "cost", "ferries" to "ferry". */
    internal fun stem(word: String): String {
        if (word.length <= 4) return word
        return when {
            word.endsWith("ies") -> {
                word.dropLast(3) + "y"
            }

            word.endsWith("sses") -> {
                word.dropLast(2)
            }

            word.endsWith("ing") -> {
                word.dropLast(3)
            }

            word.endsWith("ed") -> {
                word.dropLast(2)
            }

            word.endsWith("s") && !word.endsWith("ss") && !word.endsWith("us") && !word.endsWith("is") -> {
                word.dropLast(1)
            }

            else -> {
                word
            }
        }
    }
}

/** Okapi BM25 over pre-tokenised passages (k1 1.2, b 0.75). */
internal object Bm25 {
    fun scores(
        query: List<String>,
        passages: List<List<String>>,
    ): List<Double> {
        val count = passages.size.toDouble()
        if (count <= 0 || query.isEmpty()) return List(passages.size) { 0.0 }
        val lengths = passages.map { it.size.toDouble() }
        val average = max(1.0, lengths.sum() / count)
        val frequency = HashMap<String, Double>()
        for (passage in passages) {
            for (term in passage.toSet()) frequency[term] = (frequency[term] ?: 0.0) + 1
        }
        val unique = query.toSet()
        return passages.indices.map { index ->
            val counts = HashMap<String, Double>()
            for (term in passages[index]) {
                if (term in unique) counts[term] = (counts[term] ?: 0.0) + 1
            }
            var score = 0.0
            for (term in unique) {
                val tf = counts[term] ?: continue
                val df = frequency[term] ?: continue
                val idf = ln(1 + (count - df + 0.5) / (df + 0.5))
                val norm = tf * 2.2 / (tf + 1.2 * (0.25 + 0.75 * lengths[index] / average))
                score += idf * norm
            }
            score
        }
    }
}
