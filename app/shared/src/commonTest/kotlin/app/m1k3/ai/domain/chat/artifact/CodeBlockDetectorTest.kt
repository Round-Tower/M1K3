// Signed: Kev + claude-fable-5.2, 2026-12-16. Prior: none (new file; ports the applicable cases of the Mac's
// CodeBlockDetectorTests, plus the Android <artifact> tag cases that ArtifactParserTest held before ArtifactData went).
// Context: pages and code are found in an answer's text when it is drawn, never stored. Confidence: 0.85.
package app.m1k3.ai.domain.chat.artifact

import app.m1k3.ai.domain.chat.artifact.CodeArtifact.Language
import app.m1k3.ai.domain.chat.artifact.CodeArtifact.Origin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CodeBlockDetectorTest {
    private fun detect(text: String) = CodeBlockDetector.detect(text)

    // ===== The <artifact> tag: an html page =====

    @Test
    fun `an artifact tag is an html page`() {
        val html = "<html><body><p>Hello</p></body></html>"
        val found = detect("""<artifact id="hello" type="html">$html</artifact>""")
        assertEquals(1, found.size)
        assertEquals(Language.Html, found[0].language)
        assertEquals(html, found[0].source)
        assertEquals(Origin.Tag, found[0].origin)
        assertTrue(found[0].isRenderable)
    }

    @Test
    fun `an artifact tag with no type is still a page, and a title attribute names it`() {
        val found = detect("""Here: <artifact title="Timer"><div>00:00</div></artifact> done""")
        assertEquals("Timer", found.single().title)
        assertEquals("<div>00:00</div>", found.single().source)
    }

    @Test
    fun `an artifact page is trimmed and keeps its lines`() {
        val found = detect("<artifact id=\"a\" type=\"html\">\n  <!DOCTYPE html>\n  <html>\n    <body><p>hi</p></body>\n  </html>\n</artifact>")
        assertTrue(found.single().source.startsWith("<!DOCTYPE html>"))
        assertTrue(found.single().source.endsWith("</html>"))
        assertTrue("\n" in found.single().source)
    }

    @Test
    fun `two artifact tags are two pages in order`() {
        val found = detect("""First: <artifact id="a1"><p>one</p></artifact> Second: <artifact id="a2"><p>two</p></artifact>""")
        assertEquals(listOf("<p>one</p>", "<p>two</p>"), found.map { it.source })
    }

    @Test
    fun `an artifact tag holding only words is no page`() {
        assertTrue(detect("""<artifact id="planet_name" type="text">Mercury</artifact>""").isEmpty())
        assertTrue(detect("<artifact type=\"text\">true if a < b and b > c</artifact>").isEmpty())
    }

    @Test
    fun `an answer with a page and wrapped words keeps only the page`() {
        val found = detect("""<artifact type="text">Here you go.</artifact> <artifact id="c" type="html"><p>hi</p></artifact>""")
        assertEquals(listOf("<p>hi</p>"), found.map { it.source })
    }

    @Test
    fun `an empty artifact tag is dropped`() {
        assertTrue(detect("Done.<artifact type=\"html\">  </artifact>").isEmpty())
    }

    @Test
    fun `a fence inside an artifact tag is not captured twice`() {
        val found = detect("<artifact title=\"Doc\">\n<p>x</p>\n```js\nconst x = 1\n```\n</artifact>")
        assertEquals(1, found.size)
        assertEquals(Language.Html, found.single().language)
    }

    // ===== Fenced blocks =====

    @Test
    fun `any tagged fence is code with its label`() {
        val python = detect("```python\nprint('hi')\n```").single()
        assertEquals(Language.Code, python.language)
        assertEquals("python", python.languageLabel)
        assertEquals("print('hi')", python.source)
        assertFalse(python.isRenderable)
        assertEquals("swift", detect("```swift\nlet x = 1\n```").single().languageLabel)
    }

    @Test
    fun `a fenced html block is a renderable block, not a page card`() {
        val found = detect("Here is a page:\n\n```html\n<h1>Hello</h1>\n<p>World</p>\n```\n\nHope that helps!").single()
        assertEquals(Language.Html, found.language)
        assertEquals(Origin.Fence, found.origin)
        assertTrue("<h1>Hello</h1>" in found.source)
    }

    @Test
    fun `css and js fences, and javascript as a tag`() {
        assertEquals(Language.Css, detect("```css\nbody { color: red; }\n```").single().language)
        assertEquals(Language.Js, detect("```js\nfunction hello() { return 1; }\n```").single().language)
        assertEquals(Language.Js, detect("```javascript\nconst x = 42;\n```").single().language)
        assertEquals(Language.Markdown, detect("```markdown\n# Notes\n- one\n```").single().language)
    }

    @Test
    fun `the tag is read from the fence line case-blind and by its first word`() {
        assertEquals(Language.Html, detect("```HTML\n<p>x</p>\n```").single().language)
        assertEquals(Language.Html, detect("```html title=\"x\"\n<p>x</p>\n```").single().language)
    }

    @Test
    fun `an untagged fence is sniffed - a snippet of markup is html`() {
        assertEquals(Language.Html, detect("```\n<div><p>hello</p></div>\n```").single().language)
    }

    @Test
    fun `an untagged fence of plain words is skipped`() {
        assertTrue(detect("```\njust some plain prose in a fence\n```").isEmpty())
    }

    @Test
    fun `an empty fence is skipped`() {
        assertTrue(detect("```html\n\n```").isEmpty())
    }

    @Test
    fun `a typed answer block fence is a card, never an artifact`() {
        val steps = "```m1k3-steps\n{\"steps\": [\"Loosen the nut.\"]}\n```"
        val choices = "```m1k3-choices\n{\"prompt\": \"Which?\", \"options\": [\"A\", \"B\"]}\n```"
        assertTrue(detect("Here's how:\n$steps\nThen:\n$choices").isEmpty())
        assertTrue(detect("```M1K3-Steps\n{\"steps\": [\"One\"]}\n```").isEmpty())
        assertEquals("swift", detect("$steps\nCode:\n```swift\nlet x = 1\n```").single().languageLabel)
    }

    @Test
    fun `several fences are several blocks`() {
        assertEquals(2, detect("```html\n<p>one</p>\n```\n\nAnd also:\n\n```css\nbody { margin: 0; }\n```").size)
    }

    // ===== Streaming: an unclosed fence is code, never a page =====

    @Test
    fun `an unclosed fence at the end of a streamed answer is a code block, never a page`() {
        val found = detect("```html\n<h1>Hello").single()
        assertEquals(Language.Code, found.language)
        assertEquals("html", found.languageLabel)
        assertFalse(found.isRenderable)
        assertTrue("Hello" in found.source)
    }

    @Test
    fun `an unclosed untagged fence that looks like a page is still not a page`() {
        val found = detect("```\n<!DOCTYPE html>\n<html><body>x").single()
        assertFalse(found.isRenderable)
    }

    @Test
    fun `an unclosed fence stops the whole-text document fallback too`() {
        assertTrue(detect("```html\n<!DOCTYPE html>\n<html>\n<body>").none { it.isRenderable })
    }

    // ===== The whole text is a document =====

    @Test
    fun `an unfenced full document is a page`() {
        val found = detect("<!DOCTYPE html>\n<html>\n<head><title>Test</title></head>\n<body><p>Hello</p></body>\n</html>").single()
        assertEquals(Language.Html, found.language)
        assertEquals(Origin.Document, found.origin)
        assertTrue(found.isRenderable)
    }

    @Test
    fun `an unfenced document with css inside is html, not css`() {
        val text = "Here's your page:\n\n<!DOCTYPE html>\n<html>\n<head>\n<style>\nbody { background-color: #f4f4f9; }\nh1 { margin: 0; font-size: 2.5em; }\n</style>\n</head>\n<body>\n<header><h1>Hello</h1></header>\n</body>\n</html>"
        assertEquals(Language.Html, detect(text).single().language)
    }

    @Test
    fun `prose that merely mentions html tags is not a page`() {
        assertTrue(detect("To make a page, wrap it in <html> tags and add a <!doctype html> declaration at the very top of the file.").isEmpty())
        assertTrue(detect("In HTML, the <head> element holds metadata and <body> holds content.").isEmpty())
        assertTrue(detect("The <head> tag holds metadata.\nThe <body> tag holds content.").isEmpty())
    }

    @Test
    fun `plain text and empty text have none`() {
        assertTrue(detect("Just a normal answer about coffee shops and their history.").isEmpty())
        assertTrue(detect("").isEmpty())
        assertNull(detect("Hello, how can I help?").firstOrNull())
    }
}
