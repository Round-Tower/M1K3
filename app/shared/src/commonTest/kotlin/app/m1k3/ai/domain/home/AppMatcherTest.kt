package app.m1k3.ai.domain.home

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-opus-5.5, 2026-12-06
 * Prior: none (new file).
 * Context: M1K3 Home (the Android launcher jam). One field finds apps: exact, then prefix, then the
 * start of any word, then initials ("gm" → Google Maps). Ties go to the app used most.
 * Confidence: 0.85.
 */
class AppMatcherTest {
    private val maps = app("Google Maps")
    private val mail = app("Gmail")
    private val spotify = app("Spotify")
    private val settings = app("Settings")
    private val setlist = app("Setlist")
    private val youtube = app("YouTube")
    private val ytMusic = app("YouTube Music")
    private val apps = listOf(maps, mail, spotify, settings, setlist, youtube, ytMusic)

    @Test
    fun `a blank query matches nothing`() {
        assertEquals(emptyList(), AppMatcher.match("", apps))
        assertEquals(emptyList(), AppMatcher.match("   ", apps))
    }

    @Test
    fun `case and surrounding space are ignored`() {
        assertEquals(listOf(spotify), AppMatcher.match("  SPO ", apps))
    }

    @Test
    fun `an exact name beats a prefix`() {
        assertEquals(listOf(youtube, ytMusic), AppMatcher.match("youtube", apps))
    }

    @Test
    fun `a prefix beats the start of a later word`() {
        val music = app("Music")
        assertEquals(listOf(music, ytMusic), AppMatcher.match("mus", listOf(ytMusic, music)))
    }

    @Test
    fun `the start of any word matches`() {
        assertEquals(listOf(maps), AppMatcher.match("maps", apps))
    }

    @Test
    fun `initials match across words and camel case`() {
        assertEquals(maps, AppMatcher.match("gm", apps - mail).first())
        assertTrue(youtube in AppMatcher.match("yt", apps))
    }

    @Test
    fun `a prefix beats initials`() {
        assertEquals(listOf(mail, maps), AppMatcher.match("gm", apps))
    }

    @Test
    fun `letters in the middle of a word do not match`() {
        assertEquals(emptyList(), AppMatcher.match("tify", apps))
    }

    @Test
    fun `ties go to the most used app, then the alphabet`() {
        val used = mapOf(setlist.key to 9L)
        assertEquals(listOf(setlist, settings), AppMatcher.match("set", apps) { used[it.key] ?: 0L })
        assertEquals(listOf(setlist, settings), AppMatcher.match("set", apps))
    }

    private fun app(label: String) = AppEntry(label = label, key = "pkg/$label")
}
