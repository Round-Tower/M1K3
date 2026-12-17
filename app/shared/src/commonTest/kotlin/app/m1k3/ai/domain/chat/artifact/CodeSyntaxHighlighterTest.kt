// Signed: Kev + claude-opus-5.5, 2026-12-17. Prior: ports the Mac's CodeSyntaxHighlighterTests and
// CodeSyntaxHighlighterMarkupTests (Kev + claude-sonnet-5 / claude-opus-5-5, 2026-07-22 and 2026-11-23).
// Context: the Android artifact sheet shows code as plain monospace; these pin the tokenizer that will colour it,
// including the lossless invariant (tokens joined == input). Confidence: 0.85.
package app.m1k3.ai.domain.chat.artifact

import app.m1k3.ai.domain.chat.artifact.CodeTokenKind.COMMENT
import app.m1k3.ai.domain.chat.artifact.CodeTokenKind.KEYWORD
import app.m1k3.ai.domain.chat.artifact.CodeTokenKind.NUMBER
import app.m1k3.ai.domain.chat.artifact.CodeTokenKind.PLAIN
import app.m1k3.ai.domain.chat.artifact.CodeTokenKind.STRING
import app.m1k3.ai.domain.chat.artifact.CodeTokenKind.TYPE
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CodeSyntaxHighlighterTest {
    private fun tokenize(
        code: String,
        language: String?,
    ) = CodeSyntaxHighlighter.tokenize(code, language)

    private fun List<CodeToken>.has(
        kind: CodeTokenKind,
        text: String,
    ) = contains(CodeToken(kind, text))

    private fun List<CodeToken>.joined() = joinToString("") { it.text }

    // ===== Generic scanner =====

    @Test
    fun `nil language returns the whole code as one plain token`() {
        assertEquals(listOf(CodeToken(PLAIN, "no highlighting please")), tokenize("no highlighting please", null))
    }

    @Test
    fun `an unrecognized language returns the whole code as one plain token`() {
        assertEquals(listOf(CodeToken(PLAIN, "some random text")), tokenize("some random text", "prolog"))
    }

    @Test
    fun `empty code returns no tokens regardless of language`() {
        assertTrue(tokenize("", "swift").isEmpty())
        assertTrue(tokenize("", null).isEmpty())
    }

    @Test
    fun `swift line comment keyword string and type are each their own kind`() {
        val tokens = tokenize("// greet\nfunc greet() -> String {\n    return \"hi\"\n}", "swift")
        assertTrue(tokens.has(COMMENT, "// greet"))
        assertTrue(tokens.has(KEYWORD, "func"))
        assertTrue(tokens.has(KEYWORD, "return"))
        assertTrue(tokens.has(STRING, "\"hi\""))
        assertTrue(tokens.has(TYPE, "String"))
    }

    @Test
    fun `a language tag is matched case-insensitively`() {
        assertTrue(tokenize("let x = 1", "Swift").has(KEYWORD, "let"))
    }

    @Test
    fun `an escaped quote inside a string does not end it early`() {
        val tokens = tokenize("""let s = "a \"quoted\" word"""", "swift")
        assertTrue(tokens.has(STRING, """"a \"quoted\" word""""))
    }

    @Test
    fun `kotlin keywords types and triple quoted strings`() {
        val tokens = tokenize("fun main() { val s: String = \"\"\"a\nb\"\"\" }", "kt")
        assertTrue(tokens.has(KEYWORD, "fun"))
        assertTrue(tokens.has(KEYWORD, "val"))
        assertTrue(tokens.has(TYPE, "String"))
        assertTrue(tokens.has(STRING, "\"\"\"a\nb\"\"\""))
    }

    @Test
    fun `python hash comments keywords and numbers are recognized`() {
        val tokens = tokenize("# reverse a string\ndef rev(s):\n    return s[::-1]", "python")
        assertTrue(tokens.has(COMMENT, "# reverse a string"))
        assertTrue(tokens.has(KEYWORD, "def"))
        assertTrue(tokens.has(KEYWORD, "return"))
        assertTrue(tokens.has(NUMBER, "1"))
    }

    @Test
    fun `python never types a capitalized bare word`() {
        assertFalse(tokenize("Foo = Bar()", "python").any { it.kind == TYPE })
    }

    @Test
    fun `python py alias resolves and a triple quoted string is one token`() {
        val tokens = tokenize("x = \"\"\"a\nmulti\nline\"\"\"", "py")
        assertTrue(tokens.any { it.kind == STRING && it.text.startsWith("\"\"\"") })
    }

    @Test
    fun `javascript comments and a template literal`() {
        val tokens = tokenize("function add(a, b) {\n  // sum\n  return a + b;\n}", "js")
        assertTrue(tokens.has(KEYWORD, "function"))
        assertTrue(tokens.has(COMMENT, "// sum"))
        val template = tokenize("`hello \${name}`", "typescript")
        assertTrue(template.any { it.kind == STRING && it.text.startsWith("`") })
    }

    @Test
    fun `javascript block comment is one token`() {
        assertTrue(tokenize("a /* x\ny */ b", "js").has(COMMENT, "/* x\ny */"))
    }

    @Test
    fun `json keys and literals are recognized with no type noise`() {
        val tokens = tokenize("""{"a": 1, "b": true}""", "json")
        assertTrue(tokens.has(STRING, "\"a\""))
        assertTrue(tokens.has(NUMBER, "1"))
        assertTrue(tokens.has(KEYWORD, "true"))
        assertFalse(tokens.any { it.kind == TYPE })
    }

    @Test
    fun `bash hash comments are recognized and identifiers are never typed`() {
        val tokens = tokenize("# list files\nls -la \$HOME", "bash")
        assertTrue(tokens.has(COMMENT, "# list files"))
        assertFalse(tokens.any { it.kind == TYPE })
    }

    @Test
    fun `c family fallback knows keywords`() {
        val tokens = tokenize("int main() { return 0; }", "c")
        assertTrue(tokens.has(KEYWORD, "int"))
        assertTrue(tokens.has(KEYWORD, "return"))
    }

    @Test
    fun `adjacent plain characters merge into one token`() {
        assertEquals(
            listOf(CodeToken(PLAIN, "("), CodeToken(KEYWORD, "let"), CodeToken(PLAIN, " x = "), CodeToken(NUMBER, "1")),
            tokenize("(let x = 1", "swift"),
        )
    }

    // ===== HTML =====

    @Test
    fun `html tags are keywords attributes are types values are strings comments are comments`() {
        val tokens = tokenize("<!-- hi --><a href=\"x\" class='y'>Go</a>", "html")
        assertTrue(tokens.has(COMMENT, "<!-- hi -->"))
        assertTrue(tokens.any { it.kind == KEYWORD && it.text.contains("<a") })
        assertTrue(tokens.has(TYPE, "href"))
        assertTrue(tokens.has(STRING, "\"x\""))
        assertTrue(tokens.has(STRING, "'y'"))
        assertTrue(tokens.has(PLAIN, "Go"))
    }

    @Test
    fun `html tokens reassemble to the exact source`() {
        val source = "<!DOCTYPE html>\n<html lang=\"en\">\n<body>\n  <p>1 < 2 & 3</p>\n</body>\n</html>\n"
        assertEquals(source, tokenize(source, "html").joined())
    }

    @Test
    fun `html style element body is highlighted as css`() {
        assertTrue(tokenize("<style>p { color: red; }</style>", "htm").has(KEYWORD, "color"))
    }

    @Test
    fun `html script element body is highlighted as javascript`() {
        assertTrue(tokenize("<script>const a = 1;</script>", "html").has(KEYWORD, "const"))
    }

    @Test
    fun `html unterminated input keeps every character`() {
        for (source in listOf("<div class=\"x", "<!-- never closed", "<", "<style>a{", "a < b", "<script>let")) {
            assertEquals(source, tokenize(source, "html").joined(), source)
        }
    }

    // ===== CSS =====

    @Test
    fun `css properties and at-rules are keywords values numbers and strings comments comments`() {
        val tokens =
            tokenize(
                "/* c */\n@media (min-width: 600px) {\n  .a:hover { color: #fff; margin: 0 4px; content: \"x\"; }\n}",
                "css",
            )
        assertTrue(tokens.has(COMMENT, "/* c */"))
        assertTrue(tokens.has(KEYWORD, "@media"))
        assertTrue(tokens.has(KEYWORD, "color"))
        assertTrue(tokens.has(NUMBER, "#fff"))
        assertTrue(tokens.has(NUMBER, "4px"))
        assertTrue(tokens.has(STRING, "\"x\""))
    }

    @Test
    fun `css selector pseudo-class is not mistaken for a property`() {
        val tokens = tokenize("a:hover { color: red }", "css")
        assertFalse(tokens.any { it.kind == KEYWORD && it.text == "hover" })
        assertFalse(tokens.any { it.kind == KEYWORD && it.text == "a" })
    }

    @Test
    fun `css tokens reassemble to the exact source even when unterminated`() {
        for (source in listOf("body { margin: 0; }\n", "/* open", "a { content: \"x", "{", "}}", "@import url(x);")) {
            assertEquals(source, tokenize(source, "css").joined(), source)
        }
    }

    // ===== Lossless invariant, every language =====

    private val languages =
        listOf(
            null,
            "prolog",
            "swift",
            "kotlin",
            "kt",
            "python",
            "py",
            "javascript",
            "js",
            "ts",
            "tsx",
            "json",
            "bash",
            "sh",
            "c",
            "java",
            "go",
            "rust",
            "html",
            "xml",
            "svg",
            "css",
            "scss",
        )

    private val awkward =
        listOf(
            "",
            "plain words",
            "// greet\nfunc greet(name: String) -> String {\n    return \"Hi \\(name)\"\n}",
            "# note\r\ndef f():\r\n    return 'a' # tail\r\n",
            "{\"a\": 1, \"b\": [true, null]}",
            "<div class=\"x\"><style>a{color:red}</style><script>let a = `t`;</script><!-- c --></div>",
            "unclosed \"string",
            "unclosed 'string with \\",
            "\"\"\"unclosed triple",
            "/* unclosed block comment",
            "<!-- unclosed html comment",
            "<div class=\"unclosed",
            "a { content: \"unclosed",
            "0x1F 3.14_15 caf\u00e9 \u00fcber \u0661\u0662 \uD83D\uDE00 emoji \uD83D",
            "\\",
            "\"",
            "'",
            "`",
            "<",
            "</",
            "@",
            "!important",
        )

    @Test
    fun `every language is lossless on every awkward input`() {
        for (language in languages) {
            for (code in awkward) {
                assertEquals(code, tokenize(code, language).joined(), "language=$language code=$code")
            }
        }
    }

    @Test
    fun `no language emits an empty token`() {
        for (language in languages) {
            for (code in awkward) {
                assertTrue(tokenize(code, language).none { it.text.isEmpty() }, "language=$language code=$code")
            }
        }
    }

    @Test
    fun `a 200 KB page and a long plain run stay linear and lossless`() {
        val row = "<div class=\"row\" id='r1'><p>Some text &amp; more</p><!-- c --></div>\n"
        val page = row.repeat(200_000 / row.length)
        assertEquals(page, tokenize(page, "html").joined())
        val plain = "x".repeat(200_000)
        assertEquals(plain, tokenize(plain, "swift").joined())
        val css = "a.b > c { margin: 0 4px; color: #fff }\n".repeat(5000)
        assertEquals(css, tokenize(css, "css").joined())
    }
}
