// Signed: Kev + claude-fable-5.2, 2026-12-16. Prior: none (new file; it follows PrivatePage's full-screen dialog).
// Context: a page or code block the person tapped Open on. Preview draws the page SEALED (ArtifactView); Code shows the
// source as the model wrote it, to read, copy or share. No WebView is made in the chat list: this sheet makes the one.
// Confidence: 0.7 (read in code and compiled; not yet seen on a device).
package app.m1k3.ai.assistant.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.m1k3.ai.assistant.design.feedback.feel
import app.m1k3.ai.assistant.design.tokens.MaFontFamilyMono
import app.m1k3.ai.assistant.design.tokens.MaSpacing
import app.m1k3.ai.assistant.design.tokens.MaTypography
import app.m1k3.ai.domain.chat.artifact.ArtifactFormatter
import app.m1k3.ai.domain.chat.artifact.CodeArtifact

private const val PREVIEW = 0
private const val CODE = 1

/**
 * The page sheet: [artifact] in a full-screen dialog (as [PrivatePage] is shown), with two tabs, Preview (the page,
 * sealed: [ArtifactView]) and Code (its source), Copy and Share for the source, and Done. A block that is not a
 * page opens on Code alone.
 */
@Composable
fun ArtifactSheet(
    artifact: CodeArtifact,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    var tab by rememberSaveable { mutableIntStateOf(if (artifact.isRenderable) PREVIEW else CODE) }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        BackHandler(onBack = onClose)
        Surface(modifier = Modifier.fillMaxSize().testTag("artifact_sheet"), color = MaterialTheme.colorScheme.background) {
            Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = MaSpacing.base, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = artifact.displayTitle,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = feel { clipboard.setText(AnnotatedString(artifact.source)) }) {
                        Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy source")
                    }
                    // A page is shared as it looks: whole and styled, the face and the paper inside it, so it opens the
                    // same anywhere. Code is shared as written.
                    IconButton(onClick = feel { shareSource(context, if (artifact.isRenderable) ArtifactFormatter.formatHTML(artifact.source) else artifact.source) }) {
                        Icon(Icons.Outlined.Share, contentDescription = if (artifact.isRenderable) "Share page" else "Share code")
                    }
                    TextButton(onClick = feel(onClick = onClose)) { Text("Done") }
                }
                if (artifact.isRenderable) {
                    TabRow(selectedTabIndex = tab) {
                        Tab(selected = tab == PREVIEW, onClick = feel { tab = PREVIEW }, text = { Text("Preview") })
                        Tab(selected = tab == CODE, onClick = feel { tab = CODE }, text = { Text("Code") })
                    }
                }
                Box(modifier = Modifier.fillMaxSize()) {
                    if (tab == PREVIEW && artifact.isRenderable) {
                        ArtifactView(source = artifact.source, modifier = Modifier.fillMaxSize())
                    } else {
                        SourceText(artifact.source)
                    }
                }
            }
        }
    }
}

/** The source as the model wrote it, in a mono face, to read or select. */
@Composable
private fun SourceText(source: String) {
    Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(MaSpacing.md)) {
        SelectionContainer {
            Text(
                text = source,
                style = MaTypography.bodySmall.copy(fontFamily = MaFontFamilyMono),
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.horizontalScroll(rememberScrollState()),
            )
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
