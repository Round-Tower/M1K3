package app.m1k3.ai.domain.voice

/**
 * What TTS actually SPEAKS should never be the raw chat text — markdown
 * markers, code fences, citation-shaped links and bare URLs all read as
 * garbage aloud. Port of the Mac's `SpeechTextPolish.swift`: a pure text
 * transform so voice mode (and "speak replies aloud") can sanitize a turn's
 * answer before it reaches a [Speaker], regardless of which one.
 *
 * Deliberately conservative: it strips the *markup*, never the meaning — a
 * think-block is dropped whole (that's reasoning the user never asked to
 * hear), everything else keeps its words and loses only the punctuation that
 * exists for a reader's eyes.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.75 for what I
 * added (pure and tested; heard on no phone yet). Prior: Unknown; the first
 * port (emphasis, code, links, URLs, think blocks) is not mine.
 * Context: Kev, listening to Big on the Pixel 9a: "it's speaking some
 * markdown formatting". The first port had no rule for list markers,
 * headings, rules, tables, quotes or strikethrough, its italic rule ate
 * arithmetic stars, and its underscore rule ate snake_case. The rules and
 * their order are now the Mac's `flattenMarkdown` and `flattenTables`. Not
 * ported: the Mac's source-block, citation, emoji and own-name passes.
 */
object SpeechTextPolish {
    private val lines = setOf(RegexOption.MULTILINE)

    private val thinkBlock =
        Regex("""< *think *>.*?< */ *think *>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val fencedCode = Regex("""```.*?```""", RegexOption.DOT_MATCHES_ALL)

    // *** / --- / ___ alone on a line: document structure, not speech. Before
    // the emphasis rules, which would read a bare *** as an unfinished italic.
    private val thematicBreak = Regex("""^[ \t]*[-*_]{3,}[ \t]*$""", lines)
    private val markdownLink = Regex("""\[([^\]]+)]\(([^)\s]+)\)""")
    private val boldEmphasis = Regex("""\*\*([^*]+)\*\*""")

    // Only a properly paired *word* whose content touches both stars, so
    // arithmetic ("2 * 3") and the "* " list marker survive this rule.
    private val italicEmphasis = Regex("""(^|[\s(\[])\*(\S(?:[^*\n]*\S)?|\S)\*(?=$|[\s).,;:!?\]])""", lines)

    // The same pairing for _word_, so snake_case names keep their underscores.
    private val underlineEmphasis = Regex("""(^|[\s(\[])_(\S(?:[^_\n]*\S)?|\S)_(?=$|[\s).,;:!?\]])""", lines)
    private val strikethrough = Regex("""~~([^~\n]+)~~""")
    private val inlineCode = Regex("""`([^`\n]+)`""")

    // The marker needs its space: "-5 degrees" and "well-known" are not list
    // items. Horizontal whitespace only, or it would eat the blank line before a list.
    private val listMarker = Regex("""^[ \t]{0,3}[*+-][ \t]+""", lines)
    private val heading = Regex("""^[ \t]{0,3}#{1,6}[ \t]+""", lines)
    private val quoteMarker = Regex("""^[ \t]{0,3}>[ \t]?""", lines)

    // A bold that never closed (a sentence cut mid-stream) or opened: the
    // double star is never speech.
    private val strayBold = Regex("""\*\*+""")

    // Host only: capture the domain, then swallow URL-safe path/query chars —
    // deliberately excluding sentence punctuation (. , ! ? ; :) so a trailing
    // full stop stays the SENTENCE's, not the URL's.
    private val bareUrl = Regex("""https?://([a-zA-Z0-9.-]+)(?:[\w/?=&%~+#-]*)""")
    private val blankLineRun = Regex("""\n{3,}""")
    private val horizontalWhitespaceRun = Regex("""[ \t]{2,}""")
    private val spaceAtLineEdge = Regex("""[ \t]+\n|\n[ \t]+""")

    fun polish(raw: String): String {
        if (raw.isBlank()) return ""
        return flattenTables(raw.replace(thinkBlock, "").replace(fencedCode, ""))
            .replace(thematicBreak, "")
            .replace(markdownLink, "$1")
            .replace(boldEmphasis, "$1")
            .replace(italicEmphasis, "$1$2")
            .replace(underlineEmphasis, "$1$2")
            .replace(strikethrough, "$1")
            .replace(inlineCode, "$1")
            .replace(listMarker, "")
            .replace(heading, "")
            .replace(quoteMarker, "")
            .replace(strayBold, "")
            .replace(bareUrl, "$1")
            .replace(horizontalWhitespaceRun, " ")
            .replace(spaceAtLineEdge, "\n")
            .replace(blankLineRun, "\n\n")
            .trim()
    }

    /**
     * Tables are visual. The separator row (`|---|:--:|`) goes with its line
     * break; a row that opens or closes with a pipe speaks its cells as one
     * sentence ("Tea, less."). A pipe in the middle of prose is left alone.
     */
    private fun flattenTables(text: String): String =
        text
            .split('\n')
            .mapNotNull { line ->
                val trimmed = line.trim()
                when {
                    isTableSeparator(trimmed) -> null
                    trimmed.startsWith("|") || trimmed.endsWith("|") -> spokenRow(trimmed)
                    else -> line
                }
            }.joinToString("\n")

    private fun isTableSeparator(line: String): Boolean = line.contains('|') && line.contains('-') && line.all { it in "|:- \t" }

    private fun spokenRow(line: String): String {
        val cells = line.split('|').map { it.trim() }.filter { it.isNotEmpty() }
        if (cells.isEmpty()) return ""
        val sentence = cells.joinToString(", ")
        return if (sentence.last() in ".!?") sentence else "$sentence."
    }
}
