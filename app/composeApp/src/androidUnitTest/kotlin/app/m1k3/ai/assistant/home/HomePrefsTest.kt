package app.m1k3.ai.assistant.home

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/*
 * Signed: Kev + claude-opus-5.5, 2026-12-06
 * Prior: none (new file).
 * Context: M1K3 Home keeps five pins at most (four until Kev asked for starter apps, 2026-12-06), in the order they were pinned, and counts launches
 * for the matcher's tie-break. Confidence: 0.9.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-11 — the app list's layout is kept: a grid until the list is picked.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class HomePrefsTest {
    private lateinit var prefs: HomePrefs

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context
            .getSharedPreferences(HomePrefs.FILE, 0)
            .edit()
            .clear()
            .commit()
        prefs = HomePrefs(context)
    }

    @Test
    fun pinsKeepTheirOrderAndAToggleUnpins() {
        prefs.togglePin("a")
        prefs.togglePin("b")
        assertEquals(listOf("a", "b"), prefs.pins())
        assertEquals(listOf("b"), prefs.togglePin("a"))
    }

    @Test
    fun aSixthPinIsRefused() {
        listOf("a", "b", "c", "d", "e", "f").forEach { prefs.togglePin(it) }
        assertEquals(listOf("a", "b", "c", "d", "e"), prefs.pins())
    }

    @Test
    fun starterPinsAreSetOnceAndNeverComeBack() {
        org.junit.Assert.assertFalse(prefs.startersDone())
        assertEquals(listOf("phone", "mail"), prefs.seedPins(listOf("phone", "mail")))
        org.junit.Assert.assertTrue(prefs.startersDone())
        prefs.togglePin("phone")
        // A second seed (a restart, a new app list) changes nothing: what Kev unpinned stays unpinned.
        assertEquals(listOf("mail"), prefs.seedPins(listOf("phone", "mail", "settings")))
    }

    @Test
    fun launchesCount() {
        assertEquals(0L, prefs.launches("a"))
        prefs.recordOpen("a", "home", app.m1k3.ai.domain.home.DayBand.MORNING)
        prefs.recordOpen("a", "work", app.m1k3.ai.domain.home.DayBand.EVENING)
        assertEquals(2L, prefs.launches("a"))
    }

    @Test
    fun everySenseStartsOffAndRemembersItsSwitch() {
        app.m1k3.ai.domain.home.Sense.entries
            .forEach { org.junit.Assert.assertFalse(prefs.senseOn(it)) }
        prefs.setSense(app.m1k3.ai.domain.home.Sense.CALENDAR, true)
        org.junit.Assert.assertTrue(prefs.senseOn(app.m1k3.ai.domain.home.Sense.CALENDAR))
        org.junit.Assert.assertFalse(prefs.senseOn(app.m1k3.ai.domain.home.Sense.USAGE))
    }

    // The second pass (Kev + claude-fable-5.2, 2026-12-06): the backdrop, named places, habits.
    @Test
    fun theBackdropIsLifeUntilPicked() {
        assertEquals(app.m1k3.ai.domain.home.HomeBackdrop.LIFE, prefs.backdrop())
        prefs.setBackdrop(app.m1k3.ai.domain.home.HomeBackdrop.WALLPAPER)
        assertEquals(app.m1k3.ai.domain.home.HomeBackdrop.WALLPAPER, prefs.backdrop())
    }

    // Kev + claude-fable-5.2, 2026-12-11: the app list's layout (Kev: "a grid view on the apps menu").
    @Test
    fun theAppListIsAGridUntilTheListIsPicked() {
        assertEquals(app.m1k3.ai.domain.home.AppListLayout.GRID, prefs.appListLayout())
        prefs.setAppListLayout(app.m1k3.ai.domain.home.AppListLayout.LIST)
        assertEquals(app.m1k3.ai.domain.home.AppListLayout.LIST, prefs.appListLayout())
    }

    @Test
    fun aPlaceIsNamedRenamedAndForgotten() {
        prefs.namePlace("cell:1:2", "Home\tsweet\nhome", 53.3498123, -6.2603456)
        assertEquals(
            listOf(
                app.m1k3.ai.domain.home
                    .Place("cell:1:2", "Home sweet home", 53.35, -6.26),
            ),
            prefs.places(),
        )
        prefs.namePlace("cell:1:2", "Flat", 1.0, 2.0)
        assertEquals(listOf("Flat"), prefs.places().map { it.name })
        assertEquals(emptyList<app.m1k3.ai.domain.home.Place>(), prefs.namePlace("cell:1:2", "  ", 0.0, 0.0))
    }

    @Test
    fun habitsCountByPlaceAndTimeOfDay() {
        val morning = app.m1k3.ai.domain.home.DayBand.MORNING
        val evening = app.m1k3.ai.domain.home.DayBand.EVENING
        prefs.recordOpen("pkg/.Maps", "home", morning)
        prefs.recordOpen("pkg/.Maps", "home", morning)
        prefs.recordOpen("pkg/.Maps", "home", evening)
        prefs.recordOpen("pkg/.Music", "home", evening)
        prefs.recordOpen("pkg/.Mail", "work", morning)
        val (hereNow, here) = prefs.habits("home", morning)
        assertEquals(mapOf("pkg/.Maps" to 2L), hereNow)
        assertEquals(mapOf("pkg/.Maps" to 3L, "pkg/.Music" to 1L), here)
    }

    // Pre-push review, 2026-12-06.
    @Test
    fun forgettingAPlaceForgetsWhatWasOpenedThere() {
        val morning = app.m1k3.ai.domain.home.DayBand.MORNING
        prefs.namePlace("cell:1:2", "Home", 53.35, -6.26)
        prefs.recordOpen("pkg/.Maps", "cell:1:2", morning)
        prefs.recordOpen("pkg/.Maps", "anywhere", morning)
        prefs.namePlace("cell:1:2", "", 53.35, -6.26)
        assertEquals(emptyMap<String, Long>(), prefs.habits("cell:1:2", morning).second)
        assertEquals(mapOf("pkg/.Maps" to 1L), prefs.habits("anywhere", morning).second)
    }

    @Test
    fun anOpenCountsTheLaunchAndTheHabitTogether() {
        prefs.recordOpen("pkg/.Maps", "anywhere", app.m1k3.ai.domain.home.DayBand.EVENING)
        assertEquals(1L, prefs.launches("pkg/.Maps"))
        assertEquals(mapOf("pkg/.Maps" to 1L), prefs.habits("anywhere", app.m1k3.ai.domain.home.DayBand.EVENING).first)
    }

    // Added 2026-12-07: precise places (Kev: "Yes on using precise location").

    @Test
    fun aPlaceNamedUnderAPreciseReadingIsKeptToAboutAMetreAndMarkedPinned() {
        prefs.namePlace("pin:1:2", "Gym", 53.349812345, -6.260345678, accuracyMetres = 18.0)
        assertEquals(
            listOf(
                app.m1k3.ai.domain.home
                    .Place("pin:1:2", "Gym", 53.34981, -6.26035, pinnedWithin = 18.0),
            ),
            prefs.places(),
        )
    }

    // Added 2026-12-07 (later): a street for a pinned place (Kev: "resolve the address at street
    // level"). The first four were written after the code; the rest came from the pre-push review
    // and were written before its fixes.

    private val gymLat = 53.34981
    private val gymLon = -6.26035

    private fun pinnedGym() = prefs.namePlace("pin:1", "Gym", 53.349812345, -6.260345678, accuracyMetres = 18.0)

    @Test
    fun aPinnedPlaceKeepsItsStreetAndARenameDoesNotLoseIt() {
        pinnedGym()

        prefs.setPlaceAddress("pin:1", "Main Street, Kilbride", gymLat, gymLon)
        prefs.namePlace("pin:1", "The gym", 0.0, 0.0)

        val place = prefs.places().single()
        assertEquals("The gym", place.name)
        assertEquals("Main Street, Kilbride", place.address)
    }

    @Test
    fun aRoughPlaceIsNeverGivenAStreet() {
        // Its saved spot is a kilometre or two out: a street for it would be somebody else's.
        prefs.namePlace("cell:1:2", "Work", 53.35, -6.26)

        prefs.setPlaceAddress("cell:1:2", "Main Street, Kilbride", 53.35, -6.26)

        assertEquals(null, prefs.places().single().address)
    }

    @Test
    fun aStreetCanBeForgottenAndThePlaceStays() {
        pinnedGym()
        prefs.setPlaceAddress("pin:1", "Main Street, Kilbride", gymLat, gymLon)

        prefs.forgetPlaceAddress("pin:1")

        assertEquals(
            listOf(
                app.m1k3.ai.domain.home
                    .Place("pin:1", "Gym", gymLat, gymLon, pinnedWithin = 18.0),
            ),
            prefs.places(),
        )
    }

    @Test
    fun aPlaceThatIsMovedLeavesItsStreetBehind() {
        pinnedGym()
        prefs.setPlaceAddress("pin:1", "Main Street, Kilbride", gymLat, gymLon)

        prefs.pinPlace("pin:1", 53.360612345, -6.2603, accuracyMetres = 12.0)

        assertEquals(null, prefs.places().single().address)
    }

    @Test
    fun anAnswerForWhereThePlaceUsedToBeIsNotKept() {
        // The lookup was sent for the old spot; the place was pinned somewhere else before it answered.
        pinnedGym()
        prefs.pinPlace("pin:1", 53.360612345, -6.2603, accuracyMetres = 12.0)

        prefs.setPlaceAddress("pin:1", "Main Street, Kilbride", gymLat, gymLon)

        assertEquals(null, prefs.places().single().address)
    }

    @Test
    fun aSecondAnswerDoesNotReplaceTheFirst() {
        pinnedGym()
        prefs.setPlaceAddress("pin:1", "Main Street, Kilbride", gymLat, gymLon)

        prefs.setPlaceAddress("pin:1", "Other Road, Elsewhere", gymLat, gymLon)

        assertEquals("Main Street, Kilbride", prefs.places().single().address)
    }

    @Test
    fun aForgottenPlaceTakesItsStreetWithItAndAnAnswerForItIsNotKept() {
        pinnedGym()
        prefs.setPlaceAddress("pin:1", "Main Street, Kilbride", gymLat, gymLon)

        prefs.namePlace("pin:1", "", 0.0, 0.0)
        prefs.setPlaceAddress("pin:1", "Main Street, Kilbride", gymLat, gymLon)
        pinnedGym()

        // Named again at the same spot, it starts with no street: the old one went with the old place.
        assertEquals(null, prefs.places().single().address)
    }

    @Test
    fun thePlacesOwnSavedLineHasNoStreetInIt() {
        // An older build reads that line; a field it does not know made it drop the place.
        pinnedGym()
        prefs.setPlaceAddress("pin:1", "Main Street, Kilbride", gymLat, gymLon)

        val line =
            ApplicationProvider
                .getApplicationContext<android.content.Context>()
                .getSharedPreferences(HomePrefs.FILE, android.content.Context.MODE_PRIVATE)
                .getString("places", "")!!

        assertEquals(false, "Main Street" in line)
        assertEquals(5, line.split("\t").size)
    }

    @Test
    fun aPlaceNamedUnderAnApproximateReadingIsKeptAsItAlwaysWas() {
        prefs.namePlace("cell:1:2", "Gym", 53.349812345, -6.260345678, accuracyMetres = 1_800.0)
        assertEquals(
            listOf(
                app.m1k3.ai.domain.home
                    .Place("cell:1:2", "Gym", 53.35, -6.26),
            ),
            prefs.places(),
        )
    }

    @Test
    fun pinningMovesARoughPlaceOntoThePreciseReadingAndKeepsItsNameAndItsHabits() {
        prefs.namePlace("cell:1:2", "Gym", 53.35, -6.26)
        prefs.recordOpen("pkg/.Music", "cell:1:2", app.m1k3.ai.domain.home.DayBand.EVENING)

        prefs.pinPlace("cell:1:2", 53.360612345, -6.2603, accuracyMetres = 12.0)

        assertEquals(
            listOf(
                app.m1k3.ai.domain.home
                    .Place("cell:1:2", "Gym", 53.36061, -6.2603, pinnedWithin = 12.0),
            ),
            prefs.places(),
        )
        assertEquals(mapOf("pkg/.Music" to 1L), prefs.habits("cell:1:2", app.m1k3.ai.domain.home.DayBand.EVENING).first)
    }

    @Test
    fun aReadingThatIsNotPrecisePinsNothing() {
        prefs.namePlace("cell:1:2", "Gym", 53.35, -6.26)
        prefs.pinPlace("cell:1:2", 53.36, -6.27, accuracyMetres = 1_800.0)
        prefs.pinPlace("cell:1:2", 53.36, -6.27, accuracyMetres = null)
        assertEquals(
            listOf(
                app.m1k3.ai.domain.home
                    .Place("cell:1:2", "Gym", 53.35, -6.26),
            ),
            prefs.places(),
        )
    }

    @Test
    fun keepingApproximateIsRememberedSoPreciseIsNotOfferedAgain() {
        org.junit.Assert.assertFalse(prefs.preciseDeclined())
        prefs.setPreciseDeclined()
        org.junit.Assert.assertTrue(prefs.preciseDeclined())
    }

    @Test
    fun aRenameKeepsWhereAPinnedPlaceIsAndThatItIsPinned() {
        prefs.namePlace("pin:1:2", "Gym", 53.34981, -6.26035, accuracyMetres = 18.0)
        prefs.namePlace("pin:1:2", "The gym", 10.0, 20.0, accuracyMetres = 1_800.0)
        assertEquals(
            listOf(
                app.m1k3.ai.domain.home
                    .Place("pin:1:2", "The gym", 53.34981, -6.26035, pinnedWithin = 18.0),
            ),
            prefs.places(),
        )
    }
}
