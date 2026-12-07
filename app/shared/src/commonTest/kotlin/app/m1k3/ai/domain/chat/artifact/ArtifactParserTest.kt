package app.m1k3.ai.domain.chat.artifact

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * TDD Tests for ArtifactParser.
 *
 * Verifies extraction of <artifact> blocks from model responses,
 * leaving surrounding markdown text intact.
 */
class ArtifactParserTest {

    // ===== No artifact =====

    @Test
    fun `plain text returns single text part and no artifacts`() {
        val result = ArtifactParser.parse("Hello, how can I help?")
        assertEquals(listOf("Hello, how can I help?"), result.textParts)
        assertTrue(result.artifacts.isEmpty())
    }

    @Test
    fun `markdown-only response returns text unchanged`() {
        val md = "## Title\n\n- item one\n- item two"
        val result = ArtifactParser.parse(md)
        assertEquals(listOf(md), result.textParts)
        assertTrue(result.artifacts.isEmpty())
    }

    // ===== Single artifact =====

    @Test
    fun `single artifact extracted correctly`() {
        val html = "<html><body><p>Hello</p></body></html>"
        val input = """<artifact id="hello" type="html">$html</artifact>"""
        val result = ArtifactParser.parse(input)

        assertEquals(1, result.artifacts.size)
        assertEquals("hello", result.artifacts[0].id)
        assertEquals("html", result.artifacts[0].type)
        assertEquals(html, result.artifacts[0].html)
    }

    @Test
    fun `text before artifact preserved as first text part`() {
        val input = "Here's a timer:\n\n<artifact id=\"t\" type=\"html\"><p>timer</p></artifact>"
        val result = ArtifactParser.parse(input)

        assertEquals("Here's a timer:\n\n", result.textParts[0])
    }

    @Test
    fun `text after artifact preserved as last text part`() {
        val input = "<artifact id=\"t\" type=\"html\"><p>x</p></artifact>\n\nLet me know!"
        val result = ArtifactParser.parse(input)

        assertEquals("\n\nLet me know!", result.textParts.last())
    }

    @Test
    fun `artifact surrounded by text splits into three parts`() {
        val input = "Before\n<artifact id=\"a\" type=\"html\"><p>x</p></artifact>\nAfter"
        val result = ArtifactParser.parse(input)

        assertEquals("Before\n", result.textParts[0])
        assertEquals("\nAfter", result.textParts[1])
        assertEquals(1, result.artifacts.size)
    }

    // ===== Multiline artifact content =====

    @Test
    fun `multiline html artifact extracted correctly`() {
        val html = """
            <!DOCTYPE html>
            <html>
              <body><p>Hello</p></body>
            </html>
        """.trimIndent()
        val input = "<artifact id=\"page\" type=\"html\">$html</artifact>"
        val result = ArtifactParser.parse(input)

        assertEquals(html, result.artifacts[0].html)
    }

    // ===== Multiple artifacts =====

    @Test
    fun `two artifacts extracted in order`() {
        val input = """
            First:
            <artifact id="a1" type="html"><p>one</p></artifact>
            Second:
            <artifact id="a2" type="html"><p>two</p></artifact>
        """.trimIndent()
        val result = ArtifactParser.parse(input)

        assertEquals(2, result.artifacts.size)
        assertEquals("a1", result.artifacts[0].id)
        assertEquals("a2", result.artifacts[1].id)
    }

    // ===== ID and type defaults =====

    @Test
    fun `missing id gets generated id`() {
        val input = """<artifact type="html"><p>x</p></artifact>"""
        val result = ArtifactParser.parse(input)

        assertTrue(result.artifacts[0].id.isNotEmpty())
    }

    @Test
    fun `missing type defaults to html`() {
        val input = """<artifact id="a"><p>x</p></artifact>"""
        val result = ArtifactParser.parse(input)

        assertEquals("html", result.artifacts[0].type)
    }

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
    fun `an artifact holding only words is the answer - not a page`() {
        val result = ArtifactParser.parse("""<artifact id="planet_name" type="text">Mercury</artifact>""")

        assertTrue(result.artifacts.isEmpty())
        assertEquals("Mercury", result.textParts.joinToString(""))
    }

    @Test
    fun `words wrapped in the middle of an answer stay where they were said`() {
        val text = ArtifactParser.unwrapWords("The answer is <artifact type=\"text\">Mars</artifact>, the red one.")

        assertEquals("The answer is Mars, the red one.", text)
    }

    @Test
    fun `a page is still a page - whatever it calls itself`() {
        val page = """<artifact id="t" type="text"><div>00:00</div></artifact>"""

        assertEquals(page, ArtifactParser.unwrapWords(page))
        assertEquals(1, ArtifactParser.parse(page).artifacts.size)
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
    fun `an answer with a page and wrapped words keeps the page and frees the words`() {
        val input = """<artifact type="text">Here you go.</artifact> <artifact id="c" type="html"><p>hi</p></artifact>"""
        val result = ArtifactParser.parse(input)

        assertEquals(listOf("c"), result.artifacts.map { it.id })
        assertEquals("Here you go. ", result.textParts.joinToString(""))
    }

    @Test
    fun `an empty artifact is dropped`() {
        assertEquals("Done.", ArtifactParser.unwrapWords("Done.<artifact type=\"text\">  </artifact>"))
    }

    // ===== Whitespace trimming =====

    @Test
    fun `artifact html content is trimmed`() {
        val input = "<artifact id=\"a\" type=\"html\">\n  <p>hi</p>\n</artifact>"
        val result = ArtifactParser.parse(input)
        assertEquals("<p>hi</p>", result.artifacts[0].html)
    }
}
