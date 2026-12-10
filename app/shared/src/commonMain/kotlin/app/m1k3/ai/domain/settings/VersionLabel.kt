package app.m1k3.ai.domain.settings

/**
 * What Settings ▸ About shows for the version: "1.2.1 (7)" for build 7 of 1.2.1, "1.2.1" for a
 * local build. The version code is version × 1000 + build (/VERSIONING.md), so the build is its
 * last three digits; a code under a million is from before builds were counted and has none.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-09, Confidence 0.85 (unit-tested; seen in Settings on no
 * phone yet). Prior: none (new file).
 */
object VersionLabel {
    private const val BUILDS_PER_VERSION = 1000L
    private const val FIRST_COUNTED_CODE = 1_000_000L

    fun of(
        versionName: String?,
        versionCode: Long,
    ): String {
        val name = versionName ?: return "?"
        val build = if (versionCode >= FIRST_COUNTED_CODE) versionCode % BUILDS_PER_VERSION else 0
        return if (build > 0) "$name ($build)" else name
    }
}
