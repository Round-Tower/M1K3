package app.m1k3.ai.domain.home

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/*
 * Signed: Kev + claude-opus-5.5, 2026-12-06
 * Prior: none (new file).
 * Context: M1K3 Home's one field. Typing lists apps and always ends with an "Ask M1K3" row; Enter
 * takes the top row, so what Enter will do is on screen before it is pressed. One word with any app
 * match opens the app; several words or a question ask M1K3, unless the whole query starts an app's
 * name. Typing never loads the brain: only an Ask does (Kev, 2026-12-06: "loads when I ask").
 * Confidence: 0.8 (the single-word rule is a guess at what feels right; the Pixel will tell).
 */
class HomeQueryRouterTest {
    private val maps = app("Google Maps")
    private val spotify = app("Spotify")
    private val settings = app("Settings")
    private val hinge = app("Hinge")
    private val apps = listOf(maps, spotify, settings, hinge)

    @Test
    fun `a blank field suggests nothing and Enter does nothing`() {
        assertEquals(emptyList(), HomeQueryRouter.suggestions("  ", apps))
        assertNull(HomeQueryRouter.submit("  ", apps))
    }

    @Test
    fun `one word that finds an app opens it, with Ask last`() {
        assertEquals(
            listOf(HomeAction.Open(spotify), HomeAction.Ask("spo")),
            HomeQueryRouter.suggestions("spo", apps),
        )
        assertEquals(HomeAction.Open(spotify), HomeQueryRouter.submit("spo", apps))
        assertEquals(HomeAction.Open(maps), HomeQueryRouter.submit("maps", apps))
        assertEquals(HomeAction.Open(maps), HomeQueryRouter.submit("gm", apps))
    }

    @Test
    fun `one word that finds no app asks`() {
        assertEquals(listOf(HomeAction.Ask("hello")), HomeQueryRouter.suggestions("hello", apps))
        assertEquals(HomeAction.Ask("hello"), HomeQueryRouter.submit("hello", apps))
    }

    @Test
    fun `several words ask first, with the apps they find after`() {
        assertEquals(
            listOf(HomeAction.Ask("maps to work"), HomeAction.Open(maps)),
            HomeQueryRouter.suggestions("maps to work", apps),
        )
        assertEquals(HomeAction.Ask("maps to work"), HomeQueryRouter.submit("maps to work", apps))
    }

    @Test
    fun `several words that start an app's name open it`() {
        assertEquals(HomeAction.Open(maps), HomeQueryRouter.submit("google ma", apps))
    }

    @Test
    fun `a question asks even when one word finds an app`() {
        assertEquals(HomeAction.Ask("settings?"), HomeQueryRouter.submit("settings?", apps))
    }

    @Test
    fun `the asked text is trimmed but keeps its case`() {
        assertEquals(HomeAction.Ask("What's on Today"), HomeQueryRouter.submit("  What's on Today ", apps))
    }

    @Test
    fun `at most six apps are listed`() {
        val many = (1..10).map { app("Notes $it") }
        val rows = HomeQueryRouter.suggestions("notes", many)
        assertEquals(7, rows.size)
        assertEquals(HomeAction.Ask("notes"), rows.last())
    }

    private fun app(label: String) = AppEntry(label = label, key = "pkg/$label")

    @Test
    fun `runs of spaces count as one`() {
        assertEquals(HomeAction.Open(maps), HomeQueryRouter.submit("google   ma", apps))
    }
}
