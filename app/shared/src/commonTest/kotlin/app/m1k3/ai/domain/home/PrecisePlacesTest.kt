package app.m1k3.ai.domain.home

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-07
 * Prior: none (new file; PlacesTest holds the approximate rules these sit beside).
 * Context: Kev, 2026-12-07: "noticed that the place / location name sticks - entered my gym in
 * today, and still says I'm there.. I wonder can w use actual latlng for this", then "Yes on
 * using precise location". With an approximate reading anything within 2.5 km of a named place
 * was that place; a precise reading can tell places a street apart.
 * Confidence: 0.7 for the rules (pure). The two distances are first guesses for a Pixel to walk.
 */
class PrecisePlacesTest {
    // About 1.2 km apart: one place to an approximate reading, two to a precise one.
    private val gymLat = 53.3498
    private val gymLon = -6.2603
    private val homeLat = 53.3606
    private val homeLon = -6.2603

    private val gymPinned = Place("pin:gym", "Gym", gymLat, gymLon, pinnedWithin = 20.0)
    private val gymRough = Place("cell:gym", "Gym", gymLat, gymLon)

    @Test
    fun `a precise reading at a precisely pinned place is that place`() {
        assertEquals("pin:gym", Places.resolve(gymLat + 0.0005, gymLon, listOf(gymPinned), accuracyMetres = 15.0))
    }

    @Test
    fun `a precise reading a kilometre from it is somewhere else - the name no longer sticks`() {
        assertEquals(Places.cell(homeLat, homeLon), Places.resolve(homeLat, homeLon, listOf(gymPinned), accuracyMetres = 15.0))
    }

    @Test
    fun `an approximate reading still reaches as far as it always did`() {
        assertEquals("pin:gym", Places.resolve(homeLat, homeLon, listOf(gymPinned), accuracyMetres = 1_800.0))
        assertEquals("pin:gym", Places.resolve(homeLat, homeLon, listOf(gymPinned)))
    }

    @Test
    fun `a place named from a rough reading keeps its long reach until it is pinned`() {
        // Its saved position is itself a kilometre or two out: a precise reading cannot shrink that.
        assertEquals("cell:gym", Places.resolve(homeLat, homeLon, listOf(gymRough), accuracyMetres = 15.0))
    }

    @Test
    fun `the nearest place wins, so pinning where you are beats a rough place up the road`() {
        val home = Place("pin:home", "Home", homeLat, homeLon, pinnedWithin = 12.0)
        assertEquals("pin:home", Places.resolve(homeLat, homeLon, listOf(gymRough, home), accuracyMetres = 15.0))
    }

    @Test
    fun `how far a place reaches follows how sure both readings were`() {
        assertEquals(Places.AT_METRES, Places.reach(gymPinned, accuracyMetres = 15.0))
        assertEquals(170.0, Places.reach(gymPinned.copy(pinnedWithin = 80.0), accuracyMetres = 90.0))
        assertEquals(Places.NEAR_METRES, Places.reach(gymRough, accuracyMetres = 15.0))
        assertEquals(Places.NEAR_METRES, Places.reach(gymPinned, accuracyMetres = null))
        assertEquals(Places.NEAR_METRES, Places.reach(gymPinned, accuracyMetres = Places.PRECISE_WITHIN_METRES + 1))
    }

    @Test
    fun `a place is kept as finely as it was read, and no finer`() {
        // Five places is about a metre; two is about a kilometre, which is all a rough reading knows.
        assertEquals(53.34981, Places.kept(53.349812345, precise = true))
        assertEquals(53.35, Places.kept(53.349812345, precise = false))
    }

    @Test
    fun `a place named under a precise reading gets an id of its own, not its square's`() {
        // Two places a kilometre apart share a square: named by the square, the second replaced the first.
        val gymId = Places.idForNew(gymLat, gymLon, accuracyMetres = 15.0)
        val homeId = Places.idForNew(gymLat + 0.004, gymLon, accuracyMetres = 15.0)
        assertTrue(gymId.startsWith("pin:"))
        assertTrue(gymId != homeId)
        assertEquals(Places.cell(gymLat, gymLon), Places.cell(gymLat + 0.004, gymLon))
        assertEquals(Places.cell(gymLat, gymLon), Places.idForNew(gymLat, gymLon, accuracyMetres = 1_800.0))
    }

    @Test
    fun `places saved before this read as rough, and a pinned one round-trips`() {
        val old = Places.decode("cell:1:2\tGym\t53.35\t-6.26")
        assertEquals(Place("cell:1:2", "Gym", 53.35, -6.26, pinnedWithin = null), old)
        assertEquals(gymPinned, Places.decode(Places.encode(gymPinned)))
        assertEquals(gymRough, Places.decode(Places.encode(gymRough)))
    }

    @Test
    fun `a line that is not a place is no place`() {
        assertNull(Places.decode(""))
        assertNull(Places.decode("cell:1:2\tGym\tnorth\t-6.26"))
        assertNull(Places.decode("cell:1:2\tGym"))
    }

    @Test
    fun `with only an approximate reading the sheet offers the precise one`() {
        assertEquals(PlaceHint.AllowPrecise, Places.hint(here = gymRough, accuracyMetres = 1_800.0, preciseAllowed = false))
        assertEquals(PlaceHint.AllowPrecise, Places.hint(here = null, accuracyMetres = null, preciseAllowed = false))
    }

    @Test
    fun `a rough place met with a precise reading asks whether this is really it`() {
        // The case Kev hit: a kilometre from the gym, and the home said "Gym".
        assertEquals(PlaceHint.RoughPlace("Gym"), Places.hint(here = gymRough, accuracyMetres = 15.0, preciseAllowed = true))
    }

    @Test
    fun `a pinned place, an unnamed spot, or a reading still settling asks nothing`() {
        assertNull(Places.hint(here = gymPinned, accuracyMetres = 15.0, preciseAllowed = true))
        assertNull(Places.hint(here = null, accuracyMetres = 15.0, preciseAllowed = true))
        assertNull(Places.hint(here = gymRough, accuracyMetres = 1_800.0, preciseAllowed = true))
    }

    @Test
    fun `the hints say what will happen in plain words`() {
        assertTrue(PlaceHint.AllowPrecise.text.contains("2 km"))
        assertTrue(PlaceHint.RoughPlace("Gym").text.contains("Gym"))
        assertEquals("Pin Gym here", PlaceHint.RoughPlace("Gym").pinLabel)
        assertEquals("Somewhere else", PlaceHint.RoughPlace("Gym").elsewhereLabel)
    }
}
