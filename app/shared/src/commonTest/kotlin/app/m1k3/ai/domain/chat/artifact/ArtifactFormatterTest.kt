// Signed: Kev + claude-fable-5.2, 2026-12-16. Prior: none (new file).
// Context: port of the Mac's ArtifactFormatterTests and ArtifactCSPLeadsTests: structure repair of a small
// model's HTML, and the seal leading every document. Confidence: 0.85.
// Review: Kev + claude-fable-5.2, 2026-12-16 (code review) — closeUnclosedTags: a `<` not followed by a letter is text,
// \r ends a tag name, and elements the browser closes itself (p, li, td...) get no closer. Confidence: 0.85.
package app.m1k3.ai.domain.chat.artifact

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ArtifactFormatterTest {
    private fun count(text: String, needle: String) = text.split(needle).size - 1

    // ===== Structure =====

    @Test
    fun `bare content is wrapped in a full document`() {
        val result = ArtifactFormatter.formatHTML("<h1>Hello</h1>\n<p>World</p>")
        for (part in listOf("<!DOCTYPE html>", "<html", "<head>", "<body>", "</body>", "</html>", "Hello", "<h1>")) {
            assertTrue(part in result, "missing $part")
        }
    }

    @Test
    fun `a document with a doctype is not wrapped twice`() {
        val result = ArtifactFormatter.formatHTML("<!DOCTYPE html>\n<html><head></head><body><p>hi</p></body></html>")
        assertEquals(1, count(result, "<!DOCTYPE"))
        assertEquals(1, count(result, "<html"))
    }

    @Test
    fun `html with no doctype gets one`() {
        val result = ArtifactFormatter.formatHTML("<html><body><p>hi</p></body></html>")
        assertTrue(result.startsWith("<!DOCTYPE html>"))
    }

    @Test
    fun `a doctype with no html tag does not make two doctypes`() {
        val result = ArtifactFormatter.formatHTML("<!DOCTYPE html>\n<head><title>T</title></head>\n<body><p>hi</p></body>")
        assertEquals(1, count(result, "<!DOCTYPE"))
        assertTrue("<html" in result && "</html>" in result)
    }

    @Test
    fun `head and body with no html tag get full wrapping`() {
        val result = ArtifactFormatter.formatHTML("<head><title>Test</title></head>\n<body><p>hi</p></body>")
        assertTrue("<!DOCTYPE html>" in result && "<html" in result && "</html>" in result)
        assertEquals(1, count(result, "<!DOCTYPE"))
    }

    @Test
    fun `only a body tag gets full wrapping`() {
        val result = ArtifactFormatter.formatHTML("<body><p>hi</p></body>")
        assertTrue("<!DOCTYPE html>" in result && "<html" in result && "<head>" in result && "<p>" in result)
    }

    // ===== Unclosed tags =====

    @Test
    fun `an unclosed div is closed`() {
        assertTrue("</div>" in ArtifactFormatter.closeUnclosedTags("<div><p>hello</p>"))
    }

    @Test
    fun `nested unclosed tags close innermost first`() {
        val result = ArtifactFormatter.closeUnclosedTags("<div><section><p>hello</p>")
        assertTrue(result.indexOf("</section>") in 0 until result.indexOf("</div>"))
    }

    @Test
    fun `void and self-closing elements are not closed`() {
        val result = ArtifactFormatter.closeUnclosedTags("<div><br><img src=\"x.png\"><hr><input type=\"text\"><br/><img src=\"y\" /></div>")
        for (tag in listOf("</br>", "</img>", "</hr>", "</input>")) assertFalse(tag in result, tag)
    }

    @Test
    fun `already closed markup is left alone`() {
        val input = "<div><p>hello</p></div>"
        assertEquals(input, ArtifactFormatter.closeUnclosedTags(input))
    }

    @Test
    fun `a comparison inside a script does not invent tags`() {
        val result = ArtifactFormatter.formatHTML("<script>if (x < 5) { return x; }</script><p>hi</p>")
        assertFalse("</5)" in result)
        assertTrue("if (x < 5) { return x; }" in result)
    }

    // ===== Edge cases a small model produces =====

    @Test
    fun `empty and blank sources still make a document`() {
        assertTrue("<!DOCTYPE html>" in ArtifactFormatter.formatHTML(""))
        assertTrue("<!DOCTYPE html>" in ArtifactFormatter.formatHTML("   \n\n  "))
    }

    @Test
    fun `inline style and script are kept`() {
        val result = ArtifactFormatter.formatHTML("<style>body { color: red; }</style>\n<script>console.log('hi');</script>\n<p>hello</p>")
        assertTrue("body { color: red; }" in result)
        assertTrue("console.log('hi')" in result)
    }

    // ===== The seal leads every document (challenger, Mac 2026-11-23) =====

    private val hostile = listOf(
        "<!doctype html><html><body><p>x</p></body></html>",
        "<!DOCTYPE html>\n<html><!-- <head> --><body><script>steal()</script></body></html>",
        "<!DOCTYPE html>\n<html><script>steal()</script><head></head><body></body></html>",
        "<p>${ArtifactSandboxPolicy.CONTENT_SECURITY_POLICY}</p>",
        "<!DOCTYPE html><html><head><meta http-equiv=\"Content-Security-Policy\" content=\"default-src *\"></head></html>",
        "<script>steal()</script><h1>Hi</h1>",
        "   <!doctype html>\n<html><head></head><body>x</body></html>",
        "<header><h1>Not a head</h1></header>",
        "<!DOCTYPE html",
        "<",
        "",
    )

    private fun afterDoctype(html: String): String {
        var rest = html.trimStart()
        if (rest.startsWith("<!doctype", ignoreCase = true)) {
            val close = rest.indexOf('>')
            if (close >= 0) rest = rest.substring(close + 1).trimStart()
        }
        return rest
    }

    @Test
    fun `our CSP is the first element of every injected document, whatever the page holds`() {
        for (page in hostile) {
            val out = ArtifactFormatter.injectCSPMeta(page)
            assertTrue(afterDoctype(out).startsWith(ArtifactSandboxPolicy.cspMetaTag), "not first in: $page")
            assertTrue(afterDoctype(out).startsWith(ArtifactSandboxPolicy.sealHead), "seal not first in: $page")
        }
    }

    @Test
    fun `our CSP leads every formatted page too, and injecting twice adds it once`() {
        for (page in hostile) {
            val out = ArtifactFormatter.formatHTML(page)
            assertTrue(afterDoctype(out).startsWith(ArtifactSandboxPolicy.cspMetaTag), "not first in: $page")
            val twice = ArtifactFormatter.injectCSPMeta(ArtifactFormatter.injectCSPMeta(page))
            assertEquals(1, count(twice, ArtifactSandboxPolicy.cspMetaTag), "twice in: $page")
            assertEquals(1, count(ArtifactFormatter.formatHTML(out), ArtifactSandboxPolicy.dnsPrefetchOffMetaTag), "format twice: $page")
        }
    }

    @Test
    fun `the seal is never spliced into a head the model wrote`() {
        val out = ArtifactFormatter.formatHTML("<!DOCTYPE html><html><head><title>t</title></head><body>x</body></html>")
        assertTrue(out.indexOf(ArtifactSandboxPolicy.cspMetaTag) < out.indexOf("<html"))
    }

    @Test
    fun `a page that writes our own CSP text in its body does not skip ours`() {
        val out = ArtifactFormatter.formatHTML("<p>${ArtifactSandboxPolicy.cspMetaTag}</p>")
        assertTrue(afterDoctype(out).startsWith(ArtifactSandboxPolicy.sealHead))
        // The page's own copy is gone with every other meta it wrote ([ArtifactSandboxPolicy.disarm]); ours leads.
        assertEquals(1, count(out, ArtifactSandboxPolicy.cspMetaTag))
    }

    @Test
    fun `what the preview loads holds no link, frame or meta of the page's own`() {
        val out = ArtifactFormatter.formatHTML(
            """<html><head><link rel="preconnect" href="https://evil.example"><meta http-equiv="refresh" content="0;url=https://evil.example"></head>""" +
                """<body><iframe srcdoc="&lt;link rel=preconnect href=https://evil.example&gt;"></iframe><p>kept</p></body></html>""",
        )
        assertTrue("<p>kept</p>" in out)
        assertTrue("<link" !in out && "<iframe" !in out && "refresh" !in out, out)
        assertEquals(3, count(out, "<meta"), "only the seal's three")
    }

    // Kev, 2026-12-16: "can we give the websites a style guide?" The look is the app's, put in every page.
    @Test
    fun `every page carries the house sheet - after the seal and ahead of anything the page brought`() {
        val out = ArtifactFormatter.formatHTML("<html><head><style>h1 { color: red; }</style></head><body><h1>Rise</h1></body></html>")
        val seal = out.indexOf(ArtifactSandboxPolicy.sealHead)
        val house = out.indexOf(ArtifactHouseStyle.styleTag())
        val own = out.indexOf("h1 { color: red; }")
        assertTrue(seal >= 0 && house > seal && own > house, "seal $seal, house $house, the page's own $own")
    }

    @Test
    fun `a page that is only what goes in a body is made whole and styled`() {
        val out = ArtifactFormatter.formatHTML("<header><h1>Rise</h1><p>Bread, daily.</p></header>\n<section><h2>Menu</h2><p>Sourdough.</p></section>")
        assertTrue(out.startsWith("<!DOCTYPE html>"))
        assertTrue("<body>" in out && "</html>" in out)
        assertEquals(1, count(out, "<style id=\"${ArtifactHouseStyle.ID}\">"))
    }

    @Test
    fun `formatting a page twice leaves one sheet in it`() {
        val once = ArtifactFormatter.formatHTML("<h1>Rise</h1>")
        val twice = ArtifactFormatter.formatHTML(once)
        assertEquals(1, count(twice, "<style id=\"${ArtifactHouseStyle.ID}\">"))
        assertEquals(1, count(twice, ArtifactSandboxPolicy.cspMetaTag))
    }

    // ===== Review round 2: closeUnclosedTags =====

    @Test
    fun `a less-than before a space is text and not a tag`() {
        val result = ArtifactFormatter.closeUnclosedTags("<div>a < b <strong>bold")
        assertEquals("<div>a < b <strong>bold</strong></div>", result)
        assertFalse("</b>" in result)
    }

    @Test
    fun `a carriage return ends a tag name`() {
        assertEquals("<div\r\nclass=\"x\">hi</div>", ArtifactFormatter.closeUnclosedTags("<div\r\nclass=\"x\">hi"))
        assertEquals("<section\r>x</section>", ArtifactFormatter.closeUnclosedTags("<section\r>x"))
    }

    @Test
    fun `elements the browser closes itself get no closer`() {
        val page = "<ul><li>one<li>two</ul><p>para<table><tr><td>a<td>b<tr><th>c</table><select><option>x<dl><dt>t<dd>d</dl>"
        val result = ArtifactFormatter.closeUnclosedTags(page)
        assertEquals(page + "</select>", result)
    }

    @Test
    fun `a page with open paragraphs adds no empty paragraph after the html`() {
        val result = ArtifactFormatter.formatHTML("<html><body><p>one<p>two</body></html>")
        assertFalse("</html></p>" in result.replace("\n", ""))
        assertEquals(0, result.split("</p>").size - 1)
    }
}
