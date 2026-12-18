package app.m1k3.ai.domain.read

/*
 * Signed: Kev + claude-opus-5.5, 2026-12-17. Prior: ports the Mac's HTMLTextExtractor.swift
 * (Kev + claude-opus-5.5, 2026-11-14, the move only; before that Kev + claude-fable-5, 2026-06-10, and its
 * reviews through 2026-10-28).
 * Context: the sanitiser's first stage. HTML a paste or a file carries becomes its readable text, which is
 * also where hidden instructions (comments, scripts, page chrome) like to sit. The tag matcher is a
 * hand-written scanner rather than the Mac's possessive regex: the same grammar, one pass, no backtracking,
 * and no dependence on a regex engine's possessive quantifiers on every Kotlin target.
 * Confidence: 0.8 (the Mac's grammar, walked by hand; the cases are the Mac's).
 * Review: Kev + claude-opus-5.5, 2026-12-17 — a script or style now closes on `</script` / `</style` followed by whitespace, `/` or `>` (a browser's rule, so `</script >` no longer leaks the script text); a line of any whitespace but newline (no-break space, ideographic space) is empty.
 */

/** Pure HTML to readable text: drop head/script/style/comments, block ends to line breaks, strip tags, decode entities. */
internal object HtmlTextExtractor {
    /** The most HTML any read looks at, in UTF-8 bytes (the Mac's cap). */
    const val MAX_HTML_BYTES = 1_000_000

    fun bounded(html: String): String {
        // A UTF-16 unit is at most three UTF-8 bytes, so a short string needs no encoding pass.
        if (html.length * 3 <= MAX_HTML_BYTES) return html
        val bytes = html.encodeToByteArray()
        if (bytes.size <= MAX_HTML_BYTES) return html
        // Lossy on purpose: the cut can split a character, which decodes to U+FFFD at the very end.
        return bytes.copyOf(MAX_HTML_BYTES).decodeToString()
    }

    private class DroppedPair(
        val open: String,
        val close: String,
        val word: Boolean = true,
        /** Close on `</name` then whitespace, `/` or `>`, through the next `>`, as a browser does. */
        val loose: Boolean = false,
    )

    private val droppedPairs =
        listOf(
            DroppedPair("<script", "</script>", loose = true),
            DroppedPair("<style", "</style>", loose = true),
            DroppedPair("<head", "</head>"),
            // Page chrome eats the output cap before content starts.
            DroppedPair("<nav", "</nav>"),
            DroppedPair("<header", "</header>"),
            DroppedPair("<footer", "</footer>"),
            DroppedPair("<!--", "-->", word = false),
        )

    private val blockEnds =
        Regex("</(p|div|h[1-6]|li|tr|td|th|section|article|ul|ol|table)>|<br[^<>]*>", RegexOption.IGNORE_CASE)
    private val horizontalRuns = Regex("[ \\t]+")

    fun text(html: String): String {
        var work = bounded(html)
        for (pair in droppedPairs) work = droppingPairs(work, pair.open, pair.close, pair.word, pair.loose)
        // Block boundaries become newlines; td/th too, so adjacent cells do not run together.
        work = blockEnds.replace(work, "\n")
        work = strippingTags(work)
        work = decodeEntities(work)
        return work
            .split("\n")
            .map { line -> horizontalRuns.replace(line, " ").trim { it.isWhitespace() } }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
    }

    /**
     * Each opener through its closer becomes one space, in one pass. An opener with no closer ends the
     * pass: no later opener could close either, so the rest stays for the tag strip.
     */
    fun droppingPairs(
        text: String,
        open: String,
        close: String,
        word: Boolean,
        loose: Boolean = false,
    ): String {
        val output = StringBuilder()
        var cursor = 0
        var searchFrom = 0
        while (searchFrom < text.length) {
            val opener = text.indexOf(open, searchFrom, ignoreCase = true)
            if (opener < 0) break
            val afterOpen = opener + open.length
            if (word && afterOpen < text.length && isWordUnit(text[afterOpen])) {
                searchFrom = afterOpen
                continue
            }
            val closeEnd = if (loose) looseCloseEnd(text, close.dropLast(1), afterOpen) else strictCloseEnd(text, close, afterOpen)
            if (closeEnd < 0) break
            output.append(text, cursor, opener).append(' ')
            cursor = closeEnd
            searchFrom = cursor
        }
        output.append(text, cursor, text.length)
        return output.toString()
    }

    private fun strictCloseEnd(
        text: String,
        close: String,
        from: Int,
    ): Int {
        val at = text.indexOf(close, from, ignoreCase = true)
        return if (at < 0) -1 else at + close.length
    }

    /** The index just past the `>` of the first `</name` (then whitespace, `/` or `>`) at or after [from], or -1. */
    private fun looseCloseEnd(
        text: String,
        closePrefix: String,
        from: Int,
    ): Int {
        var at = text.indexOf(closePrefix, from, ignoreCase = true)
        while (at >= 0) {
            val next = at + closePrefix.length
            if (next < text.length && (text[next].isWhitespace() || text[next] == '/' || text[next] == '>')) {
                val bracket = text.indexOf('>', next)
                return if (bracket < 0) -1 else bracket + 1
            }
            at = text.indexOf(closePrefix, next, ignoreCase = true)
        }
        return -1
    }

    /** `\b`'s word side for one UTF-16 unit: a letter, digit or underscore. */
    private fun isWordUnit(unit: Char): Boolean = unit == '_' || unit.isLetterOrDigit()

    /**
     * Tags out. A tag is `<` then a letter, `/`, `!` or `?` (so "3 < 4" is text), up to the first `>`
     * outside a quoted value. A value is quoted only after `=`, and a quoted value stops at `<`, so a quote
     * left open ends at the next tag rather than swallowing the page; a stray apostrophe is one character.
     * Nothing in a tag may be `<`: a tag that never closes is left as text and the scan moves on, one
     * linear pass however many unclosed openers there are.
     */
    private fun strippingTags(text: String): String {
        val output = StringBuilder(text.length)
        var index = 0
        while (index < text.length) {
            val c = text[index]
            if (c == '<' && index + 1 < text.length && isTagStart(text[index + 1])) {
                val end = tagEnd(text, index + 2)
                if (end >= 0) {
                    index = end + 1
                    continue
                }
            }
            output.append(c)
            index++
        }
        return output.toString()
    }

    private fun isTagStart(c: Char) = c in 'A'..'Z' || c in 'a'..'z' || c == '/' || c == '!' || c == '?'

    /** The index of the `>` that closes a tag whose body starts at [from], or -1 when it never closes. */
    private fun tagEnd(
        text: String,
        from: Int,
    ): Int {
        var i = from
        while (i < text.length) {
            val c = text[i]
            when {
                c == '>' -> {
                    return i
                }

                c == '<' -> {
                    return -1
                }

                c == '=' -> {
                    var j = i + 1
                    while (j < text.length && text[j].isWhitespace()) j++
                    val quote = text.getOrNull(j)
                    var closed = -1
                    if (quote == '"' || quote == '\'') {
                        var k = j + 1
                        while (k < text.length && text[k] != quote && text[k] != '<') k++
                        if (k < text.length && text[k] == quote) closed = k
                    }
                    i = if (closed >= 0) closed + 1 else i + 1
                }

                c == '"' || c == '\'' -> {
                    i++
                }

                else -> {
                    // A run of anything but `>` `"` `'` `=` `<`.
                    while (i < text.length && text[i] !in ">\"'=<") i++
                }
            }
        }
        return -1
    }

    private val decimalEntity = Regex("&#([0-9]+);")
    private val hexEntity = Regex("&#x([0-9a-fA-F]+);")

    private val namedEntities =
        listOf(
            "&nbsp;" to " ",
            "&quot;" to "\"",
            "&lt;" to "<",
            "&gt;" to ">",
            "&apos;" to "'",
            "&mdash;" to "—",
            "&ndash;" to "–",
            "&hellip;" to "…",
            "&deg;" to "°",
            "&trade;" to "™",
            "&copy;" to "©",
            "&reg;" to "®",
            "&euro;" to "€",
            "&pound;" to "£",
            "&times;" to "×",
            "&rsquo;" to "'",
            "&lsquo;" to "'",
            "&rdquo;" to "\"",
            "&ldquo;" to "\"",
            // &amp; MUST stay last so a literal "&amp;mdash;" is not double-decoded.
            "&amp;" to "&",
        )

    fun decodeEntities(text: String): String {
        var output = text
        output = decimalEntity.replace(output) { codePointString(it.groupValues[1].toLongOrNull()) ?: it.value }
        output = hexEntity.replace(output) { codePointString(it.groupValues[1].toLongOrNull(16)) ?: it.value }
        for ((entity, character) in namedEntities) output = output.replace(entity, character)
        return output
    }

    /** The scalar as a string; null for anything past U+10FFFF or a surrogate (Swift's `Unicode.Scalar` refuses both). */
    private fun codePointString(code: Long?): String? {
        if (code == null || code < 0 || code > 0x10FFFF || code in 0xD800..0xDFFF) return null
        val cp = code.toInt()
        if (cp < 0x10000) return cp.toChar().toString()
        val offset = cp - 0x10000
        return charArrayOf((0xD800 + (offset shr 10)).toChar(), (0xDC00 + (offset and 0x3FF)).toChar()).concatToString()
    }
}
