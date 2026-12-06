package app.m1k3.ai.domain.home

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: none (new file).
 * Context: Kev, 2026-12-06: "heartbeat of activity (could even combine location and sense hear and
 * could form location based intellegence)". I read "sense hear" as "sense here": where the phone
 * is, joined to what gets opened there. A place is a coarse cell (about 2 km, what Android's
 * approximate location gives), named by Kev or not at all; habits are counts of what was opened
 * from home at a place and a time of day. Nothing leaves the phone, and coordinates never reach
 * a prompt: only a name Kev typed does.
 * Confidence: 0.6 (the reading of "hear", the cell size and the ranking are all first guesses).
 */
class PlacesTest {
    private val home = Place(id = "home", name = "Home", lat = 53.3498, lon = -6.2603)

    @Test
    fun `nearby readings land in the same cell, far ones do not`() {
        assertEquals(Places.cell(53.3498, -6.2650), Places.cell(53.3511, -6.2640))
        assertTrue(Places.cell(53.3498, -6.2603) != Places.cell(53.4200, -6.2603))
    }

    @Test
    fun `a reading near a known place is that place, even across a cell edge`() {
        assertEquals("home", Places.resolve(53.3601, -6.2603, listOf(home)))
    }

    @Test
    fun `a reading far from every known place is its own cell`() {
        assertEquals(Places.cell(53.4200, -6.1000), Places.resolve(53.4200, -6.1000, listOf(home)))
        assertEquals(Places.cell(53.3498, -6.2603), Places.resolve(53.3498, -6.2603, emptyList()))
    }

    @Test
    fun `the nearest of two known places wins`() {
        val cafe = Place(id = "cafe", name = "Café", lat = 53.3590, lon = -6.2603)
        assertEquals("cafe", Places.resolve(53.3580, -6.2603, listOf(home, cafe)))
    }

    @Test
    fun `the day has four bands`() {
        assertEquals(
            listOf(DayBand.NIGHT, DayBand.MORNING, DayBand.MORNING, DayBand.AFTERNOON, DayBand.EVENING, DayBand.NIGHT),
            listOf(4, 5, 11, 12, 17, 22).map(DayBand::of),
        )
    }

    @Test
    fun `usual apps are what is opened here, most of all here and now`() {
        val here = mapOf("maps" to 6L, "music" to 5L, "mail" to 3L, "bank" to 1L)
        val hereNow = mapOf("music" to 4L, "mail" to 1L)
        assertEquals(listOf("music", "maps", "mail"), Habits.usual(hereNow, here))
    }

    @Test
    fun `pinned apps are left out, and four is the most`() {
        val here = (1..6).associate { "app$it" to (10L - it) }
        assertEquals(listOf("app2", "app3", "app4", "app5"), Habits.usual(emptyMap(), here, exclude = setOf("app1")))
    }

    @Test
    fun `a backdrop choice round-trips, and Life is the default`() {
        assertEquals(HomeBackdrop.WALLPAPER, HomeBackdrop.fromKey(HomeBackdrop.WALLPAPER.key))
        assertEquals(HomeBackdrop.LIFE, HomeBackdrop.fromKey(null))
        assertEquals(HomeBackdrop.LIFE, HomeBackdrop.fromKey("nonsense"))
    }

    // Pre-push review, 2026-12-06: an unnamed spot's id is its map square, so counting launches
    // under it kept a trail of where the phone had been. Only a place Kev named has habits of its own.
    @Test
    fun `only a named place has habits of its own`() {
        assertEquals("cell:1:2", Habits.placeFor("cell:1:2", name = "Home"))
        assertEquals(Habits.ANYWHERE, Habits.placeFor("cell:1:2", name = null))
        assertEquals(Habits.ANYWHERE, Habits.placeFor(null, name = null))
    }
}
