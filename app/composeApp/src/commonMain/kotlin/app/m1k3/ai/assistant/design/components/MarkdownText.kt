package app.m1k3.ai.assistant.design.components

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.style.TextOverflow
import app.m1k3.ai.assistant.design.feedback.clickableFelt
import app.m1k3.ai.domain.chat.MakingAsk
import app.m1k3.ai.domain.chat.artifact.ArtifactOpenPolicy
import app.m1k3.ai.domain.chat.artifact.CodeArtifact
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.m1k3.ai.assistant.design.tokens.*
import app.m1k3.ai.domain.chat.BionicText
import app.m1k3.ai.domain.chat.markdown.MarkdownNode
import app.m1k3.ai.domain.chat.markdown.MarkdownParser
import org.jetbrains.compose.ui.tooling.preview.Preview
import app.m1k3.ai.assistant.design.theme.MaTheme

/**
 * How a code block or page card opens in the page sheet. The chat screen provides it (Android's sheet); with none,
 * a block has Copy and no Open button.
 */
val LocalOpenArtifact = staticCompositionLocalOf<((CodeArtifact) -> Unit)?> { null }

/**
 * Renders markdown-formatted text in chat bubbles.
 *
 * Parses markdown into AST nodes, then renders each as
 * appropriate Compose elements using the M1K3 design system.
 *
 * @param text Raw markdown text from AI response
 * @param isError If true, renders all text in error color
 * @param linksTappable If true, https addresses are links that open in the private page viewer
 * @param modifier Optional modifier
 */
@Composable
fun MarkdownText(
    text: String,
    isError: Boolean = false,
    /**
     * Whether an address in the text may be tapped (LinkOpenPolicy decides, per message). False draws it as plain
     * words, exactly as written. A tap opens through [LocalOpenWebSource], the same private page a source chip opens.
     */
    linksTappable: Boolean = false,
    modifier: Modifier = Modifier
) {
    // Strip < *think *>...</ *think *> blocks before rendering — safety net for any path
    // that doesn't run through ArtifactParser (e.g. welcome message, legacy path)
    val cleanText = remember(text) {
        text.replace(Regex("< *think *>[\\s\\S]*?</ *think *>", RegexOption.IGNORE_CASE), "").trim()
    }
    val parser = remember { MarkdownParser() }
    val nodes = remember(cleanText) { parser.parse(cleanText) }
    // An answer that says its page was cut had the page's fence shut for it: that page is half a page, and gets no Open.
    val saidCut = remember(cleanText) { MakingAsk.saidCut(cleanText) }
    val textColor = if (isError) MaColors.Error else MaColors.textPrimary()
    val codeBlockBg = MaColors.bgHighElevated()
    val inlineCodeBg = MaColors.bgElevated()
    // A tap goes where a web source chip goes (the private page, which checks the address again); with no viewer, no links.
    val open = LocalOpenWebSource.current.takeIf { linksTappable && !isError }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(replyParagraphGap())
    ) {
        // Each block is keyed by its place, so state kept for one (a code card unfolded) never lands on another.
        for ((index, node) in nodes.withIndex()) {
            key(index) { RenderBlock(node, index, textColor, codeBlockBg, inlineCodeBg, open, saidCut) }
        }
    }
}

@Composable
private fun RenderBlock(
    node: MarkdownNode,
    index: Int,
    textColor: Color,
    codeBlockBg: Color,
    inlineCodeBg: Color,
    open: ((String) -> Unit)?,
    saidCut: Boolean = false,
) {
    // An answer is set in the reading mode the person picked (LocalReadingMode): face, size and spacing.
    val mode = LocalReadingMode.current
    val body = replyBodyStyle(mode)
    when (node) {
        is MarkdownNode.Paragraph -> {
            Text(
                text = buildInlineAnnotatedString(node.children, textColor, inlineCodeBg, open),
                style = body,
            )
        }

        is MarkdownNode.Heading -> {
            val style = when (node.level) {
                1 -> MaTypography.titleLarge
                2 -> MaTypography.titleMedium
                else -> MaTypography.titleSmall
            }
            Text(
                text = buildInlineAnnotatedString(node.children, MaColors.accent(), inlineCodeBg, open),
                style = style.copy(fontFamily = replyFontFamily(mode)),
                fontWeight = FontWeight.Bold
            )
        }

        is MarkdownNode.CodeBlock -> CodeCard(node, index, textColor, codeBlockBg, saidCut)

        is MarkdownNode.ListItem -> {
            Row(
                modifier = Modifier.fillMaxWidth()
            ) {
                val bullet = if (node.ordered) "${node.index ?: 1}." else "\u2022"
                Text(
                    text = bullet,
                    style = body,
                    color = MaColors.accent(),
                    modifier = Modifier.width(if (node.ordered) 24.dp else 16.dp)
                )
                Text(
                    text = buildInlineAnnotatedString(node.children, textColor, inlineCodeBg, open),
                    style = body,
                    modifier = Modifier.weight(1f)
                )
            }
        }

        is MarkdownNode.LineBreak -> {
            Spacer(modifier = Modifier.height(MaSpacing.xs))
        }

        // Inline nodes shouldn't appear at block level, but handle gracefully
        is MarkdownNode.Text -> {
            Text(
                text = node.content,
                style = body,
                color = textColor
            )
        }
        is MarkdownNode.Bold,
        is MarkdownNode.Italic,
        is MarkdownNode.BoldItalic,
        is MarkdownNode.Link,
        is MarkdownNode.InlineCode -> {
            Text(
                text = buildInlineAnnotatedString(listOf(node), textColor, inlineCodeBg, open),
                style = body,
            )
        }
    }
}

/**
 * A fenced block as a card: a small header row (the language, when the fence gave one; Copy; and Open for a block
 * that is a page and has closed), then the code. A fence that has not closed yet (an answer still streaming) is
 * code only: it is never offered as a page.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-16. Prior: none (new function; the block was a bare box of text).
 * Context: Kev asked for pages and code to be something you can act on. Confidence: 0.7 (read in code, not yet on a device).
 * Review: Kev + claude-fable-5.2, 2026-12-16 (code review) — fold state is keyed by the block's place, not its language;
 * the fold toggle says collapsed/expanded; the action icons no longer repeat their text to a screen reader.
 */
@Composable
private fun CodeCard(
    node: MarkdownNode.CodeBlock,
    index: Int,
    textColor: Color,
    codeBlockBg: Color,
    saidCut: Boolean = false,
) {
    val open = LocalOpenArtifact.current
    val page =
        remember(node, saidCut) {
            if (ArtifactOpenPolicy.whole(node.code, node.closed, saidCut)) ArtifactOpenPolicy.artifact(node.language, node.code)?.takeIf { it.isRenderable } else null
        }
    // LocalClipboard (its replacement) takes a platform ClipEntry, which common code cannot build; plain text is all this needs.
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val label = node.language?.trim()?.takeIf { it.isNotEmpty() }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(MaRadius.sm))
            .background(codeBlockBg),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = MaSpacing.md, end = MaSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label.orEmpty(),
                style = MaTypography.labelMedium,
                color = MaColors.TextMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (page != null && open != null) {
                CodeCardAction(Icons.AutoMirrored.Outlined.OpenInNew, "Open", "Open page") { open(page) }
            }
            CodeCardAction(Icons.Outlined.ContentCopy, "Copy", "Copy code") { clipboard.setText(AnnotatedString(node.code)) }
        }
        // A long block is folded to its first lines: a page's source ran to three screens of the chat.
        var expanded by rememberSaveable(index) { mutableStateOf(false) }
        val fold = remember(node.code, expanded) { CodeArtifact.fold(node.code, expanded) }
        val folds = fold.folded || expanded
        Text(
            text = fold.shown,
            style = MaTypography.bodySmall.copy(
                fontFamily = MaFontFamilyMono,
                fontSize = 13.sp,
                lineHeight = 18.sp,
            ),
            color = textColor,
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(start = MaSpacing.md, end = MaSpacing.md, bottom = if (folds) 0.dp else MaSpacing.md),
        )
        if (folds) {
            val says = if (expanded) "Show less" else "Show all ${fold.lines} lines"
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .semantics { stateDescription = if (expanded) "expanded" else "collapsed" }
                    .clickableFelt(role = Role.Button, onClickLabel = says) { expanded = !expanded }
                    .padding(horizontal = MaSpacing.md),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(text = says, style = MaTypography.labelLarge, color = MaColors.textSecondary())
            }
        }
    }
}

/** A small labelled action in a code card's header, at a full 48 dp touch target (Android's floor). */
@Composable
private fun CodeCardAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    description: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .heightIn(min = 48.dp)
            .widthIn(min = 48.dp)
            .clip(CircleShape)
            .clickableFelt(role = Role.Button, onClickLabel = description, onClick = onClick)
            .padding(horizontal = MaSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MaSpacing.xs, Alignment.CenterHorizontally),
    ) {
        // The row's click label says what it does; an icon description as well was read twice ("Copy code, Copy").
        Icon(imageVector = icon, contentDescription = null, tint = MaColors.textSecondary(), modifier = Modifier.size(16.dp))
        Text(text = text, style = MaTypography.labelLarge, color = MaColors.textSecondary())
    }
}

/**
 * Build an AnnotatedString from inline markdown nodes.
 *
 * Handles bold, italic, bold+italic, inline code spans.
 */
@Composable
private fun buildInlineAnnotatedString(
    nodes: List<MarkdownNode>,
    textColor: Color,
    inlineCodeBg: Color,
    open: ((String) -> Unit)? = null,
): androidx.compose.ui.text.AnnotatedString {
    val bionic = LocalReadingMode.current.boldsWordStarts
    val linkColor = MaColors.accent()
    return buildAnnotatedString {
        for (node in nodes) {
            appendInlineNode(node, textColor, inlineCodeBg, bionic, open, linkColor)
        }
    }
}

private fun androidx.compose.ui.text.AnnotatedString.Builder.appendInlineNode(
    node: MarkdownNode,
    textColor: Color,
    inlineCodeBg: Color,
    bionic: Boolean = false,
    open: ((String) -> Unit)? = null,
    linkColor: Color = textColor,
) {
    when (node) {
        is MarkdownNode.Text -> {
            withStyle(SpanStyle(color = textColor)) {
                if (bionic) appendBionic(node.content) else append(node.content)
            }
        }

        is MarkdownNode.Bold -> {
            withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = textColor)) {
                for (child in node.children) {
                    appendInlineNode(child, textColor, inlineCodeBg, bionic, open, linkColor)
                }
            }
        }

        is MarkdownNode.Italic -> {
            withStyle(SpanStyle(fontStyle = FontStyle.Italic, color = textColor)) {
                for (child in node.children) {
                    appendInlineNode(child, textColor, inlineCodeBg, bionic, open, linkColor)
                }
            }
        }

        is MarkdownNode.BoldItalic -> {
            withStyle(SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic, color = textColor)) {
                for (child in node.children) {
                    appendInlineNode(child, textColor, inlineCodeBg, bionic, open, linkColor)
                }
            }
        }

        is MarkdownNode.Link -> {
            if (open != null) {
                // A tappable link: underlined, in the accent, announced as a link by screen readers. Its words
                // are drawn without links of their own (a link inside a link has nowhere to go).
                withLink(
                    LinkAnnotation.Clickable(
                        tag = node.url,
                        styles = TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)),
                        linkInteractionListener = { open(node.url) },
                    ),
                ) {
                    for (child in node.children) {
                        appendInlineNode(child, linkColor, inlineCodeBg, bionic, null, linkColor)
                    }
                }
            } else {
                // Not tappable: the words exactly as they were written, as before links existed.
                withStyle(SpanStyle(color = textColor)) {
                    if (bionic) appendBionic(node.raw) else append(node.raw)
                }
            }
        }

        is MarkdownNode.InlineCode -> {
            withStyle(SpanStyle(
                fontFamily = MaFontFamilyMono,
                color = textColor,
                background = inlineCodeBg,
                fontSize = 13.sp
            )) {
                append(" ${node.code} ")
            }
        }

        // Block-level nodes shouldn't appear here, but handle gracefully
        else -> {
            withStyle(SpanStyle(color = textColor)) {
                append(node.toString())
            }
        }
    }
}

/**
 * Plain text with the start of each word bold (the bionic reading mode). Code spans never pass through here.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-05, for the reading modes in this file only (this
 * function, and the answer's face, size and spacing read from LocalReadingMode). Prior: Unknown.
 * Confidence 0.8: the four modes were seen on an emulator.
 */
internal fun androidx.compose.ui.text.AnnotatedString.Builder.appendBionic(text: String) {
    for (run in BionicText.runs(text)) {
        if (run.bold.isNotEmpty()) withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(run.bold) }
        append(run.rest)
    }
}

// ============================================================
// Previews
// ============================================================

@Preview
@Composable
private fun MarkdownTextPlainPreview() {
    MaTheme {
        Box(Modifier.background(MaColors.bgPrimary()).padding(MaSpacing.base)) {
            MarkdownText(text = "Hello world, this is plain text.")
        }
    }
}

@Preview
@Composable
private fun MarkdownTextBoldItalicPreview() {
    MaTheme {
        Box(Modifier.background(MaColors.bgPrimary()).padding(MaSpacing.base)) {
            MarkdownText(text = "This is **bold** and *italic* and ***both***.")
        }
    }
}

@Preview
@Composable
private fun MarkdownTextInlineCodePreview() {
    MaTheme {
        Box(Modifier.background(MaColors.bgPrimary()).padding(MaSpacing.base)) {
            MarkdownText(text = "Use `println()` to print and `val x = 42` for variables.")
        }
    }
}

@Preview
@Composable
private fun MarkdownTextCodeBlockPreview() {
    MaTheme {
        Box(Modifier.background(MaColors.bgPrimary()).padding(MaSpacing.base)) {
            MarkdownText(
                text = """
Here's some code:

```kotlin
fun greet(name: String) {
    println("Hello, ${'$'}name!")
}
```

That's it!
""".trimIndent()
            )
        }
    }
}

@Preview
@Composable
private fun MarkdownTextHeadingsPreview() {
    MaTheme {
        Box(Modifier.background(MaColors.bgPrimary()).padding(MaSpacing.base)) {
            MarkdownText(
                text = """
# Main Title

## Section Header

### Sub-section

Some body text with **bold** emphasis.
""".trimIndent()
            )
        }
    }
}

@Preview
@Composable
private fun MarkdownTextListsPreview() {
    MaTheme {
        Box(Modifier.background(MaColors.bgPrimary()).padding(MaSpacing.base)) {
            MarkdownText(
                text = """
Here are the key points:

- First item with **bold**
- Second item with `code`
- Third item

And ordered:

1. Step one
2. Step two
3. Step three
""".trimIndent()
            )
        }
    }
}

@Preview
@Composable
private fun MarkdownTextFullResponsePreview() {
    MaTheme {
        Box(Modifier.background(MaColors.bgPrimary()).padding(MaSpacing.base)) {
            MarkdownText(
                text = """
## Machine Learning

Machine learning is a subset of **artificial intelligence** where systems learn from *experience* without being explicitly programmed.

There are three main types:

1. **Supervised learning** — uses labeled data
2. **Unsupervised learning** — finds hidden patterns
3. **Reinforcement learning** — reward-based

Here's a simple example in Python:

```python
from sklearn.linear_model import LinearRegression
model = LinearRegression()
model.fit(X_train, y_train)
```

Use `model.predict(X_test)` to make predictions.
""".trimIndent()
            )
        }
    }
}

@Preview
@Composable
private fun MarkdownTextErrorPreview() {
    MaTheme {
        Box(Modifier.background(MaColors.bgPrimary()).padding(MaSpacing.base)) {
            MarkdownText(
                text = "Something went wrong with **model initialization**.",
                isError = true
            )
        }
    }
}
