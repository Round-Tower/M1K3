// Signed: Kev + claude-fable-5.2, 2026-12-16. Prior: none (new file; ports the applicable cases of the Mac's
// CodeArtifactTests). Context: one model of "a block of code or a page in an answer", replacing ArtifactData.
// Confidence: 0.85.
package app.m1k3.ai.domain.chat.artifact

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CodeArtifactTest {
    @Test
    fun `only html is renderable for now`() {
        assertTrue(CodeArtifact("<p>x</p>", CodeArtifact.Language.Html).isRenderable)
        for (language in listOf(CodeArtifact.Language.Css, CodeArtifact.Language.Js, CodeArtifact.Language.Markdown, CodeArtifact.Language.Code)) {
            assertFalse(CodeArtifact("x", language).isRenderable, "$language")
            assertFalse(language.isRenderable, "$language")
        }
    }

    @Test
    fun `language from a fence tag`() {
        assertEquals(CodeArtifact.Language.Html, CodeArtifact.Language.fromTag("html"))
        assertEquals(CodeArtifact.Language.Html, CodeArtifact.Language.fromTag("htm"))
        assertEquals(CodeArtifact.Language.Css, CodeArtifact.Language.fromTag("css"))
        assertEquals(CodeArtifact.Language.Js, CodeArtifact.Language.fromTag("js"))
        assertEquals(CodeArtifact.Language.Js, CodeArtifact.Language.fromTag("javascript"))
        assertEquals(CodeArtifact.Language.Markdown, CodeArtifact.Language.fromTag("md"))
        assertEquals(CodeArtifact.Language.Markdown, CodeArtifact.Language.fromTag("markdown"))
        assertEquals(CodeArtifact.Language.Code, CodeArtifact.Language.fromTag("python"))
        assertNull(CodeArtifact.Language.fromTag(""), "no tag says nothing")
    }

    @Test
    fun `language inferred from source content`() {
        assertEquals(CodeArtifact.Language.Html, CodeArtifact.Language.detect("<html><body>hi</body></html>"))
        assertEquals(CodeArtifact.Language.Html, CodeArtifact.Language.detect("<!DOCTYPE html>"))
        assertEquals(CodeArtifact.Language.Html, CodeArtifact.Language.detect("<div>hello</div>"))
        assertEquals(CodeArtifact.Language.Css, CodeArtifact.Language.detect("body { color: red; }"))
        assertEquals(CodeArtifact.Language.Css, CodeArtifact.Language.detect(".container { display: flex; }"))
        assertEquals(CodeArtifact.Language.Js, CodeArtifact.Language.detect("function hello() { return 1; }"))
        assertEquals(CodeArtifact.Language.Js, CodeArtifact.Language.detect("const x = 42;"))
        assertNull(CodeArtifact.Language.detect("just some words"))
    }

    @Test
    fun `display title names the page or the language`() {
        assertEquals("My Page", CodeArtifact("x", CodeArtifact.Language.Html, title = "My Page").displayTitle)
        assertEquals("Page", CodeArtifact("x", CodeArtifact.Language.Html).displayTitle)
        assertEquals("python", CodeArtifact("x", CodeArtifact.Language.Code, languageLabel = "python").displayTitle)
        assertEquals("Code", CodeArtifact("x", CodeArtifact.Language.Code).displayTitle)
        assertEquals("css", CodeArtifact("x", CodeArtifact.Language.Css).displayTitle)
    }

    // Seen on the emulator, 2026-12-16: a page Big wrote filled three screens of the chat with its source.
    @Test
    fun `a long block is folded to its first lines - a short one is shown whole`() {
        val long = (1..54).joinToString("\n") { "line $it" }
        val folded = CodeArtifact.fold(long, expanded = false)
        assertEquals((1..CodeArtifact.FOLDED_LINES).joinToString("\n") { "line $it" }, folded.shown)
        assertEquals(54, folded.lines)
        assertTrue(folded.folded)

        assertEquals(long, CodeArtifact.fold(long, expanded = true).shown)
        assertFalse(CodeArtifact.fold(long, expanded = true).folded)

        val short = (1..CodeArtifact.FOLD_OVER).joinToString("\n") { "line $it" }
        assertEquals(short, CodeArtifact.fold(short, expanded = false).shown)
        assertFalse(CodeArtifact.fold(short, expanded = false).folded)
    }

    @Test
    fun `a page is named by its own title - cut to a line, and Page when it has none`() {
        assertEquals("Biscuit the Best", CodeArtifact("<html><head><title>Biscuit the Best</title></head></html>", CodeArtifact.Language.Html).displayTitle)
        assertEquals("Rise & Shine", CodeArtifact("<TITLE>\n  Rise &amp; Shine \n</TITLE>", CodeArtifact.Language.Html).displayTitle)
        assertEquals("Page", CodeArtifact("<html><body>x</body></html>", CodeArtifact.Language.Html).displayTitle)
        assertEquals("Page", CodeArtifact("<title>   </title>", CodeArtifact.Language.Html).displayTitle)
        assertEquals(CodeArtifact.TITLE_MAX, CodeArtifact("<title>${"a".repeat(200)}</title>", CodeArtifact.Language.Html).displayTitle.length)
        assertEquals("Mine", CodeArtifact("<title>Theirs</title>", CodeArtifact.Language.Html, title = "Mine").displayTitle)
        // A page written to the app's brief is a body with no title of its own: its first heading names it.
        assertEquals("Planet Knowledge Quiz", CodeArtifact("<header>\n<h1>Planet <em>Knowledge</em> Quiz</h1>\n<p>Test.</p></header>", CodeArtifact.Language.Html).displayTitle)
        assertEquals("Rise Bakery", CodeArtifact("<title>Rise Bakery</title><h1>Welcome</h1>", CodeArtifact.Language.Html).displayTitle)
        // Each entity is read once: "&amp;lt;" is the text "&lt;", not a "<" (second code review, 2026-12-16).
        assertEquals("Using &lt;b&gt; & friends", CodeArtifact("<h1>Using &amp;lt;b&amp;gt; &amp; friends</h1>", CodeArtifact.Language.Html).displayTitle)
    }

    // Second code review, 2026-12-16: a set of cards written bare starts with <details>, a quiz with <fieldset>.
    @Test
    fun `what a quiz, a set of cards and a guide are made of is read as a page`() {
        for (start in listOf("<details><summary>Front</summary><p>Back</p></details>", "<fieldset><legend>Q</legend></fieldset>", "<aside><p>Remember.</p></aside>", "<dl><dt>a</dt><dd>b</dd></dl>", "<ol><li>one</li></ol>")) {
            assertEquals(CodeArtifact.Language.Html, CodeArtifact.Language.detect(start), start)
        }
    }
}
