// Signed: Kev + claude-fable-5.2, 2026-12-16. Prior: none (new file; ports the applicable cases of the Mac's
// ArtifactOpenPolicyTests). Context: which code opens in the page sheet. Confidence: 0.85.
package app.m1k3.ai.domain.chat.artifact

import app.m1k3.ai.domain.chat.AnswerText
import app.m1k3.ai.domain.chat.artifact.CodeArtifact.Language
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ArtifactOpenPolicyTest {
    // ===== The Open button on one code block =====

    @Test
    fun `an html block opens as html, rendered`() {
        val artifact = ArtifactOpenPolicy.artifact(language = "html", code = "<h1>Hi</h1>")
        assertEquals(Language.Html, artifact?.language)
        assertEquals("<h1>Hi</h1>", artifact?.source)
        assertEquals(true, artifact?.isRenderable)
    }

    @Test
    fun `a named language opens as code carrying its label`() {
        val artifact = ArtifactOpenPolicy.artifact(language = "python", code = "print(1)")
        assertEquals(Language.Code, artifact?.language)
        assertEquals("python", artifact?.languageLabel)
    }

    @Test
    fun `an untagged block is sniffed - a full page is html`() {
        assertEquals(Language.Html, ArtifactOpenPolicy.artifact(null, "<!DOCTYPE html><html><body>x</body></html>")?.language)
    }

    @Test
    fun `an untagged block that is not recognisably anything still opens as code`() {
        val artifact = ArtifactOpenPolicy.artifact(language = "", code = "just some text")
        assertEquals(Language.Code, artifact?.language)
        assertNull(artifact?.languageLabel)
    }

    @Test
    fun `the tag is case-blind and trimmed`() {
        assertEquals(Language.Html, ArtifactOpenPolicy.artifact(" HTML ", "<p>x</p>")?.language)
        assertEquals(Language.Css, ArtifactOpenPolicy.artifact("CSS", "a{color:red}")?.language)
    }

    @Test
    fun `an empty block opens nothing`() {
        assertNull(ArtifactOpenPolicy.artifact("html", "  \n"))
    }

    // ===== Auto-open: the first renderable artifact of a finished answer (domain only, not wired to the UI yet) =====

    @Test
    fun `auto-open picks the html block even when code comes first`() {
        val text = "```python\nprint(1)\n```\n```html\n<h1>Page</h1>\n```"
        assertEquals(Language.Html, ArtifactOpenPolicy.autoOpen(inAnswer = text)?.language)
    }

    @Test
    fun `auto-open leaves plain code to its Open button`() {
        assertNull(ArtifactOpenPolicy.autoOpen(inAnswer = "```swift\nlet x = 1\n```"))
    }

    @Test
    fun `auto-open finds a tagged page`() {
        assertEquals("Plan", ArtifactOpenPolicy.autoOpen(inAnswer = "<artifact title=\"Plan\"><h1>Plan</h1></artifact>")?.title)
    }

    @Test
    fun `auto-open on nothing is nothing, and an unclosed fence never auto-opens`() {
        assertNull(ArtifactOpenPolicy.autoOpen(inAnswer = "No code here."))
        assertNull(ArtifactOpenPolicy.autoOpen(inAnswer = ""))
        assertNull(ArtifactOpenPolicy.autoOpen(inAnswer = "```html\n<h1>Streaming"))
        assertNull(ArtifactOpenPolicy.autoOpen(from = emptyList()))
    }

    // ===== Page cards: pages with no code block of their own to carry an Open button =====

    @Test
    fun `a tagged page and an unfenced document get a card, a fenced block does not`() {
        val tagged = "Here: <artifact title=\"Timer\"><div>00:00</div></artifact>"
        assertEquals(listOf("<div>00:00</div>"), ArtifactOpenPolicy.pageCards(inAnswer = tagged).map { it.source })

        val doc = "<!DOCTYPE html>\n<html>\n<body><p>x</p></body>\n</html>"
        assertEquals(1, ArtifactOpenPolicy.pageCards(inAnswer = doc).size)

        assertTrue(ArtifactOpenPolicy.pageCards(inAnswer = "```html\n<p>x</p>\n```").isEmpty(), "the block has its own Open")
        assertTrue(ArtifactOpenPolicy.pageCards(inAnswer = "```python\nprint(1)\n```").isEmpty())
    }

    // ===== Reachable from every path (the tools path never attached a page) =====

    @Test
    fun `a page in the answer text is found from the text alone, however the answer got there`() {
        // The legacy path used to attach `artifact` to the message; the tools path never did, and AnswerText hides the
        // tag. Both now read the same stored text, so one answer text means one page on either path.
        val stored = "Here you go.\n<artifact id=\"t\" type=\"html\"><div>00:00</div></artifact>"
        assertFalse("artifact" in AnswerText.displayed(stored), "the tag is hidden from the words")
        assertEquals(1, ArtifactOpenPolicy.pageCards(inAnswer = stored).size)
    }

    // Big's budget can run out on the line after the page: the page is whole, and only the fence is not shut.
    @Test
    fun `a page written to its end is a page - though the answer stopped before the fence shut`() {
        assertTrue(ArtifactOpenPolicy.whole("<!DOCTYPE html><html><body>x</body></html>", fenceClosed = false))
        assertTrue(ArtifactOpenPolicy.whole("<html><body>x</body></HTML>\n", fenceClosed = false))
        assertTrue(ArtifactOpenPolicy.whole("<p>half", fenceClosed = true))
        assertFalse(ArtifactOpenPolicy.whole("<!DOCTYPE html><html><head><style>body { color:", fenceClosed = false))
        assertFalse(ArtifactOpenPolicy.whole("the tag </html> ends a page, and then", fenceClosed = false))
    }

    // Second code review, 2026-12-16: a cut page has its fence shut for it so the words can sit under it, and a shut
    // fence read as a whole page: "it won't open as one" sat under an Open button.
    @Test
    fun `half a page that was said to be cut is not whole - though its fence was shut for it`() {
        assertFalse(ArtifactOpenPolicy.whole("<section><h1>Rise</h1>", fenceClosed = true, saidCut = true))
        assertTrue(ArtifactOpenPolicy.whole("<section><h1>Rise</h1></section>", fenceClosed = true, saidCut = false))
        assertTrue(ArtifactOpenPolicy.whole("<section><h1>Rise</h1></section>", fenceClosed = true))
    }

    @Test
    fun `a page opens by itself only over the chat it was asked in`() {
        assertTrue(ArtifactOpenPolicy.opensOver(askedIn = 7, showing = 7))
        assertFalse(ArtifactOpenPolicy.opensOver(askedIn = 7, showing = 8))
        assertFalse(ArtifactOpenPolicy.opensOver(askedIn = 7, showing = null))
        // A first turn, before its chat has been saved, is asked in no chat and shown over none.
        assertTrue(ArtifactOpenPolicy.opensOver(askedIn = null, showing = null))
    }
}
