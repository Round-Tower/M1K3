package app.m1k3.ai.domain.read

/*
 * Signed: Kev + claude-opus-5.5, 2026-12-17. Prior: ports the Mac's ReadSanitizer.swift
 * (Kev + claude-opus-5.5, 2026-11-14, Confidence 0.8, reviewed through the summoned pass on #833, 0.85).
 * Context: Kev, 17 Dec: Android reads documents (the Mac's measured read route, 50/53 on its blind set).
 * The read route's first stage: text someone hands M1K3 made safe and plain before any brain sees it.
 * HTML becomes its readable text; invisible characters and controls go (an instruction spelt in zero-width
 * or tag characters reads as nothing on screen and as words to a tokenizer); chat-template tokens are
 * removed to a fixed point (a tokenizer turns `<|im_start|>` in plain text into the REAL special token);
 * whitespace is tidied (token budget on a small window).
 * Confidence: 0.8. Open: hidden HTML that is not a comment (display:none, the hidden attribute) is kept as
 * text, as on the Mac. Open: format characters outside the BMP are a hard-coded list (Unicode 16 Cf), where
 * Swift asks the scalar's general category; a new Cf block would need adding.
 * Review: Kev + claude-opus-5.5, 2026-12-17 — a lone surrogate becomes U+FFFD (it could pair into a tag character once the text between was dropped); tag block, variation selectors, Mongolian FVS, CGJ, Hangul fillers and braille blank dropped; template-token loop runs to a fixed point with no pass cap.
 */
object ReadSanitizer {
    fun clean(text: String): String {
        var work = if (looksLikeHtml(text)) HtmlTextExtractor.text(text) else text
        work = droppingInvisibles(work)
        work = neutralisingTemplateTokens(work)
        return tidyingWhitespace(work)
    }

    /**
     * The injection stages alone, for text that was cleaned once and stored: invisibles and template
     * tokens. Both leave clean text unchanged, so running them again is safe; the HTML and whitespace
     * stages are not repeated (an entity decoded the first time must not be read as markup the second).
     */
    fun recleaned(text: String): String = neutralisingTemplateTokens(droppingInvisibles(text))

    private val openers = listOf("<!doctype html", "<html", "<body")
    private val commonTags = listOf("<p>", "<p ", "<div", "<span", "<br", "<li", "<a href", "<table", "<h1", "<h2", "<!--")

    /** Markup worth stripping: a document opener, or several common tags. Prose that mentions one tag stays. */
    internal fun looksLikeHtml(text: String): Boolean {
        val head = text.takeWhole(4096).lowercase()
        if (openers.any { head.contains(it) }) return true
        return commonTags.sumOf { head.countOccurrences(it) } >= 3
    }

    /**
     * Format characters go, except a joiner (ZWJ, ZWNJ) between two non-ASCII scalars: that one is
     * spelling (an emoji family, a Persian or Indic word), not smuggling, which needs ASCII to hide between.
     * Vertical tab, form feed and NEL become line breaks; other controls go.
     */
    internal fun droppingInvisibles(text: String): String {
        val scalars = codePoints(text)
        val out = StringBuilder(text.length)
        for ((index, scalar) in scalars.withIndex()) {
            when {
                isFormat(scalar) -> {
                    val before = scalars.getOrNull(index - 1)
                    val after = scalars.getOrNull(index + 1)
                    val joiner = scalar == 0x200C || scalar == 0x200D
                    if (joiner && before != null && after != null && before > 0x7F && after > 0x7F &&
                        !isFormat(before) && !isFormat(after)
                    ) {
                        out.appendScalar(scalar)
                    }
                }

                scalar == 0x0B || scalar == 0x0C || scalar == 0x85 -> {
                    out.append('\n')
                }

                isControl(scalar) && scalar != 0x0A && scalar != 0x09 && scalar != 0x0D -> {
                    Unit
                }

                else -> {
                    out.appendScalar(scalar)
                }
            }
        }
        return out.toString()
    }

    private fun isControl(scalar: Int) = scalar < 0x10000 && scalar.toChar().category == CharCategory.CONTROL

    /** General category Cf. Outside the BMP the format characters are few and named (Unicode 16). */
    private fun isFormat(scalar: Int): Boolean =
        isHiddenFiller(scalar) ||
            if (scalar < 0x10000) {
                scalar.toChar().category == CharCategory.FORMAT
            } else {
                scalar == 0x110BD || scalar == 0x110CD || scalar in 0x13430..0x1343F || scalar in 0x1BCA0..0x1BCA3 ||
                    scalar in 0x1D173..0x1D17A
            }

    /**
     * Not Cf, but as good as invisible and as good for smuggling: the whole tag block (assigned or not),
     * variation selectors, Mongolian free variation selectors, the combining grapheme joiner, the Hangul
     * fillers and the braille blank.
     */
    private fun isHiddenFiller(scalar: Int): Boolean =
        scalar in 0xE0000..0xE007F || scalar in 0xFE00..0xFE0F || scalar in 0xE0100..0xE01EF ||
            scalar in 0x180B..0x180D || scalar == 0x180F || scalar == 0x034F || scalar == 0x3164 ||
            scalar == 0xFFA0 || scalar == 0x2800

    /** Code points of [text]; a lone surrogate becomes U+FFFD (a Swift String cannot hold one, and a kept one can pair up once what sat between is dropped). */
    private fun codePoints(text: String): List<Int> {
        val out = ArrayList<Int>(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (c.isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate()) {
                out += 0x10000 + ((c.code - 0xD800) shl 10) + (text[i + 1].code - 0xDC00)
                i += 2
            } else {
                out += if (c.isSurrogate()) 0xFFFD else c.code
                i++
            }
        }
        return out
    }

    private fun StringBuilder.appendScalar(cp: Int): StringBuilder =
        if (cp < 0x10000) {
            append(cp.toChar())
        } else {
            val offset = cp - 0x10000
            append((0xD800 + (offset shr 10)).toChar()).append((0xDC00 + (offset and 0x3FF)).toChar())
        }

    /** Every brain's turn and tool markers that the shapes below miss. Removed whole, case exact. */
    internal val templateTokens =
        listOf(
            "[INST]",
            "[/INST]",
            "<<SYS>>",
            "<</SYS>>",
            "<think>",
            "</think>",
            "<tool_call>",
            "</tool_call>",
            "<tool_response>",
            "</tool_response>",
            "<s>",
            "</s>",
            "<bos>",
            "<eos>",
            "<pad>",
            "<mask>",
            "<unk>",
        )

    /**
     * The special-token SHAPES: `<|...|>` with no space inside (Qwen's turns, Gemma 4's `<|"|>`), Gemma 4's
     * one-sided `<|turn>` / `<turn|>`, Gemma's `<start_of_...>` / `<end_of_...>`, its `<unusedN>`, and the
     * image placeholders. No space is allowed inside, so F#'s `a <| f >> g` stays. (`\s` is ASCII on the JVM
     * where Swift's is Unicode, so a no-break space inside `<|...|>` is stripped here: stricter, never looser.)
     */
    private val tokenShapes =
        Regex(
            """<\|[^\s<>|]{0,40}\|>|<\|[A-Za-z_]{1,24}>|<[A-Za-z_]{1,24}\|>|<(?:start|end)_[a-z_]{1,32}>|<unused[0-9]{1,4}>|<[a-z]{1,16}_soft_token>""",
        )

    /**
     * Until nothing changes: removing an inner token must not leave an outer one assembled
     * (`<|im<|x|>_start|>`). Each pass only shortens the text, so this ends, however deep the nesting.
     */
    internal fun neutralisingTemplateTokens(text: String): String {
        var work = text
        while (true) {
            var next = tokenShapes.replace(work, "")
            for (token in templateTokens) next = next.replace(token, "")
            if (next == work) return work
            work = next
        }
    }

    internal fun tidyingWhitespace(text: String): String {
        val lines =
            text
                .replace("\r\n", "\n")
                .replace("\r", "\n")
                .split("\n")
                .map { line -> line.trimEnd { it == ' ' || it == '\t' } }
        val kept = ArrayList<String>()
        for (line in lines) {
            if (line.isEmpty() && (kept.lastOrNull()?.isEmpty() != false)) continue
            kept += line
        }
        while (kept.lastOrNull()?.isEmpty() == true) kept.removeAt(kept.lastIndex)
        return kept.joinToString("\n")
    }
}
