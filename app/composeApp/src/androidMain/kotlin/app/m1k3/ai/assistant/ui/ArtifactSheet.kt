// Signed: Kev + claude-fable-5.2, 2026-12-16. Prior: none (new file; it follows PrivatePage's full-screen dialog).
// Context: a page or code block the person tapped Open on. Preview draws the page SEALED (ArtifactView); Code shows the
// source as the model wrote it, to read, copy or share. No WebView is made in the chat list: this sheet makes the one.
// Confidence: 0.7 (read in code and compiled; not yet seen on a device).
// Review: Kev + claude-opus-5.5, 2026-12-17 — Kev, build 19: "Modal need some toolbar style updates, and the code
// section does need to use a better formatter for readability". The toolbar is a close button, the title over what
// it is ("html · 42 lines"), Copy (a tick when copied) and Share, with Preview and Code as a segmented switch under
// it. Code is numbered, wrapped and coloured (CodeLines, CodeSyntaxHighlighter), in a slightly larger face with room
// between lines. Confidence 0.7: seen on the emulator only.
package app.m1k3.ai.assistant.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.m1k3.ai.assistant.design.feedback.feel
import app.m1k3.ai.assistant.design.tokens.MaFontFamilyMono
import app.m1k3.ai.assistant.design.tokens.MaSpacing
import app.m1k3.ai.domain.chat.artifact.ArtifactFormatter
import app.m1k3.ai.domain.chat.artifact.CodeArtifact
import app.m1k3.ai.domain.chat.artifact.CodeLines
import app.m1k3.ai.domain.chat.artifact.CodeToken
import app.m1k3.ai.domain.chat.artifact.CodeTokenKind
import kotlinx.coroutines.delay

private const val PREVIEW = 0
private const val CODE = 1

/** How long Copy shows its tick. */
private const val COPIED_MS = 1_500L

/**
 * The page sheet: [artifact] in a full-screen dialog (as [PrivatePage] is shown). A toolbar (close, the title over
 * what it is, Copy and Share), then Preview (the page, sealed: [ArtifactView]) and Code (its source, numbered and
 * coloured) as a segmented switch. A block that is not a page opens on Code alone.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArtifactSheet(
    artifact: CodeArtifact,
    onClose: () -> Unit,
) {
    val context = LocalContext.current

    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    var tab by rememberSaveable { mutableIntStateOf(if (artifact.isRenderable) PREVIEW else CODE) }
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(COPIED_MS)
            copied = false
        }
    }
    val language = remember(artifact) { CodeLines.language(artifact) }
    // A page is laid out a block a line for reading ([CodeLines.tidyHtml]); Copy and Share keep it as written.
    val shown = remember(artifact, language) { if (language == "html") CodeLines.tidyHtml(artifact.source) else artifact.source }
    val lineCount = remember(shown) { shown.lines().size }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        BackHandler(onBack = onClose)
        Surface(modifier = Modifier.fillMaxSize().testTag("artifact_sheet"), color = MaterialTheme.colorScheme.background) {
            Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = feel(onClick = onClose)) {
                        Icon(Icons.Outlined.Close, contentDescription = "Close")
                    }
                    Column(modifier = Modifier.weight(1f).padding(horizontal = 4.dp)) {
                        Text(
                            text = artifact.displayTitle,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.semantics { heading() },
                        )
                        Text(
                            text =
                                listOfNotNull(
                                    language?.takeUnless { it.equals(artifact.displayTitle, ignoreCase = true) },
                                    if (lineCount == 1) "1 line" else "$lineCount lines",
                                ).joinToString(" · "),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    IconButton(
                        onClick =
                            feel {
                                clipboard.setText(AnnotatedString(artifact.source))
                                copied = true
                            },
                    ) {
                        if (copied) {
                            Icon(Icons.Outlined.Check, contentDescription = "Copied", tint = MaterialTheme.colorScheme.primary)
                        } else {
                            Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy source")
                        }
                    }
                    // A page is shared as it looks: whole and styled, the face and the paper inside it, so it opens the
                    // same anywhere. Code is shared as written.
                    IconButton(
                        onClick =
                            feel {
                                shareSource(
                                    context,
                                    if (artifact.isRenderable) ArtifactFormatter.formatHTML(artifact.source) else artifact.source,
                                )
                            },
                    ) {
                        Icon(Icons.Outlined.Share, contentDescription = if (artifact.isRenderable) "Share page" else "Share code")
                    }
                }
                if (artifact.isRenderable) {
                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = MaSpacing.base).padding(bottom = MaSpacing.sm),
                    ) {
                        listOf(PREVIEW to "Preview", CODE to "Code").forEachIndexed { at, (which, label) ->
                            SegmentedButton(
                                selected = tab == which,
                                onClick = feel { tab = which },
                                shape = SegmentedButtonDefaults.itemShape(index = at, count = 2),
                                // The picked side filled, not only ticked: the theme's own fill was the page's black.
                                colors =
                                    SegmentedButtonDefaults.colors(
                                        activeContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                        activeContentColor = MaterialTheme.colorScheme.onSurface,
                                        inactiveContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    ),
                                modifier = Modifier.testTag(if (which == PREVIEW) "artifact_preview_tab" else "artifact_code_tab"),
                            ) { Text(label) }
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Box(modifier = Modifier.fillMaxSize()) {
                    if (tab == PREVIEW && artifact.isRenderable) {
                        ArtifactView(source = artifact.source, modifier = Modifier.fillMaxSize())
                    } else {
                        SourceLines(shown, language)
                    }
                }
            }
        }
    }
}

/** The colours of a code view's tokens, from the theme, so dark and light both read. */
private data class CodePalette(
    val keyword: Color,
    val string: Color,
    val comment: Color,
    val number: Color,
    val type: Color,
    val plain: Color,
)

/**
 * The code view's own colours: the theme's accent is near-white, so a keyword in it did not stand out, and a number
 * in its secondary was all but black on black. Each reads at about 4.5:1 or better on its background, dark or light.
 */
@Composable
private fun codePalette(): CodePalette {
    val scheme = MaterialTheme.colorScheme
    val dark = scheme.background.luminance() < 0.5f
    return if (dark) {
        CodePalette(
            keyword = Color(0xFFC792EA),
            string = Color(0xFF8BD5CA),
            comment = Color(0xFF9097A0),
            number = Color(0xFFF5A97F),
            type = Color(0xFFEED49F),
            plain = scheme.onBackground,
        )
    } else {
        CodePalette(
            keyword = Color(0xFF7A3E9D),
            string = Color(0xFF17705A),
            comment = Color(0xFF616771),
            number = Color(0xFFA64B12),
            type = Color(0xFF7A5F00),
            plain = scheme.onBackground,
        )
    }
}

private fun styled(
    line: List<CodeToken>,
    palette: CodePalette,
): AnnotatedString =
    buildAnnotatedString {
        for (token in line) {
            val style =
                when (token.kind) {
                    CodeTokenKind.KEYWORD -> SpanStyle(color = palette.keyword)
                    CodeTokenKind.STRING -> SpanStyle(color = palette.string)
                    CodeTokenKind.COMMENT -> SpanStyle(color = palette.comment, fontStyle = FontStyle.Italic)
                    CodeTokenKind.NUMBER -> SpanStyle(color = palette.number)
                    CodeTokenKind.TYPE -> SpanStyle(color = palette.type)
                    CodeTokenKind.PLAIN -> SpanStyle(color = palette.plain)
                }
            withStyle(style) { append(token.text) }
        }
    }

/**
 * The source, a numbered line at a time: each line wraps under itself rather than running off the side, and its
 * number stays beside its first row. Coloured by [language] ([CodeLines]); selectable to copy a part.
 */
@Composable
private fun SourceLines(
    source: String,
    language: String?,
) {
    val lines = remember(source, language) { CodeLines.of(source, language) }
    val palette = codePalette()
    val styledLines = remember(lines, palette) { lines.map { styled(it, palette) } }
    val digits = lines.size.toString().length
    val gutter = with(LocalDensity.current) { (digits * 9 + 12).sp.toDp() }
    val textStyle =
        MaterialTheme.typography.bodyMedium.copy(
            fontFamily = MaFontFamilyMono,
            fontSize = 13.sp,
            lineHeight = 1.5.em,
            // Code as typed: no "->" drawn as an arrow, no "==" as one long bar.
            fontFeatureSettings = "liga 0, calt 0",
        )
    SelectionContainer {
        LazyColumn(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLow).testTag("artifact_code")) {
            itemsIndexed(styledLines) { at, line ->
                Row(modifier = Modifier.fillMaxWidth().padding(end = MaSpacing.md)) {
                    // The number is for the eye: a screen reader reads the line, not "12".
                    Text(
                        text = "${at + 1}",
                        style = textStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                        textAlign = TextAlign.End,
                        modifier = Modifier.width(gutter).padding(end = 10.dp).clearAndSetSemantics { },
                    )
                    Text(text = line, style = textStyle, softWrap = true, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

/** Hands the source, as plain text, to whatever app the person picks. */
private fun shareSource(
    context: android.content.Context,
    source: String,
) {
    val send =
        Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, source)
    try {
        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
        // Nothing on the phone takes text: there is nothing to say that Copy does not already do.
    }
}

@androidx.compose.ui.tooling.preview.Preview
@Composable
internal fun ArtifactSheetCodePreview() =
    app.m1k3.ai.assistant.design.theme.MaTheme {
        ArtifactSheet(
            artifact =
                CodeArtifact(
                    source =
                        "import random\n\n# A guessing game: the computer picks, you guess.\ndef play(limit: int = 20) -> None:\n" +
                            "    secret = random.randint(1, limit)\n    tries = 0\n    while True:\n        guess = int(input(f\"Guess 1 to {limit}: \"))\n" +
                            "        tries += 1\n        if guess == secret:\n            print(f\"Got it in {tries} tries, a very long line that has to wrap on a phone screen\")\n" +
                            "            return\n        print(\"Higher\" if guess < secret else \"Lower\")\n\nplay()",
                    language = CodeArtifact.Language.Code,
                    languageLabel = "python",
                ),
            onClose = {},
        )
    }

@androidx.compose.ui.tooling.preview.Preview
@Composable
internal fun ArtifactSheetCssPreview() =
    app.m1k3.ai.assistant.design.theme.MaTheme {
        ArtifactSheet(
            artifact =
                CodeArtifact(
                    source = "/* The card */\n.card {\n  padding: 12px 16px;\n  border-radius: 8px;\n  color: #333;\n}\n\nh1 { font-size: 2rem; }",
                    language = CodeArtifact.Language.Css,
                ),
            onClose = {},
        )
    }

@androidx.compose.ui.tooling.preview.Preview
@Composable
internal fun ArtifactSheetPagePreview() =
    app.m1k3.ai.assistant.design.theme.MaTheme {
        ArtifactSheet(
            artifact =
                CodeArtifact(
                    source =
                        "<header><h1>Biscuit the Dog</h1><p>A very good boy.</p></header>\n<section><h2>About</h2>\n" +
                            "<p>Biscuit likes long walks and short naps.</p></section>\n<aside>Never trust him with toast.</aside>",
                    language = CodeArtifact.Language.Html,
                ),
            onClose = {},
        )
    }
