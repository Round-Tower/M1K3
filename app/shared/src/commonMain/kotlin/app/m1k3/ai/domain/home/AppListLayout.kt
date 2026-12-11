package app.m1k3.ai.domain.home

/**
 * How M1K3 Home's app list is laid out: icons in a grid (the first look), or one app to a row.
 * The header's switch names what a tap turns it into.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-11
 * Prior: none (new file).
 * Context: Kev, 2026-12-11: "a grid view on the apps menu would be great". The grid is the first
 * look because he asked for it; the list stays one tap away for anyone who reads names faster than
 * icons (my call). Confidence: 0.8.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-11 — the pre-push review: what sits ahead of the apps
 * (lead, allAppsLabel) is one rule here, read by the Drawer both to draw and to count, and the
 * switch's spoken words are their own (switchSays), not built from the saved key.
 */
enum class AppListLayout(
    val key: String,
    val switchLabel: String,
    /** What the switch says to TalkBack: its own words, so the saved [key] can never change them. */
    val switchSays: String,
    /** A header per letter (the list); the grid flows A to Z without, or one-app letters leave rows of gaps. */
    val headers: Boolean,
) {
    GRID("grid", "List", "Show the apps as a list", headers = false),
    LIST("list", "Grid", "Show the apps as a grid", headers = true),
    ;

    val other: AppListLayout get() = if (this == GRID) LIST else GRID

    /** The grid draws "All apps" under the suggestions; with no letter headers it would run straight on. */
    fun allAppsLabel(hasSuggestions: Boolean): Boolean = hasSuggestions && !headers

    /** How many items sit ahead of the first app or letter: the suggestions, and the grid's label. */
    fun lead(hasSuggestions: Boolean): Int = (if (hasSuggestions) 1 else 0) + (if (allAppsLabel(hasSuggestions)) 1 else 0)

    companion object {
        const val PREF_KEY = "app_list_layout"

        fun fromKey(key: String?): AppListLayout = entries.firstOrNull { it.key == key } ?: GRID
    }
}
