package app.m1k3.ai.domain.read

/*
 * Signed: Kev + claude-opus-5.5, 2026-12-17. Prior: Unknown (new file; the Mac leans on Swift's grapheme-aware
 * String for these, Kotlin counts UTF-16 units, so the three places that counted or cut by Character say so here).
 * Context: the read route measures its budget in characters. A Kotlin length is never less than a Swift count,
 * so every "fits in N" the port promises is at least as strict as the Mac's. Confidence: 0.85.
 */

/** The first [count] UTF-16 units of the string, never ending in half a surrogate pair. */
internal fun String.takeWhole(count: Int): String {
    if (count >= length) return this
    if (count <= 0) return ""
    val cut = if (this[count - 1].isHighSurrogate()) count - 1 else count
    return substring(0, cut)
}

/** Swift's `.whitespaces`: spaces and tabs (and the other Unicode space separators), but never a line break. */
internal fun Char.isHorizontalSpace(): Boolean = this == ' ' || this == '\t' || this == ' ' || this.category == CharCategory.SPACE_SEPARATOR

/** Occurrences of [needle] in [this], not overlapping (`components(separatedBy:).count - 1`). */
internal fun String.countOccurrences(needle: String): Int {
    var count = 0
    var from = 0
    while (true) {
        val at = indexOf(needle, from)
        if (at < 0) return count
        count++
        from = at + needle.length
    }
}
