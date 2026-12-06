package app.m1k3.ai.domain.home

/** What a row under M1K3 Home's field does when tapped (or when Enter takes it). */
sealed interface HomeAction {
    data class Open(
        val app: AppEntry,
    ) : HomeAction

    data class Ask(
        val text: String,
    ) : HomeAction
}

/**
 * M1K3 Home's one field. [suggestions] lists apps and always holds an Ask row;
 * [submit] (Enter) takes the top row, so what Enter does is on screen first.
 *
 * One word with any app match puts the app on top ("maps", "gm"). Several words
 * or a question put Ask on top, unless the whole query starts an app's name
 * ("google ma"). Typing never loads the brain; only an Ask does.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-06
 * Prior: none (new file).
 * Context: Kev picked the one-field layout (2026-12-06). The single-word rule is my reading of
 * "Enter with no app match asks M1K3"; the Pixel will say whether it feels right.
 * Confidence: 0.8.
 */
object HomeQueryRouter {
    const val MAX_APPS = 6
    private val SPACES = Regex("\\s+")

    fun suggestions(
        query: String,
        apps: List<AppEntry>,
        weight: (AppEntry) -> Long = { 0L },
    ): List<HomeAction> {
        val text = query.trim().replace(SPACES, " ")
        if (text.isEmpty()) return emptyList()
        // Several words also list what the first word finds ("maps to work" → Google Maps),
        // after the whole query's own matches.
        val firstWord = text.substringBefore(' ')
        val matched =
            (AppMatcher.match(text, apps, weight) + AppMatcher.match(firstWord, apps, weight)).distinct()
        val found = matched.take(MAX_APPS).map { HomeAction.Open(it) }
        val ask = HomeAction.Ask(text)
        return if (appFirst(text, found)) found + ask else listOf(ask) + found
    }

    fun submit(
        query: String,
        apps: List<AppEntry>,
        weight: (AppEntry) -> Long = { 0L },
    ): HomeAction? = suggestions(query, apps, weight).firstOrNull()

    private fun appFirst(
        text: String,
        found: List<HomeAction.Open>,
    ): Boolean {
        if (found.isEmpty() || text.contains('?')) return false
        val oneWord = text.none { it.isWhitespace() }
        if (oneWord) return true
        val lower = text.lowercase()
        return found
            .first()
            .app.label
            .lowercase()
            .startsWith(lower)
    }
}
