package app.m1k3.ai.domain.home

/**
 * M1K3 Home's A–Z list: apps grouped under their first letter, each section once,
 * letters in order and everything else (digits, symbols, emoji) under "#" at the end.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-06
 * Prior: none (new file).
 * Context: the pre-push review found sorting then heading made "#" appear twice (a duplicate list
 * key crashes the launcher). Confidence: 0.9.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — railIndex: which section a finger on the letter
 * rail is over (Kev: "easy jumping to a letter"). Pinned in AppSuggestionsTest.
 */
object AppSections {
    const val OTHER = '#'

    fun letterOf(label: String): Char = label.firstOrNull()?.takeIf { it.isLetter() }?.uppercaseChar() ?: OTHER

    /** The section under a finger [fraction] of the way down a rail of [count] letters; null with no sections. */
    fun railIndex(
        fraction: Float,
        count: Int,
    ): Int? = if (count <= 0) null else (fraction * count).toInt().coerceIn(0, count - 1)

    fun group(apps: List<AppEntry>): List<Pair<Char, List<AppEntry>>> =
        apps
            .groupBy { letterOf(it.label) }
            .mapValues { (_, inSection) -> inSection.sortedBy { it.label.lowercase() } }
            .entries
            .sortedWith(compareBy<Map.Entry<Char, List<AppEntry>>> { it.key == OTHER }.thenBy { it.key })
            .map { it.key to it.value }
}
