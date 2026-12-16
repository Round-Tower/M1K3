package app.m1k3.ai.domain.chat.markdown

/**
 * Markdown AST nodes.
 *
 * Pure Kotlin sealed hierarchy — no platform dependencies.
 * Designed for rendering by Compose, SwiftUI, or any UI framework.
 */
sealed class MarkdownNode {
    data class Text(
        val content: String,
    ) : MarkdownNode()

    data class Bold(
        val children: List<MarkdownNode>,
    ) : MarkdownNode()

    data class Italic(
        val children: List<MarkdownNode>,
    ) : MarkdownNode()

    data class BoldItalic(
        val children: List<MarkdownNode>,
    ) : MarkdownNode()

    data class InlineCode(
        val code: String,
    ) : MarkdownNode()

    data class CodeBlock(
        val code: String,
        val language: String?,
        /** False for a fence that never closed (an answer still streaming): code, never offered as a page. */
        val closed: Boolean = true,
    ) : MarkdownNode()

    data class Heading(
        val level: Int,
        val children: List<MarkdownNode>,
    ) : MarkdownNode()

    data class ListItem(
        val children: List<MarkdownNode>,
        val ordered: Boolean,
        val index: Int? = null,
    ) : MarkdownNode()

    data class Paragraph(
        val children: List<MarkdownNode>,
    ) : MarkdownNode()

    /**
     * An https address: `[words](https://...)` or a bare `https://...`. Only https is a link: http and every other
     * scheme stay words. Whether a link may be tapped is [app.m1k3.ai.domain.chat.LinkOpenPolicy]'s call, not the
     * parser's.
     *
     * @property children the words shown (the address itself for a bare one)
     * @property url the address, as written
     * @property raw the source text this stood for, so a link that may not be tapped is drawn exactly as written
     */
    data class Link(
        val children: List<MarkdownNode>,
        val url: String,
        val raw: String,
    ) : MarkdownNode()

    object LineBreak : MarkdownNode()
}

/**
 * Markdown text → AST parser.
 *
 * Converts markdown-formatted strings into a list of [MarkdownNode]s.
 * Supports: bold, italic, bold+italic, inline code, fenced code blocks,
 * headings (h1-h3), ordered/unordered lists, paragraphs.
 *
 * Pure Kotlin — no regex where avoidable, no platform deps.
 */
class MarkdownParser {
    private companion object {
        /**
         * A bullet as a small model writes one: "- ", "* ", "+ " or a typed "•" or "–", up to eight
         * spaces in, and any gap before the words ("*   **What it is:**"). The words are group 1.
         * "*Note*" and "-5 degrees" are not bullets: the marker must be followed by a space.
         *
         * Signed: Kev + claude-opus-5.5, 2026-12-15, for [UNORDERED], [ORDERED] and the kept line
         * breaks only. Prior: Unknown (the rest of this file is unsigned).
         * Context: Kev: M1K3's output "reads oddly at times - doesn't read natural ... perhaps its
         * a formatting thing, or new line removal". It was both: line breaks were joined with a
         * space, and only an unindented "- " or "* " with one space was a bullet.
         * Confidence: 0.75. Pinned in MarkdownParserTest; seen in one emulator screenshot, not yet
         * on the Pixel. Lists are still flat: an indented item is drawn at the same depth.
         *
         * Review: Kev + claude-fable-5.2, 2026-12-16 (code review) — fences close on a matching backtick run (Fences); an
         * address over 2048 characters, or a link whose words name another host than its destination, is not a link;
         * the heading regex is built once.
         */
        val UNORDERED = Regex("""^\s{0,8}[-*+\u2022\u2013]\s+(\S.*)$""")

        /** "1. " or "1) ", up to three digits ("2026. A year." is a sentence), indented or not. */
        val ORDERED = Regex("""^\s{0,8}(\d{1,3})[.)]\s+(\S.*)$""")

        /** A heading line: one to six hashes, a space, words. Built once, not per line per parse. */
        val HEADING = Regex("^#{1,6} .+")

        const val HTTPS = "https://"

        /** An address longer than this is not a link (a tap would hand a page that much of the chat). */
        const val ADDRESS_MAX = 2048

        /** A host or address with no scheme: dotted, ending in letters ("good.example", "www.a.example/login"). */
        val HOSTLIKE = Regex("""^[a-z0-9-]+(\.[a-z0-9-]+)*\.[a-z]{2,}(:\d+)?([/?#].*)?$""", RegexOption.IGNORE_CASE)

        /** What ends a bare address: a blank, an angle bracket, a quote, a backtick. */
        val ADDRESS_END = charArrayOf('<', '>', '"', '`')

        /** Punctuation that follows an address in a sentence and is not part of it. */
        const val TRAILING = ".,;:!?'*_~"
    }

    fun parse(text: String): List<MarkdownNode> {
        if (text.isBlank()) return emptyList()
        val blocks = splitBlocks(text)
        return blocks.mapNotNull { parseBlock(it) }
    }

    // ===== Block-Level Parsing =====

    private fun splitBlocks(text: String): List<BlockRaw> {
        val blocks = mutableListOf<BlockRaw>()
        val lines = text.lines()
        var i = 0

        while (i < lines.size) {
            val line = lines[i]

            // Fenced code block
            val opening = Fences.opening(line)
            if (opening != null) {
                val lang = opening.tag.ifEmpty { null }
                val codeLines = mutableListOf<String>()
                i++
                var closed = false
                while (i < lines.size) {
                    if (Fences.closes(lines[i], opening.ticks)) {
                        closed = true
                        i++
                        break
                    }
                    codeLines.add(lines[i])
                    i++
                }
                blocks.add(BlockRaw.Code(codeLines.joinToString("\n"), lang, closed))
                continue
            }

            // Skip blank lines (they separate blocks)
            if (line.isBlank()) {
                i++
                continue
            }

            // Heading: # with space
            if (HEADING.matches(line)) {
                blocks.add(BlockRaw.HeadingLine(line))
                i++
                continue
            }

            // Unordered list item: - * + or a typed bullet, indented or not
            if (UNORDERED.matches(line)) {
                blocks.add(BlockRaw.UnorderedListLine(line))
                i++
                continue
            }

            // Ordered list item: 1. or 1), indented or not
            if (ORDERED.matches(line)) {
                blocks.add(BlockRaw.OrderedListLine(line))
                i++
                continue
            }

            // Paragraph: collect consecutive non-blank, non-special lines
            val paragraphLines = mutableListOf<String>()
            while (i < lines.size && lines[i].isNotBlank() &&
                !HEADING.matches(lines[i]) &&
                !UNORDERED.matches(lines[i]) &&
                !ORDERED.matches(lines[i]) &&
                Fences.opening(lines[i]) == null
            ) {
                paragraphLines.add(lines[i])
                i++
            }
            if (paragraphLines.isNotEmpty()) {
                // The model's own line breaks are kept: joined with a space, an answer written a
                // line to a thought ("Short-term:" / "Dark room." / "No screens.") ran into one
                // breathless paragraph (Kev, 2026-12-15).
                blocks.add(BlockRaw.ParagraphLines(paragraphLines.joinToString("\n") { it.trim() }))
            }
        }

        return blocks
    }

    private fun parseBlock(block: BlockRaw): MarkdownNode? =
        when (block) {
            is BlockRaw.Code -> {
                MarkdownNode.CodeBlock(block.code, block.language, block.closed)
            }

            is BlockRaw.HeadingLine -> {
                val level = block.line.takeWhile { it == '#' }.length
                val content = block.line.drop(level).trimStart()
                MarkdownNode.Heading(level, parseInline(content))
            }

            is BlockRaw.UnorderedListLine -> {
                val content = UNORDERED.matchEntire(block.line)?.groupValues?.get(1) ?: block.line.trim()
                MarkdownNode.ListItem(parseInline(content), ordered = false)
            }

            is BlockRaw.OrderedListLine -> {
                val found = ORDERED.matchEntire(block.line)
                val index = found?.groupValues?.get(1)?.toIntOrNull()
                val content = found?.groupValues?.get(2) ?: block.line.trim()
                MarkdownNode.ListItem(parseInline(content), ordered = true, index = index)
            }

            is BlockRaw.ParagraphLines -> {
                val children = parseInline(block.text)
                if (children.isEmpty()) {
                    null
                } else {
                    MarkdownNode.Paragraph(children)
                }
            }
        }

    // ===== Inline Parsing =====

    /**
     * Parse inline markdown: bold, italic, bold+italic, inline code.
     *
     * Strategy: scan character by character, match markers greedily.
     * Inline code (backtick) takes priority — content inside is literal.
     */
    fun parseInline(text: String): List<MarkdownNode> {
        val nodes = mutableListOf<MarkdownNode>()
        val buffer = StringBuilder()
        var i = 0

        fun flushBuffer() {
            if (buffer.isNotEmpty()) {
                nodes.add(MarkdownNode.Text(buffer.toString()))
                buffer.clear()
            }
        }

        while (i < text.length) {
            val c = text[i]

            // Inline code: highest priority
            if (c == '`') {
                val closeIdx = text.indexOf('`', i + 1)
                if (closeIdx != -1) {
                    flushBuffer()
                    nodes.add(MarkdownNode.InlineCode(text.substring(i + 1, closeIdx)))
                    i = closeIdx + 1
                    continue
                }
                // Unclosed backtick — treat as literal
                buffer.append(c)
                i++
                continue
            }

            // Links: [words](https://...) and a bare https://... (never inside inline code, which came first)
            if (c == '[') {
                val link = readMarkdownLink(text, i)
                if (link != null) {
                    flushBuffer()
                    nodes.add(link.first)
                    i = link.second
                    continue
                }
            } else if ((c == 'h' || c == 'H') && text.startsWith(HTTPS, i, ignoreCase = true) && (i == 0 || !text[i - 1].isLetterOrDigit())) {
                val end = bareAddressEnd(text, i)
                if (end != null) {
                    flushBuffer()
                    val url = text.substring(i, end)
                    nodes.add(MarkdownNode.Link(listOf(MarkdownNode.Text(url)), url, url))
                    i = end
                    continue
                }
            }

            // Bold/Italic markers: *** ** *  or ___ __ _
            if (c == '*' || c == '_') {
                val marker = c

                // CommonMark intraword rule for `_`: an underscore run can only
                // OPEN emphasis at a left word-boundary. A `_` hugging a letter
                // or digit on its left (snake_case, file_name_here, max_tokens)
                // is a word-joiner, not a delimiter — emit it literally.
                if (marker == '_' && i > 0 && text[i - 1].isLetterOrDigit()) {
                    buffer.append(c)
                    i++
                    continue
                }

                var markerLen = 0
                var j = i
                while (j < text.length && text[j] == marker) {
                    markerLen++
                    j++
                }

                // Try triple (bold+italic)
                if (markerLen >= 3) {
                    val closeIdx = findClosingMarker(text, j, marker.toString().repeat(3))
                    if (closeIdx != -1) {
                        flushBuffer()
                        val inner = text.substring(j, closeIdx)
                        nodes.add(MarkdownNode.BoldItalic(parseInline(inner)))
                        i = closeIdx + 3
                        continue
                    }
                }

                // Try double (bold)
                if (markerLen >= 2) {
                    val closeIdx = findClosingMarker(text, i + 2, marker.toString().repeat(2))
                    if (closeIdx != -1) {
                        flushBuffer()
                        val inner = text.substring(i + 2, closeIdx)
                        nodes.add(MarkdownNode.Bold(parseInline(inner)))
                        i = closeIdx + 2
                        continue
                    }
                }

                // Try single (italic)
                if (markerLen >= 1) {
                    val closeIdx = findClosingMarker(text, i + 1, marker.toString())
                    if (closeIdx != -1) {
                        flushBuffer()
                        val inner = text.substring(i + 1, closeIdx)
                        nodes.add(MarkdownNode.Italic(parseInline(inner)))
                        i = closeIdx + 1
                        continue
                    }
                }

                // No closing marker found — treat as literal
                buffer.append(c)
                i++
                continue
            }

            buffer.append(c)
            i++
        }

        flushBuffer()
        return nodes
    }

    /**
     * `[words](https://address "optional title")` at [start], as the link and the index after it; null when it is
     * not one (no closing bracket, not followed by a paren, an address that is not https).
     */
    private fun readMarkdownLink(
        text: String,
        start: Int,
    ): Pair<MarkdownNode, Int>? {
        val close = text.indexOf(']', start + 1)
        if (close == -1 || close + 1 >= text.length || text[close + 1] != '(') return null
        var depth = 1
        var j = close + 2
        while (j < text.length && depth > 0) {
            if (text[j] == '(') depth++ else if (text[j] == ')') depth--
            if (depth > 0) j++
        }
        if (depth != 0) return null
        val inside = text.substring(close + 2, j).trim()
        val url = inside.removePrefix("<").substringBefore(' ').substringBefore('\t').removeSuffix(">")
        if (!isAddress(url)) return null
        val words = text.substring(start + 1, close)
        // Words that are themselves an address, or a host, must be the host the link goes to: `[good.example](https://evil.example)`
        // is not offered as a link at all, and is drawn as written.
        if (claimsAnotherHost(words, url)) return MarkdownNode.Text(text.substring(start, j + 1)) to j + 1
        val children = if (words.isBlank()) listOf<MarkdownNode>(MarkdownNode.Text(url)) else parseInline(words)
        return MarkdownNode.Link(children, url, text.substring(start, j + 1)) to j + 1
    }

    /** The end of the bare address that starts at [start], trailing sentence punctuation left out; null when nothing real follows "https://". */
    private fun bareAddressEnd(
        text: String,
        start: Int,
    ): Int? {
        var end = start
        while (end < text.length && !text[end].isWhitespace() && text[end] !in ADDRESS_END) end++
        while (end > start && trailingIsNotPartOf(text.substring(start, end))) end--
        return if (isAddress(text.substring(start, end))) end else null
    }

    /** Whether the last character of [address] is punctuation around it: a sentence mark, or a closer with no opener in it. */
    private fun trailingIsNotPartOf(address: String): Boolean {
        val last = address.last()
        return when (last) {
            ')' -> address.count { it == ')' } > address.count { it == '(' }
            ']' -> address.count { it == ']' } > address.count { it == '[' }
            '}' -> address.count { it == '}' } > address.count { it == '{' }
            else -> last in TRAILING
        }
    }

    /** Whether [words] look like an address or a host that is not the one [url] goes to. */
    private fun claimsAnotherHost(
        words: String,
        url: String,
    ): Boolean {
        val label = words.trim()
        if (label.any { it.isWhitespace() } || !(("://" in label) || HOSTLIKE.matches(label))) return false
        return hostOf(label) != hostOf(url)
    }

    private fun hostOf(address: String): String =
        address.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore('#').substringBefore(':')
            .lowercase().removePrefix("www.")

    /** https, then a host that starts with a letter or digit: "https://" alone and "https:// not" are not addresses. */
    private fun isAddress(candidate: String): Boolean =
        candidate.startsWith(HTTPS, ignoreCase = true) &&
            candidate.length > HTTPS.length &&
            candidate.length <= ADDRESS_MAX &&
            candidate[HTTPS.length].isLetterOrDigit() &&
            candidate.none { it.isWhitespace() }

    /** A link's place in the text it was found in: [start] to [end] (exclusive). */
    data class LinkSpan(
        val start: Int,
        val end: Int,
        val url: String,
    )

    /**
     * The links in [text] and where each sits, with the rest left as typed: the person's own message is drawn exactly
     * as they wrote it (no emphasis, no bullets), with just its addresses made tappable. Skips inline code.
     */
    fun linksIn(text: String): List<LinkSpan> {
        val spans = mutableListOf<LinkSpan>()
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c == '`') {
                val close = text.indexOf('`', i + 1)
                i = if (close != -1) close + 1 else i + 1
                continue
            }
            if (c == '[') {
                val link = readMarkdownLink(text, i)
                if (link != null) {
                    (link.first as? MarkdownNode.Link)?.let { spans.add(LinkSpan(i, link.second, it.url)) }
                    i = link.second
                    continue
                }
            } else if ((c == 'h' || c == 'H') && text.startsWith(HTTPS, i, ignoreCase = true) && (i == 0 || !text[i - 1].isLetterOrDigit())) {
                val end = bareAddressEnd(text, i)
                if (end != null) {
                    spans.add(LinkSpan(i, end, text.substring(i, end)))
                    i = end
                    continue
                }
            }
            i++
        }
        return spans
    }

    private fun findClosingMarker(
        text: String,
        startFrom: Int,
        marker: String,
    ): Int {
        val isUnderscore = marker[0] == '_'
        var idx = startFrom
        while (idx <= text.length - marker.length) {
            if (text.substring(idx, idx + marker.length) == marker) {
                // CommonMark intraword rule for `_`: a closer hugging a letter
                // or digit on its right (e.g. "_b_c") is not a valid closer.
                val after = idx + marker.length
                if (!(isUnderscore && after < text.length && text[after].isLetterOrDigit())) {
                    return idx
                }
            }
            // Skip backtick spans (inline code takes priority)
            if (text[idx] == '`') {
                val closeBacktick = text.indexOf('`', idx + 1)
                if (closeBacktick != -1) {
                    idx = closeBacktick + 1
                    continue
                }
            }
            idx++
        }
        return -1
    }

    // ===== Internal Block Types =====

    private sealed class BlockRaw {
        data class Code(
            val code: String,
            val language: String?,
            val closed: Boolean,
        ) : BlockRaw()

        data class HeadingLine(
            val line: String,
        ) : BlockRaw()

        data class UnorderedListLine(
            val line: String,
        ) : BlockRaw()

        data class OrderedListLine(
            val line: String,
        ) : BlockRaw()

        data class ParagraphLines(
            val text: String,
        ) : BlockRaw()
    }
}
