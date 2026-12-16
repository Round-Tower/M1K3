package app.m1k3.ai.domain.chat.artifact

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Tests for ArtifactParser: telling a page from words inside an `<artifact>` tag.
 *
 * Finding the pages themselves is CodeBlockDetectorTest's (the `parse` cases that were here moved there when
 * ArtifactData went, 2026-12-16).
 */
class ArtifactParserTest {

    // ===== hasArtifacts helper =====

    @Test
    fun `hasArtifacts returns true when artifact present`() {
        assertTrue(ArtifactParser.hasArtifacts("<artifact id=\"x\" type=\"html\">h</artifact>"))
    }

    @Test
    fun `hasArtifacts returns false for plain text`() {
        assertTrue(!ArtifactParser.hasArtifacts("just text"))
    }

    // ===== An "artifact" with no page in it =====
    // Seen on the emulator, 2026-12-07: Big answered "Name one planet." with
    // `<artifact id="planet_name" type="text">Mercury</artifact>` and the chat showed no answer at
    // all. The bubble hides artifact markup and hands the inside to a web view; a bare word in a
    // web view is nothing to look at, and there was no text left for speak, copy or the voice.

    @Test
    fun `words wrapped in the middle of an answer stay where they were said`() {
        val text = ArtifactParser.unwrapWords("The answer is <artifact type=\"text\">Mars</artifact>, the red one.")

        assertEquals("The answer is Mars, the red one.", text)
    }

    @Test
    fun `a page is still a page - whatever it calls itself`() {
        val page = """<artifact id="t" type="text"><div>00:00</div></artifact>"""

        assertEquals(page, ArtifactParser.unwrapWords(page))
    }

    @Test
    fun `words with a less-than sign in them are still words`() {
        assertEquals("2 < 3 and 5 > 4", ArtifactParser.unwrapWords("<artifact type=\"html\">2 < 3 and 5 > 4</artifact>"))
    }

    // From the bot review of #964: "a < b" is prose, and with a space allowed after the sign it
    // read as a tag, so that answer stayed wrapped and blank: the bug this was written to fix.
    @Test
    fun `a comparison with letters in it is still words`() {
        assertEquals("true if a < b and b > c", ArtifactParser.unwrapWords("<artifact type=\"text\">true if a < b and b > c</artifact>"))
        assertEquals("I <3 tea", ArtifactParser.unwrapWords("<artifact>I <3 tea</artifact>"))
        assertEquals("use a<b here", ArtifactParser.unwrapWords("<artifact>use a<b here</artifact>"))
    }

    @Test
    fun `a tag is a tag however it is cased or closed`() {
        for (page in listOf("<artifact><BR/></artifact>", "<artifact><!-- note --><p>x</p></artifact>", "<artifact>text</p></artifact>", "<artifact><svg viewBox=\"0 0 1 1\"></svg></artifact>")) {
            assertEquals(page, ArtifactParser.unwrapWords(page), page)
        }
    }

    @Test
    fun `an empty artifact is dropped`() {
        assertEquals("Done.", ArtifactParser.unwrapWords("Done.<artifact type=\"text\">  </artifact>"))
    }
}
