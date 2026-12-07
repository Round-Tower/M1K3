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
    fun `with no street the area stands in - and with neither the town alone`() {
        assertEquals("Old Town, Kilbride", PlaceAddress.line(street = null, area = "Old Town", town = "Kilbride"))
        assertEquals("Kilbride", PlaceAddress.line(street = " ", area = null, town = "Kilbride"))
        assertEquals("Main Street", PlaceAddress.line(street = "Main Street", area = null, town = null))
    }

    @Test
    fun `nothing to say is no address`() {
        assertNull(PlaceAddress.line(street = null, area = null, town = null))
        assertNull(PlaceAddress.line(street = " ", area = "", town = "  "))
    }

    @Test
    fun `the same word twice is said once`() {
        assertEquals("Kilbride", PlaceAddress.line(street = null, area = "Kilbride", town = "Kilbride"))
    }

    @Test
    fun `what the address service sends back cannot break the saved line or run on`() {
        val line = PlaceAddress.line(street = "Main\tStreet\nUnit 4", area = null, town = "Kil\u0000bride")!!

        assertFalse('\t' in line || '\n' in line || '\u0000' in line, line)
        assertTrue(PlaceAddress.line(street = "x".repeat(300), area = null, town = "y".repeat(300))!!.length <= PlaceAddress.MAX_CHARS)
    }

    // ===== How it is kept =====

    @Test
    fun `a place with an address round-trips - and one saved before addresses reads as before`() {
        val withAddress = pinned.copy(address = "Main Street, Kilbride")

        assertEquals(withAddress, Places.decode(Places.encode(withAddress)))
        assertEquals(pinned, Places.decode(Places.encode(pinned)))
        assertEquals(rough, Places.decode(Places.encode(rough)))
        assertEquals(pinned, Places.decode("pin:1\tGym\t53.3501\t-6.2601\t12.0"))
    }

    @Test
    fun `a line with too many fields is not a place`() {
        assertNull(Places.decode("pin:1\tGym\t53.3501\t-6.2601\t12.0\tMain Street\textra"))
    }

    // ===== What the brain is told =====

    @Test
    fun `the brain is told the street with the place's name - never a position`() {
        assertEquals("Gym (Main Street, Kilbride)", PlaceAddress.forTheBrain("Gym", "Main Street, Kilbride"))
        assertEquals("Gym", PlaceAddress.forTheBrain("Gym", null))
        assertEquals("Gym", PlaceAddress.forTheBrain("Gym", "  "))
    }

    // ===== What the person is told before anything leaves =====

    @Test
    fun `the offer says plainly that the position leaves the phone - and to whom`() {
        assertTrue("leaves" in PlaceAddress.COST || "sends" in PlaceAddress.COST)
        assertTrue("Google" in PlaceAddress.COST)
        assertTrue("once" in PlaceAddress.COST)
        // Never the claim the rest of the home makes, which this one action breaks.
        assertFalse("stays on the phone" in PlaceAddress.COST)
    }
}
