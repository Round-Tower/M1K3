package app.m1k3.ai.assistant.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TravelExplore
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.m1k3.ai.assistant.applog.AppLog
import app.m1k3.ai.assistant.chat.ModelDownloadState
import app.m1k3.ai.assistant.design.components.DownloadArrival
import app.m1k3.ai.assistant.design.components.M1K3Wordmark
import app.m1k3.ai.assistant.design.components.MarkdownText
import app.m1k3.ai.assistant.design.feedback.clickableFelt
import app.m1k3.ai.assistant.design.feedback.feel
import app.m1k3.ai.assistant.design.feedback.feelChange
import app.m1k3.ai.assistant.design.tokens.LocalReadingMode
import app.m1k3.ai.assistant.design.tokens.MaColors
import app.m1k3.ai.assistant.design.tokens.MaRadius
import app.m1k3.ai.assistant.design.tokens.MaSpacing
import app.m1k3.ai.assistant.passages.NotesSearchStore
import app.m1k3.ai.assistant.platform.PreferencesStoreInterface
import app.m1k3.ai.assistant.tts.KokoroVoiceStore
import app.m1k3.ai.domain.ai.BigEngineChoice
import app.m1k3.ai.domain.ai.LlmModel
import app.m1k3.ai.domain.ai.M1K3Tier
import app.m1k3.ai.domain.ai.ModelDownloadManager
import app.m1k3.ai.domain.ai.PrefsBrainConfigStore
import app.m1k3.ai.domain.ai.SystemBrainResolver
import app.m1k3.ai.domain.ai.ThinkingPolicy
import app.m1k3.ai.domain.applog.LogSettings
import app.m1k3.ai.domain.avatar.FaceChoice
import app.m1k3.ai.domain.chat.AnswerStyle
import app.m1k3.ai.domain.chat.BrainArrival
import app.m1k3.ai.domain.chat.BrainWordmark
import app.m1k3.ai.domain.chat.ReadingMode
import app.m1k3.ai.domain.download.DownloadKind
import app.m1k3.ai.domain.download.NotesSearchOffer
import app.m1k3.ai.domain.download.NotesSearchState
import app.m1k3.ai.domain.home.AssistantOffer
import app.m1k3.ai.domain.platform.DeviceInfoProviderInterface
import app.m1k3.ai.domain.platform.DeviceTier
import app.m1k3.ai.domain.home.HomeNudge
import app.m1k3.ai.domain.platform.PreferenceKeys
import app.m1k3.ai.domain.settings.SettingsCopy
import app.m1k3.ai.domain.settings.SettingsCopy.Section
import app.m1k3.ai.domain.settings.VersionLabel
import app.m1k3.ai.domain.sound.EarconCues
import app.m1k3.ai.domain.sound.Touch
import app.m1k3.ai.domain.sound.TouchFeedback
import app.m1k3.ai.domain.tts.KokoroVoicePack
import app.m1k3.ai.domain.tts.VoicePackState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.compose.koinInject

/**
 * SettingsScreen: the page behind Chat's gear. Pushed from Chat's own top bar (chat is the app; this
 * is a workspace room, not a destination in its own right).
 *
 * The look follows the design doctrine (macos/docs/DESIGN_DOCTRINE.md). The container is the
 * platform's: grouped rounded cards as Android's own Settings draws them, system type, and the
 * system accent (Material You) on the controls. M1K3's layer is the pixel wordmark at the top and
 * the copy. Retro never dresses a control. The words live in [SettingsCopy] (tested against the
 * doctrine's closed vocabulary); FaceChoice, ReadingMode and LogSettings keep their own.
 *
 * No "ML Kit GenAI" / "AICore Model" rows: that engine path (OnDeviceAi/MlKitGenAiEngine) was never
 * wired into the real chat flow — ChatScreenViewModel talks to
 * [app.m1k3.ai.assistant.ai.BaseLlmEngine] directly — and was cut entirely 2026-08.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-06, Confidence 0.75. Kev: "overhauling the Android Settings
 * page to make it more sleek, modern, onbrand, and usable", then "you have creative freedom on it".
 * Grouped cards with a leading icon on every row, the explanations moved from footers into each
 * row, a whole row toggles its switch, Voice split from Sound and touch, the three brains in one card
 * with a check, the wordmark and the positioning line at the top. Every setting, preference key and
 * test tag is unchanged. Prior: Unknown (the file was unsigned; the Face, Reading, Logs and voice
 * rows carry their earlier signatures below).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 (polish pass) — Workspace gains the home row (the
 * door HomeNudge's card also opens); a brain's row says whether it can look and listen, and on a
 * developer's build names the model with the engine that runs it. Confidence 0.75.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 — `rememberDebugBuild` is `rememberDevBuild` (a rename; the
 * brain rows read as before).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 (evening) — Workspace gains the assistant row under the
 * home row: the steps to make M1K3 the phone's assistant, or a tick once it is (AssistantOffer).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 (later) — Big's engine is read through `BrainConfig` (the brain's one saved
 * setting; Kev: "we likely need a Domain config here"). The rows read as before.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    currentModel: LlmModel,
    onSelectBrain: (LlmModel) -> Unit,
    /** A brain's file on its way (accepted here or in the chat), shown arriving at the top of Brain. */
    brainDownload: ModelDownloadState? = null,
    onNavigateToMemories: () -> Unit = {},
    onNavigateToDocuments: () -> Unit = {},
    onNavigateToRecorder: () -> Unit = {},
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
            contentPadding = PaddingValues(bottom = MaSpacing.xxl),
        ) {
            item { IdentityHeader(currentModel) }
            item {
                WorkspaceGroup(
                    onNavigateToMemories = onNavigateToMemories,
                    onNavigateToDocuments = onNavigateToDocuments,
                    onNavigateToRecorder = onNavigateToRecorder,
                    onNavigateToConversations = onNavigateToConversations,
                )
            }
            item {
                BrainGroup(
                    currentModel = currentModel,
                    brainDownload = brainDownload,
                    onSelectBrain = onSelectBrain,
                    deviceInfo = deviceInfo,
                    modelDownloadManager = modelDownloadManager,
                )
            }
            item { FaceGroup(prefs = prefs) }
            item { ReadingGroup(prefs = prefs) }
            item { VoiceGroup(prefs = prefs) }
            item { SoundAndTouchGroup(prefs = prefs) }
            item { GroundingGroup(prefs = prefs) }
            item { YouGroup(prefs = prefs, onNavigateToMemories = onNavigateToMemories) }
            item { LogsGroup(prefs = prefs) }
            item { AboutGroup(onNavigateToLicenses = onNavigateToLicenses) }
        }
    }
}

// ─────────────────────────────────────────────────────────────
// The kit: a group card, a row, a switch row, a choice pill
// ─────────────────────────────────────────────────────────────

/** The width of a row's icon column, so dividers start under the text, as Android's Settings draws them. */
private val IconColumn = 56.dp

/** A titled card of rows, with an optional line under it. */
@Composable
private fun SettingsGroup(
    section: Section?,
    footer: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = MaSpacing.base)) {
        if (section != null) {
            Text(
                text = section.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaColors.TextSecondary,
                modifier = Modifier.padding(start = MaSpacing.xs, top = MaSpacing.lg, bottom = MaSpacing.sm).semantics { heading() },
            )
        }
        Surface(
            shape = RoundedCornerShape(MaRadius.xl),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(content = content)
        }
        if (footer != null) {
            Text(
                text = footer,
                style = MaterialTheme.typography.bodySmall,
                color = MaColors.TextMuted,
                modifier = Modifier.padding(start = MaSpacing.xs, end = MaSpacing.xs, top = MaSpacing.sm),
            )
        }
    }
}

@Composable
private fun RowDivider() {
    HorizontalDivider(modifier = Modifier.padding(start = IconColumn), color = MaColors.BorderSubtle)
}

/** One row: an icon, a title, an optional line under it, and whatever sits at the end. */
@Composable
private fun SettingsRow(
    icon: ImageVector?,
    title: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
    detailContent: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = 56.dp).padding(end = MaSpacing.base, top = MaSpacing.md, bottom = MaSpacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.width(IconColumn), contentAlignment = Alignment.Center) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = MaColors.TextSecondary, modifier = Modifier.size(22.dp))
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge, color = MaColors.TextPrimary)
            if (detail != null) {
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaColors.TextMuted,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            detailContent?.invoke()
        }
        if (trailing != null) {
            Spacer(Modifier.width(MaSpacing.md))
            trailing()
        }
    }
}

/** A row that opens somewhere else. */
@Composable
private fun NavigationRow(
    icon: ImageVector,
    title: String,
    detail: String? = null,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    touch: Touch = Touch.TAP,
    showChevron: Boolean = true,
    onClick: () -> Unit,
) {
    SettingsRow(
        icon = icon,
        title = title,
        detail = detail,
        modifier = modifier.clickableFelt(enabled = enabled, role = Role.Button, touch = touch, onClick = onClick),
        trailing =
            if (showChevron) {
                { Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MaColors.TextMuted) }
            } else {
                null
            },
    )
}

/** A switch whose whole row is the target: tapping the words flips it too. */
@Composable
private fun SwitchRow(
    icon: ImageVector,
    title: String,
    detail: String?,
    checked: Boolean,
    switchTag: String? = null,
    onCheckedChange: (Boolean) -> Unit,
) {
    SettingsRow(
        icon = icon,
        title = title,
        detail = detail,
        // The tag goes on the toggleable row: that merged node is the one holding the on/off state.
        modifier =
            (if (switchTag != null) Modifier.testTag(switchTag) else Modifier)
                .toggleable(value = checked, role = Role.Switch, onValueChange = feelChange(onChange = onCheckedChange)),
        trailing = { Switch(checked = checked, onCheckedChange = null) },
    )
}

/** One choice in a group of pills (Face, Reading): the pick wears the system accent's outline. */
@Composable
private fun ChoicePill(
    label: String,
    selected: Boolean,
    tag: String,
    modifier: Modifier = Modifier,
    onPick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier =
            modifier
                .heightIn(min = 52.dp)
                .testTag(tag)
                .clip(RoundedCornerShape(MaRadius.lg))
                .selectable(selected = selected, role = Role.RadioButton, onClick = feel(Touch.PICK, onPick)),
        shape = RoundedCornerShape(MaRadius.lg),
        color = if (selected) colors.surfaceContainerHighest else colors.surfaceContainerHigh,
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) colors.primary else MaColors.BorderSubtle),
    ) {
        Box(modifier = Modifier.padding(horizontal = MaSpacing.sm, vertical = MaSpacing.md), contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = if (selected) MaColors.TextPrimary else MaColors.TextSecondary,
                textAlign = TextAlign.Center,
            )
        }
    }
}

// ─────────────────────────────────────────────────────────────
// The top: M1K3's own layer
// ─────────────────────────────────────────────────────────────

/** The pixel wordmark with the brain that answers ("BIG M1K3") and the positioning line. */
@Composable
private fun IdentityHeader(currentModel: LlmModel) {
    val shortName =
        M1K3Tier
            .all()
            .find { it.model == currentModel }
            ?.displayName
            ?.removeSuffix(" M1K3")
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = MaSpacing.lg, vertical = MaSpacing.sm)) {
        M1K3Wordmark(
            tag = shortName?.let { BrainWordmark.tag(it, elsewhere = false) },
            size = 24.sp,
            animate = false,
        )
        Text(
            text = SettingsCopy.TAGLINE,
            style = MaterialTheme.typography.bodyMedium,
            color = MaColors.TextSecondary,
            modifier = Modifier.padding(top = MaSpacing.sm),
        )
    }
}

// ─────────────────────────────────────────────────────────────
// Workspace
// ─────────────────────────────────────────────────────────────

@Composable
private fun WorkspaceGroup(
    onNavigateToMemories: () -> Unit,
    onNavigateToDocuments: () -> Unit,
    onNavigateToRecorder: () -> Unit,
    onNavigateToConversations: () -> Unit,
) {
    // Review: Kev + claude-fable-5.2, 2026-12-09 — a Recorder row (Kev: "would love a recorder"). Confidence 0.8.
    SettingsGroup(Section.Workspace) {
        NavigationRow(Icons.Default.Lightbulb, SettingsCopy.MEMORIES, SettingsCopy.MEMORIES_DETAIL, onClick = onNavigateToMemories)
        RowDivider()
        NavigationRow(Icons.Default.Book, SettingsCopy.DOCUMENTS, SettingsCopy.DOCUMENTS_DETAIL, onClick = onNavigateToDocuments)
        RowDivider()
        NavigationRow(Icons.Default.Mic, SettingsCopy.RECORDER, SettingsCopy.RECORDER_DETAIL, onClick = onNavigateToRecorder)
        RowDivider()
        NavigationRow(
            Icons.Default.History,
            SettingsCopy.CONVERSATIONS,
            SettingsCopy.CONVERSATIONS_DETAIL,
            onClick = onNavigateToConversations,
        )
        RowDivider()
        HomeRow()
        AssistantRow()
    }
}

/**
 * M1K3 as the phone's home screen: the door that is always here, whatever the chat's offer was
 * told (HomeNudge). The choice itself is the system's sheet.
 */
@Composable
private fun HomeRow() {
    val nudge = rememberHomeNudge()
    if (nudge.isHome) {
        SettingsRow(
            icon = Icons.Default.Home,
            title = HomeNudge.IS_HOME,
            detail = HomeNudge.IS_HOME_DETAIL,
            trailing = { Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        )
    } else {
        NavigationRow(Icons.Default.Home, HomeNudge.TITLE, HomeNudge.DETAIL, onClick = nudge.accept)
    }
}

/**
 * M1K3 as the phone's assistant: the door that is always here, whatever the chat's offer was told
 * (AssistantOffer). Android has no request sheet for this role, so the row opens the steps.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 (night) — the row opens the steps once M1K3 is the
 * assistant too: that is where the phone's two triggers, and what to do when they are off, are
 * said. Confidence 0.7.
 */
@Composable
private fun AssistantRow() {
    val offer = rememberAssistantOffer(homeOffered = false, answersTheCard = false)
    if (offer.isAssistant == true) {
        SettingsRow(
            icon = Icons.Default.Mic,
            title = AssistantOffer.IS_ASSISTANT,
            detail = AssistantOffer.IS_ASSISTANT_DETAIL,
            // Still a door once M1K3 is the assistant: the sheet says how to call it, and what to
            // switch on when the phone's own triggers are off (Kev's Pixel came that way).
            modifier = Modifier.clickableFelt(role = Role.Button, onClick = offer.showSteps),
            trailing = { Icon(Icons.Default.Check, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
        )
    } else {
        NavigationRow(
            Icons.Default.Mic,
            AssistantOffer.TITLE,
            AssistantOffer.DETAIL,
            onClick = offer.showSteps,
        )
    }
    AssistantStepsSheet(offer)
}

// ─────────────────────────────────────────────────────────────
// Brain
// ─────────────────────────────────────────────────────────────

@Composable
private fun BrainGroup(
    currentModel: LlmModel,
    brainDownload: ModelDownloadState?,
    onSelectBrain: (LlmModel) -> Unit,
    deviceInfo: DeviceInfoProviderInterface,
    modelDownloadManager: ModelDownloadManager,
) {
    val recommended = M1K3Tier.forDevice(DeviceTier.fromRamGB(deviceInfo.getDeviceRamGB()))
    // A Debug build names the model that answers for each tier (Kev, 2026-12-06): what Mini resolved to,
    // and Big's effective engine, read as the chat reads it.
    val devBuild = rememberDevBuild()
    val context = LocalContext.current
    val prefs: PreferencesStoreInterface = koinInject()
    val miniBrain = koinInject<SystemBrainResolver>().current
    val bigEngine =
        remember(devBuild) {
            app.m1k3.ai.domain.ai
                .PrefsBrainConfigStore(prefs)
                .read()
                .effectiveBigEngine(
                    app.m1k3.ai.assistant.di
                        .bigEngineMenu(context),
                )
        }
    val tiers = M1K3Tier.all()
    // What a pick of each tier would fetch on THIS phone (null: it is here). Big's follows the saved
    // engine and the files present, as the chat fetches it: a Big that answers through LiteRT is
    // "Downloaded", and one still to fetch is told the size of the file it will really get.
    // Review: Kev + claude-fable-5.2, 2026-12-11 — was `isModelAvailable(tier.model.id)`, Big's
    // llama.cpp file, so a LiteRT Big read "~2.8 GB download on first use" while it answered.
    // The rule is M1K3Tier.fetchOn's (tested); this row was not looked at on a phone.
    // Read again when a download ends: a new Big's engine is saved as its file lands.
    val savedBigEngineKey = remember(brainDownload == null) { PrefsBrainConfigStore(prefs).savedBigEngineKey() }

    SettingsGroup(Section.Brain, footer = SettingsCopy.BRAIN_FOOTER) {
        // A brain on its way is seen arriving here too: a pick on this screen used to start a
        // download that only the chat showed.
        BrainDownloadArrival(brainDownload)
        Column(modifier = Modifier.selectableGroup()) {
            tiers.forEachIndexed { index, tier ->
                if (index > 0) RowDivider()
                // Read again when a download ends: the row of a brain that has just landed says so.
                val toFetch =
                    remember(brainDownload == null, tier, savedBigEngineKey) {
                        tier.fetchOn(savedBigEngineKey) { modelDownloadManager.isModelAvailable(it.id) }
                    }
                BrainRow(
                    tier = tier,
                    isSelected = tier.model == currentModel,
                    isRecommended = tier == recommended,
                    toFetch = toFetch,
                    debugLine = if (devBuild) tier.answeredBy(miniBrain, bigEngine) else null,
                    onClick = { onSelectBrain(tier.model) },
                )
            }
        }
        // Big can think before it answers; the brains under it cannot (ThinkingPolicy). Off unless
        // switched on, and the cost is said beside it. Kev + claude-opus-5.5, 2026-12-15.
        // Not offered on llama.cpp, where thinking last leaked into answers and has not been run since.
        if (currentModel == LlmModel.Gemma4_E2B && bigEngine != BigEngineChoice.LLAMA_CPP) {
            var thinks by remember { mutableStateOf(prefs.getBoolean(ThinkingPolicy.PREF_KEY, false)) }
            RowDivider()
            SwitchRow(
                icon = Icons.Default.Lightbulb,
                title = SettingsCopy.THINK_FIRST,
                detail = SettingsCopy.THINK_FIRST_DETAIL,
                checked = thinks,
                switchTag = "think_first_switch",
            ) { on ->
                thinks = on
                prefs.setBoolean(ThinkingPolicy.PREF_KEY, on)
            }
            // Voice mode answers fast unless asked to think there too: read every turn, so it takes effect at once.
            // Kev + claude-opus-5.5, 2026-12-17: "voice used to use the fast path for voice".
            if (thinks) {
                var voiceThinks by remember { mutableStateOf(prefs.getBoolean(ThinkingPolicy.VOICE_PREF_KEY, false)) }
                RowDivider()
                SwitchRow(
                    icon = Icons.Default.Lightbulb,
                    title = SettingsCopy.THINK_IN_VOICE,
                    detail = SettingsCopy.THINK_IN_VOICE_DETAIL,
                    checked = voiceThinks,
                    switchTag = "think_in_voice_switch",
                ) { on ->
                    voiceThinks = on
                    prefs.setBoolean(ThinkingPolicy.VOICE_PREF_KEY, on)
                    ThinkingPolicy.voiceThinks = on
                }
            }
        }
    }
}

/** A brain's file arriving: its picture filling, the bar, and how far it has got. Nothing when none is on its way. */
@Composable
private fun BrainDownloadArrival(download: ModelDownloadState?) {
    // The typed line holds still (a line that ticks never finishes typing); the percent ticks beside the bar.
    val (name, line, percent) =
        when (download) {
            is ModelDownloadState.Starting -> Triple(download.modelName, "Starting…", null)
            is ModelDownloadState.InProgress ->
                Triple(download.modelName, "${BrainArrival.sizeLabel(download.totalMB.toInt())}, from Hugging Face", download.progressPercent)
            else -> return
        }
    DownloadArrival(
        kind = DownloadKind.BRAIN,
        title = name.removeSuffix(" M1K3").uppercase(),
        line = line,
        count = percent?.let { "$it%" },
        percent = percent,
        animate = rememberMotionAllowed(),
        modifier = Modifier.fillMaxWidth().padding(top = MaSpacing.md, bottom = MaSpacing.md, end = MaSpacing.base).testTag("brain_arriving"),
    )
    RowDivider()
}

@Composable
private fun BrainRow(
    tier: M1K3Tier,
    isSelected: Boolean,
    isRecommended: Boolean,
    /** The file a pick would fetch on this phone, or null when the brain's file is here. */
    toFetch: LlmModel?,
    debugLine: String?,
    onClick: () -> Unit,
) {
    val accent = MaterialTheme.colorScheme.primary
    SettingsRow(
        icon = brainGlyph(tier),
        title = tier.displayName.removeSuffix(" M1K3"),
        modifier = Modifier.selectable(selected = isSelected, role = Role.RadioButton, onClick = feel(Touch.PICK, onClick)),
        detailContent = {
            Text(tier.tagline, style = MaterialTheme.typography.bodySmall, color = MaColors.TextSecondary)
            val status =
                if (toFetch == null) {
                    SettingsCopy.DOWNLOADED
                } else {
                    "${BrainArrival.sizeLabel(toFetch.downloadMb)} download on first use"
                }
            val line = if (isRecommended) "$status · ${SettingsCopy.RECOMMENDED}" else status
            Text(line, style = MaterialTheme.typography.labelSmall, color = MaColors.TextMuted, modifier = Modifier.padding(top = 2.dp))
            // What only this brain can do, said where the brain is chosen (the eye button needs it).
            if (tier.looksAndListens) {
                Text(SettingsCopy.LOOKS_AND_LISTENS, style = MaterialTheme.typography.labelSmall, color = MaColors.TextMuted)
            }
            if (debugLine != null) {
                Text(debugLine, style = MaterialTheme.typography.labelSmall, color = MaColors.TextMuted)
            }
        },
        trailing = {
            Box(modifier = Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                // The row is selectable, so TalkBack already says "selected"; the check is only for the eye.
                if (isSelected) Icon(Icons.Default.Check, contentDescription = null, tint = accent)
            }
        },
    )
}

/** The Apple app's brain glyphs, as near as Material's set comes: a bolt, a flash, a brain. */
private fun brainGlyph(tier: M1K3Tier): ImageVector =
    when (tier) {
        M1K3Tier.Mini -> Icons.Default.Bolt
        M1K3Tier.Lil -> Icons.Default.FlashOn
        M1K3Tier.Big -> Icons.Default.Psychology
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
 * Review: Kev + claude-opus-5.5, 2026-12-06 — the cards are the overhaul's ChoicePills inside a group
 * card; the pick and the line under it are unchanged. Confidence 0.75.
 */
@Composable
private fun FaceGroup(prefs: PreferencesStoreInterface) {
    var selected by remember {
        mutableStateOf(FaceChoice.fromKey(prefs.getString(FaceChoice.PREF_KEY, null)))
    }

    SettingsGroup(Section.Face, footer = selected.footer) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(MaSpacing.md).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(MaSpacing.sm),
        ) {
            FaceChoice.picker().forEach { choice ->
                ChoicePill(
                    label = choice.displayName,
                    selected = choice == selected,
                    tag = "face_${choice.key}",
                    modifier = Modifier.weight(1f),
                ) {
                    selected = choice
                    prefs.setString(FaceChoice.PREF_KEY, choice.key)
                }
            }
        }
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
 * Review: Kev + claude-opus-5.5, 2026-12-06 — the cards are the overhaul's ChoicePills, and the sample
 * sits inside the same group card under them. Confidence 0.75.
 */
@Composable
private fun ReadingGroup(prefs: PreferencesStoreInterface) {
    var selected by remember {
        mutableStateOf(ReadingMode.fromKey(prefs.getString(ReadingMode.PREF_KEY, null)))
    }
    val colors = MaterialTheme.colorScheme

    SettingsGroup(Section.Reading, footer = selected.detail) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(MaSpacing.md).selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(MaSpacing.sm),
        ) {
            ReadingMode.entries.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(MaSpacing.sm)) {
                    pair.forEach { mode ->
                        ChoicePill(
                            label = mode.displayName,
                            selected = mode == selected,
                            tag = "reading_${mode.key}",
                            modifier = Modifier.weight(1f),
                        ) {
                            selected = mode
                            prefs.setString(ReadingMode.PREF_KEY, mode.key)
                        }
                    }
                }
            }
            Surface(
                modifier = Modifier.fillMaxWidth().testTag("reading_sample"),
                shape = RoundedCornerShape(MaRadius.lg),
                color = colors.surfaceContainerLowest,
            ) {
                androidx.compose.runtime.CompositionLocalProvider(
                    LocalReadingMode provides selected,
                ) {
                    MarkdownText(
                        text = READING_SAMPLE,
                        modifier = Modifier.padding(horizontal = MaSpacing.md, vertical = 10.dp),
                    )
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────
// Voice, and Sound and touch
// ─────────────────────────────────────────────────────────────

@Composable
private fun VoiceGroup(prefs: PreferencesStoreInterface) {
    var speakRepliesAloud by remember {
        mutableStateOf(prefs.getBoolean(PreferenceKeys.VOICE_AUTO_REPLY, false))
    }
    SettingsGroup(Section.Voice) {
        OwnVoiceRow()
        RowDivider()
        SwitchRow(
            icon = Icons.AutoMirrored.Filled.VolumeUp,
            title = SettingsCopy.SPEAK_REPLIES,
            detail = SettingsCopy.SPEAK_REPLIES_DETAIL,
            checked = speakRepliesAloud,
        ) {
            speakRepliesAloud = it
            prefs.setBoolean(PreferenceKeys.VOICE_AUTO_REPLY, it)
        }
    }
}

@Composable
private fun SoundAndTouchGroup(prefs: PreferencesStoreInterface) {
    var soundEffects by remember {
        mutableStateOf(prefs.getBoolean(EarconCues.PREF_KEY, true))
    }
    var haptics by remember {
        mutableStateOf(
            prefs.getBoolean(
                TouchFeedback.HAPTICS_PREF_KEY,
                TouchFeedback.HAPTICS_DEFAULT,
            ),
        )
    }
    SettingsGroup(Section.SoundAndTouch) {
        SwitchRow(
            icon = Icons.Default.MusicNote,
            title = SettingsCopy.SOUND_EFFECTS,
            detail = SettingsCopy.SOUND_EFFECTS_DETAIL,
            checked = soundEffects,
        ) {
            soundEffects = it
            prefs.setBoolean(EarconCues.PREF_KEY, it)
        }
        RowDivider()
        SwitchRow(
            icon = Icons.Default.Vibration,
            title = SettingsCopy.HAPTICS,
            detail = SettingsCopy.HAPTICS_DETAIL,
            checked = haptics,
            switchTag = "haptics_switch",
        ) {
            haptics = it
            prefs.setBoolean(TouchFeedback.HAPTICS_PREF_KEY, it)
        }
    }
}

// ─────────────────────────────────────────────────────────────
// Grounding
// ─────────────────────────────────────────────────────────────

@Composable
private fun GroundingGroup(prefs: PreferencesStoreInterface) {
    var webSearchEnabled by remember {
        mutableStateOf(prefs.getBoolean(PreferenceKeys.WEB_SEARCH_ENABLED, true))
    }
    var ragEnabled by remember {
        mutableStateOf(prefs.getBoolean(PreferenceKeys.RAG_ENABLED, true))
    }
    SettingsGroup(Section.Grounding) {
        SwitchRow(
            icon = Icons.Default.TravelExplore,
            title = SettingsCopy.WEB_SEARCH,
            detail = SettingsCopy.WEB_SEARCH_DETAIL,
            checked = webSearchEnabled,
        ) {
            webSearchEnabled = it
            prefs.setBoolean(PreferenceKeys.WEB_SEARCH_ENABLED, it)
        }
        RowDivider()
        SwitchRow(
            icon = Icons.Default.Description,
            title = SettingsCopy.DOCUMENT_ANSWERS,
            detail = SettingsCopy.DOCUMENT_ANSWERS_DETAIL,
            checked = ragEnabled,
        ) {
            ragEnabled = it
            prefs.setBoolean(PreferenceKeys.RAG_ENABLED, it)
        }
        RowDivider()
        NotesSearchRow()
    }
}

/**
 * The notes model (the file that finds a note by its meaning): where it stands, and the one
 * button that fetches it. The line under the title names the size and the host before the button
 * is touched, as M1K3's voice's row does.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-11. Prior: none (new function; the file's other rows
 * carry their own notes). Confidence 0.6: the words are tested (NotesSearchTest); the row was
 * walked on the m1k3_dev emulator. Kev: "downloads should be handled via the user accepting them,
 * with a nice animation for each required". Until that day this file fetched itself at launch.
 */
@Composable
private fun NotesSearchRow() {
    val store: NotesSearchStore = koinInject()
    val state by store.state.collectAsState()
    SettingsRow(
        icon = Icons.Default.Description,
        title = NotesSearchOffer.ROW_TITLE,
        modifier = Modifier.testTag("notes_search"),
        detailContent = {
            val now = state
            if (now is NotesSearchState.Fetching) {
                DownloadArrival(
                    kind = DownloadKind.NOTES,
                    title = NotesSearchOffer.ARRIVING,
                    line = NotesSearchOffer.arriving(now),
                    count = NotesSearchOffer.count(now),
                    percent = now.percent,
                    animate = rememberMotionAllowed(),
                    modifier = Modifier.padding(top = 6.dp),
                )
            } else {
                Text(
                    NotesSearchOffer.row(now),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaColors.TextMuted,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        },
        trailing = {
            when (val now = state) {
                is NotesSearchState.Absent -> {
                    Row {
                        // A half nobody finishes is dead weight: this is the way to be rid of it
                        // when there is no document, and so no card, to say it on.
                        if (now.percentHere > 0) {
                            androidx.compose.material3.TextButton(onClick = feel(onClick = store::cancel)) { Text("Remove", color = MaColors.TextMuted) }
                        }
                        androidx.compose.material3.TextButton(onClick = feel(onClick = store::accept)) {
                            Text(if (now.percentHere > 0) "Finish" else "Download")
                        }
                    }
                }

                // The line beside it says what this costs: the file is thrown away and fetched again.
                NotesSearchState.Broken -> {
                    androidx.compose.material3.TextButton(onClick = feel(onClick = store::accept)) { Text("Download again") }
                }

                is NotesSearchState.Fetching -> {
                    androidx.compose.material3.TextButton(onClick = feel(onClick = store::cancel)) { Text("Cancel") }
                }

                is NotesSearchState.Failed -> {
                    androidx.compose.material3.TextButton(onClick = feel(onClick = store::accept)) { Text("Try again") }
                }

                // On the phone: nothing to ask for.
                NotesSearchState.Here -> {}
            }
        },
    )
}

// ─────────────────────────────────────────────────────────────
// You
// ─────────────────────────────────────────────────────────────

@Composable
private fun YouGroup(
    prefs: PreferencesStoreInterface,
    onNavigateToMemories: () -> Unit,
) {
    var name by remember { mutableStateOf(prefs.getString(PreferenceKeys.USER_NAME, "") ?: "") }
    // How long answers are, and a way to what M1K3 knows about the person (their memories).
    // Kev + claude-opus-5.5, 2026-12-15 (Kev: "user name, a little about them, and chat output style").
    var style by remember {
        mutableStateOf(
            AnswerStyle
                .fromKey(prefs.getString(AnswerStyle.PREF_KEY, null)),
        )
    }

    SettingsGroup(Section.You, footer = style.footer) {
        OutlinedTextField(
            value = name,
            onValueChange = {
                name = it
                prefs.setString(PreferenceKeys.USER_NAME, it.trim())
            },
            label = { Text(SettingsCopy.NAME_LABEL) },
            supportingText = { Text(SettingsCopy.NAME_FOOTER) },
            singleLine = true,
            shape = RoundedCornerShape(MaRadius.lg),
            modifier = Modifier.fillMaxWidth().padding(MaSpacing.md),
        )
        RowDivider()
        NavigationRow(Icons.Default.Lightbulb, SettingsCopy.ABOUT_YOU, SettingsCopy.ABOUT_YOU_DETAIL, onClick = onNavigateToMemories)
        RowDivider()
        Text(
            text = SettingsCopy.ANSWER_LENGTH,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(start = MaSpacing.md, end = MaSpacing.md, top = MaSpacing.md).semantics { heading() },
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(MaSpacing.md).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(MaSpacing.sm),
        ) {
            AnswerStyle.picker().forEach { choice ->
                ChoicePill(
                    label = choice.displayName,
                    selected = choice == style,
                    tag = "answer_style_${choice.key}",
                    modifier = Modifier.weight(1f),
                ) {
                    style = choice
                    prefs.setString(AnswerStyle.PREF_KEY, choice.key)
                }
            }
        }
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
// Logs
// ─────────────────────────────────────────────────────────────

/**
 * M1K3's log file: a switch to keep one, a row to share it and a row to delete
 * it. The words are [LogSettings] (unit-tested); what is written and where is
 * [AppLog].
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-05, Confidence 0.7. Kev: "logs on
 * Android into a file for easy sharing and debugging". Run on an emulator.
 * Prior: Unknown (the rest of this file is unsigned).
 * Review: Kev + claude-opus-5.5, 2026-12-06 — the overhaul's rows; the switch's footer is now its row's
 * line, and the behaviour (off deletes the log; the copy is made off the main thread) is unchanged.
 * Confidence 0.75.
 */
@Composable
private fun LogsGroup(prefs: PreferencesStoreInterface) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var keeping by remember {
        mutableStateOf(prefs.getBoolean(LogSettings.PREF_KEY, LogSettings.defaultOn(AppLog.isDebugBuild(context))))
    }
    var sizeBytes by remember { mutableStateOf(AppLog.sizeBytes()) }
    var busy by remember { mutableStateOf(false) }

    SettingsGroup(Section.Logs) {
        SwitchRow(
            icon = Icons.AutoMirrored.Filled.Article,
            title = LogSettings.KEEP_LABEL,
            detail = LogSettings.KEEP_FOOTER,
            checked = keeping,
            switchTag = "keep_log",
        ) { on ->
            keeping = on
            prefs.setBoolean(LogSettings.PREF_KEY, on)
            AppLog.keeping = on
            // Off means no log on this phone, not a log left behind (security pass, Kev + claude-opus-5.5, 2026-12-05).
            if (!on) {
                AppLog.delete(context)
                sizeBytes = 0L
            }
        }
        RowDivider()
        NavigationRow(
            icon = Icons.Default.Share,
            title = LogSettings.SHARE_LABEL,
            detail = LogSettings.SHARE_DETAIL,
            modifier = Modifier.testTag("share_log"),
            enabled = !busy,
        ) {
            busy = true
            scope.launch {
                // The copy is file work and a read of the system log: off the main thread.
                val file = runCatching { withContext(Dispatchers.IO) { AppLog.writeSharedCopy(context) } }.getOrNull()
                busy = false
                if (file != null) {
                    try {
                        context.startActivity(AppLog.shareIntent(context, file))
                    } catch (_: Exception) {
                        // No app to share to: nothing to do.
                    }
                }
            }
        }
        RowDivider()
        NavigationRow(
            icon = Icons.Default.DeleteOutline,
            title = LogSettings.DELETE_LABEL,
            detail = if (sizeBytes == 0L) "Nothing saved." else "${(sizeBytes + 1023) / 1024} KB saved on this phone.",
            modifier = Modifier.testTag("delete_log"),
            enabled = sizeBytes > 0L && !busy,
            touch = Touch.REMOVE,
            showChevron = false,
        ) {
            // Runs after the lines already queued, so it is gone once they are written.
            AppLog.delete(context)
            sizeBytes = 0L
        }
    }
}

// ─────────────────────────────────────────────────────────────
// About
// ─────────────────────────────────────────────────────────────

@Composable
private fun AboutGroup(onNavigateToLicenses: () -> Unit) {
    val context = LocalContext.current
    // The build number too ("1.2.1 (7)"): a build that came from the Play Store is told from the last.
    val version =
        try {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            VersionLabel.of(
                info.versionName,
                androidx.core.content.pm.PackageInfoCompat
                    .getLongVersionCode(info),
            )
        } catch (_: Exception) {
            "?"
        }

    SettingsGroup(Section.About) {
        SettingsRow(
            icon = Icons.Default.Info,
            title = SettingsCopy.VERSION,
            trailing = { Text(version, style = MaterialTheme.typography.bodyMedium, color = MaColors.TextMuted) },
        )
        RowDivider()
        NavigationRow(Icons.Default.Language, SettingsCopy.WEBSITE) {
            // A phone with no browser has nothing to open it: do nothing rather than crash.
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://m1k3.app")))
            } catch (_: android.content.ActivityNotFoundException) {
            }
        }
        RowDivider()
        NavigationRow(Icons.Default.Gavel, SettingsCopy.LICENSES, onClick = onNavigateToLicenses)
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
 * Review: Kev + claude-opus-5.5, 2026-12-06 — drawn as an overhaul row (an icon, the line under it, the
 * button at the end); the states and actions are unchanged. Confidence 0.7.
 */
@Composable
private fun OwnVoiceRow() {
    val store: KokoroVoiceStore = koinInject()
    val state by store.state.collectAsState()
    val size = KokoroVoicePack.sizeLabel
    SettingsRow(
        icon = Icons.Default.RecordVoiceOver,
        title = "M1K3's voice",
        modifier = Modifier.testTag("own_voice"),
        detailContent = {
            val line =
                when (val now = state) {
                    VoicePackState.NotInstalled -> {
                        "M1K3 speaks with this phone's voice until its own is downloaded ($size, from Hugging Face)."
                    }

                    is VoicePackState.Downloading -> {
                        "Downloading: ${(now.fraction * 100).toInt()}%"
                    }

                    VoicePackState.Installed -> {
                        "On this phone ($size). It speaks without the network."
                    }

                    is VoicePackState.Failed -> {
                        now.message
                    }
                }
            val arriving = state as? VoicePackState.Downloading
            if (arriving == null) {
                Text(line, style = MaterialTheme.typography.bodySmall, color = MaColors.TextMuted, modifier = Modifier.padding(top = 2.dp))
            } else {
                // The voice's own picture, filling (Kev, 2026-12-11: an animation for each download).
                val percent = (arriving.fraction * 100).toInt()
                DownloadArrival(
                    kind = DownloadKind.VOICE,
                    title = "M1K3'S VOICE",
                    line = "$size, from Hugging Face",
                    count = "$percent%",
                    percent = percent,
                    animate = rememberMotionAllowed(),
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        },
        trailing = {
            when (state) {
                VoicePackState.NotInstalled -> {
                    androidx.compose.material3.TextButton(onClick = feel(onClick = store::install)) { Text("Download") }
                }

                is VoicePackState.Downloading -> {
                    androidx.compose.material3.TextButton(onClick = feel(onClick = store::cancel)) { Text("Cancel") }
                }

                VoicePackState.Installed -> {
                    androidx.compose.material3.TextButton(onClick = feel(onClick = store::remove)) { Text("Remove") }
                }

                is VoicePackState.Failed -> {
                    androidx.compose.material3.TextButton(onClick = feel(onClick = store::install)) { Text("Try again") }
                }
            }
        },
    )
}
