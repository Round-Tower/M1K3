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

    // Code review, 2026-12-17: a "<" with no ">" after it was dropped from the page as shown, and made the tidy slow.
    @Test
    fun `a bare angle bracket is kept, and a long run of them is quick`() {
        assertEquals("<p>If a < b then stop.</p>", CodeLines.tidyHtml("<p>If a < b then stop.</p>"))
        assertEquals("<p>Empty <> here</p>", CodeLines.tidyHtml("<p>Empty <> here</p>"))
        assertTrue(CodeLines.tidyHtml("<p>Open <!-- never shut").contains("<!-- never shut"))
        val many = "a<b".repeat(70_000)
        assertEquals(many, CodeLines.tidyHtml(many))
    }

    @Test
    fun `carriage returns are line breaks, not characters on a line`() {
        val lines = CodeLines.of("one\r\ntwo\rthree", null)
        assertEquals(listOf("one", "two", "three"), lines.map { line -> line.joinToString("") { it.text } })
    }

    // Code review, 2026-12-17: one 200 KB line (minified CSS) was laid out as one Text, enough to stall the phone.
    @Test
    fun `a very long line is shown in rows, numbered once`() {
        val rows = CodeLines.rows(CodeLines.of("short\n" + "x".repeat(2_500), null), width = 1_000)
        assertEquals(listOf(1, 2, null, null), rows.map { it.number })
        assertEquals("x".repeat(2_500), rows.drop(1).joinToString("") { row -> row.tokens.joinToString("") { it.text } })
    }
}
