package app.m1k3.ai.domain.chat

import kotlin.math.ceil

/** One token of bionic text: [bold] is drawn bold, [rest] as it was. Either may be empty. */
data class BionicRun(
    val bold: String,
    val rest: String,
)

/**
 * Bionic reading: the first letters of each word are drawn bold, so the eye
 * lands on word starts. A reading aid some dyslexic and ADHD readers find
 * helps. Pure splitting; the screen turns the runs into styled text. Putting
 * every run's bold and rest back together gives the original text exactly.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-05
 * Prior: none (new file). A port of the Mac's `BionicTextFormatter`
 * (macos/Sources/M1K3Chat, Kev + claude-sonnet-4-6, 2026-06-08): the same
 * schedule and the same token rule.
 * Context: Kev, 2026-12-05: "in parity with the iPhone on text - we also need
 * our Default Serif font, dyslexia, bionic reader".
 * Confidence: 0.85. One difference from the Mac: a Kotlin Char is a UTF-16
 * unit, not a whole character, so an accent written as a separate mark is
 * kept with its letter here by hand. A letter outside the basic plane (rare
 * scripts) is not counted as a letter and so is never bold.
 */
object BionicText {
    /** How many leading letters to embolden in a word of [letterCount] letters: 1–3 → 1, 4–6 → 2, 7+ → about 40%. */
    fun boldPrefixCount(letterCount: Int): Int =
        when {
            letterCount <= 0 -> 0
            letterCount <= 3 -> 1
            letterCount <= 6 -> 2
            else -> ceil(letterCount * 0.4).toInt()
        }

    /**
     * Split [text] into runs, in order. A run of whitespace passes through
     * with nothing bold. In any other token the leading letters count as the
     * word, and whatever follows them (digits, punctuation) stays in `rest`.
     */
    fun runs(text: String): List<BionicRun> {
        val result = mutableListOf<BionicRun>()
        var index = 0
        while (index < text.length) {
            val isSpace = text[index].isWhitespace()
            var end = index
            while (end < text.length && text[end].isWhitespace() == isSpace) end++
            val token = text.substring(index, end)
            result += if (isSpace) BionicRun("", token) else splitWord(token)
            index = end
        }
        return result
    }

    private fun splitWord(token: String): BionicRun {
        // Where each leading letter ends, counting the marks that sit on it as part of it.
        val letterEnds = mutableListOf<Int>()
        var i = 0
        while (i < token.length && token[i].isLetter()) {
            i++
            while (i < token.length && token[i].isCombiningMark()) i++
            letterEnds += i
        }
        val bold = boldPrefixCount(letterEnds.size)
        val split = if (bold == 0) 0 else letterEnds[bold - 1]
        return BionicRun(token.substring(0, split), token.substring(split))
    }

    private fun Char.isCombiningMark(): Boolean =
        when (category) {
            CharCategory.NON_SPACING_MARK, CharCategory.ENCLOSING_MARK, CharCategory.COMBINING_SPACING_MARK -> true
            else -> false
        }
}
