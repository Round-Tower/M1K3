package app.m1k3.ai.domain.home

/**
 * M1K3 Home's A–Z list: apps grouped under their first letter, each section once,
 * letters in order and everything else (digits, symbols, emoji) under "#" at the end.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-06
 * Prior: none (new file).
 * Context: the pre-push review found sorting then heading made "#" appear twice (a duplicate list
 * key crashes the launcher). Confidence: 0.9.
 */
object AppSections {
    const val OTHER = '#'

    fun letterOf(label: String): Char = label.firstOrNull()?.takeIf { it.isLetter() }?.uppercaseChar() ?: OTHER

    fun group(apps: List<AppEntry>): List<Pair<Char, List<AppEntry>>> =
        apps
            .groupBy { letterOf(it.label) }
            .mapValues { (_, inSection) -> inSection.sortedBy { it.label.lowercase() } }
            .entries
            .sortedWith(compareBy<Map.Entry<Char, List<AppEntry>>> { it.key == OTHER }.thenBy { it.key })
            .map { it.key to it.value }
}
