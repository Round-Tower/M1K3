package app.m1k3.ai.assistant.home

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.m1k3.ai.assistant.avatar.AvatarState
import app.m1k3.ai.assistant.avatar.PixelFaceAvatar
import app.m1k3.ai.assistant.design.components.pixelStyle
import app.m1k3.ai.assistant.design.feedback.LocalTouchFeedback
import app.m1k3.ai.assistant.design.feedback.clickableFelt
import app.m1k3.ai.assistant.design.feedback.feel
import app.m1k3.ai.assistant.design.theme.MaTheme
import app.m1k3.ai.assistant.design.theme.rememberSystemAccent
import app.m1k3.ai.assistant.design.tokens.MaColors
import app.m1k3.ai.domain.home.AppEntry
import app.m1k3.ai.domain.home.HomeAction
import app.m1k3.ai.domain.home.HomeAsk
import app.m1k3.ai.domain.home.HomeQueryRouter
import app.m1k3.ai.domain.launch.LaunchShortcut
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Date

/*
 * M1K3 Home: the face, a pulse, four pinned apps and one field. Typing lists apps
 * and an Ask row; Enter takes the top row. Swipe up for every app.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-06
 * Prior: none (new file).
 * Context: Kev, 2026-12-06: "Launcher support - with a minimalist UI, app selector, chat, activity
 * summary, overall device and user intelligence". He picked the one-field layout. This process has
 * no Koin (M1K3Application skips it for :home), so nothing here may koinInject.
 * Confidence: 0.7 (the feel is a Pixel check).
 */

/** Everything [HomeContent] draws. Built by [HomeScreen]; previews build it by hand. */
data class HomeUi(
    val time: String,
    val date: String,
    val pulse: List<String> = emptyList(),
    val query: String = "",
    val rows: List<HomeRow> = emptyList(),
    val pins: List<HomeTile> = emptyList(),
    val all: List<HomeTile> = emptyList(),
    val drawerOpen: Boolean = false,
    val faceAwake: Boolean = false,
    val sheet: HomeSheet? = null,
    /** The face's seasonal look today (the Mac's dates), or null. */
    val look: app.m1k3.ai.domain.avatar.SeasonalLook? = null,
)

/** A panel over the home: the device's vitals, or the senses' switches. */
sealed interface HomeSheet {
    data class Device(
        val vitals: List<Pair<String, String>>,
        val knows: List<String>,
    ) : HomeSheet

    data class Senses(
        val rows: List<SenseRow>,
    ) : HomeSheet
}

/** One sense in the Senses panel. */
data class SenseRow(
    val sense: app.m1k3.ai.domain.home.Sense,
    val title: String,
    val detail: String,
    val state: app.m1k3.ai.domain.home.SenseState,
)

/** An app as the home draws it. */
data class HomeTile(
    val entry: AppEntry,
    val pinned: Boolean = false,
    val icon: androidx.compose.ui.graphics.ImageBitmap? = null,
)

/** A row under the field: an app to open, or the ask. The first row is what Enter does. */
sealed interface HomeRow {
    data class App(
        val tile: HomeTile,
    ) : HomeRow

    data class Ask(
        val text: String,
    ) : HomeRow
}

/** What the person did on the home screen. */
interface HomeCallbacks {
    fun onQuery(text: String) {}

    fun onSubmit() {}

    fun onOpen(entry: AppEntry) {}

    fun onAsk(text: String) {}

    fun onTalk() {}

    fun onTogglePin(entry: AppEntry) {}

    fun onAppInfo(entry: AppEntry) {}

    fun onUninstall(entry: AppEntry) {}

    fun onChangeHome() {}

    fun onDrawer(open: Boolean) {}

    fun onFaceTouched() {}

    fun onSheet(sheet: HomeSheetKind?) {}

    fun onSense(
        sense: app.m1k3.ai.domain.home.Sense,
        on: Boolean,
    ) {}

    fun onGrant(sense: app.m1k3.ai.domain.home.Sense) {}
}

/** Which panel to open (the home fills it in). */
enum class HomeSheetKind { DEVICE, SENSES }

private val FieldShape = RoundedCornerShape(22.dp)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeContent(
    ui: HomeUi,
    on: HomeCallbacks,
    modifier: Modifier = Modifier,
) {
    var menuFor by remember { mutableStateOf<AppEntry?>(null) }

    Box(
        modifier
            .fillMaxSize()
            .background(MaColors.Black)
            .systemBarsPadding()
            .imePadding()
            .pointerInput(Unit) {
                var travelled = 0f
                detectVerticalDragGestures(
                    onDragStart = { travelled = 0f },
                    onVerticalDrag = { _, dy -> travelled += dy },
                    onDragEnd = { if (travelled < -80f) on.onDrawer(true) },
                )
            },
    ) {
        Column(Modifier.fillMaxSize().padding(horizontal = 24.dp)) {
            Spacer(Modifier.height(40.dp))
            Text(ui.time, style = pixelStyle(56.sp), modifier = Modifier.semantics { contentDescription = "Time ${ui.time}" })
            Text(
                ui.date,
                style = TextStyle(color = MaColors.TextSecondary, fontSize = 15.sp),
                modifier = Modifier.clickableFelt(onClickLabel = "Show the phone's state") { on.onSheet(HomeSheetKind.DEVICE) },
            )
            Spacer(Modifier.height(28.dp))
            Box(Modifier.size(96.dp).clickableFelt(onClickLabel = "Wake M1K3") { on.onFaceTouched() }) {
                PixelFaceAvatar(state = AvatarState(), animate = ui.faceAwake, modifier = Modifier.fillMaxSize())
                ui.look?.let { SeasonalHat(it, Modifier.fillMaxSize()) }
            }
            Spacer(Modifier.height(20.dp))
            Column(
                Modifier.combinedClickable(
                    onClickLabel = "Show the phone's state",
                    onLongClickLabel = "Choose what M1K3 Home senses",
                    onLongClick = { on.onSheet(HomeSheetKind.SENSES) },
                    onClick = { on.onSheet(HomeSheetKind.DEVICE) },
                ),
            ) {
                ui.pulse.take(2).forEach { line ->
                    Text(line, style = TextStyle(color = MaColors.Ink, fontSize = 17.sp, lineHeight = 24.sp))
                }
            }
            Spacer(Modifier.weight(1f))

            if (ui.query.isBlank()) {
                PinnedRow(ui.pins, on, onLongPress = { menuFor = it })
            } else {
                SuggestionRows(ui.rows, on, onLongPress = { menuFor = it })
            }
            Spacer(Modifier.height(16.dp))
            Field(ui.query, on)
            Text(
                "︿ all apps",
                style = TextStyle(color = MaColors.TextMuted, fontSize = 13.sp),
                modifier =
                    Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(vertical = 10.dp)
                        .clickableFelt(onClickLabel = "Show all apps") { on.onDrawer(true) },
            )
        }

        AnimatedVisibility(
            visible = ui.drawerOpen,
            enter = slideInVertically { it / 3 } + fadeIn(),
            exit = slideOutVertically { it / 3 } + fadeOut(),
        ) {
            Drawer(ui.all, on, onLongPress = { menuFor = it })
        }

        AnimatedVisibility(visible = ui.sheet != null, enter = fadeIn(), exit = fadeOut()) {
            ui.sheet?.let { Sheet(it, on) }
        }

        AppMenu(menuFor, ui, on, onDismiss = { menuFor = null })
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PinnedRow(
    pins: List<HomeTile>,
    on: HomeCallbacks,
    onLongPress: (AppEntry) -> Unit,
) {
    if (pins.isEmpty()) {
        Text(
            "Long-press an app in the list to pin it here.",
            style = TextStyle(color = MaColors.TextMuted, fontSize = 13.sp),
        )
        return
    }
    val touch = LocalTouchFeedback.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        pins.forEach { tile ->
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier =
                    Modifier
                        .width(72.dp)
                        .combinedClickable(
                            onClickLabel = "Open ${tile.entry.label}",
                            onLongClick = { onLongPress(tile.entry) },
                            onClick = {
                                touch(app.m1k3.ai.domain.sound.Touch.TAP)
                                on.onOpen(tile.entry)
                            },
                        ),
            ) {
                AppIcon(tile, 44)
                Spacer(Modifier.height(6.dp))
                Text(
                    tile.entry.label,
                    style = TextStyle(color = MaColors.TextSecondary, fontSize = 12.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SuggestionRows(
    rows: List<HomeRow>,
    on: HomeCallbacks,
    onLongPress: (AppEntry) -> Unit,
) {
    val touch = LocalTouchFeedback.current
    Column {
        rows.forEachIndexed { index, row ->
            // The first row is what Enter does: it alone is lit.
            val lead = index == 0
            val rowModifier =
                Modifier
                    .fillMaxWidth()
                    .background(if (lead) MaColors.Ink.copy(alpha = 0.08f) else Color.Transparent, RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            when (row) {
                is HomeRow.App -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier =
                            Modifier
                                .combinedClickable(
                                    onClickLabel = "Open ${row.tile.entry.label}",
                                    onLongClick = { onLongPress(row.tile.entry) },
                                    onClick = {
                                        touch(app.m1k3.ai.domain.sound.Touch.TAP)
                                        on.onOpen(row.tile.entry)
                                    },
                                ).then(rowModifier),
                    ) {
                        AppIcon(row.tile, 28)
                        Spacer(Modifier.width(14.dp))
                        Text(row.tile.entry.label, style = TextStyle(color = MaColors.Ink, fontSize = 17.sp))
                    }
                }

                is HomeRow.Ask -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickableFelt(onClickLabel = "Ask M1K3") { on.onAsk(row.text) }.then(rowModifier),
                    ) {
                        Text("M1K3", style = pixelStyle(13.sp, color = MaColors.TextSecondary))
                        Spacer(Modifier.width(14.dp))
                        Text(
                            "Ask “${row.text}”",
                            style = TextStyle(color = MaColors.Ink, fontSize = 17.sp),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Field(
    query: String,
    on: HomeCallbacks,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier
                .fillMaxWidth()
                .background(MaColors.Ink.copy(alpha = 0.09f), FieldShape)
                .padding(start = 18.dp, end = 4.dp),
    ) {
        Box(Modifier.weight(1f).padding(vertical = 14.dp)) {
            if (query.isEmpty()) {
                Text("Find an app or ask…", style = TextStyle(color = MaColors.TextMuted, fontSize = 17.sp))
            }
            BasicTextField(
                value = query,
                onValueChange = on::onQuery,
                singleLine = true,
                textStyle = TextStyle(color = MaColors.Ink, fontSize = 17.sp),
                cursorBrush = SolidColor(MaColors.Ink),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { on.onSubmit() }),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Find an app or ask M1K3" },
            )
        }
        IconButton(onClick = feel { on.onTalk() }) {
            Icon(Icons.Filled.Mic, contentDescription = "Talk to M1K3", tint = MaColors.TextSecondary)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Drawer(
    all: List<HomeTile>,
    on: HomeCallbacks,
    onLongPress: (AppEntry) -> Unit,
) {
    val touch = LocalTouchFeedback.current
    Column(Modifier.fillMaxSize().background(MaColors.Black).padding(horizontal = 24.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp)) {
            Text("Apps", style = pixelStyle(20.sp), modifier = Modifier.weight(1f))
            Text(
                "Close",
                style = TextStyle(color = MaColors.TextSecondary, fontSize = 15.sp),
                modifier = Modifier.clickableFelt(onClickLabel = "Close the app list") { on.onDrawer(false) }.padding(8.dp),
            )
        }
        LazyColumn(Modifier.fillMaxSize()) {
            val byKey = all.associateBy { it.entry.key }
            app.m1k3.ai.domain.home.AppSections.group(all.map { it.entry }).forEach { (letter, entries) ->
                item(key = "letter-$letter") {
                    Text(
                        letter.toString(),
                        style = pixelStyle(13.sp, color = MaColors.TextMuted),
                        modifier = Modifier.padding(top = 14.dp, bottom = 4.dp),
                    )
                }
                entries.mapNotNull { byKey[it.key] }.forEach { tile ->
                    item(key = tile.entry.key) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .combinedClickable(
                                        onClickLabel = "Open ${tile.entry.label}",
                                        onLongClick = { onLongPress(tile.entry) },
                                        onClick = {
                                            touch(app.m1k3.ai.domain.sound.Touch.TAP)
                                            on.onOpen(tile.entry)
                                        },
                                    ).padding(vertical = 10.dp),
                        ) {
                            AppIcon(tile, 32)
                            Spacer(Modifier.width(16.dp))
                            Text(tile.entry.label, style = TextStyle(color = MaColors.Ink, fontSize = 17.sp), modifier = Modifier.weight(1f))
                            if (tile.pinned) Text("pinned", style = TextStyle(color = MaColors.TextMuted, fontSize = 12.sp))
                        }
                    }
                }
            }
            item(key = "senses") {
                Text(
                    "Senses",
                    style = TextStyle(color = MaColors.TextMuted, fontSize = 13.sp),
                    modifier = Modifier.padding(top = 28.dp).clickableFelt(onClickLabel = "Choose what M1K3 Home senses") { on.onSheet(HomeSheetKind.SENSES) },
                )
            }
            item(key = "change-home") {
                Text(
                    "Change home app",
                    style = TextStyle(color = MaColors.TextMuted, fontSize = 13.sp),
                    modifier = Modifier.padding(vertical = 28.dp).clickableFelt(onClickLabel = "Change home app") { on.onChangeHome() },
                )
            }
        }
    }
}

@Composable
private fun AppMenu(
    entry: AppEntry?,
    ui: HomeUi,
    on: HomeCallbacks,
    onDismiss: () -> Unit,
) {
    if (entry == null) return
    val pinned = ui.pins.any { it.entry.key == entry.key }
    val full = ui.pins.size >= HomePrefs.MAX_PINS
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        DropdownMenu(expanded = true, onDismissRequest = onDismiss) {
            Text(entry.label, style = pixelStyle(14.sp), modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            if (pinned || !full) {
                DropdownMenuItem(
                    text = { Text(if (pinned) "Unpin" else "Pin to home") },
                    onClick =
                        feel {
                            on.onTogglePin(entry)
                            onDismiss()
                        },
                )
            }
            DropdownMenuItem(
                text = { Text("App info") },
                onClick =
                    feel {
                        on.onAppInfo(entry)
                        onDismiss()
                    },
            )
            DropdownMenuItem(
                text = { Text("Uninstall") },
                onClick =
                    feel {
                        on.onUninstall(entry)
                        onDismiss()
                    },
            )
        }
    }
}

@Composable
private fun Sheet(
    sheet: HomeSheet,
    on: HomeCallbacks,
) {
    Column(
        Modifier
            .fillMaxSize()
            .background(MaColors.Black)
            .padding(horizontal = 24.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp)) {
            Text(if (sheet is HomeSheet.Device) "This phone" else "Senses", style = pixelStyle(20.sp), modifier = Modifier.weight(1f))
            Text(
                "Close",
                style = TextStyle(color = MaColors.TextSecondary, fontSize = 15.sp),
                modifier = Modifier.clickableFelt(onClickLabel = "Close") { on.onSheet(null) }.padding(8.dp),
            )
        }
        when (sheet) {
            is HomeSheet.Device -> {
                sheet.vitals.forEach { (name, value) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        Text(name, style = TextStyle(color = MaColors.TextSecondary, fontSize = 16.sp), modifier = Modifier.weight(1f))
                        Text(value, style = TextStyle(color = MaColors.Ink, fontSize = 16.sp))
                    }
                }
                Spacer(Modifier.height(28.dp))
                Text("What M1K3 knows", style = pixelStyle(14.sp, color = MaColors.TextSecondary))
                Spacer(Modifier.height(8.dp))
                sheet.knows.forEach { line ->
                    Text(line, style = TextStyle(color = MaColors.Ink, fontSize = 16.sp, lineHeight = 23.sp), modifier = Modifier.padding(vertical = 4.dp))
                }
                Spacer(Modifier.height(28.dp))
                Text(
                    "Senses…",
                    style = TextStyle(color = MaColors.TextSecondary, fontSize = 15.sp),
                    modifier = Modifier.clickableFelt(onClickLabel = "Choose what M1K3 Home senses") { on.onSheet(HomeSheetKind.SENSES) },
                )
            }

            is HomeSheet.Senses -> {
                Text(
                    "Each is off until you switch it on. M1K3 shows a summary here and gives it to an answer only when " +
                        "you ask from home. Nothing is saved to memory or sent anywhere.",
                    style = TextStyle(color = MaColors.TextSecondary, fontSize = 14.sp, lineHeight = 20.sp),
                )
                Spacer(Modifier.height(16.dp))
                sheet.rows.forEach { row ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(row.title, style = TextStyle(color = MaColors.Ink, fontSize = 17.sp))
                            Text(row.detail, style = TextStyle(color = MaColors.TextMuted, fontSize = 13.sp, lineHeight = 18.sp))
                            if (row.state == app.m1k3.ai.domain.home.SenseState.NEEDS_GRANT) {
                                Text(
                                    "Needs your OK in Settings",
                                    style = TextStyle(color = MaColors.Ink, fontSize = 13.sp),
                                    modifier = Modifier.padding(top = 4.dp).clickableFelt(onClickLabel = "Grant ${row.title}") { on.onGrant(row.sense) },
                                )
                            }
                        }
                        androidx.compose.material3.Switch(
                            checked = row.state != app.m1k3.ai.domain.home.SenseState.OFF,
                            onCheckedChange = app.m1k3.ai.assistant.design.feedback.feelChange { checked: Boolean -> on.onSense(row.sense, checked) },
                            modifier = Modifier.semantics { contentDescription = row.title },
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    "Switching one off stops M1K3 reading it. The system's own permission stays until you remove it in Settings.",
                    style = TextStyle(color = MaColors.TextMuted, fontSize = 12.sp, lineHeight = 17.sp),
                )
            }
        }
    }
}

/** The look's hat on the face's own grid: its bottom row sits just above the eyes (row 3). */
@Composable
private fun SeasonalHat(
    look: app.m1k3.ai.domain.avatar.SeasonalLook,
    modifier: Modifier,
) {
    androidx.compose.foundation.Canvas(modifier) {
        val faceGrid = app.m1k3.ai.domain.avatar.PixelFace
        val cell = minOf(size.width / faceGrid.COLS, size.height / faceGrid.ROWS)
        val originX = (size.width - cell * faceGrid.COLS) / 2f
        val originY = (size.height - cell * faceGrid.ROWS) / 2f
        val block = faceGrid.block(cell)
        val firstRow = faceGrid.leftEye.row - app.m1k3.ai.domain.avatar.SeasonalLook.HAT_ROWS
        for (c in look.hat) {
            val cx = originX + c.col * cell + cell / 2f
            val cy = originY + (firstRow + c.row) * cell + cell / 2f
            drawRoundRect(
                color = if (c.trim) MaColors.Ink else ChristmasRed,
                topLeft = androidx.compose.ui.geometry.Offset(cx - block.side / 2f, cy - block.side / 2f),
                size = androidx.compose.ui.geometry.Size(block.side, block.side),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(block.corner, block.corner),
            )
        }
    }
}

/** The Mac's Christmas red (PhosphorTreatment.christmasCalm: 1.0, 0.361, 0.40). */
private val ChristmasRed = Color(red = 1.0f, green = 0.361f, blue = 0.40f)

@Composable
private fun AppIcon(
    tile: HomeTile,
    sizeDp: Int,
) {
    val icon = tile.icon
    if (icon != null) {
        Image(icon, contentDescription = null, modifier = Modifier.size(sizeDp.dp))
    } else {
        // No icon yet (or none at all): the label's first letter, in the pixel face's ink.
        Box(
            Modifier.size(sizeDp.dp).background(MaColors.Ink.copy(alpha = 0.10f), RoundedCornerShape(sizeDp.dp / 4)),
            contentAlignment = Alignment.Center,
        ) {
            Text(tile.entry.label.take(1), style = pixelStyle((sizeDp / 2).sp))
        }
    }
}

// ===== Wiring (the Android side of the home) =====

/**
 * The home screen with its real sources: the launcher apps, the home's own prefs,
 * the clock. [homePressed] ticks when Home is pressed while the home is in front
 * (HomeActivity.onNewIntent) and [resumed] each time the home comes back.
 */
@Composable
fun HomeScreen(
    catalog: AppCatalog,
    prefs: HomePrefs,
    homePressed: Int,
    resumed: Int,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val apps by catalog.apps.collectAsState()
    var query by remember { mutableStateOf("") }
    var drawerOpen by remember { mutableStateOf(false) }
    var pinKeys by remember { mutableStateOf(prefs.pins()) }
    var faceAwake by remember { mutableStateOf(true) }
    var wakeTick by remember { mutableStateOf(0) }
    var sheetKind by remember { mutableStateOf<HomeSheetKind?>(null) }
    var senseTick by remember { mutableStateOf(0) }
    val senses = remember { HomeSenses(context, prefs) }
    val focus = LocalFocusManager.current
    // No Koin here, so no earcon player: a tap is a haptic tick. One lambda per view, so the
    // static local does not invalidate the whole home on every recomposition.
    val tick: (app.m1k3.ai.domain.sound.Touch) -> Unit =
        remember(view) { { _ -> view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY) } }
    val askCalendar =
        androidx.activity.compose.rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
        ) { senseTick++ }

    // Home pressed on home: everything folds back to the plain home.
    LaunchedEffect(homePressed) {
        query = ""
        drawerOpen = false
        sheetKind = null
        focus.clearFocus()
    }
    // The face moves for a moment when the home comes back or is touched, then holds still.
    LaunchedEffect(resumed, wakeTick) {
        faceAwake = true
        delay(FACE_AWAKE_MS)
        faceAwake = false
    }
    BackHandler(enabled = sheetKind != null || drawerOpen || query.isNotEmpty()) {
        when {
            sheetKind != null -> sheetKind = null
            drawerOpen -> drawerOpen = false
            else -> query = ""
        }
    }

    val now by produceState(System.currentTimeMillis(), resumed) {
        while (true) {
            value = System.currentTimeMillis()
            delay(60_000L - value % 60_000L)
        }
    }
    val byKey = remember(apps) { apps.associateBy { it.entry.key } }
    val iconPx = with(LocalDensity.current) { 44.dp.roundToPx() }
    val tint = MaColors.Ink.toArgb()
    val icons by produceState(emptyMap<String, androidx.compose.ui.graphics.ImageBitmap>(), apps) {
        value = withContext(Dispatchers.IO) { apps.mapNotNull { a -> catalog.icon(a, iconPx, tint)?.let { a.entry.key to it } }.toMap() }
    }

    // The pulse: vitals and the senses that are on, read off the main thread on each
    // return, each minute and each switch. Templates only (DayPulse), no model.
    val reading by produceState<HomeReading?>(null, now, resumed, senseTick, apps) {
        value =
            withContext(Dispatchers.IO) {
                HomeReading(
                    vitals = DeviceVitalsReader.read(context),
                    nextEvent = senses.nextEvent(),
                    waiting = senses.waiting(),
                    usage = senses.usageToday(),
                    states = app.m1k3.ai.domain.home.Sense.entries.associateWith { senses.state(it) },
                )
            }
    }
    val waitingCounts by HomeNotificationListener.counts.collectAsState()
    LaunchedEffect(waitingCounts) { senseTick++ }

    // Ties in the list go to what you open from home, then to what you use (the usage sense, when on).
    val weight: (AppEntry) -> Long = { entry ->
        val pkg = entry.key.substringBefore('/')
        prefs.launches(entry.key) * 10 + (reading?.minutesByPackage?.get(pkg) ?: 0L)
    }

    fun tile(app: LaunchableApp) = HomeTile(app.entry, pinned = app.entry.key in pinKeys, icon = icons[app.entry.key])

    val callbacks =
        remember(apps, pinKeys) {
            object : HomeCallbacks {
                override fun onQuery(text: String) {
                    query = text
                }

                override fun onSubmit() {
                    when (val action = HomeQueryRouter.submit(query, apps.map { it.entry }, weight)) {
                        is HomeAction.Open -> onOpen(action.app)
                        is HomeAction.Ask -> onAsk(action.text)
                        null -> Unit
                    }
                }

                override fun onOpen(entry: AppEntry) {
                    val app = byKey[entry.key] ?: return
                    prefs.recordLaunch(entry.key)
                    runCatching { catalog.launch(app) }
                    query = ""
                    drawerOpen = false
                }

                override fun onAsk(text: String) {
                    askM1K3(context, text, facts = reading?.facts())
                    query = ""
                }

                override fun onTalk() {
                    runCatching {
                        context.startActivity(
                            Intent(LaunchShortcut.TALK.action)
                                .setClassName(context.packageName, LaunchShortcut.TALK_ENTRY)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }
                }

                override fun onTogglePin(entry: AppEntry) {
                    pinKeys = prefs.togglePin(entry.key)
                }

                override fun onAppInfo(entry: AppEntry) {
                    byKey[entry.key]?.let { runCatching { catalog.openAppInfo(it) } }
                }

                override fun onUninstall(entry: AppEntry) {
                    val pkg = byKey[entry.key]?.component?.packageName ?: return
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_DELETE, Uri.parse("package:$pkg")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }
                }

                override fun onChangeHome() {
                    runCatching { context.startActivity(Intent(Settings.ACTION_HOME_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }

                override fun onDrawer(open: Boolean) {
                    drawerOpen = open
                    if (open) focus.clearFocus()
                }

                override fun onFaceTouched() {
                    wakeTick++
                }

                override fun onSheet(sheet: HomeSheetKind?) {
                    sheetKind = sheet
                    if (sheet != null) focus.clearFocus()
                }

                override fun onSense(
                    sense: app.m1k3.ai.domain.home.Sense,
                    on: Boolean,
                ) {
                    prefs.setSense(sense, on)
                    if (sense == app.m1k3.ai.domain.home.Sense.NOTIFICATIONS) HomeNotificationListener.refresh()
                    // The switch first, then the system's grant (SenseConsent).
                    if (on && !senses.granted(sense)) onGrant(sense)
                    senseTick++
                }

                override fun onGrant(sense: app.m1k3.ai.domain.home.Sense) {
                    val intent = senses.grantIntent(sense)
                    if (intent == null) {
                        askCalendar.launch(android.Manifest.permission.READ_CALENDAR)
                    } else {
                        runCatching { context.startActivity(intent) }
                    }
                }
            }
        }

    val rows =
        HomeQueryRouter.suggestions(query, apps.map { it.entry }, weight).mapNotNull { action ->
            when (action) {
                is HomeAction.Open -> byKey[action.app.key]?.let { HomeRow.App(tile(it)) }
                is HomeAction.Ask -> HomeRow.Ask(action.text)
            }
        }

    CompositionLocalProvider(
        LocalTouchFeedback provides tick,
    ) {
        MaTheme(accent = rememberSystemAccent()) {
            HomeContent(
                ui =
                    HomeUi(
                        // The phone's own 12/24-hour setting, and a date in its language's order.
                        time = android.text.format.DateFormat.getTimeFormat(context).format(Date(now)),
                        date =
                            android.text.format.DateFormat
                                .format(android.text.format.DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(), "EEEEdMMMM"), now)
                                .toString(),
                        query = query,
                        rows = rows,
                        pins = pinKeys.mapNotNull { byKey[it] }.map(::tile),
                        all = apps.map(::tile),
                        drawerOpen = drawerOpen,
                        faceAwake = faceAwake,
                        look =
                            java.util.Calendar.getInstance().apply { timeInMillis = now }.let { c ->
                                app.m1k3.ai.domain.avatar.SeasonalLook.on(c.get(java.util.Calendar.MONTH) + 1, c.get(java.util.Calendar.DAY_OF_MONTH))
                            },
                        pulse = reading?.pulse().orEmpty(),
                        sheet =
                            when (sheetKind) {
                                HomeSheetKind.DEVICE -> reading?.deviceSheet()
                                HomeSheetKind.SENSES -> reading?.sensesSheet()
                                null -> null
                            },
                    ),
                on = callbacks,
            )
        }
    }
}

/** One read of everything the home senses; the pulse and the panels are drawn from it. */
private data class HomeReading(
    val vitals: app.m1k3.ai.domain.home.DeviceVitals,
    val nextEvent: app.m1k3.ai.domain.home.NextEvent?,
    val waiting: app.m1k3.ai.domain.home.Waiting?,
    val usage: HomeSenses.UsageToday?,
    val states: Map<app.m1k3.ai.domain.home.Sense, app.m1k3.ai.domain.home.SenseState>,
) {
    val screenTime get() = usage?.screenTime
    val minutesByPackage get() = usage?.minutesByPackage.orEmpty()

    private fun input() =
        app.m1k3.ai.domain.home.PulseInput(vitals = vitals, nextEvent = nextEvent, waiting = waiting, screenTime = screenTime)

    fun pulse(): List<String> = app.m1k3.ai.domain.home.DayPulse.lines(input())

    /** What an ask from home carries for its one turn (TurnFacts). */
    fun facts(): String? = app.m1k3.ai.domain.home.TurnFacts.render(input())

    fun deviceSheet(): HomeSheet.Device {
        val v = vitals
        val rows =
            buildList {
                v.batteryPct?.let { add("Battery" to if (v.charging) "$it%, charging" else "$it%") }
                v.storageUsedPct?.let { add("Storage" to "$it% used") }
                val free = v.ramAvailableMb
                val total = v.ramTotalMb
                if (free != null && total != null) add("Memory" to "%.1f of %.1f GB free".format(free / 1024.0, total / 1024.0))
                add(
                    "Network" to
                        when (v.network) {
                            app.m1k3.ai.domain.home.DeviceVitals.Network.WIFI -> "Wi-Fi"
                            app.m1k3.ai.domain.home.DeviceVitals.Network.CELLULAR -> if (v.metered) "Mobile data" else "Mobile"
                            app.m1k3.ai.domain.home.DeviceVitals.Network.OTHER -> "Connected"
                            app.m1k3.ai.domain.home.DeviceVitals.Network.NONE -> "Offline"
                            app.m1k3.ai.domain.home.DeviceVitals.Network.UNKNOWN -> "Unknown"
                        },
                )
                add("Temperature" to if (v.hot) "Running hot" else "Normal")
                screenTime?.let { add("Screen today" to "${it.totalMinutes / 60}h ${it.totalMinutes % 60}m") }
            }
        val on = states.filterValues { it == app.m1k3.ai.domain.home.SenseState.ON }.keys.map { senseTitle(it) }
        val knows =
            listOf(
                if (on.isEmpty()) "No senses are on." else "Sensing now: ${on.joinToString(", ")}.",
                // Android writes no memories yet: say so rather than show an empty list as if it were one.
                "M1K3 keeps no memories on this phone yet. Your chats stay in M1K3, on this phone.",
            )
        return HomeSheet.Device(rows, knows)
    }

    fun sensesSheet(): HomeSheet.Senses =
        HomeSheet.Senses(
            app.m1k3.ai.domain.home.Sense.entries.map { sense ->
                SenseRow(
                    sense = sense,
                    title = senseTitle(sense),
                    detail =
                        when (sense) {
                            app.m1k3.ai.domain.home.Sense.USAGE -> "Screen time today and the apps you use most. Ranks the app list."
                            app.m1k3.ai.domain.home.Sense.CALENDAR -> "Your next event in the coming day: its title and time."
                            app.m1k3.ai.domain.home.Sense.NOTIFICATIONS -> "How many notifications are waiting, and from which apps. Never their words."
                        },
                    state = states[sense] ?: app.m1k3.ai.domain.home.SenseState.OFF,
                )
            },
        )

    private fun senseTitle(sense: app.m1k3.ai.domain.home.Sense): String =
        when (sense) {
            app.m1k3.ai.domain.home.Sense.USAGE -> "Screen time"
            app.m1k3.ai.domain.home.Sense.CALENDAR -> "Calendar"
            app.m1k3.ai.domain.home.Sense.NOTIFICATIONS -> "Notifications"
        }
}

/** Hands [text] to M1K3's chat through the private `.HomeAsk` entry (HomeAsk). */
fun askM1K3(
    context: Context,
    text: String,
    facts: String? = null,
) {
    runCatching {
        context.startActivity(
            Intent(Intent.ACTION_MAIN)
                .setClassName(context.packageName, HomeAsk.ENTRY)
                .putExtra(HomeAsk.EXTRA_TEXT, text)
                .apply { if (facts != null) putExtra(HomeAsk.EXTRA_FACTS, facts) }
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

private const val FACE_AWAKE_MS = 6_000L

// ===== Previews (am start … PreviewActivity --es composable app.m1k3.ai.assistant.home.HomeScreenKt.<name>) =====

private val previewApps =
    listOf("Calendar", "Camera", "Gmail", "Google Maps", "Messages", "Photos", "Settings", "Spotify", "YouTube")
        .map { HomeTile(AppEntry(it, "pkg/$it")) }

private object NoCallbacks : HomeCallbacks

@Preview(widthDp = 412, heightDp = 892)
@Composable
fun HomeRestPreview() {
    MaTheme {
        HomeContent(
            HomeUi(
                time = "09:41",
                date = "Saturday 6 December",
                pulse = listOf("72%, 2h 10m on the phone today.", "Dinner with Aoife at 19:30."),
                look = app.m1k3.ai.domain.avatar.SeasonalLook.CHRISTMAS,
                pins = previewApps.filter { it.entry.label in setOf("Camera", "Google Maps", "Messages", "Spotify") },
                all = previewApps,
            ),
            NoCallbacks,
        )
    }
}

@Preview(widthDp = 412, heightDp = 892)
@Composable
fun HomeTypingAppPreview() {
    MaTheme {
        HomeContent(
            HomeUi(
                time = "09:41",
                date = "Saturday 6 December",
                query = "spo",
                rows = listOf(HomeRow.App(previewApps.first { it.entry.label == "Spotify" }), HomeRow.Ask("spo")),
            ),
            NoCallbacks,
        )
    }
}

@Preview(widthDp = 412, heightDp = 892)
@Composable
fun HomeTypingAskPreview() {
    MaTheme {
        HomeContent(
            HomeUi(
                time = "09:41",
                date = "Saturday 6 December",
                query = "maps to work",
                rows = listOf(HomeRow.Ask("maps to work"), HomeRow.App(previewApps.first { it.entry.label == "Google Maps" })),
            ),
            NoCallbacks,
        )
    }
}

@Preview(widthDp = 412, heightDp = 892)
@Composable
fun HomeDrawerPreview() {
    MaTheme {
        HomeContent(
            HomeUi(time = "09:41", date = "Saturday 6 December", all = previewApps, drawerOpen = true),
            NoCallbacks,
        )
    }
}
