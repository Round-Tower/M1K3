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
}
