package app.m1k3.ai.domain.home

import kotlin.test.Test
import kotlin.test.assertEquals

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-11
 * Prior: none (new file).
 * Context: Kev, 2026-12-11: "a grid view on the apps menu would be great". The app list is a grid
 * until the person picks the list, and the switch says what a tap turns it into. The list has a
 * header per letter; the grid flows A to Z with none (seen on the emulator: one-app letters left
 * rows of gaps), so the rail jumps to a letter's first app. Confidence: 0.85.
 */
class AppListLayoutTest {
    private fun app(label: String) = AppEntry(label, "pkg/$label")

    @Test
    fun `the grid until the list is picked, and an unknown key reads as the grid`() {
        assertEquals(AppListLayout.GRID, AppListLayout.fromKey(null))
        assertEquals(AppListLayout.GRID, AppListLayout.fromKey("tiles"))
        assertEquals(AppListLayout.LIST, AppListLayout.fromKey(AppListLayout.LIST.key))
        assertEquals(AppListLayout.GRID, AppListLayout.fromKey(AppListLayout.GRID.key))
    }

    @Test
    fun `the switch turns each into the other and says so`() {
        assertEquals(AppListLayout.LIST, AppListLayout.GRID.other)
        assertEquals(AppListLayout.GRID, AppListLayout.LIST.other)
        assertEquals("List", AppListLayout.GRID.switchLabel)
        assertEquals("Grid", AppListLayout.LIST.switchLabel)
    }

    @Test
    fun `each letter's header sits after the suggestions and every app before it`() {
        val sections = AppSections.group(listOf("Maps", "Mail", "Clock", "1Password").map(::app))
        // C: Clock, then M: Mail, Maps, then #: 1Password.
        assertEquals(mapOf('C' to 0, 'M' to 2, '#' to 5), AppSections.headerIndex(sections, lead = 0, headers = true))
        assertEquals(mapOf('C' to 1, 'M' to 3, '#' to 6), AppSections.headerIndex(sections, lead = 1, headers = true))
        assertEquals(emptyMap(), AppSections.headerIndex(emptyList(), lead = 1, headers = true))
    }

    @Test
    fun `with no headers, as in the grid, a letter jumps to its first app`() {
        // A letter with one app would leave a row of one icon and three gaps: the grid flows A to Z.
        val sections = AppSections.group(listOf("Maps", "Mail", "Clock", "1Password").map(::app))
        assertEquals(mapOf('C' to 1, 'M' to 2, '#' to 4), AppSections.headerIndex(sections, lead = 1, headers = false))
        assertEquals(false, AppListLayout.GRID.headers)
        assertEquals(true, AppListLayout.LIST.headers)
    }

    // The pre-push review, 2026-12-11: what sits ahead of the apps was counted in the Drawer apart
    // from what it drew; one rule now does both.
    @Test
    fun `ahead of the apps sit the suggestions, and in the grid the All apps label under them`() {
        assertEquals(0, AppListLayout.LIST.lead(hasSuggestions = false))
        assertEquals(1, AppListLayout.LIST.lead(hasSuggestions = true))
        assertEquals(0, AppListLayout.GRID.lead(hasSuggestions = false))
        assertEquals(2, AppListLayout.GRID.lead(hasSuggestions = true))
        assertEquals(false, AppListLayout.LIST.allAppsLabel(hasSuggestions = true))
        assertEquals(true, AppListLayout.GRID.allAppsLabel(hasSuggestions = true))
        assertEquals(false, AppListLayout.GRID.allAppsLabel(hasSuggestions = false))
        // The grid's real case: suggestions and the label, then C's first app.
        val sections = AppSections.group(listOf("Maps", "Clock").map(::app))
        assertEquals(
            mapOf('C' to 2, 'M' to 3),
            AppSections.headerIndex(sections, AppListLayout.GRID.lead(hasSuggestions = true), AppListLayout.GRID.headers),
        )
    }

    @Test
    fun `the switch's spoken words are its own, not the saved key`() {
        assertEquals("Show the apps as a list", AppListLayout.GRID.switchSays)
        assertEquals("Show the apps as a grid", AppListLayout.LIST.switchSays)
    }
}
