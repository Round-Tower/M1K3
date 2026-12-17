package app.m1k3.ai.domain.chat.artifact

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The code view's lines: one per line of source, each its own tokens, so the sheet can number and wrap them. */
class CodeLinesTest {
    @Test
    fun `each line of source is one line of tokens, and together they give the source back`() {
        val source = "<h1 class=\"t\">Dogs</h1>\n<!-- a\ncomment -->\n<p>Woof</p>"
        val lines = CodeLines.of(source, "html")
        assertEquals(4, lines.size)
        assertEquals(source, lines.joinToString("\n") { line -> line.joinToString("") { it.text } })
        // A comment over two lines is a comment on both.
        assertTrue(lines[1].any { it.kind == CodeTokenKind.COMMENT && "<!--" in it.text })
        assertTrue(lines[2].any { it.kind == CodeTokenKind.COMMENT && "-->" in it.text })
    }

    @Test
    fun `a blank line is an empty line, not a missing one`() {
        assertEquals(3, CodeLines.of("a\n\nb", null).size)
        assertEquals(listOf(emptyList()), CodeLines.of("", null))
    }

    @Test
    fun `the language an artifact is highlighted as`() {
        assertEquals("html", CodeLines.language(CodeArtifact("<p>x</p>", CodeArtifact.Language.Html)))
        assertEquals("python", CodeLines.language(CodeArtifact("print(1)", CodeArtifact.Language.Code, languageLabel = "python")))
        assertEquals(null, CodeLines.language(CodeArtifact("x", CodeArtifact.Language.Code)))
    }

    @Test
    fun `a page written tight is laid out a block a line, indented by what holds it`() {
        val tight = "<header><h1>Biscuit</h1><p>A <b>very</b> good boy.</p></header>\n<section><h2>About</h2>\n<ul><li>Walks</li><li>Naps</li></ul></section>"
        assertEquals(
            listOf(
                "<header>",
                "  <h1>Biscuit</h1>",
                "  <p>A <b>very</b> good boy.</p>",
                "</header>",
                "<section>",
                "  <h2>About</h2>",
                "  <ul>",
                "    <li>Walks</li>",
                "    <li>Naps</li>",
                "  </ul>",
                "</section>",
            ).joinToString("\n"),
            CodeLines.tidyHtml(tight),
        )
    }

    @Test
    fun `a page with a style, a script or pre is left as written - their own spacing matters`() {
        val styled = "<style>p { color: red; }</style><p>Hi</p>"
        assertEquals(styled, CodeLines.tidyHtml(styled))
        val pre = "<pre>  keep\n    this</pre>"
        assertEquals(pre, CodeLines.tidyHtml(pre))
    }

    @Test
    fun `words and inline tags keep their spaces`() {
        assertEquals("<p>One <a href=\"#x\">two</a> three.</p>", CodeLines.tidyHtml("<p>One <a href=\"#x\">two</a> three.</p>"))
    }
}
