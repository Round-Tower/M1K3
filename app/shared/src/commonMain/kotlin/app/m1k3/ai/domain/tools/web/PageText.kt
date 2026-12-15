package app.m1k3.ai.domain.tools.web

/**
 * One web page as text to read: what of its HTML is words a reader would see ([readable]), which
 * parts of those answer a question ([passages]), and how its bytes are decoded ([charset]).
 *
 * Pure text handling: nothing here opens a connection. The page is untrusted, so what comes out
 * still goes through [WebGrounding]'s framing and cleaning before a model reads it.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-15
 * Prior: none (new file).
 * Context: Kev: "adding better search tool capabilities". His Pixel's web answers were built from
 * 250-character snippets. A challenger read said an automatic fetch of result pages would break
 * ADR 0006's "only a tap opens a page", so a page is read only when the person taps "Read <site>"
 * under a web answer. Passages are picked by shared words, not by the embedder: no model on the
 * turn's critical path, and the same result on every phone.
 * Confidence: 0.7. A scanner, not a parser: nested same-name blocks and text hidden by a
 * stylesheet class (not an inline style) are read wrongly. Tested on hand-written pages only.
 * Review: Kev + claude-opus-5.5, 2026-12-15 (security read before the first push) — [readable] was
 * lazy regexes a hostile page could stall for minutes; it is one forward pass now, pinned by a
 * timing test on 400 KB of the worst inputs found. `aria-hidden` no longer hides text: a sighted
 * reader sees it. Confidence 0.75.
 */
object PageText {
    /** The longest passage handed on; a longer paragraph is cut at sentence ends. */
    const val PASSAGE_MAX = 400

    /** How much of a page's head is searched for its declared charset. */
    private const val HEAD_SCAN = 2_048

    private const val DEFAULT_CHARSET = "utf-8"

    /** Blocks that are a page's machinery or its furniture, not what it says: dropped whole. */
    private val NOT_CONTENT =
        setOf("script", "style", "head", "noscript", "template", "svg", "nav", "header", "footer", "aside", "form", "button", "select", "iframe", "canvas", "dialog")

    /** Elements whose end starts a new line. */
    private val BLOCKS = setOf("p", "div", "li", "h1", "h2", "h3", "h4", "h5", "h6", "tr", "section", "article", "blockquote", "dd", "dt", "figcaption", "pre", "table", "ul", "ol")

    /** Elements with no end tag: a hidden one hides only itself. */
    private val VOID = setOf("img", "input", "br", "hr", "meta", "link", "source", "wbr", "area", "base", "col", "embed", "param", "track")

    /** Attributes that keep an element from a reader's eyes: `hidden`, or an inline style that hides it. */
    private val HIDES =
        Regex("""(?:^|\s)hidden(?=[\s=/]|$)|display\s*:\s*none|visibility\s*:\s*hidden|font-size\s*:\s*0(?![.\d])""", RegexOption.IGNORE_CASE)

    /** How much of a tag is read for [HIDES], and how long a tag's name may be. */
    private const val ATTR_SCAN = 2_000
    private const val NAME_MAX = 20

    private val NUMERIC_ENTITY = Regex("""&#(x[0-9a-fA-F]{1,6}|[0-9]{1,7});""")
    private val NAMED_ENTITIES =
        mapOf(
            "&nbsp;" to " ",
            "&quot;" to "\"",
            "&apos;" to "'",
            "&lt;" to "<",
            "&gt;" to ">",
            "&mdash;" to "—",
            "&ndash;" to "–",
            "&hellip;" to "…",
            "&rsquo;" to "’",
            "&lsquo;" to "‘",
            "&rdquo;" to "”",
            "&ldquo;" to "“",
            "&euro;" to "€",
            "&pound;" to "£",
            // Last, so "&amp;lt;" becomes "&lt;" and is not decoded twice.
            "&amp;" to "&",
        )
    private val SPACES = Regex("""[ \t \u000B\u000C\r]+""")

    /**
     * The words of [html] a reader would see, one paragraph or list item to a line.
     *
     * One pass over the page, never a search that restarts: whatever a block, a comment or a hidden
     * element fails to close takes the rest of the page with it, so a page cannot be written to
     * make this slow (the first cut's lazy regexes took 11 s on 50 KB of "<a "; security read,
     * 2026-12-15). Each index below only moves forward.
     */
    fun readable(html: String): String {
        val out = StringBuilder(minOf(html.length, OUT_START))
        val n = html.length
        var i = 0
        while (i < n) {
            val ch = html[i]
            if (ch != '<') {
                out.append(ch)
                i++
                continue
            }
            if (html.startsWith("<!--", i)) {
                i = html.indexOf("-->", i + 4).takeIf { it >= 0 }?.plus(3) ?: break
                continue
            }
            val next = html.getOrNull(i + 1)
            if (next == '!' || next == '?') {
                i = html.indexOf('>', i).takeIf { it >= 0 }?.plus(1) ?: break
                continue
            }
            val closing = next == '/'
            val nameStart = if (closing) i + 2 else i + 1
            if (html.getOrNull(nameStart)?.let(::isNameChar) != true) {
                // "a < b": a less-than sign in prose.
                out.append('<')
                i++
                continue
            }
            var nameEnd = nameStart
            while (nameEnd < n && isNameChar(html[nameEnd])) nameEnd++
            val tagEnd = html.indexOf('>', nameEnd)
            if (tagEnd < 0) break
            val name = html.substring(nameStart, minOf(nameEnd, nameStart + NAME_MAX)).lowercase()
            i = tagEnd + 1
            when {
                closing -> if (name in BLOCKS) out.append('\n')
                name in NOT_CONTENT -> i = afterEndOf(html, name, i) ?: break
                HIDES.containsMatchIn(html.substring(nameEnd, minOf(tagEnd, nameEnd + ATTR_SCAN))) ->
                    if (name !in VOID) i = afterEndOf(html, name, i) ?: break
                name == "br" -> out.append('\n')
            }
        }
        var text = NUMERIC_ENTITY.replace(out) { match -> codePoint(match.groupValues[1]) }
        NAMED_ENTITIES.forEach { (entity, char) -> text = text.replace(entity, char) }
        return text
            .lines()
            .map { SPACES.replace(it, " ").trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
    }

    private const val OUT_START = 64_000

    private fun isNameChar(ch: Char): Boolean = ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9'

    /** The index just past the next `</name>` at or after [from], or null when the element never ends. */
    private fun afterEndOf(
        html: String,
        name: String,
        from: Int,
    ): Int? {
        var at = from
        while (true) {
            at = html.indexOf("</$name", at, ignoreCase = true)
            if (at < 0) return null
            val after = at + 2 + name.length
            // "</navbar>" is not the end of a <nav>.
            if (html.getOrNull(after)?.let(::isNameChar) != true) return html.indexOf('>', after).takeIf { it >= 0 }?.plus(1)
            at = after
        }
    }

    private fun codePoint(entity: String): String {
        val code = if (entity.startsWith("x", ignoreCase = true)) entity.drop(1).toIntOrNull(16) else entity.toIntOrNull()
        // Only the plane where one Char is one character; anything else is dropped, not guessed.
        return if (code != null && code in 0x20..0xD7FF) code.toChar().toString() else " "
    }

    private val SENTENCE_END = Regex("""(?<=[.!?])\s+""")
    private val WORD = Regex("""[^\p{L}\p{N}]+""")
    private const val MIN_WORD = 3
    private const val STEM_MIN = 4
    private val STOPWORDS =
        setOf(
            "the", "and", "for", "are", "was", "were", "you", "your", "how", "what", "who", "when", "where", "why", "which", "does",
            "did", "can", "could", "will", "would", "should", "with", "from", "that", "this", "there", "have", "has", "had", "about",
            "into", "than", "then", "them", "they", "its", "not", "but", "any", "all", "get", "long", "much", "many",
        )

    /**
     * The parts of [text] (as [readable] gives it) that share the most words with [question],
     * within [budget] characters, in the page's own order. A page that shares none gives its
     * opening instead: the person asked for this page to be read, so it is, from the top.
     */
    fun passages(
        text: String,
        question: String,
        budget: Int,
    ): List<String> {
        val pieces = text.lines().map { it.trim() }.filter { it.isNotEmpty() }.flatMap(::pieces)
        val asked = words(question)
        val scored = pieces.mapIndexed { index, piece -> Triple(index, piece, score(piece, asked)) }
        val ranked =
            if (scored.any { it.third > 0 }) scored.filter { it.third > 0 }.sortedWith(compareByDescending<Triple<Int, String, Int>> { it.third }.thenBy { it.first }) else scored
        var left = budget
        val kept = mutableListOf<Triple<Int, String, Int>>()
        for (candidate in ranked) {
            if (candidate.second.length > left) continue
            kept += candidate
            left -= candidate.second.length
        }
        return kept.sortedBy { it.first }.map { it.second }
    }

    /** A paragraph, or its sentences gathered into pieces of at most [PASSAGE_MAX]. */
    private fun pieces(paragraph: String): List<String> {
        if (paragraph.length <= PASSAGE_MAX) return listOf(paragraph)
        val out = mutableListOf<String>()
        var current = StringBuilder()
        // A sentence longer than a passage is cut into passages, not cut short (code review, 2026-12-15).
        for (cut in paragraph.split(SENTENCE_END).flatMap { it.chunked(PASSAGE_MAX) }) {
            if (current.isNotEmpty() && current.length + 1 + cut.length > PASSAGE_MAX) {
                out += current.toString()
                current = StringBuilder()
            }
            if (current.isNotEmpty()) current.append(' ')
            current.append(cut)
        }
        if (current.isNotEmpty()) out += current.toString()
        return out
    }

    private fun words(text: String): Set<String> =
        text
            .lowercase()
            .split(WORD)
            .filter { it.length >= MIN_WORD && it !in STOPWORDS }
            .toSet()

    /** How many of the question's words a piece has; "bake" finds "bakes" and "baking" finds "bak…" not at all. */
    private fun score(
        piece: String,
        asked: Set<String>,
    ): Int {
        if (asked.isEmpty()) return 0
        val has = words(piece)
        return asked.count { q -> q in has || (q.length >= STEM_MIN && has.any { it.startsWith(q) || (it.length >= STEM_MIN && q.startsWith(it)) }) }
    }

    private val CHARSET = Regex("""charset\s*=\s*["']?([A-Za-z0-9][A-Za-z0-9_\-:.]*)""", RegexOption.IGNORE_CASE)

    /**
     * The charset a page's bytes are in, lower-cased: the Content-Type header's, else the one its
     * own head declares ([head]: the first bytes, read as Latin-1), else UTF-8.
     */
    fun charset(
        contentType: String?,
        head: String,
    ): String =
        (contentType?.let(CHARSET::find) ?: CHARSET.find(head.take(HEAD_SCAN)))
            ?.groupValues
            ?.get(1)
            ?.lowercase()
            ?: DEFAULT_CHARSET

    /** Whether a response is a web page: nothing else is read (a PDF, an image, a download). */
    fun isHtml(contentType: String?): Boolean {
        val type = contentType?.trim()?.lowercase() ?: return false
        return type.startsWith("text/html") || type.startsWith("application/xhtml+xml")
    }
}
