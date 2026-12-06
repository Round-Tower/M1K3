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
 * Context: M1K3 Home keeps four pins at most, in the order they were pinned, and counts launches
 * for the matcher's tie-break. Confidence: 0.9.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class HomePrefsTest {
    private lateinit var prefs: HomePrefs

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.getSharedPreferences(HomePrefs.FILE, 0).edit().clear().commit()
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
    fun aFifthPinIsRefused() {
        listOf("a", "b", "c", "d", "e").forEach { prefs.togglePin(it) }
        assertEquals(listOf("a", "b", "c", "d"), prefs.pins())
    }

    @Test
    fun launchesCount() {
        assertEquals(0L, prefs.launches("a"))
        prefs.recordLaunch("a")
        prefs.recordLaunch("a")
        assertEquals(2L, prefs.launches("a"))
    }

    @Test
    fun everySenseStartsOffAndRemembersItsSwitch() {
        app.m1k3.ai.domain.home.Sense.entries.forEach { org.junit.Assert.assertFalse(prefs.senseOn(it)) }
        prefs.setSense(app.m1k3.ai.domain.home.Sense.CALENDAR, true)
        org.junit.Assert.assertTrue(prefs.senseOn(app.m1k3.ai.domain.home.Sense.CALENDAR))
        org.junit.Assert.assertFalse(prefs.senseOn(app.m1k3.ai.domain.home.Sense.USAGE))
    }
}
