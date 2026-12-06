package app.m1k3.ai.domain.home

import kotlin.test.Test
import kotlin.test.assertEquals

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: none (new file).
 * Context: Kev, 2026-12-06: "perhaps a suggestions too - depending on usage / recently open".
 * Confidence: 0.8 (the rule is pinned; whether four seats and a one-day window feel right is his call).
 */
class AppSuggestionsTest {
    private val now = 1_800_000_000_000L
    private val hour = 3_600_000L

    private fun app(label: String) = AppEntry(label, "pkg/$label")

    private val maps = app("Maps")
    private val camera = app("Camera")
    private val spotify = app("Spotify")
    private val gmail = app("Gmail")
    private val clock = app("Clock")
    private val bank = app("Bank")
    private val all = listOf(maps, camera, spotify, gmail, clock, bank)

    private fun suggest(
        use: Map<AppEntry, AppUse>,
        exclude: Set<String> = emptySet(),
    ) = AppSuggestions.suggest(all, { use[it] ?: AppUse() }, now, exclude)

    @Test
    fun `nothing opened yet suggests nothing`() {
        assertEquals(emptyList(), suggest(emptyMap()))
    }

    @Test
    fun `the two opened last come first, newest first, then the most used`() {
        val use =
            mapOf(
                maps to AppUse(weight = 500),
                spotify to AppUse(weight = 300),
                gmail to AppUse(weight = 40, lastOpenedMs = now - 2 * hour),
                bank to AppUse(weight = 10, lastOpenedMs = now - hour),
                clock to AppUse(weight = 20, lastOpenedMs = now - 5 * hour),
            )
        assertEquals(listOf(bank, gmail, maps, spotify), suggest(use))
    }

    @Test
    fun `an app opened more than a day ago is ranked by use alone`() {
        val use =
            mapOf(
                bank to AppUse(weight = 10, lastOpenedMs = now - 30 * hour),
                maps to AppUse(weight = 500),
            )
        assertEquals(listOf(maps, bank), suggest(use))
    }

    @Test
    fun `apps already on the home are left out, and no app appears twice`() {
        val use =
            mapOf(
                maps to AppUse(weight = 500, lastOpenedMs = now - hour),
                spotify to AppUse(weight = 300),
                gmail to AppUse(weight = 40),
            )
        assertEquals(listOf(spotify, gmail), suggest(use, exclude = setOf(maps.key)))
        assertEquals(listOf(maps, spotify, gmail), suggest(use))
    }

    @Test
    fun `equal use falls back to the alphabet, and a clock set backwards is not recent`() {
        val use =
            mapOf(
                spotify to AppUse(weight = 7),
                camera to AppUse(weight = 7),
                bank to AppUse(weight = 1, lastOpenedMs = now + hour),
            )
        assertEquals(listOf(camera, spotify, bank), suggest(use))
    }

    @Test
    fun `the letter rail maps a finger to a section and stays inside it`() {
        assertEquals(0, AppSections.railIndex(fraction = 0f, count = 20))
        assertEquals(10, AppSections.railIndex(fraction = 0.5f, count = 20))
        assertEquals(19, AppSections.railIndex(fraction = 1f, count = 20))
        assertEquals(19, AppSections.railIndex(fraction = 1.4f, count = 20))
        assertEquals(0, AppSections.railIndex(fraction = -0.2f, count = 20))
        assertEquals(null, AppSections.railIndex(fraction = 0.5f, count = 0))
    }
}
