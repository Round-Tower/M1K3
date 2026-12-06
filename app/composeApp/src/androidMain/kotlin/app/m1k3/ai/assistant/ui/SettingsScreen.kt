package app.m1k3.ai.assistant.ui

import app.m1k3.ai.domain.sound.Touch
import app.m1k3.ai.assistant.design.feedback.clickableFelt
import app.m1k3.ai.assistant.design.feedback.feel
import app.m1k3.ai.assistant.design.feedback.feelChange
import app.m1k3.ai.domain.avatar.FaceChoice
import app.m1k3.ai.domain.chat.ReadingMode
import app.m1k3.ai.domain.applog.LogSettings
import app.m1k3.ai.assistant.applog.AppLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Box
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.m1k3.ai.assistant.platform.PreferenceKeys
import app.m1k3.ai.assistant.platform.PreferencesStoreInterface
import app.m1k3.ai.domain.ai.LlmModel
import app.m1k3.ai.domain.ai.M1K3Tier
import app.m1k3.ai.domain.ai.ModelDownloadManager
import app.m1k3.ai.domain.platform.DeviceInfoProviderInterface
import app.m1k3.ai.domain.platform.DeviceTier
import org.koin.compose.koinInject

/**
 * SettingsScreen — the M1K3 shape: Workspace, Brain, Grounding, Voice, You,
 * Data, About. Pushed from Chat's own top bar (chat is the app; this is a
 * workspace room, not a destination in its own right).
 *
 * Uses plain Material 3 (ListItem/Switch/Card) throughout — the container is
 * the platform's, M1K3's layer is the pixel face + the copy, and
 * neither of those belongs on a settings form (macos/docs/DESIGN_DOCTRINE.md).
 *
 * No "ML Kit GenAI" / "AICore Model" rows: that engine path
 * (OnDeviceAi/MlKitGenAiEngine) was never wired into the real chat flow —
 * ChatScreenViewModel talks to [app.m1k3.ai.assistant.ai.BaseLlmEngine]
 * directly — and was cut entirely 2026-08 (see project memory for the trace).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    currentModel: LlmModel,
    onSelectBrain: (LlmModel) -> Unit,
    onNavigateToMemories: () -> Unit = {},
    onNavigateToDocuments: () -> Unit = {},
    onNavigateToConversations: () -> Unit = {},
    onNavigateToLicenses: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val prefs: PreferencesStoreInterface = koinInject()
    val deviceInfo: DeviceInfoProviderInterface = koinInject()
    val modelDownloadManager: ModelDownloadManager = koinInject()

    Column(modifier = modifier.fillMaxWidth()) {
        TopAppBar(
            title = { Text("Settings") },
            colors = TopAppBarDefaults.topAppBarColors(),
        )
        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding =
                androidx.compose.foundation.layout
                    .PaddingValues(bottom = 48.dp),
        ) {
            item {
                WorkspaceSection(
                    onNavigateToMemories = onNavigateToMemories,
                    onNavigateToDocuments = onNavigateToDocuments,
                    onNavigateToConversations = onNavigateToConversations,
                )
            }
            item {
                BrainSection(
                    currentModel = currentModel,
                    onSelectBrain = onSelectBrain,
                    deviceInfo = deviceInfo,
                    modelDownloadManager = modelDownloadManager,
                )
            }
            item { FaceSection(prefs = prefs) }
            item { ReadingSection(prefs = prefs) }
            item { GroundingSection(prefs = prefs) }
            item { VoiceSection(prefs = prefs) }
            item { YouSection(prefs = prefs) }
            item { LogsSection(prefs = prefs) }
            item { AboutSection(onNavigateToLicenses = onNavigateToLicenses) }
        }
    }
}

// ─────────────────────────────────────────────────────────────
// Section header
// ─────────────────────────────────────────────────────────────

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title.uppercase(),
        style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
        color = androidx.compose.material3.MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 20.dp, bottom = 4.dp),
    )
}

@Composable
private fun SectionFooter(text: String) {
    Text(
        text = text,
        style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
        color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
    )
}

// ─────────────────────────────────────────────────────────────
// Workspace
// ─────────────────────────────────────────────────────────────

@Composable
private fun WorkspaceSection(
    onNavigateToMemories: () -> Unit,
    onNavigateToDocuments: () -> Unit,
    onNavigateToConversations: () -> Unit,
) {
    Column {
        SectionHeader("Workspace")
        ListItem(
            headlineContent = { Text("Memories") },
            leadingContent = { Icon(Icons.Default.Psychology, contentDescription = null) },
            trailingContent = { Icon(Icons.Default.ChevronRight, contentDescription = null) },
            modifier = Modifier.clickable(onClick = feel(onClick = onNavigateToMemories)),
        )
        ListItem(
            headlineContent = { Text("Documents") },
            leadingContent = { Icon(Icons.Default.Book, contentDescription = null) },
            trailingContent = { Icon(Icons.Default.ChevronRight, contentDescription = null) },
            modifier = Modifier.clickable(onClick = feel(onClick = onNavigateToDocuments)),
        )
        ListItem(
            headlineContent = { Text("Conversations") },
            leadingContent = { Icon(Icons.Default.History, contentDescription = null) },
            trailingContent = { Icon(Icons.Default.ChevronRight, contentDescription = null) },
            modifier = Modifier.clickable(onClick = feel(onClick = onNavigateToConversations)),
        )
    }
}

// ─────────────────────────────────────────────────────────────
// Brain
// ─────────────────────────────────────────────────────────────

@Composable
private fun BrainSection(
    currentModel: LlmModel,
    onSelectBrain: (LlmModel) -> Unit,
    deviceInfo: DeviceInfoProviderInterface,
    modelDownloadManager: ModelDownloadManager,
) {
    val recommended = M1K3Tier.forDevice(DeviceTier.fromRamGB(deviceInfo.getDeviceRamGB()))

    Column {
        SectionHeader("Brain")
        M1K3Tier.all().forEach { tier ->
            BrainCard(
                tier = tier,
                isSelected = tier.model == currentModel,
                isRecommended = tier == recommended,
                isDownloaded = modelDownloadManager.isModelAvailable(tier.model.id),
                onClick = feel(Touch.PICK) { onSelectBrain(tier.model) },
            )
        }
    }
}

@Composable
private fun BrainCard(
    tier: M1K3Tier,
    isSelected: Boolean,
    isRecommended: Boolean,
    isDownloaded: Boolean,
    onClick: () -> Unit,
) {
    // A Debug build names the model that answers for the tier (Kev, 2026-12-06): what Mini resolved to,
    // and Big's effective engine, read as the chat reads it.
    val debugBuild = rememberDebugBuild()
    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs: PreferencesStoreInterface = koinInject()
    val miniBrain = koinInject<app.m1k3.ai.domain.ai.SystemBrainResolver>().current
    val bigEngine =
        androidx.compose.runtime.remember(debugBuild) {
            app.m1k3.ai.domain.ai.BigEngineChoice.effective(
                prefs.getString(app.m1k3.ai.domain.ai.BigEngineChoice.PREF_KEY, null),
                app.m1k3.ai.assistant.di.bigEngineMenu(context),
            )
        }
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        colors =
            CardDefaults.cardColors(
                containerColor =
                    if (isSelected) {
                        androidx.compose.material3.MaterialTheme.colorScheme.primaryContainer
                    } else {
                        androidx.compose.material3.MaterialTheme.colorScheme.surfaceVariant
                    },
            ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text(
                        text = tier.displayName.removeSuffix(" M1K3"),
                        style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (isRecommended) {
                        Spacer(modifier = Modifier.padding(start = 4.dp))
                        Text(
                            text = "Recommended",
                            style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                            color = androidx.compose.material3.MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
                Text(
                    text = if (debugBuild) "${tier.tagline}\n${tier.modelName(miniBrain, bigEngine)}" else tier.tagline,
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                    color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = if (isDownloaded) {
                            "Downloaded"
                        } else {
                            "${app.m1k3.ai.domain.chat.BrainArrival.sizeLabel(tier.downloadSizeMb)} download on first use"
                        },
                    style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                    color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (isSelected) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = "Selected",
                    tint = androidx.compose.material3.MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────
// Face
// ─────────────────────────────────────────────────────────────

/**
 * The face behind the chat: the iPhone app's picker (a row of text cards and one
 * line saying what the pick is). No live preview on a card: a phone runs one 3D
 * view at a time, and the chat behind Settings already has it.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.7. Kev asked for "an
 * avatar selector". The list is [FaceChoice] (unit-tested); the cards were seen
 * on an emulator. Prior: Unknown (the rest of this file is unsigned).
 */
@Composable
private fun FaceSection(prefs: PreferencesStoreInterface) {
    var selected by remember {
        mutableStateOf(FaceChoice.fromKey(prefs.getString(FaceChoice.PREF_KEY, null)))
    }

    Column {
        SectionHeader("Face")
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FaceChoice.picker().forEach { choice ->
                val isSelected = choice == selected
                val colors = androidx.compose.material3.MaterialTheme.colorScheme
                androidx.compose.material3.Surface(
                    modifier =
                        Modifier
                            .weight(1f)
                            .heightIn(min = 64.dp)
                            .testTag("face_${choice.key}")
                            .selectable(
                                selected = isSelected,
                                role = androidx.compose.ui.semantics.Role.RadioButton,
                                onClick = feel(Touch.PICK) {
                                    selected = choice
                                    prefs.setString(FaceChoice.PREF_KEY, choice.key)
                                },
                            ),
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                    color = if (isSelected) colors.primaryContainer else colors.surfaceContainerHigh,
                    border = androidx.compose.foundation.BorderStroke(if (isSelected) 2.dp else 1.dp, if (isSelected) colors.primary else colors.outlineVariant),
                ) {
                    Box(modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
                        Text(
                            text = choice.displayName,
                            style = androidx.compose.material3.MaterialTheme.typography.labelLarge,
                            color = if (isSelected) colors.onPrimaryContainer else colors.onSurface,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                    }
                }
            }
        }
        SectionFooter(selected.footer)
    }
}

// ─────────────────────────────────────────────────────────────
// Reading
// ─────────────────────────────────────────────────────────────

private const val READING_SAMPLE =
    "M1K3's answers are set like this. The quick brown fox **jumps** over the lazy dog, then stops to read the label."

/**
 * How M1K3's answers are typeset: the iPhone app's "Reply typeface" picker
 * (Default, Serif, Dyslexia-friendly, Bionic reader), a sample drawn in the pick,
 * and one line saying what it does. The chat reads the pick when it next comes
 * on screen.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-05, Confidence 0.75. Kev: "in parity
 * with the iPhone on text - we also need our Default Serif font, dyslexia, bionic
 * reader". The list is [ReadingMode] (unit-tested); two rows of two cards and the
 * sample are mine, seen on an emulator. Prior: Unknown (the rest of this file is
 * unsigned).
 */
@Composable
private fun ReadingSection(prefs: PreferencesStoreInterface) {
    var selected by remember {
        mutableStateOf(ReadingMode.fromKey(prefs.getString(ReadingMode.PREF_KEY, null)))
    }
    val colors = androidx.compose.material3.MaterialTheme.colorScheme

    Column {
        SectionHeader("Reading")
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ReadingMode.entries.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { mode ->
                        val isSelected = mode == selected
                        androidx.compose.material3.Surface(
                            modifier =
                                Modifier
                                    .weight(1f)
                                    .heightIn(min = 56.dp)
                                    .testTag("reading_${mode.key}")
                                    .selectable(
                                        selected = isSelected,
                                        role = androidx.compose.ui.semantics.Role.RadioButton,
                                        onClick = feel(Touch.PICK) {
                                            selected = mode
                                            prefs.setString(ReadingMode.PREF_KEY, mode.key)
                                        },
                                    ),
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                            color = if (isSelected) colors.primaryContainer else colors.surfaceContainerHigh,
                            border = androidx.compose.foundation.BorderStroke(if (isSelected) 2.dp else 1.dp, if (isSelected) colors.primary else colors.outlineVariant),
                        ) {
                            Box(modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp), contentAlignment = androidx.compose.ui.Alignment.Center) {
                                Text(
                                    text = mode.displayName,
                                    style = androidx.compose.material3.MaterialTheme.typography.labelLarge,
                                    color = if (isSelected) colors.onPrimaryContainer else colors.onSurface,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                )
                            }
                        }
                    }
                }
            }
        }
        androidx.compose.material3.Surface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).testTag("reading_sample"),
            shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
            color = colors.surfaceContainerHigh,
        ) {
            androidx.compose.runtime.CompositionLocalProvider(
                app.m1k3.ai.assistant.design.tokens.LocalReadingMode provides selected,
            ) {
                app.m1k3.ai.assistant.design.components.MarkdownText(
                    text = READING_SAMPLE,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                )
            }
        }
        SectionFooter(selected.detail)
    }
}

// ─────────────────────────────────────────────────────────────
// Grounding
// ─────────────────────────────────────────────────────────────

@Composable
private fun GroundingSection(prefs: PreferencesStoreInterface) {
    var webSearchEnabled by remember {
        mutableStateOf(prefs.getBoolean(PreferenceKeys.WEB_SEARCH_ENABLED, true))
    }
    var ragEnabled by remember {
        mutableStateOf(prefs.getBoolean(PreferenceKeys.RAG_ENABLED, true))
    }

    Column {
        SectionHeader("Grounding")
        ListItem(
            headlineContent = { Text("Web search in chat") },
            trailingContent = {
                Switch(
                    checked = webSearchEnabled,
                    onCheckedChange = feelChange {
                        webSearchEnabled = it
                        prefs.setBoolean(PreferenceKeys.WEB_SEARCH_ENABLED, it)
                    },
                )
            },
        )
        SectionFooter(
            "When on, M1K3 can search the web to answer. The only capability " +
                "that sends chat-derived queries off this device.",
        )
        ListItem(
            headlineContent = { Text("Ground replies in your documents") },
            trailingContent = {
                Switch(
                    checked = ragEnabled,
                    onCheckedChange = feelChange {
                        ragEnabled = it
                        prefs.setBoolean(PreferenceKeys.RAG_ENABLED, it)
                    },
                )
            },
        )
        SectionFooter(
            "On by default — M1K3 answers from the notes and documents you add. " +
                "Runs entirely on this device; nothing is sent anywhere.",
        )
    }
}

// ─────────────────────────────────────────────────────────────
// Voice
// ─────────────────────────────────────────────────────────────

@Composable
private fun VoiceSection(prefs: PreferencesStoreInterface) {
    var speakRepliesAloud by remember {
        mutableStateOf(prefs.getBoolean(PreferenceKeys.VOICE_AUTO_REPLY, false))
    }
    var soundEffects by remember {
        mutableStateOf(prefs.getBoolean(app.m1k3.ai.domain.sound.EarconCues.PREF_KEY, true))
    }
    var haptics by remember {
        mutableStateOf(
            prefs.getBoolean(
                app.m1k3.ai.domain.sound.TouchFeedback.HAPTICS_PREF_KEY,
                app.m1k3.ai.domain.sound.TouchFeedback.HAPTICS_DEFAULT,
            ),
        )
    }

    Column {
        SectionHeader("Voice")
        OwnVoiceRow()
        ListItem(
            headlineContent = { Text("Speak replies aloud") },
            trailingContent = {
                Switch(
                    checked = speakRepliesAloud,
                    onCheckedChange = feelChange {
                        speakRepliesAloud = it
                        prefs.setBoolean(PreferenceKeys.VOICE_AUTO_REPLY, it)
                    },
                )
            },
        )
        ListItem(
            headlineContent = { Text("Sound effects") },
            trailingContent = {
                Switch(
                    checked = soundEffects,
                    onCheckedChange = feelChange {
                        soundEffects = it
                        prefs.setBoolean(app.m1k3.ai.domain.sound.EarconCues.PREF_KEY, it)
                    },
                )
            },
        )
        SectionFooter("Short sounds when you tap, an answer lands, something fails, or the mic opens in voice mode. Never while M1K3 is speaking.")
        ListItem(
            headlineContent = { Text("Haptics") },
            trailingContent = {
                Switch(
                    checked = haptics,
                    onCheckedChange = feelChange {
                        haptics = it
                        prefs.setBoolean(app.m1k3.ai.domain.sound.TouchFeedback.HAPTICS_PREF_KEY, it)
                    },
                    modifier = Modifier.testTag("haptics_switch"),
                )
            },
        )
        SectionFooter("A touch you can feel on every button. Your phone's own touch feedback setting still applies.")
    }
}

// ─────────────────────────────────────────────────────────────
// You
// ─────────────────────────────────────────────────────────────

@Composable
private fun YouSection(prefs: PreferencesStoreInterface) {
    var name by remember { mutableStateOf(prefs.getString(PreferenceKeys.USER_NAME, "") ?: "") }

    Column {
        SectionHeader("You")
        OutlinedTextField(
            value = name,
            onValueChange = {
                name = it
                prefs.setString(PreferenceKeys.USER_NAME, it.trim())
            },
            label = { Text("Your name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        )
    }
}

// The old "Data" section (Export/Import/Clear all data) was three no-ops —
// tapping any row did nothing. Cut rather than wired: a real "clear all
// data" needs to reach across conversations, memories, and documents in
// one irreversible action, which deserves its own confirmation-gated pass,
// not a Settings-polish edit. A dishonest-but-present row is worse than no
// row (doctrine principle 7 — an instrument gets a hidden door, not a fake
// one on the main road).

// ─────────────────────────────────────────────────────────────
// About
// ─────────────────────────────────────────────────────────────

/**
 * M1K3's log file: a switch to keep one, a row to share it and a row to delete
 * it. The words are [LogSettings] (unit-tested); what is written and where is
 * [AppLog].
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-05, Confidence 0.7. Kev: "logs on
 * Android into a file for easy sharing and debugging". Run on an emulator.
 * Prior: Unknown (the rest of this file is unsigned).
 */
@Composable
private fun LogsSection(prefs: PreferencesStoreInterface) {
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var keeping by remember {
        mutableStateOf(prefs.getBoolean(LogSettings.PREF_KEY, LogSettings.defaultOn(AppLog.isDebugBuild(context))))
    }
    var sizeBytes by remember { mutableStateOf(AppLog.sizeBytes()) }
    var busy by remember { mutableStateOf(false) }

    Column {
        SectionHeader("Logs")
        ListItem(
            headlineContent = { Text(LogSettings.KEEP_LABEL) },
            trailingContent = {
                Switch(
                    checked = keeping,
                    onCheckedChange = feelChange { on ->
                        keeping = on
                        prefs.setBoolean(LogSettings.PREF_KEY, on)
                        AppLog.keeping = on
                        // Off means no log on this phone, not a log left behind (security pass, Kev + claude-opus-5.5, 2026-12-05).
                        if (!on) {
                            AppLog.delete(context)
                            sizeBytes = 0L
                        }
                    },
                    modifier = Modifier.testTag("keep_log"),
                )
            },
        )
        SectionFooter(LogSettings.KEEP_FOOTER)
        ListItem(
            headlineContent = { Text(LogSettings.SHARE_LABEL) },
            supportingContent = { Text(LogSettings.SHARE_DETAIL) },
            trailingContent = { Icon(Icons.Default.ChevronRight, contentDescription = null) },
            modifier =
                Modifier.testTag("share_log").clickableFelt(enabled = !busy) {
                    busy = true
                    scope.launch {
                        // The copy is file work and a read of the system log: off the main thread.
                        val file = runCatching { withContext(Dispatchers.IO) { AppLog.writeSharedCopy(context) } }.getOrNull()
                        busy = false
                        if (file != null) runCatching { context.startActivity(AppLog.shareIntent(context, file)) }
                    }
                },
        )
        ListItem(
            headlineContent = { Text(LogSettings.DELETE_LABEL) },
            supportingContent = { Text(if (sizeBytes == 0L) "Nothing saved." else "${(sizeBytes + 1023) / 1024} KB saved on this phone.") },
            modifier =
                Modifier.testTag("delete_log").clickableFelt(enabled = sizeBytes > 0L && !busy, touch = Touch.REMOVE) {
                    // Runs after the lines already queued, so it is gone once they are written.
                    AppLog.delete(context)
                    sizeBytes = 0L
                },
        )
    }
}

@Composable
private fun AboutSection(onNavigateToLicenses: () -> Unit) {
    val context = LocalContext.current
    val version =
        try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0"
        } catch (_: Exception) {
            "1.0"
        }

    Column {
        SectionHeader("About")
        ListItem(
            headlineContent = { Text("Version") },
            trailingContent = { Text(version) },
        )
        ListItem(
            headlineContent = { Text("m1k3.app") },
            trailingContent = { Icon(Icons.Default.ChevronRight, contentDescription = null) },
            modifier =
                Modifier.clickableFelt {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://m1k3.app")))
                },
        )
        ListItem(
            headlineContent = { Text("Licenses") },
            trailingContent = { Icon(Icons.Default.ChevronRight, contentDescription = null) },
            modifier = Modifier.clickable(onClick = feel(onClick = onNavigateToLicenses)),
        )
        SectionFooter("M1K3: an AI with a face that lives on your devices.")
    }
}

/**
 * M1K3's own voice (Daniel, on Kokoro): a download the user asks for, with its
 * size said first. Until it is on the phone, the phone's voice speaks.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.6. This row replaces
 * three voice chips (Daniel, Bella, Emma) that changed nothing: no Kokoro model
 * was ever in the app, so the phone's voice spoke whichever was picked.
 * Prior: Unknown.
 */
@Composable
private fun OwnVoiceRow() {
    val store: app.m1k3.ai.assistant.tts.KokoroVoiceStore = org.koin.compose.koinInject()
    val state by store.state.collectAsState()
    val size = app.m1k3.ai.domain.tts.KokoroVoicePack.sizeLabel
    ListItem(
        modifier = Modifier.testTag("own_voice"),
        headlineContent = { Text("M1K3's voice") },
        supportingContent = {
            when (val now = state) {
                app.m1k3.ai.domain.tts.VoicePackState.NotInstalled ->
                    Text("M1K3 speaks with this phone's voice until its own is downloaded ($size, from Hugging Face).")
                is app.m1k3.ai.domain.tts.VoicePackState.Downloading ->
                    Column {
                        Text("Downloading: ${(now.fraction * 100).toInt()}%")
                        androidx.compose.material3.LinearProgressIndicator(
                            progress = { now.fraction },
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        )
                    }
                app.m1k3.ai.domain.tts.VoicePackState.Installed ->
                    Text("On this phone ($size). It speaks without the network.")
                is app.m1k3.ai.domain.tts.VoicePackState.Failed -> Text(now.message)
            }
        },
        trailingContent = {
            when (state) {
                app.m1k3.ai.domain.tts.VoicePackState.NotInstalled ->
                    androidx.compose.material3.TextButton(onClick = feel(onClick = store::install)) { Text("Download") }
                is app.m1k3.ai.domain.tts.VoicePackState.Downloading ->
                    androidx.compose.material3.TextButton(onClick = feel(onClick = store::cancel)) { Text("Cancel") }
                app.m1k3.ai.domain.tts.VoicePackState.Installed ->
                    androidx.compose.material3.TextButton(onClick = feel(onClick = store::remove)) { Text("Remove") }
                is app.m1k3.ai.domain.tts.VoicePackState.Failed ->
                    androidx.compose.material3.TextButton(onClick = feel(onClick = store::install)) { Text("Try again") }
            }
        },
    )
}
