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
    fun `a reading that says nothing of how sure it is reaches as far as it always did`() {
        assertEquals("pin:gym", Places.resolve(homeLat, homeLon, listOf(gymPinned)))
    }

    // From the pre-push review, 2026-12-07: a pinned place took its 2.5 km reach back on ANY
    // reading over 100 m, so indoors on a network fix the gym stuck a kilometre away again.

    @Test
    fun `a pinned place reaches as far as the reading is unsure, and no further`() {
        // A network fix good to 300 m, a kilometre from the gym: not the gym.
        assertEquals(Places.cell(homeLat, homeLon), Places.resolve(homeLat, homeLon, listOf(gymPinned), accuracyMetres = 300.0))
        // The same fix 250 m from the gym could be the gym.
        assertEquals("pin:gym", Places.resolve(gymLat + 0.00225, gymLon, listOf(gymPinned), accuracyMetres = 300.0))
        // An approximate reading (about 2 km) a kilometre away could be too: it knows no better.
        assertEquals("pin:gym", Places.resolve(homeLat, homeLon, listOf(gymPinned), accuracyMetres = 1_800.0))
    }

    @Test
    fun `no reading, however vague, makes a place reach further than the old rule did`() {
        assertEquals(Places.NEAR_METRES, Places.reach(gymPinned, accuracyMetres = 9_000.0))
    }

    @Test
    fun `a pinned place you are standing in beats a rough one whose saved point happens to be nearer`() {
        // A rough place's point is rounded to about a kilometre, so it can land beside you.
        val roughBeside = Place("cell:work", "Work", gymLat + 0.0002, gymLon)
        val pinnedHere = Place("pin:1", "Gym", gymLat + 0.0008, gymLon, pinnedWithin = 15.0)
        assertEquals("pin:1", Places.resolve(gymLat, gymLon, listOf(roughBeside, pinnedHere), accuracyMetres = 15.0))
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

    // From the bot review of #963: "pinned beats rough" held for an approximate reading too,
    // where a pinned place reaches 2 km. Standing in a rough Home with a pinned Gym 2 km off,
    // the home said "Gym": the bug this fixes, the other way round.
    @Test
    fun `under an approximate reading the nearest place wins, pinned or not`() {
        val roughHome = Place("cell:home", "Home", homeLat, homeLon)
        // The reading is 200 m from the rough Home's saved point and about 1.5 km from the pinned
        // Gym, which an 1,800 m reading still reaches.
        val pinnedGym = Place("pin:1", "Gym", homeLat + 0.0018 - 0.0135, homeLon, pinnedWithin = 15.0)
        assertEquals("cell:home", Places.resolve(homeLat + 0.0018, homeLon, listOf(pinnedGym, roughHome), accuracyMetres = 1_800.0))
        assertEquals("cell:home", Places.resolve(homeLat + 0.0018, homeLon, listOf(pinnedGym, roughHome)))
    }

    @Test
    fun `how far a place reaches follows how sure both readings were`() {
        assertEquals(Places.AT_METRES, Places.reach(gymPinned, accuracyMetres = 15.0))
        assertEquals(170.0, Places.reach(gymPinned.copy(pinnedWithin = 80.0), accuracyMetres = 90.0))
        assertEquals(320.0, Places.reach(gymPinned, accuracyMetres = 300.0))
        assertEquals(Places.NEAR_METRES, Places.reach(gymRough, accuracyMetres = 15.0))
        assertEquals(Places.NEAR_METRES, Places.reach(gymPinned, accuracyMetres = null))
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
        val gymId = Places.idForNew(gymLat, gymLon, accuracyMetres = 15.0, named = emptyList())
        val gym = Place(gymId, "Gym", gymLat, gymLon, pinnedWithin = 15.0)
        val homeId = Places.idForNew(gymLat + 0.004, gymLon, accuracyMetres = 15.0, named = listOf(gym))
        assertEquals("pin:1", gymId)
        assertEquals("pin:2", homeId)
        assertEquals(Places.cell(gymLat, gymLon), Places.cell(gymLat + 0.004, gymLon))
    }

    @Test
    fun `the id says nothing of where the place is`() {
        // It goes into the day's trail and the habit counts; the position stays in the place itself.
        val id = Places.idForNew(gymLat, gymLon, accuracyMetres = 15.0, named = listOf(gymRough, Place("pin:7", "Work", 1.0, 2.0, 10.0)))
        assertEquals("pin:8", id)
    }

    @Test
    fun `a spot named under a rough reading is still its square`() {
        assertEquals(Places.cell(gymLat, gymLon), Places.idForNew(gymLat, gymLon, accuracyMetres = 1_800.0, named = emptyList()))
        assertEquals(Places.cell(gymLat, gymLon), Places.idForNew(gymLat, gymLon, accuracyMetres = null, named = emptyList()))
    }

    @Test
    fun `only a precise reading can place a new spot beside a rough one`() {
        // "Somewhere else", tapped as the reading went vague, named the spot by its square,
        // which was the rough place's own id: the gym was renamed where it stood.
        assertTrue(Places.canPlaceNewSpot(accuracyMetres = 15.0))
        assertTrue(!Places.canPlaceNewSpot(accuracyMetres = 300.0))
        assertTrue(!Places.canPlaceNewSpot(accuracyMetres = null))
    }

    @Test
    fun `of the phone's recent readings the surest is used, not merely the newest`() {
        // Newest first. A network fix a few seconds newer than a satellite one is not better.
        val readings = listOf(Places.Reading(ageMs = 5_000, accuracyMetres = 400.0), Places.Reading(ageMs = 40_000, accuracyMetres = 12.0))
        assertEquals(1, Places.surest(readings, withinMs = 120_000))
        // An old sure reading says nothing of now.
        val stale = listOf(Places.Reading(ageMs = 5_000, accuracyMetres = 400.0), Places.Reading(ageMs = 600_000, accuracyMetres = 12.0))
        assertEquals(0, Places.surest(stale, withinMs = 120_000))
        assertEquals(0, Places.surest(listOf(Places.Reading(5_000, null), Places.Reading(9_000, null)), withinMs = 120_000))
        assertNull(Places.surest(emptyList(), withinMs = 120_000))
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
    fun `someone who said keep it approximate is not asked again`() {
        assertNull(Places.hint(here = gymRough, accuracyMetres = 1_800.0, preciseAllowed = false, preciseDeclined = true))
        assertEquals("Keep approximate", PlaceHint.AllowPrecise.DECLINE)
    }

    @Test
    fun `the panel says how sure the reading is, in round numbers and never where`() {
        assertEquals("This reading is good to about 20 m.", Places.readingNote(18.0))
        assertEquals("This reading is good to about 300 m.", Places.readingNote(312.0))
        assertEquals("This reading is good to about 2 km.", Places.readingNote(1_800.0))
        assertNull(Places.readingNote(null))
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
