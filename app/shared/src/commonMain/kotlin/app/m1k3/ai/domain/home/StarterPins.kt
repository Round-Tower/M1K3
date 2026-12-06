package app.m1k3.ai.domain.home

/**
 * The apps a new home starts with: the phone's own choice for each role asked (phone, messages,
 * email, settings), after anything already pinned, until the row is full.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: none (new file).
 * Context: Kev, with the second pass on his Pixel: "we need a few default apps set - like Phone,
 * Messages, Email, and Settings". The row grew from four to five so his own pin and the four
 * starters fit together (my call; he asked for the four, not for the fifth slot).
 * Confidence: 0.8.
 */
object StarterPins {
    /** The most apps the home's row holds. */
    const val MAX = 5

    /**
     * [pinned] first, then for each of [roles] (package names, best first) the first app in [apps]
     * from the first package that has one. An app is never added twice; a role with no app is skipped.
     */
    fun fill(
        pinned: List<String>,
        roles: List<List<String>>,
        apps: List<AppEntry>,
        max: Int = MAX,
    ): List<String> {
        val out = pinned.toMutableList()
        for (packages in roles) {
            if (out.size >= max) break
            val key = packages.firstNotNullOfOrNull { pkg -> apps.firstOrNull { it.key.substringBefore('/') == pkg }?.key } ?: continue
            if (key !in out) out += key
        }
        return out.take(max)
    }
}
