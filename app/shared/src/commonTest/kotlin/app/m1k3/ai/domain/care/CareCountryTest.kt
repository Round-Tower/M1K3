package app.m1k3.ai.domain.care

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Signed: Kev + claude-opus-5-6, 2026-12-31. Prior: none (new file). Confidence 0.9. */
class CareCountryTest {
    // Kev's own Pixel, 2026-12-31: English (United States) on an Irish network. By the setting it said 988.
    @Test
    fun `a phone in Ireland set to American English is given Ireland's number`() {
        val country = CareCountry.pick(network = "ie", sim = "ie", setting = "US")
        assertEquals("IE", country)
        assertTrue("116 123" in CrisisReply.text(CrisisReply.Kind.SPEAKER, country, "en"))
    }

    @Test
    fun `abroad it is the country they are in, not the one the SIM is from`() {
        assertEquals("FR", CareCountry.pick(network = "fr", sim = "ie", setting = "IE"))
    }

    @Test
    fun `with no network it is the SIM's, and with neither the setting's`() {
        assertEquals("IE", CareCountry.pick(network = "", sim = "ie", setting = "US"))
        assertEquals("US", CareCountry.pick(network = null, sim = " ", setting = "US"))
        assertNull(CareCountry.pick(network = null, sim = null, setting = ""))
    }

    @Test
    fun `a country M1K3 has no number for is not swapped for the setting's`() {
        val country = CareCountry.pick(network = "is", sim = "is", setting = "US")
        assertEquals("IS", country)
        assertTrue("988" !in CrisisReply.text(CrisisReply.Kind.SPEAKER, country, "en"))
    }
}
