// Signed: Kev + claude-opus-5.5, 2026-12-17. Prior: none (new file).
// Context: the page sheet's Code tab drew the source as one plain block that scrolled sideways (Kev, build 19: "the
// code section does need to use a better formatter for readability"). It now numbers each line, wraps it, and colours
// it with CodeSyntaxHighlighter; this splits the highlighted tokens into those lines. Confidence: 0.85.
// Review: Kev + claude-opus-5.5, 2026-12-17 (code review) — a bare "<" is kept (it was dropped, and scanned to the end),
// carriage returns are line breaks, and a very long line runs on over rows ([rows]).
package app.m1k3.ai.domain.chat.artifact

object CodeLines {
    /** [source] highlighted as [language] and cut into its lines: a token over a line break is split at it. */
    fun of(
        source: String,
        language: String?,
    ): List<List<CodeToken>> {
        val lines = mutableListOf<MutableList<CodeToken>>(mutableListOf())
        // A carriage return is a line break here, alone or before a newline: never a character on a line.
        for (token in CodeSyntaxHighlighter.tokenize(source.replace(CARRIAGE, "\n"), language)) {
            token.text.split('\n').forEachIndexed { at, piece ->
                if (at > 0) lines += mutableListOf<CodeToken>()
                if (piece.isNotEmpty()) lines.last() += CodeToken(token.kind, piece)
            }
        }
        return lines
    }

    /** One row of the code view: a line's [number] on its first row, none on the rows it runs on to. */
    data class Row(
        val number: Int?,
        val tokens: List<CodeToken>,
    )

    /**
     * [lines] as the view's rows: a line longer than [width] characters runs on over several rows. One minified line
     * of 200 KB, laid out as one piece of text, could stall the phone (code review, 2026-12-17).
     */
    fun rows(
        lines: List<List<CodeToken>>,
        width: Int = ROW_WIDTH,
    ): List<Row> {
        val rows = mutableListOf<Row>()
        lines.forEachIndexed { at, line ->
            var row = mutableListOf<CodeToken>()
            var used = 0
            var first = true
            for (token in line) {
                var text = token.text
                while (text.isNotEmpty()) {
                    val room = width - used
                    val piece = text.take(room)
                    row += CodeToken(token.kind, piece)
                    used += piece.length
                    text = text.drop(piece.length)
                    if (used >= width) {
                        rows += Row(if (first) at + 1 else null, row)
                        first = false
                        row = mutableListOf()
                        used = 0
                    }
                }
            }
            if (row.isNotEmpty() || first) rows += Row(if (first) at + 1 else null, row)
        }
        return rows
    }

    /** The longest row of the code view, in characters. */
    const val ROW_WIDTH = 1_000

    private val CARRIAGE = Regex("\r\n?")

    // Blocks that hold other blocks: each child on its own line, one step in.
    private val HOLDERS =
        setOf(
            "html",
            "head",
            "body",
            "header",
            "section",
            "article",
            "main",
            "div",
            "nav",
            "aside",
            "footer",
            "ul",
            "ol",
            "dl",
            "table",
            "thead",
            "tbody",
            "tfoot",
            "tr",
            "details",
            "fieldset",
            "form",
            "figure",
            "blockquote",
            "select",
        )

    // Blocks of words: one line each, words and inline tags kept inside it.
    private val LINES =
        setOf(
            "p",
            "h1",
            "h2",
            "h3",
            "h4",
            "h5",
            "h6",
            "li",
            "dt",
            "dd",
            "td",
            "th",
            "summary",
            "legend",
            "label",
            "title",
            "figcaption",
            "option",
            "caption",
            "meta",
            "link",
            "hr",
            "br",
            "input",
            "img",
        )

    // Whose spacing is their meaning: a page with one is shown as written.
    private val AS_WRITTEN = Regex("<(?:pre|textarea|script|style)\\b", RegexOption.IGNORE_CASE)
    // A comment (to its end, or the text's), a tag, a "<" that opens nothing (kept, and never a scan to the end), words.
    private val PIECE = Regex("<!--.*?(?:-->|$)|<[^<>]*>|<|[^<]+", RegexOption.DOT_MATCHES_ALL)
    private val TAG_NAME = Regex("^</?\\s*([a-zA-Z][a-zA-Z0-9-]*)")
    private val BLANKS = Regex("\\s+")
    private const val STEP = "  "

    /**
     * [html] laid out for reading, a block a line and indented by what holds it: the brain often writes a page's
     * tags run together. For the eye only; Copy and Share take the page as written. A page with `<pre>`, a textarea,
     * a script or a style is left as it is, as is anything that does not look like tags.
     */
    fun tidyHtml(html: String): String {
        if (AS_WRITTEN.containsMatchIn(html) || '<' !in html) return html
        val out = mutableListOf<String>()
        val line = StringBuilder()
        var depth = 0

        fun flush() {
            val text = line.toString().trim()
            if (text.isNotEmpty()) out += STEP.repeat(depth) + text
            line.clear()
        }
        for (match in PIECE.findAll(html)) {
            val piece = match.value
            val name =
                TAG_NAME
                    .find(piece)
                    ?.groupValues
                    ?.get(1)
                    ?.lowercase()
            val closing = piece.startsWith("</")
            when {
                piece.startsWith("<!--") -> {
                    flush()
                    out += STEP.repeat(depth) + piece.trim()
                }

                name in HOLDERS && !closing -> {
                    flush()
                    out += STEP.repeat(depth) + piece
                    depth++
                }

                name in HOLDERS -> {
                    flush()
                    depth = (depth - 1).coerceAtLeast(0)
                    out += STEP.repeat(depth) + piece
                }

                name in LINES && !closing -> {
                    flush()
                    line.append(piece)
                }

                name in LINES -> {
                    line.append(piece)
                    flush()
                }

                name != null -> {
                    line.append(piece)
                }

                // Words: their runs of space and line breaks become one space.
                else -> {
                    line.append(piece.replace(BLANKS, " "))
                }
            }
        }
        flush()
        return out.joinToString("\n")
    }

    /** The language [artifact] is coloured as: its fence's own name for generic code, else its kind; null for none. */
    fun language(artifact: CodeArtifact): String? =
        when (artifact.language) {
            CodeArtifact.Language.Code -> artifact.languageLabel
            else -> artifact.language.label
        }
}
