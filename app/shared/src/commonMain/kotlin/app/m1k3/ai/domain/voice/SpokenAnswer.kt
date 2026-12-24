package app.m1k3.ai.domain.voice

import app.m1k3.ai.domain.chat.markdown.Fences
import app.m1k3.ai.domain.tools.web.WebGrounding

/**
 * What voice mode says for an answer. Its words are said; its code and its pages never are. Each block of code,
 * page or `<artifact>` becomes one line, [ON_SCREEN], as on the Mac (`AnswerBlockSpeech.onScreen`). Any markup
 * left in the prose (a tag, a `<style>` body, a CSS rule) is dropped, and what remains goes through
 * [SpeechTextPolish].
 *
 * While the answer is still being written, [early] gives the first sentence once the answer has moved well past it
 * in plain words. M1K3 can start talking before the brain has finished, and a page is never talked over while it is
 * being written. When the answer lands, [rest] is what is left to say.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-17. Prior: none (new file).
 * Context: Kev, testing build 19 on the Pixel: "voice does still read some html tags and CSS", and "voice should
 * only read artifacts when it's fully generated". [SpeechTextPolish] removed only fences that had closed, so a page
 * cut short, a bare document or a `<style>` in the prose was read out tag by tag.
 * Confidence: 0.75. The rules are tested; how early is early enough ([LOOKAHEAD]) needs a phone to judge.
 */
object SpokenAnswer {
    /** Said in place of code or a page: the words the Mac and the iPhone use. */
    const val ON_SCREEN = "I've put that on screen."

    /** How far the answer must have gone past its first sentence, in plain words, before that sentence is said. */
    const val LOOKAHEAD = 40

    private val think = Regex("""< *think *>.*?< */ *think *>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val thinkUnclosed = Regex("""< *think *>.*$""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val artifact = Regex("""<artifact[^>]*>.*?</artifact>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val artifactUnclosed = Regex("""<artifact[^>]*>.*$""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val styleOrScript =
        Regex("""<(style|script)\b[^>]*>.*?(?:</\1\s*>|$)""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val documentStart = Regex("""^[ \t]*(?:<!doctype html|<html\b)""", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))
    private val blockTag =
        Regex(
            """</?(?:p|div|br|hr|h[1-6]|li|ul|ol|dl|dt|dd|tr|td|th|table|section|article|header|footer|main|aside|nav|blockquote|details|summary|fieldset|legend|label|figure|figcaption|form)\b[^<>]*/?>""",
            RegexOption.IGNORE_CASE,
        )
    private val anyTag = Regex("""</?[a-zA-Z][a-zA-Z0-9-]*(?:\s[^<>]*)?/?>""")
    private val oneLineRule = Regex("""^[ \t]*[^\s{}][^{}\n]*\{[^{}\n]*\}[ \t]*$""")
    private val ruleOpens = Regex("""^[ \t]*[^\s{}][^{}\n]*\{[ \t]*$""")
    private val repeatedOnScreen = Regex("""(${Regex.escape(ON_SCREEN)})(?:\s*${Regex.escape(ON_SCREEN)})+""")

    // What says the answer is not plain talk yet: code, markup, a tool call. Nothing goes early past one of these.
    private val notTalk = Regex("""```|<[a-zA-Z/!?]|\{""")
    private val opensAsStructure = Regex("""^(?:#|[*+-][ \t]|\d+[.)][ \t]|\|)""")

    // A sentence ends at a terminator followed by a space: "3.5" and "e.g" mid-word are not ends.
    private val sentenceEnd = Regex("""[.!?…](?=\s)""")
    private val blanks = Regex("""\s+""")

    /** The whole of [answer] as voice says it. Saying it twice gives the same words. */
    fun of(answer: String): String {
        var text = WebGrounding.withoutFooter(answer)
        text = text.replace(think, "").replace(thinkUnclosed, "")
        text = text.replace(artifact, ON_SCREEN).replace(artifactUnclosed, ON_SCREEN)
        text = withoutFences(text)
        text = withoutDocument(text)
        text = text.replace(styleOrScript, "").replace(blockTag, " ").replace(anyTag, "")
        text = withoutCssRules(text)
        text = text.replace(repeatedOnScreen, "$1")
        return SpeechTextPolish.polish(text)
    }

    /**
     * The first sentence of an answer still being written, to say now; null while there is none to say yet. Only plain
     * talk goes early: a sentence followed, so far, by [LOOKAHEAD] characters with no code, markup or tool call in
     * them. A list or a heading at the start waits for the whole answer.
     */
    fun early(partial: String): String? {
        val text = partial.trimStart()
        if (notTalk.containsMatchIn(text) || opensAsStructure.containsMatchIn(text)) return null
        val end = sentenceEnd.findAll(text).firstOrNull { endsSentence(text, it.range.first) } ?: return null
        val sentence = text.substring(0, end.range.last + 1)
        if (text.substring(end.range.last + 1).trim().length < LOOKAHEAD) return null
        return SpeechTextPolish.polish(sentence).ifBlank { null }
    }

    /**
     * What is left to say of the finished [answer] once [said] (from [early]) has been said. An answer whose words
     * no longer start with [said] (a tool ran, and the brain wrote again) is said whole: hearing a sentence twice is
     * better than missing the answer.
     */
    fun rest(
        answer: String,
        said: String,
    ): String {
        val whole = of(answer)
        val flatWhole = whole.replace(blanks, " ").trim()
        val flatSaid = said.replace(blanks, " ").trim()
        if (flatSaid.isEmpty() || !flatWhole.startsWith(flatSaid)) return whole
        return flatWhole.removePrefix(flatSaid).trim()
    }

    // Short words a full stop follows without ending a sentence: "Dr. Patel", "e.g. a fleece".
    private val ABBREVIATIONS = setOf("dr", "mr", "mrs", "ms", "st", "mt", "e.g", "i.e", "etc", "vs", "approx", "no", "fig", "jr", "sr", "prof")

    /** Whether the terminator at [at] ends a sentence: not after an abbreviation, and followed by a capital or a digit. */
    private fun endsSentence(
        text: String,
        at: Int,
    ): Boolean {
        if (text[at] == '.') {
            val word = text.substring(0, at).takeLastWhile { !it.isWhitespace() }.trimStart('(', '"', '\'').lowercase()
            if (word in ABBREVIATIONS || (word.length == 1 && word[0].isLetter())) return false
        }
        val next = text.substring(at + 1).trimStart().firstOrNull() ?: return true
        return next.isUpperCase() || next.isDigit() || next in "\"'“‘("
    }

    /** Each fenced block, closed or cut off, as one [ON_SCREEN] line. */
    private fun withoutFences(text: String): String {
        val lines = text.split("\n")
        val out = mutableListOf<String>()
        var i = 0
        while (i < lines.size) {
            val opening = Fences.opening(lines[i])
            if (opening == null) {
                out += lines[i]
                i++
                continue
            }
            i++
            while (i < lines.size && !Fences.closes(lines[i], opening.ticks)) i++
            i++ // past the closing line, or the end
            out += ON_SCREEN
        }
        return out.joinToString("\n")
    }

    /** A whole document left bare in the answer (doctype or `<html>` at a line's start, to its last `</html>` or the end). */
    private fun withoutDocument(text: String): String {
        val start = documentStart.find(text)?.range?.first ?: return text
        val close = text.lastIndexOf("</html>", ignoreCase = true)
        val end = if (close >= start) close + "</html>".length else text.length
        return text.substring(0, start).trimEnd() + "\n\n" + ON_SCREEN + "\n\n" + text.substring(end).trimStart()
    }

    /** CSS left in the prose: a one-line rule, or a rule from its `{` line to the line that closes it. */
    private fun withoutCssRules(text: String): String {
        val out = mutableListOf<String>()
        var inRule = false
        for (line in text.split("\n")) {
            when {
                inRule -> {
                    if ('}' in line) inRule = false
                }

                oneLineRule.matches(line) -> {}

                ruleOpens.matches(line) -> {
                    inRule = true
                }

                else -> {
                    out += line
                }
            }
        }
        return out.joinToString("\n")
    }
}
