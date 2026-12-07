package app.m1k3.ai.domain.home

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A street address for a pinned place: when it is offered, how it reads, how it is kept, and what
 * the brain is told.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-07, Confidence 0.85 (pure functions).
 * Prior: none (new file).
 */
class PlaceAddressTest {
    private val pinned = Place("pin:1", "Gym", 53.3501, -6.2601, pinnedWithin = 12.0)
    private val rough = Place("cell:1:2", "Work", 53.35, -6.26, pinnedWithin = null)

    // ===== When it is offered =====

    @Test
    fun `the lookup is offered for a pinned place that has no address yet`() {
        assertTrue(PlaceAddress.offered(pinned))
    }

    @Test
    fun `a rough place is not offered one - its saved spot is a kilometre or two out`() {
        // The address of the middle of a two-kilometre square is somebody else's street.
        assertFalse(PlaceAddress.offered(rough))
    }

    @Test
    fun `nowhere and a place that already has one are not offered it`() {
        assertFalse(PlaceAddress.offered(null))
        assertFalse(PlaceAddress.offered(pinned.copy(address = "Main Street, Kilbride")))
    }

    // ===== How it reads =====

    @Test
    fun `an address is the street and the town - the house number stays out`() {
        // A number would say which door. The street is enough to tell M1K3 where a place is.
        assertEquals("Main Street, Kilbride", PlaceAddress.line(street = "Main Street", area = "Old Town", town = "Kilbride"))
    }

    @Test
    fun `with no street the area stands in`() {
        assertEquals("Old Town, Kilbride", PlaceAddress.line(street = null, area = "Old Town", town = "Kilbride"))
        assertEquals("Main Street", PlaceAddress.line(street = "Main Street", area = null, town = null))
    }

    // From the bot review of #967: a town alone was kept and shown as "On Kilbride.", and the
    // lookup was never offered again. A town is not a street: that lookup came back with nothing.
    @Test
    fun `a town alone is not an address - the lookup found no street`() {
        assertNull(PlaceAddress.line(street = " ", area = null, town = "Kilbride"))
        assertNull(PlaceAddress.line(street = "Unnamed Road", area = null, town = "Kilbride"))
        assertNull(PlaceAddress.line(street = "8QXR+2V Kilbride", area = "9C5M8QXR+2V", town = "Kilbride"))
    }

    @Test
    fun `nothing to say is no address`() {
        assertNull(PlaceAddress.line(street = null, area = null, town = null))
        assertNull(PlaceAddress.line(street = " ", area = "", town = "  "))
    }

    @Test
    fun `the same word twice is said once`() {
        assertEquals("Kilbride", PlaceAddress.line(street = null, area = "Kilbride", town = "Kilbride"))
        assertEquals("Main Street, Kilbride", PlaceAddress.line(street = "Main Street", area = "Kilbride", town = "Kilbride"))
    }

    @Test
    fun `what the address service sends back cannot break the saved line or run on`() {
        val line = PlaceAddress.line(street = "Main\tStreet\nUnit 4", area = null, town = "Kil\u0000bride")!!

        assertFalse('\t' in line || '\n' in line || '\u0000' in line, line)
        assertTrue(PlaceAddress.line(street = "x".repeat(300), area = null, town = "y".repeat(300))!!.length <= PlaceAddress.MAX_CHARS)
    }

    // ===== How it is kept =====
    // From the pre-push review: a sixth field in the place's saved line made an older build read
    // the whole place as nothing, and the next save there dropped it. The street is kept beside
    // the place (HomePrefs), and the place's own line is what it always was.

    @Test
    fun `a place's saved line is the same with a street as without - an older build still reads it`() {
        val withAddress = pinned.copy(address = "Main Street, Kilbride")

        assertEquals(Places.encode(pinned), Places.encode(withAddress))
        assertEquals(pinned, Places.decode(Places.encode(withAddress)))
        assertEquals(rough, Places.decode(Places.encode(rough)))
    }

    // ===== What is taken from the address service's answer =====
    // From the pre-push review: the street field can carry the number itself ("12 Main St",
    // "Calle Mayor 5"), and can be a code for a 14 metre square, or nothing at all.

    @Test
    fun `a house number at either end of the street is left out`() {
        assertEquals("Main Street, Kilbride", PlaceAddress.line(street = "12 Main Street", area = null, town = "Kilbride"))
        assertEquals("Main Street, Kilbride", PlaceAddress.line(street = "12A Main Street", area = null, town = "Kilbride"))
        assertEquals("Calle Mayor, Soria", PlaceAddress.line(street = "Calle Mayor 5", area = null, town = "Soria"))
        assertEquals("Main Street, Kilbride", PlaceAddress.line(street = "12-14 Main Street", area = null, town = "Kilbride"))
    }

    // From the bot review of #967: only a street of three words lost a number at its end, so
    // "Hauptstraße 12" and "Kerkstraat 5" kept theirs, and that is how German and Dutch addresses
    // are written. A number at the end comes off unless the street is a numbered road.
    @Test
    fun `a house number after a one-word street is left out`() {
        assertEquals("Hauptstraße, Bonn", PlaceAddress.line(street = "Hauptstraße 12", area = null, town = "Bonn"))
        assertEquals("Kerkstraat, Leiden", PlaceAddress.line(street = "Kerkstraat 5", area = null, town = "Leiden"))
        assertEquals("Main Street, Kilbride", PlaceAddress.line(street = "Main Street 5a", area = null, town = "Kilbride"))
    }

    @Test
    fun `a numbered road keeps its number - it is the road's name`() {
        for (road in listOf("Route 66", "Highway 1", "Interstate 5", "N 11", "A 1", "US 101", "County Road 12", "State Route 9")) {
            assertEquals("$road, Town", PlaceAddress.line(street = road, area = null, town = "Town"), road)
        }
    }

    @Test
    fun `an area that is a location code is not taken either`() {
        assertEquals("Main Street, Kilbride", PlaceAddress.line(street = "Main Street", area = "9C5M8QXR+2V", town = "Kilbride"))
        assertNull(PlaceAddress.line(street = null, area = "9C5M8QXR+2V", town = "Kilbride"))
    }

    @Test
    fun `a number that is the street's name stays`() {
        assertEquals("5th Avenue, New York", PlaceAddress.line(street = "5th Avenue", area = null, town = "New York"))
        assertEquals("Route 66, Tulsa", PlaceAddress.line(street = "Route 66", area = null, town = "Tulsa"))
        assertEquals("N11, Bray", PlaceAddress.line(street = "N11", area = null, town = "Bray"))
    }

    @Test
    fun `a location code or an unnamed road is not a street - the area stands in`() {
        assertEquals("Old Town, Kilbride", PlaceAddress.line(street = "9C5M8QXR+2V", area = "Old Town", town = "Kilbride"))
        assertEquals("Old Town, Kilbride", PlaceAddress.line(street = "Unnamed Road", area = "Old Town", town = "Kilbride"))
    }

    // ===== What the person is told before anything leaves =====

    @Test
    fun `the offer says plainly that the position leaves the phone - and to whom`() {
        assertTrue("leaves" in PlaceAddress.COST || "sends" in PlaceAddress.COST)
        assertTrue("Google" in PlaceAddress.COST)
        // Not "once": a failed lookup can be tapped again. It says what stops it being asked again.
        assertTrue("not asked again" in PlaceAddress.COST)
        // Never the claim the rest of the home makes, which this one action breaks.
        assertFalse("stays on the phone" in PlaceAddress.COST)
    }
}
