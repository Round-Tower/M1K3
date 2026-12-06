package app.m1k3.ai.domain.home

import kotlin.test.Test
import kotlin.test.assertEquals

/*
 * Signed: Kev + claude-opus-5.5, 2026-12-06
 * Prior: none (new file).
 * Context: the pre-push review found M1K3 Home's app list could crash: sorted by label, a digit-led
 * app ("1Password") and an emoji- or symbol-led one fell on both sides of the letters, so the "#"
 * header appeared twice and the list's keys clashed. Sections are grouped first, "#" last.
 * Confidence: 0.9.
 */
class AppSectionsTest {
    private fun app(label: String) = AppEntry(label, "pkg/$label")

    @Test
    fun `every section appears once, letters first and symbols last`() {
        val apps = listOf("🎄 Xmas", "Maps", "1Password", "‎Zoom", "¿Qué?", "Ébène", "auth").map(::app)
        val sections = AppSections.group(apps)
        val letters = sections.map { it.first }
        assertEquals(letters.distinct(), letters, "a header repeats: $letters")
        assertEquals('#', letters.last())
        assertEquals(listOf("A", "M", "É"), letters.dropLast(1).map { it.toString() })
        assertEquals(setOf("🎄 Xmas", "1Password", "‎Zoom", "¿Qué?"), sections.last().second.map { it.label }.toSet())
    }

    @Test
    fun `apps inside a section are in name order`() {
        val sections = AppSections.group(listOf("maps", "Messages", "Meet").map(::app))
        assertEquals(listOf("maps", "Meet", "Messages"), sections.single().second.map { it.label })
    }
}
