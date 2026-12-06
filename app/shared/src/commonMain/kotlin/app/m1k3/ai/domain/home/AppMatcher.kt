package app.m1k3.ai.domain.home

/**
 * One launchable app as M1K3 Home lists it. [key] is stable across launches
 * (the Android side uses the flattened component name) and keys launch counts
 * and pins.
 */
data class AppEntry(
    val label: String,
    val key: String,
)

/**
 * Finds apps for the one field: an exact name, then a prefix, then the start of
 * any word (camel case counts, so "tube" finds YouTube), then initials ("gm" →
 * Google Maps). Inside a tier the most used app wins, then the alphabet.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-06
 * Prior: none (new file).
 * Context: M1K3 Home, the Android launcher jam. No fuzzy subsequence matching on purpose:
 * "tify" finding Spotify reads as noise in a list this short.
 * Confidence: 0.85.
 */
object AppMatcher {
    private enum class Tier { EXACT, PREFIX, WORD_START, INITIALS }

    // Compiled once: matching runs on every keystroke, for every app.
    private val CAMEL_HUMP = Regex("(?<=\\p{Ll})(?=\\p{Lu})")
    private val NOT_WORD = Regex("[^\\p{L}\\p{N}]+")

    fun match(
        query: String,
        apps: List<AppEntry>,
        weight: (AppEntry) -> Long = { 0L },
    ): List<AppEntry> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        return apps
            .mapNotNull { app -> tierOf(q, app.label)?.let { app to it } }
            .sortedWith(
                compareBy<Pair<AppEntry, Tier>> { it.second }
                    .thenByDescending { weight(it.first) }
                    .thenBy { it.first.label.lowercase() },
            ).map { it.first }
    }

    private fun tierOf(
        q: String,
        label: String,
    ): Tier? {
        val name = label.trim().lowercase()
        val words = words(label)
        return when {
            name == q -> Tier.EXACT
            name.startsWith(q) -> Tier.PREFIX
            words.any { it.startsWith(q) } -> Tier.WORD_START
            q.length >= 2 && words.joinToString("") { it.take(1) }.startsWith(q) -> Tier.INITIALS
            else -> null
        }
    }

    /** Lowercase words, split on anything not a letter or digit and at camel-case humps. */
    internal fun words(label: String): List<String> =
        label
            .replace(CAMEL_HUMP, " ")
            .split(NOT_WORD)
            .filter { it.isNotEmpty() }
            .map { it.lowercase() }
}
