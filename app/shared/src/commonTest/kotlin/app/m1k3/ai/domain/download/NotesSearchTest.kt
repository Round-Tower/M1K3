package app.m1k3.ai.domain.download

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Signed: Kev + claude-fable-5.2, 2026-12-11. Prior: none (new file). Confidence 0.85: the words
 * and when they are shown; no screen is drawn here.
 */
class NotesSearchTest {
    @Test
    fun `with no documents there is nothing to offer`() {
        assertNull(NotesSearchOffer.card(NotesSearchState.Absent(), documents = 0))
    }

    @Test
    fun `with a document and no file the card names the size and the host before the yes`() {
        val card = NotesSearchOffer.card(NotesSearchState.Absent(), documents = 1)!!
        assertEquals("FIND NOTES BY MEANING", card.title)
        assertTrue("about 334 MB" in card.detail, card.detail)
        assertTrue("Hugging Face" in card.detail)
        assertTrue("exact words" in card.detail, "it says what M1K3 does until then")
        assertEquals("Download", card.yes)
        assertEquals("Not now", card.no)
    }

    @Test
    fun `a fetch that stopped part way asks again, and says how far it got`() {
        val card = NotesSearchOffer.card(NotesSearchState.Absent(percentHere = 40), documents = 3)!!
        assertTrue("40%" in card.detail, card.detail)
        assertEquals("Finish the download", card.yes)
        assertEquals("Remove it", card.no, "a half nobody finishes is dead weight: no is the way to be rid of it")
    }

    @Test
    fun `a fetch that failed says so in a person's words and offers another try`() {
        val card = NotesSearchOffer.card(NotesSearchState.Failed("The download stopped. Check the connection."), documents = 1)!!
        assertTrue(card.detail.startsWith("The download stopped. Check the connection."))
        assertEquals("Try again", card.yes)
    }

    @Test
    fun `while it fetches and once it is here there is no question to ask`() {
        assertNull(NotesSearchOffer.card(NotesSearchState.Fetching(12), documents = 1))
        assertNull(NotesSearchOffer.card(NotesSearchState.Here, documents = 1))
    }

    @Test
    fun `the settings row always says where things stand`() {
        assertEquals("about 334 MB, once, from Hugging Face. Until then notes are found by exact words.", NotesSearchOffer.row(NotesSearchState.Absent()))
        assertEquals("Stopped at 40%. about 334 MB, once, from Hugging Face.", NotesSearchOffer.row(NotesSearchState.Absent(percentHere = 40)))
        assertEquals("Downloading, 12%", NotesSearchOffer.row(NotesSearchState.Fetching(12)))
        assertEquals("Downloading…", NotesSearchOffer.row(NotesSearchState.Fetching(null)))
        assertEquals("On this phone", NotesSearchOffer.row(NotesSearchState.Here))
        assertEquals("No connection.", NotesSearchOffer.row(NotesSearchState.Failed("No connection.")))
    }

    @Test
    fun `not now is remembered for the plain ask, and never hides a half file or a failure`() {
        assertNull(NotesSearchOffer.card(NotesSearchState.Absent(), documents = 2, setAside = true))
        assertEquals("Finish the download", NotesSearchOffer.card(NotesSearchState.Absent(percentHere = 40), documents = 2, setAside = true)?.yes)
        assertEquals("Try again", NotesSearchOffer.card(NotesSearchState.Failed("No connection."), documents = 2, setAside = true)?.yes)
    }

    @Test
    fun `a file that is here and will not load says what another download costs`() {
        val card = NotesSearchOffer.card(NotesSearchState.Broken, documents = 1)!!
        assertTrue("would not load" in card.detail, card.detail)
        assertTrue("about 334 MB" in card.detail && "Hugging Face" in card.detail, card.detail)
        assertEquals("Download again", card.yes)
        assertEquals("Not now", card.no)
        assertNull(NotesSearchOffer.card(NotesSearchState.Broken, documents = 1, setAside = true), "said no once: Settings' row is the way back")
        assertTrue("would not load" in NotesSearchOffer.row(NotesSearchState.Broken))
        assertTrue("about 334 MB" in NotesSearchOffer.row(NotesSearchState.Broken))
    }

    @Test
    fun `while it arrives the typed line holds still and the number ticks beside the bar`() {
        assertEquals("Starting…", NotesSearchOffer.arriving(NotesSearchState.Fetching(null)))
        assertNull(NotesSearchOffer.count(NotesSearchState.Fetching(null)))
        // A line that changed at every percent would never finish typing.
        assertEquals(NotesSearchOffer.arriving(NotesSearchState.Fetching(12)), NotesSearchOffer.arriving(NotesSearchState.Fetching(13)))
        assertEquals("about 334 MB, from Hugging Face", NotesSearchOffer.arriving(NotesSearchState.Fetching(12)))
        assertEquals("12%", NotesSearchOffer.count(NotesSearchState.Fetching(12)))
    }

    @Test
    fun `how far a stopped fetch got is a whole percent of the file's listed size`() {
        assertEquals(0, NotesSearchState.percentOf(0))
        assertEquals(40, NotesSearchState.percentOf(133_436_378))
        assertEquals(99, NotesSearchState.percentOf(333_590_943), "never 100 while a byte is missing")
        assertEquals(99, NotesSearchState.percentOf(999_999_999), "a part bigger than the listing is still not the whole file")
    }
}
