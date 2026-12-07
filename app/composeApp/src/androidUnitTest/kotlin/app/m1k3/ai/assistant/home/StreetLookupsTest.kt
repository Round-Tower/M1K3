package app.m1k3.ai.assistant.home

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The one street lookup that may be running: what it sends, what it keeps, and that a second tap
 * while it runs sends nothing. The lookup itself is a stand-in here: no test sends a position.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-07, Confidence 0.8. Written after StreetLookups (the
 * commit hook asked for it), from the cases the pre-push security read named.
 * Prior: none (new file).
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class StreetLookupsTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var prefs: HomePrefs

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        context.getSharedPreferences(HomePrefs.FILE, 0).edit().clear().commit()
        prefs = HomePrefs(context)
        prefs.namePlace("pin:1", "Gym", 53.349812345, -6.260345678, accuracyMetres = 18.0)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun gym() = prefs.places().single()

    @Test
    fun theStreetThatComesBackIsKeptWithThePlaceAndThePlacesOwnPinIsWhatWasSent() {
        val sent = mutableListOf<Pair<Double, Double>>()

        StreetLookups.lookUp(context, prefs, gym()) { _, lat, lon ->
            sent += lat to lon
            "Main Street, Kilbride"
        }

        assertEquals(listOf(53.34981 to -6.26035), sent)
        assertEquals("Main Street, Kilbride", gym().address)
        assertNull(StreetLookups.looking.value)
        assertNull(StreetLookups.failed.value)
    }

    @Test
    fun noStreetIsAFailureForThatPlaceAndNothingIsKept() {
        StreetLookups.lookUp(context, prefs, gym()) { _, _, _ -> null }

        assertEquals("pin:1", StreetLookups.failed.value)
        assertNull(gym().address)
        assertNull(StreetLookups.looking.value)
    }

    @Test
    fun aSecondTapWhileOneIsRunningSendsNothing() {
        val gate = CompletableDeferred<String?>()
        var calls = 0
        val place = gym()

        StreetLookups.lookUp(context, prefs, place) { _, _, _ ->
            calls++
            gate.await()
        }
        assertEquals("pin:1", StreetLookups.looking.value)
        StreetLookups.lookUp(context, prefs, place) { _, _, _ ->
            calls++
            "Other Road"
        }
        gate.complete("Main Street, Kilbride")

        assertEquals(1, calls)
        assertEquals("Main Street, Kilbride", gym().address)
    }

    @Test
    fun anAnswerThatArrivesAfterThePlaceWasMovedIsNotKeptAndIsNotAnnouncedAsSaved() {
        // From the bot review of #967: the answer was dropped, and the save chime played anyway.
        val gate = CompletableDeferred<String?>()
        val savedBefore = StreetLookups.saved.value

        StreetLookups.lookUp(context, prefs, gym()) { _, _, _ -> gate.await() }
        prefs.pinPlace("pin:1", 53.360612345, -6.2603, accuracyMetres = 12.0)
        gate.complete("Main Street, Kilbride")

        assertNull(gym().address)
        assertNull(StreetLookups.looking.value)
        assertEquals(savedBefore, StreetLookups.saved.value)
    }

    @Test
    fun aStreetThatIsKeptIsCountedOnce() {
        val savedBefore = StreetLookups.saved.value

        StreetLookups.lookUp(context, prefs, gym()) { _, _, _ -> "Main Street, Kilbride" }

        assertEquals(savedBefore + 1, StreetLookups.saved.value)
    }

    // Found by the first full run: this case threw inside a scope with no parent, and the test
    // library reported it in the next test that ran (an unrelated one). On a phone it would have
    // taken the home's process down.
    @Test
    fun aLookupThatThrowsIsAFailedLookupAndNothingEscapes() {
        StreetLookups.lookUp(context, prefs, gym()) { _, _, _ -> error("service died") }

        assertEquals("pin:1", StreetLookups.failed.value)
        assertNull(StreetLookups.looking.value)
        assertNull(gym().address)
    }
}
