package app.m1k3.ai.domain.tts.g2p

// Signed: Kev + claude-sonnet-5.5, 2026-12-04, Confidence 0.8. A port of the Mac app's Swift
// (macos/Sources/M1K3Kokoro), written in a subagent of the session that reviewed it; the model
// is the one its commit trailer names. Prior: none (new file).
// Review: Kev + claude-fable-5.2, 2026-12-04. Run against the Swift sources compiled standalone:
// the same model tokens on 25 lines the port's author never saw. The audio is unheard.

/**
 * The stand-in for Swift's `Character` in the Kokoro G2P port.
 *
 * Swift walks text as extended grapheme clusters; Kotlin's `Char` is one UTF-16 unit. The
 * G2P code (a run's letters, `count`, `first`, case tests, `dropLast`) must see the same
 * units as the Mac, so it works on cluster strings produced here. A cluster is a `String`;
 * the `isGrapheme*` properties classify it the way Swift's `Character` properties do (by
 * its first scalar, or for case, by how the whole cluster changes under case mapping).
 *
 * This is a deliberate subset of UAX #29, not a full segmenter: CR LF, base plus
 * combining marks (Mn, Me, Mc), ZWJ and ZWNJ, variation selectors, emoji skin-tone
 * modifiers, tag characters, ZWJ emoji sequences and regional-indicator pairs. Left
 * out: Hangul jamo composition, Indic conjuncts and prepended marks, none of which
 * the English pipeline meets. Classification covers the BMP exactly (via `CharCategory`)
 * and supplementary planes by block approximation.
 *
 * Port note: no Swift counterpart (Swift gets this from `Character` for free).
 */
internal object Graphemes {
    private const val ZWJ = 0x200D
    private const val ZWNJ = 0x200C

    /** The clusters of [text], in order; joining them reproduces [text] exactly. */
    fun split(text: String): List<String> {
        val out = ArrayList<String>(text.length)
        var i = 0
        val n = text.length
        while (i < n) {
            val start = i
            val first = codePointAt(text, i)
            i += width(first)
            if (first == 0x0D && i < n && text[i] == '\n') {
                i++
                out.add(text.substring(start, i))
                continue
            }
            if (isControl(first)) {
                out.add(text.substring(start, i))
                continue
            }
            if (isRegionalIndicator(first) && i < n) {
                val next = codePointAt(text, i)
                if (isRegionalIndicator(next)) i += width(next)
            }
            val basePictographic = isPictographic(first)
            while (i < n) {
                val next = codePointAt(text, i)
                if (!isExtend(next)) break
                i += width(next)
                if (next == ZWJ && basePictographic && i < n) {
                    val after = codePointAt(text, i)
                    if (isPictographic(after)) i += width(after)
                }
            }
            out.add(text.substring(start, i))
        }
        return out
    }

    internal fun codePointAt(
        text: String,
        index: Int,
    ): Int {
        val high = text[index]
        if (high.isHighSurrogate() && index + 1 < text.length) {
            val low = text[index + 1]
            if (low.isLowSurrogate()) {
                return 0x10000 + ((high.code - 0xD800) shl 10) + (low.code - 0xDC00)
            }
        }
        return high.code
    }

    private fun width(codePoint: Int) = if (codePoint >= 0x10000) 2 else 1

    private fun isControl(cp: Int) = cp < 0x20 || cp in 0x7F..0x9F

    private fun isRegionalIndicator(cp: Int) = cp in 0x1F1E6..0x1F1FF

    private fun isPictographic(cp: Int) = cp in 0x1F000..0x1FAFF || cp in 0x2190..0x2BFF || cp == 0xA9 || cp == 0xAE

    private fun isExtend(cp: Int): Boolean {
        if (cp == ZWJ || cp == ZWNJ) return true
        if (cp in 0x1F3FB..0x1F3FF || cp in 0xE0020..0xE007F || cp in 0xE0100..0xE01EF) return true
        if (cp >= 0x10000) return false
        return when (cp.toChar().category) {
            CharCategory.NON_SPACING_MARK,
            CharCategory.ENCLOSING_MARK,
            CharCategory.COMBINING_SPACING_MARK,
            -> true

            else -> false
        }
    }

    /** Swift `Character.isLetter`: the first scalar is Alphabetic (L*, Nl, circled letters). */
    fun isLetter(codePoint: Int): Boolean {
        if (codePoint < 0x10000) {
            return when (codePoint.toChar().category) {
                CharCategory.UPPERCASE_LETTER,
                CharCategory.LOWERCASE_LETTER,
                CharCategory.TITLECASE_LETTER,
                CharCategory.MODIFIER_LETTER,
                CharCategory.OTHER_LETTER,
                CharCategory.LETTER_NUMBER,
                -> true

                else -> codePoint in 0x24B6..0x24E9
            }
        }
        // Supplementary planes: scripts and math letters, never emoji or symbols.
        return codePoint in 0x10000..0x1CFFF ||
            codePoint in 0x1D400..0x1D7CB ||
            codePoint in 0x1E000..0x1EFFF ||
            codePoint in 0x20000..0x3FFFF
    }

    /** Unicode White_Space, the property Swift's `Character.isWhitespace` reads on the first scalar. */
    fun isWhitespace(codePoint: Int): Boolean =
        codePoint in 0x09..0x0D || codePoint == 0x20 || codePoint == 0x85 || codePoint == 0xA0 ||
            codePoint == 0x1680 || codePoint in 0x2000..0x200A || codePoint == 0x2028 ||
            codePoint == 0x2029 || codePoint == 0x202F || codePoint == 0x205F || codePoint == 0x3000
}

/** Swift `Character.isLetter` for a cluster. */
internal val String.isGraphemeLetter: Boolean
    get() = isNotEmpty() && Graphemes.isLetter(Graphemes.codePointAt(this, 0))

/** Swift's `isASCIIDigit` extension: a single ASCII digit scalar, nothing attached. */
internal val String.isGraphemeAsciiDigit: Boolean
    get() = length == 1 && this[0] in '0'..'9'

/** Swift `Character.isWhitespace` for a cluster (a CR LF pair counts). */
internal val String.isGraphemeWhitespace: Boolean
    get() = isNotEmpty() && Graphemes.isWhitespace(Graphemes.codePointAt(this, 0))

/** Swift `Character.isUppercase`: unchanged by upper-casing, changed by lower-casing. */
internal val String.isGraphemeUppercase: Boolean
    get() = isNotEmpty() && uppercase() == this && lowercase() != this

/** Swift `Character.isLowercase`: unchanged by lower-casing, changed by upper-casing. */
internal val String.isGraphemeLowercase: Boolean
    get() = isNotEmpty() && lowercase() == this && uppercase() != this

/** Number of clusters, Swift's `String.count`. */
internal fun String.graphemeCount(): Int = Graphemes.split(this).size
