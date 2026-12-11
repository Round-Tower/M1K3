package app.m1k3.ai.domain.download

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Signed: Kev + claude-fable-5.2, 2026-12-11. Prior: none (new file). Confidence 0.85: the words.
 */
class BrainFetchOfferTest {
    @Test
    fun `the ask names the brain, the size that will really be fetched, and where from`() {
        val card = BrainFetchOffer.card(brain = "Lil", megabytes = 1281, again = false)
        assertEquals("DOWNLOAD LIL?", card.title)
        assertEquals(
            "Lil is one file, about 1.3 GB, fetched once from Hugging Face and kept on this phone. M1K3 uses it as soon as it lands.",
            card.detail,
        )
        assertEquals("Not now", card.no)
        assertEquals("Download", card.yes)
    }

    @Test
    fun `download again says the file on the phone is thrown away first`() {
        val card = BrainFetchOffer.card(brain = "Big", megabytes = 2588, again = true)
        assertEquals("DOWNLOAD BIG AGAIN?", card.title)
        assertTrue("would not load" in card.detail, card.detail)
        assertTrue("throws that file away" in card.detail, card.detail)
        assertTrue("about 2.6 GB" in card.detail, card.detail)
        assertTrue("Hugging Face" in card.detail, card.detail)
        assertEquals("Download again", card.yes)
    }

    @Test
    fun `the ask says so when a yes stops another download`() {
        val card = BrainFetchOffer.card(brain = "Big", megabytes = 2588, again = false, stops = "Lil")
        assertTrue(card.detail.endsWith(" Saying yes stops Lil's download."), card.detail)
        assertTrue(" stops " !in BrainFetchOffer.card("Big", 2588, again = false).detail)
    }

    @Test
    fun `no ask ever says a size without about`() {
        for (again in listOf(false, true)) {
            val detail = BrainFetchOffer.card("Mini", 533, again).detail
            assertTrue("about 533 MB" in detail, detail)
        }
    }
}
