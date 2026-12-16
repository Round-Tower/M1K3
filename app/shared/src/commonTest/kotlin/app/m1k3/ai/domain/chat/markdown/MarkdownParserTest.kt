package app.m1k3.ai.domain.chat.markdown

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * TDD Tests for MarkdownParser
 *
 * Tests pure Kotlin markdown-to-AST conversion.
 * No platform dependencies — runs on JVM, iOS, JS.
 */
class MarkdownParserTest {

    private val parser = MarkdownParser()

    // ===== Plain Text =====

    @Test
    fun `plain text returns single Text node`() {
        val nodes = parser.parse("Hello world")
        assertEquals(1, nodes.size)
        val paragraph = nodes[0] as MarkdownNode.Paragraph
        assertEquals(1, paragraph.children.size)
        assertEquals("Hello world", (paragraph.children[0] as MarkdownNode.Text).content)
    }

    @Test
    fun `empty string returns empty list`() {
        val nodes = parser.parse("")
        assertTrue(nodes.isEmpty())
    }

    @Test
    fun `whitespace only returns empty list`() {
        val nodes = parser.parse("   ")
        assertTrue(nodes.isEmpty())
    }

    // ===== Bold =====

    @Test
    fun `double asterisks produce bold node`() {
        val nodes = parser.parse("Hello **world**")
        val paragraph = nodes[0] as MarkdownNode.Paragraph
        assertEquals(2, paragraph.children.size)
        assertEquals("Hello ", (paragraph.children[0] as MarkdownNode.Text).content)
        val bold = paragraph.children[1] as MarkdownNode.Bold
        assertEquals("world", (bold.children[0] as MarkdownNode.Text).content)
    }

    @Test
    fun `double underscores produce bold node`() {
        val nodes = parser.parse("Hello __world__")
        val paragraph = nodes[0] as MarkdownNode.Paragraph
        val bold = paragraph.children[1] as MarkdownNode.Bold
        assertEquals("world", (bold.children[0] as MarkdownNode.Text).content)
    }

    // ===== Italic =====

    @Test
    fun `single asterisk produces italic node`() {
        val nodes = parser.parse("Hello *world*")
        val paragraph = nodes[0] as MarkdownNode.Paragraph
        assertEquals(2, paragraph.children.size)
        val italic = paragraph.children[1] as MarkdownNode.Italic
        assertEquals("world", (italic.children[0] as MarkdownNode.Text).content)
    }

    @Test
    fun `single underscore produces italic node`() {
        val nodes = parser.parse("Hello _world_")
        val paragraph = nodes[0] as MarkdownNode.Paragraph
        val italic = paragraph.children[1] as MarkdownNode.Italic
        assertEquals("world", (italic.children[0] as MarkdownNode.Text).content)
    }

    // ===== Underscore word-boundary (CommonMark left/right-flanking) =====

    @Test
    fun `intra-word underscores stay literal`() {
        // snake_case, file paths, dunders — the most common real corruption.
        val nodes = parser.parse("The file_name_here is fine")
        val paragraph = nodes[0] as MarkdownNode.Paragraph
        val text = paragraph.children.joinToString("") { (it as MarkdownNode.Text).content }
        assertEquals("The file_name_here is fine", text)
        assertTrue(paragraph.children.none { it is MarkdownNode.Italic || it is MarkdownNode.Bold })
    }

    @Test
    fun `snake_case identifier stays literal`() {
        // A single underscore flanked by word chars on BOTH sides never emphasizes.
        val nodes = parser.parse("set the max_tokens value")
        val paragraph = nodes[0] as MarkdownNode.Paragraph
        assertTrue(paragraph.children.none { it is MarkdownNode.Italic || it is MarkdownNode.Bold })
        val text = paragraph.children.joinToString("") { (it as MarkdownNode.Text).content }
        assertEquals("set the max_tokens value", text)
    }

    @Test
    fun `close underscore followed by word char does not emphasize`() {
        // "_b_c" — the closing underscore hugs a word char, so it is not a valid closer.
        val nodes = parser.parse("a _b_c d")
        val paragraph = nodes[0] as MarkdownNode.Paragraph
        assertTrue(paragraph.children.none { it is MarkdownNode.Italic })
    }

    @Test
    fun `underscore emphasis still works at word boundaries`() {
        val nodes = parser.parse("say _hi_ now")
        val paragraph = nodes[0] as MarkdownNode.Paragraph
        val italic = paragraph.children.firstOrNull { it is MarkdownNode.Italic } as? MarkdownNode.Italic
        assertTrue(italic != null, "boundary underscore should still italicize")
        assertEquals("hi", (italic.children[0] as MarkdownNode.Text).content)
    }

    // ===== Bold + Italic =====

    @Test
    fun `triple asterisks produce bold italic node`() {
        val nodes = parser.parse("Hello ***world***")
        val paragraph = nodes[0] as MarkdownNode.Paragraph
        val boldItalic = paragraph.children[1] as MarkdownNode.BoldItalic
        assertEquals("world", (boldItalic.children[0] as MarkdownNode.Text).content)
    }

    // ===== Inline Code =====

    @Test
    fun `backticks produce inline code node`() {
        val nodes = parser.parse("Use `println()` here")
        val paragraph = nodes[0] as MarkdownNode.Paragraph
        assertEquals(3, paragraph.children.size)
        assertEquals("Use ", (paragraph.children[0] as MarkdownNode.Text).content)
        assertEquals("println()", (paragraph.children[1] as MarkdownNode.InlineCode).code)
        assertEquals(" here", (paragraph.children[2] as MarkdownNode.Text).content)
    }

    @Test
    fun `inline code preserves asterisks literally`() {
        val nodes = parser.parse("Use `**not bold**` here")
        val paragraph = nodes[0] as MarkdownNode.Paragraph
        assertEquals("**not bold**", (paragraph.children[1] as MarkdownNode.InlineCode).code)
    }

    // ===== Code Blocks =====

    @Test
    fun `fenced code block with language`() {
        val input = """
Some text

```kotlin
fun main() {
    println("hello")
}
```
""".trimIndent()
        val nodes = parser.parse(input)
        assertEquals(2, nodes.size)
        assertTrue(nodes[0] is MarkdownNode.Paragraph)
        val codeBlock = nodes[1] as MarkdownNode.CodeBlock
        assertEquals("kotlin", codeBlock.language)
        assertTrue(codeBlock.code.contains("fun main()"))
        assertTrue(codeBlock.code.contains("println"))
    }

    @Test
    fun `fenced code block without language`() {
        val input = """
```
some code
```
""".trimIndent()
        val nodes = parser.parse(input)
        val codeBlock = nodes[0] as MarkdownNode.CodeBlock
        assertEquals(null, codeBlock.language)
        assertEquals("some code", codeBlock.code)
    }

    @Test
    fun `code block preserves internal blank lines`() {
        val input = """
```
line 1

line 3
```
""".trimIndent()
        val nodes = parser.parse(input)
        val codeBlock = nodes[0] as MarkdownNode.CodeBlock
        assertTrue(codeBlock.code.contains("\n\n"))
    }

    // ===== Headings =====

    @Test
    fun `h1 heading`() {
        val nodes = parser.parse("# Hello World")
        assertEquals(1, nodes.size)
        val heading = nodes[0] as MarkdownNode.Heading
        assertEquals(1, heading.level)
        assertEquals("Hello World", (heading.children[0] as MarkdownNode.Text).content)
    }

    @Test
    fun `h2 heading`() {
        val nodes = parser.parse("## Section")
        val heading = nodes[0] as MarkdownNode.Heading
        assertEquals(2, heading.level)
    }

    @Test
    fun `h3 heading`() {
        val nodes = parser.parse("### Sub-section")
        val heading = nodes[0] as MarkdownNode.Heading
        assertEquals(3, heading.level)
    }

    @Test
    fun `heading with inline formatting`() {
        val nodes = parser.parse("## Hello **bold** world")
        val heading = nodes[0] as MarkdownNode.Heading
        assertEquals(3, heading.children.size)
        assertTrue(heading.children[1] is MarkdownNode.Bold)
    }

    // ===== Unordered Lists =====

    @Test
    fun `unordered list with dash`() {
        val input = """
- First item
- Second item
- Third item
""".trimIndent()
        val nodes = parser.parse(input)
        assertEquals(3, nodes.size)
        nodes.forEachIndexed { index, node ->
            val item = node as MarkdownNode.ListItem
            assertEquals(false, item.ordered)
        }
        val first = (nodes[0] as MarkdownNode.ListItem).children[0] as MarkdownNode.Text
        assertEquals("First item", first.content)
    }

    @Test
    fun `unordered list with asterisk`() {
        val nodes = parser.parse("* Item one")
        val item = nodes[0] as MarkdownNode.ListItem
        assertEquals(false, item.ordered)
        assertEquals("Item one", (item.children[0] as MarkdownNode.Text).content)
    }

    // ===== Ordered Lists =====

    @Test
    fun `ordered list`() {
        val input = """
1. First
2. Second
3. Third
""".trimIndent()
        val nodes = parser.parse(input)
        assertEquals(3, nodes.size)
        val first = nodes[0] as MarkdownNode.ListItem
        assertEquals(true, first.ordered)
        assertEquals(1, first.index)
        val third = nodes[2] as MarkdownNode.ListItem
        assertEquals(3, third.index)
    }

    // ===== Multiple Paragraphs =====

    @Test
    fun `blank line separates paragraphs`() {
        val input = """
First paragraph.

Second paragraph.
""".trimIndent()
        val nodes = parser.parse(input)
        assertEquals(2, nodes.size)
        assertTrue(nodes[0] is MarkdownNode.Paragraph)
        assertTrue(nodes[1] is MarkdownNode.Paragraph)
    }

    // ===== Mixed Content =====

    @Test
    fun `heading then paragraph then code block`() {
        val input = """
## Title

Some explanation here.

```kotlin
val x = 42
```
""".trimIndent()
        val nodes = parser.parse(input)
        assertEquals(3, nodes.size)
        assertTrue(nodes[0] is MarkdownNode.Heading)
        assertTrue(nodes[1] is MarkdownNode.Paragraph)
        assertTrue(nodes[2] is MarkdownNode.CodeBlock)
    }

    @Test
    fun `list items with inline formatting`() {
        val nodes = parser.parse("- Use **bold** for emphasis")
        val item = nodes[0] as MarkdownNode.ListItem
        assertEquals(3, item.children.size)
        assertEquals("Use ", (item.children[0] as MarkdownNode.Text).content)
        assertTrue(item.children[1] is MarkdownNode.Bold)
        assertEquals(" for emphasis", (item.children[2] as MarkdownNode.Text).content)
    }

    // ===== Edge Cases =====

    @Test
    fun `unclosed bold marker treated as plain text`() {
        val nodes = parser.parse("Hello **world")
        val paragraph = nodes[0] as MarkdownNode.Paragraph
        // Should not crash, treat as plain text
        assertTrue(paragraph.children.isNotEmpty())
    }

    @Test
    fun `unclosed inline code treated as plain text`() {
        val nodes = parser.parse("Use `println here")
        val paragraph = nodes[0] as MarkdownNode.Paragraph
        assertTrue(paragraph.children.isNotEmpty())
    }

    @Test
    fun `unclosed code block consumes rest of input`() {
        val input = """
```kotlin
val x = 42
no closing fence
""".trimIndent()
        val nodes = parser.parse(input)
        // Should still produce a code block with available content
        assertTrue(nodes.any { it is MarkdownNode.CodeBlock })
    }

    @Test
    fun `hash without space is not a heading`() {
        val nodes = parser.parse("#hashtag is not a heading")
        assertTrue(nodes[0] is MarkdownNode.Paragraph)
    }

    @Test
    fun `multiple inline styles in one line`() {
        val nodes = parser.parse("Hello **bold** and *italic* and `code`")
        val paragraph = nodes[0] as MarkdownNode.Paragraph
        // "Hello ", Bold, " and ", Italic, " and ", InlineCode
        assertEquals(6, paragraph.children.size)
        assertTrue(paragraph.children[1] is MarkdownNode.Bold)
        assertTrue(paragraph.children[3] is MarkdownNode.Italic)
        assertTrue(paragraph.children[5] is MarkdownNode.InlineCode)
    }

    @Test
    fun `adjacent lines without blank line form single paragraph`() {
        val input = """
Line one
Line two
Line three
""".trimIndent()
        val nodes = parser.parse(input)
        assertEquals(1, nodes.size)
        assertTrue(nodes[0] is MarkdownNode.Paragraph)
    }

    // ===== How a small model really writes (Kev, 2026-12-15: "doesn't read natural ... perhaps
    // its a formatting thing, or new line removal") =====

    private fun text(node: MarkdownNode): String =
        when (node) {
            is MarkdownNode.Text -> node.content
            is MarkdownNode.Bold -> node.children.joinToString("") { text(it) }
            is MarkdownNode.Italic -> node.children.joinToString("") { text(it) }
            is MarkdownNode.BoldItalic -> node.children.joinToString("") { text(it) }
            is MarkdownNode.InlineCode -> node.code
            is MarkdownNode.Paragraph -> node.children.joinToString("") { text(it) }
            is MarkdownNode.ListItem -> node.children.joinToString("") { text(it) }
            is MarkdownNode.Heading -> node.children.joinToString("") { text(it) }
            else -> ""
        }

    @Test
    fun `lines the model broke stay broken`() {
        val nodes = parser.parse("Short-term:\nDark room, cool temp.\nNo screens before bed.")
        assertEquals(1, nodes.size)
        assertEquals("Short-term:\nDark room, cool temp.\nNo screens before bed.", text(nodes[0]))
    }

    @Test
    fun `a broken line carries no stray spaces around the break`() {
        val nodes = parser.parse("One.   \n   Two.")
        assertEquals("One.\nTwo.", text(nodes[0]))
    }

    @Test
    fun `the gap a model leaves after a bullet is not part of the item`() {
        // Gemma writes "*   **What it is:** ..." with three spaces; it drew as a bullet and a hole.
        val item = parser.parse("*   **What it is:** Sunlight enters the atmosphere.").single() as MarkdownNode.ListItem
        assertTrue(item.children.first() is MarkdownNode.Bold, item.children.toString())
        assertEquals("What it is: Sunlight enters the atmosphere.", text(item))
    }

    @Test
    fun `an indented bullet is a bullet`() {
        val nodes = parser.parse("Tips:\n  - Dark room\n  - Cool temp\n    * No screens")
        assertEquals(4, nodes.size)
        assertTrue(nodes[0] is MarkdownNode.Paragraph)
        assertEquals(listOf("Dark room", "Cool temp", "No screens"), nodes.drop(1).map { text(it as MarkdownNode.ListItem) })
    }

    @Test
    fun `plus signs and typed bullets are bullets too`() {
        val nodes = parser.parse("+ One\n• Two\n– Three")
        assertEquals(listOf("One", "Two", "Three"), nodes.map { text(it as MarkdownNode.ListItem) })
        assertTrue(nodes.all { !(it as MarkdownNode.ListItem).ordered })
    }

    @Test
    fun `a number with a bracket or an indent is a numbered item`() {
        val nodes = parser.parse("1) First\n  2. Second\n3.  Third")
        val items = nodes.map { it as MarkdownNode.ListItem }
        assertEquals(listOf("First", "Second", "Third"), items.map { text(it) })
        assertEquals(listOf<Int?>(1, 2, 3), items.map { it.index })
        assertTrue(items.all { it.ordered })
    }

    @Test
    fun `emphasis and a rule at the start of a line are not bullets`() {
        assertTrue(parser.parse("*Note* this is italic").single() is MarkdownNode.Paragraph)
        assertTrue(parser.parse("-5 degrees tonight").single() is MarkdownNode.Paragraph)
        assertTrue(parser.parse("2026. A year.").none { it is MarkdownNode.ListItem && it.index == 2026 && text(it).isEmpty() })
    }

    // ===== A fence that never closed (Review: Kev + claude-fable-5.2, 2026-12-16) =====

    @Test
    fun `a fence that closes is a closed code block`() {
        val block = parser.parse("```html\n<p>x</p>\n```").single() as MarkdownNode.CodeBlock
        assertTrue(block.closed)
    }

    @Test
    fun `a fence at the end of a streamed answer that never closed is an open code block`() {
        val block = parser.parse("Here:\n```html\n<h1>Hel").last() as MarkdownNode.CodeBlock
        assertEquals(false, block.closed)
        assertEquals("html", block.language)
        assertEquals("<h1>Hel", block.code)
    }

    // ===== Links (Review: Kev + claude-fable-5.2, 2026-12-16) =====
    // Only https:// is a link. http:// and every other scheme stay words: what opens, and whether it may, is decided
    // later (LinkOpenPolicy, WebAddressPolicy); the parser only finds the address.

    private fun links(text: String) = parser.parseInline(text).filterIsInstance<MarkdownNode.Link>()

    @Test
    fun `a markdown link is a link with its words and its address`() {
        val nodes = parser.parseInline("See [the docs](https://example.com/docs) now")
        assertEquals(3, nodes.size)
        val link = nodes[1] as MarkdownNode.Link
        assertEquals("https://example.com/docs", link.url)
        assertEquals(listOf<MarkdownNode>(MarkdownNode.Text("the docs")), link.children)
        assertEquals("[the docs](https://example.com/docs)", link.raw)
        assertEquals(MarkdownNode.Text("See "), nodes[0])
        assertEquals(MarkdownNode.Text(" now"), nodes[2])
    }

    @Test
    fun `a bare https address is a link whose words are the address`() {
        val link = links("Go to https://example.com/a?b=1 for more").single()
        assertEquals("https://example.com/a?b=1", link.url)
        assertEquals(listOf<MarkdownNode>(MarkdownNode.Text("https://example.com/a?b=1")), link.children)
        assertEquals("https://example.com/a?b=1", link.raw)
    }

    @Test
    fun `punctuation after a bare address is not part of it`() {
        assertEquals("https://example.com/a", links("Try https://example.com/a.").single().url)
        assertEquals("https://example.com/a", links("Try https://example.com/a, then").single().url)
        assertEquals("https://example.com/a", links("Did you see https://example.com/a?").single().url)
        assertEquals("https://example.com/a", links("(see https://example.com/a)").single().url)
        assertEquals("https://example.com/a", links("\"https://example.com/a\"").single().url)
        val bold = parser.parseInline("**https://example.com/a**").single() as MarkdownNode.Bold
        assertEquals("https://example.com/a", (bold.children.single() as MarkdownNode.Link).url)
        assertEquals("https://example.com/a", links("Visit https://example.com/a;").single().url)
        assertEquals("https://example.com/a?x=1", links("https://example.com/a?x=1.").single().url)
    }

    @Test
    fun `a bracket or paren that belongs to the address stays in it`() {
        assertEquals("https://en.wikipedia.org/wiki/Fox_(film)", links("See https://en.wikipedia.org/wiki/Fox_(film) too").single().url)
        assertEquals("https://en.wikipedia.org/wiki/Fox_(film)", links("(see https://en.wikipedia.org/wiki/Fox_(film))").single().url)
        assertEquals("https://example.com/a_b_c", links("https://example.com/a_b_c").single().url)
    }

    @Test
    fun `http and other schemes are not links`() {
        for (text in listOf(
            "http://example.com", "see http://example.com/a now", "ftp://example.com/a", "mailto:a@b.com", "file:///etc/hosts",
            "javascript:alert(1)", "intent://scan/#Intent;end", "tel:123", "data:text/html,hi", "www.example.com", "example.com",
            "[a](http://example.com)", "[a](javascript:alert(1))", "[a](ftp://x.y/z)", "[a](mailto:a@b.com)", "[a](/relative/path)", "[a](#top)",
        )) {
            assertTrue(links(text).isEmpty(), "should not be a link: $text")
        }
    }

    @Test
    fun `an address with nothing after the scheme, or inside a word, is not a link`() {
        assertTrue(links("https://").isEmpty())
        assertTrue(links("https:// not an address").isEmpty())
        assertTrue(links("xhttps://example.com").isEmpty())
        assertTrue(links("[x](https://)").isEmpty())
    }

    @Test
    fun `text that fails to be a link stays as it was written`() {
        assertEquals(listOf<MarkdownNode>(MarkdownNode.Text("[a](http://example.com)")), parser.parseInline("[a](http://example.com)"))
        assertEquals(listOf<MarkdownNode>(MarkdownNode.Text("[just brackets] and (parens)")), parser.parseInline("[just brackets] and (parens)"))
        assertEquals(listOf<MarkdownNode>(MarkdownNode.Text("[open")), parser.parseInline("[open"))
    }

    @Test
    fun `the scheme is read case-blind, the address is kept as written`() {
        assertEquals("HTTPS://Example.com/A", links("HTTPS://Example.com/A").single().url)
    }

    @Test
    fun `a link inside inline code is code, not a link`() {
        assertTrue(links("Run `curl https://example.com/a` now").isEmpty())
        assertTrue(links("`[a](https://example.com)`").isEmpty())
    }

    @Test
    fun `a markdown link's words can be styled`() {
        val link = links("[**bold** words](https://example.com)").single()
        assertTrue(link.children.any { it is MarkdownNode.Bold })
        assertEquals("https://example.com", link.url)
    }

    @Test
    fun `a markdown link with a title keeps just the address`() {
        assertEquals("https://example.com/a", links("[a](https://example.com/a \"The title\")").single().url)
    }

    @Test
    fun `a link in a list item and in a paragraph is found`() {
        val item = parser.parse("- read https://example.com/a today").single() as MarkdownNode.ListItem
        assertEquals(1, item.children.filterIsInstance<MarkdownNode.Link>().size)
        val paragraph = parser.parse("A [b](https://example.com/b) c").single() as MarkdownNode.Paragraph
        assertEquals(1, paragraph.children.filterIsInstance<MarkdownNode.Link>().size)
    }

    @Test
    fun `two addresses are two links`() {
        assertEquals(listOf("https://a.example/x", "https://b.example/y"), links("https://a.example/x and [b](https://b.example/y)").map { it.url })
    }

    // ===== Where the links are in raw text (the person's own message is drawn as typed, links tappable) =====

    @Test
    fun `linksIn gives each address and where it sits in the text as typed`() {
        val text = "see https://a.example/x. and [b](https://b.example/y) ok"
        val spans = parser.linksIn(text)
        assertEquals(listOf("https://a.example/x", "https://b.example/y"), spans.map { it.url })
        assertEquals("https://a.example/x", text.substring(spans[0].start, spans[0].end))
        assertEquals("[b](https://b.example/y)", text.substring(spans[1].start, spans[1].end))
    }

    @Test
    fun `linksIn finds none in code, in http, or in plain words`() {
        assertTrue(parser.linksIn("run `curl https://a.example` now").isEmpty())
        assertTrue(parser.linksIn("http://a.example and [x](ftp://b.example) and words").isEmpty())
        assertTrue(parser.linksIn("").isEmpty())
    }

    // ===== Fences close on a matching run only (review round 2) =====

    @Test
    fun `a js fence line inside a three-backtick block does not close it`() {
        val block = parser.parse("```html\n<pre>\n```js\nx\n</pre>\n```\nafter").first() as MarkdownNode.CodeBlock
        assertEquals("<pre>\n```js\nx\n</pre>", block.code)
        assertTrue(block.closed)
        assertEquals("html", block.language)
    }

    @Test
    fun `a four-backtick fence is tagged by its word and closes on four`() {
        val nodes = parser.parse("````html\n<p>```</p>\n```\n````\nafter")
        val block = nodes.first() as MarkdownNode.CodeBlock
        assertEquals("html", block.language)
        assertEquals("<p>```</p>\n```", block.code)
        assertTrue(block.closed)
        assertEquals(2, nodes.size)
    }

    @Test
    fun `a closing fence may have trailing spaces and be longer`() {
        assertTrue((parser.parse("```\nx\n````  ").single() as MarkdownNode.CodeBlock).closed)
    }

    // ===== Links hardening (review round 2) =====

    @Test
    fun `an address over 2048 characters is not a link`() {
        val long = "https://example.com/" + "a".repeat(2048)
        assertTrue(links("see $long now").isEmpty())
        assertTrue(links("[x]($long)").isEmpty())
        assertTrue(parser.linksIn("see $long now").isEmpty())
        val fits = "https://example.com/" + "a".repeat(2048 - "https://example.com/".length)
        assertEquals(1, links("see $fits now").size)
    }

    @Test
    fun `a label that names another host than its destination is not a link, and is drawn as written`() {
        for (text in listOf(
            "[https://good.example](https://evil.example)", "[good.example](https://evil.example/x)",
            "[www.good.example/login](https://evil.example/x)", "[HTTPS://good.example](https://evil.example)",
        )) {
            val nodes = parser.parseInline("see $text now")
            assertTrue(nodes.none { it is MarkdownNode.Link }, "should not link: $text -> $nodes")
            assertEquals("see $text now", nodes.joinToString("") { (it as MarkdownNode.Text).content }, text)
            assertTrue(parser.linksIn(text).isEmpty(), text)
        }
    }

    @Test
    fun `a label that is plain words, or names the same host, stays a link`() {
        assertEquals("https://example.com/menu", links("[the menu](https://example.com/menu)").single().url)
        assertEquals("https://example.com/x", links("[example.com](https://example.com/x)").single().url)
        assertEquals("https://example.com/x", links("[https://www.example.com/y](https://example.com/x)").single().url)
        assertEquals("https://example.com/x", links("[v2 notes. Really](https://example.com/x)").single().url)
    }
}
