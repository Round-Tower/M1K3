// Signed: Kev + claude-opus-5.5, 2026-12-17. Prior: none (new file).
// Context: the page sheet's Code tab drew the source as one plain block that scrolled sideways (Kev, build 19: "the
// code section does need to use a better formatter for readability"). It now numbers each line, wraps it, and colours
// it with CodeSyntaxHighlighter; this splits the highlighted tokens into those lines. Confidence: 0.85.
package app.m1k3.ai.domain.chat.artifact

object CodeLines {
    /** [source] highlighted as [language] and cut into its lines: a token over a line break is split at it. */
    fun of(
        source: String,
        language: String?,
    ): List<List<CodeToken>> {
        val lines = mutableListOf<MutableList<CodeToken>>(mutableListOf())
        for (token in CodeSyntaxHighlighter.tokenize(source, language)) {
            token.text.split('\n').forEachIndexed { at, piece ->
                if (at > 0) lines += mutableListOf<CodeToken>()
                if (piece.isNotEmpty()) lines.last() += CodeToken(token.kind, piece)
            }
        }
        return lines
    }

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
    private val PIECE = Regex("<!--.*?-->|<[^>]+>|[^<]+", RegexOption.DOT_MATCHES_ALL)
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
