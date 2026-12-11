package app.m1k3.ai.assistant.home

import android.app.ActivityOptions
import android.app.WallpaperManager
import android.content.Context
import android.os.PowerManager
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import kotlinx.coroutines.launch
import app.m1k3.ai.assistant.design.feedback.LocalTouchFeedback
import app.m1k3.ai.assistant.design.haptics.rememberHapticFeedback
import app.m1k3.ai.assistant.design.theme.MaTheme
import app.m1k3.ai.assistant.design.theme.rememberSystemAccent
import app.m1k3.ai.domain.avatar.FaceChoice
import app.m1k3.ai.domain.avatar.FacePaces
import app.m1k3.ai.domain.avatar.SeasonalLook
import app.m1k3.ai.domain.home.AppEntry
import app.m1k3.ai.domain.home.BriefKind
import app.m1k3.ai.domain.home.BriefLine
import app.m1k3.ai.domain.home.HomeBrief
import app.m1k3.ai.domain.home.PlaceAddress
import app.m1k3.ai.domain.home.PlaceTrail
import app.m1k3.ai.domain.home.DayBand
import app.m1k3.ai.domain.home.DayHeartbeat
import app.m1k3.ai.domain.home.DayPulse
import app.m1k3.ai.domain.home.DeviceVitals
import app.m1k3.ai.domain.home.Durations
import app.m1k3.ai.domain.home.Habits
import app.m1k3.ai.domain.home.HomeAction
import app.m1k3.ai.domain.home.HomeAsk
import app.m1k3.ai.domain.home.AppListLayout
import app.m1k3.ai.domain.home.HomeBackdrop
import app.m1k3.ai.domain.home.HomeQueryRouter
import app.m1k3.ai.domain.home.NextEvent
import app.m1k3.ai.domain.home.NoteKind
import app.m1k3.ai.domain.home.PulseInput
import app.m1k3.ai.domain.home.Places
import app.m1k3.ai.domain.home.Sense
import app.m1k3.ai.domain.home.SenseConsent
import app.m1k3.ai.domain.home.NearbySummary
import app.m1k3.ai.domain.home.NetworkSummary
import app.m1k3.ai.domain.home.StarterPins
import app.m1k3.ai.domain.home.SenseState
import app.m1k3.ai.domain.home.Triage
import app.m1k3.ai.domain.home.TurnFacts
import app.m1k3.ai.domain.home.Wellbeing
import app.m1k3.ai.domain.home.AppSuggestions
import app.m1k3.ai.domain.home.AppUse
import app.m1k3.ai.domain.launch.LaunchShortcut
import app.m1k3.ai.domain.sound.Earcon
import app.m1k3.ai.domain.sound.Touch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.Date

/*
 * M1K3 Home: the face, a pulse, up to five pinned apps and one field. Typing lists apps
 * and an Ask row; Enter takes the top row. Swipe up for every app.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-06
 * Prior: none (new file).
 * Context: Kev, 2026-12-06: "Launcher support - with a minimalist UI, app selector, chat, activity
 * summary, overall device and user intelligence". He picked the one-field layout. This process has
 * no Koin (M1K3Application skips it for :home), so nothing here may koinInject.
 * Confidence: 0.7 (the feel is a Pixel check).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — the second pass (Kev: "a great first draft of the
 * launcher by Opus - now to take it to the next level"). This file is now only the wiring: the
 * drawing moved to HomeContent, HomeDrawer and HomeSheets, the types to HomeModels. New here: the
 * backdrop pick (Life, the wallpaper, black), the face and sounds read from M1K3's own settings,
 * the day's heartbeat and wellbeing note, sorted notifications, the place sense and "usual" apps,
 * and apps that open from their icon. Confidence 0.6: an emulator has seen it, a Pixel has not.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 (polish pass) — a reading also keeps the day's trail
 * (named places only; yesterday's, or any once Place stops reading, comes off the disk first) and
 * builds the brief from it and from what is waiting. Confidence 0.65: the places line has not been
 * seen on a device.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-11 — the app list's layout, grid or list, is read from HomePrefs
 * once and written back by the header's switch (Kev: "a grid view on the apps menu would be great").
 */

/**
 * The home screen with its real sources: the launcher apps, the home's own prefs,
 * the clock. [homePressed] ticks when Home is pressed while the home is in front
 * (HomeActivity.onNewIntent) and [resumed] each time the home comes back.
 * [onShowWallpaper] asks the window to let the phone's wallpaper through.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — starter apps (Kev: "a few default apps set - like
 * Phone, Messages, Email, and Settings") and the pre-push review's folds: habits are counted
 * under a place only once it is named, what is waiting no longer re-reads usage, the place
 * request is cancelled with the screen, a silently refused permission opens the app's settings
 * page, and a failed settings read keeps the last good one. Confidence 0.75: each fold is small;
 * the notification and permission paths are unrun on a device.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 (third pass) — three buttons that look around (Here,
 * Nearby, Network). A look runs only while its panel is open and its sense is on; what it finds
 * is held in memory, shown as counts, and rides an ask for ten minutes. Confidence 0.5 for the
 * two new looks until they have run on the Pixel.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 (fourth pass) — the face's pace is worked out here
 * (lively for six seconds, then resting; still under a panel or the app list, when the home is
 * not in front, and at rest in battery saver), and the dash's Look and Settings buttons open
 * M1K3's own app at those screens. Confidence 0.6: what a resting face costs is unmeasured.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 (fifth pass) — the app list's suggestions are worked
 * out here (AppSuggestions over launch counts, the usage sense when on, and last-opened times).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 — the Day sheet's device rows gain "Brain": which
 * brain the chat is set to, and whether it is in memory or wakes on the next ask (BrainPresence).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 (night) — precise places: a new spot named under a
 * precise reading gets an id of its own, and the Here panel's answers are handled here. A new
 * spot is placed only on a precise reading (the pre-push review: a vague one renamed the place
 * up the road). From the bot review of #963: an answer of "Approximate" to the Place prompt is a
 * yes, not a refusal.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-09 — the dash's record button opens M1K3's recorder,
 * waiting (Kev, 2026-12-09: "a button to start it from the launcher, or main chat ui"). Home itself
 * still opens no microphone. Confidence 0.7: seen on the emulator.
 */
@Composable
fun HomeScreen(
    catalog: AppCatalog,
    prefs: HomePrefs,
    homePressed: Int,
    resumed: Int,
    onShowWallpaper: (Boolean) -> Unit = {},
) {
    val context = LocalContext.current
    val view = LocalView.current
    val apps by catalog.apps.collectAsState()
    var query by remember { mutableStateOf("") }
    var drawerOpen by remember { mutableStateOf(false) }
    var pinKeys by remember { mutableStateOf(prefs.pins()) }
    var backdrop by remember { mutableStateOf(prefs.backdrop()) }
    var appListLayout by remember { mutableStateOf(prefs.appListLayout()) }
    // The home's colours: M1K3's own ink, or the phone's Material You colours behind its wallpaper
    // (HomePalette). Read again on each return, since a new wallpaper brings new colours.
    val palette = remember(backdrop, resumed) { HomePalette.of(context, backdrop).also { HomeColors.palette = it } }
    var faceAwake by remember { mutableStateOf(true) }
    // Read on each return: in battery saver the face answers a touch and then holds still.
    val batterySaver = remember(resumed) { (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode == true }
    var lifeAwake by remember { mutableStateOf(true) }
    var wakeTick by remember { mutableIntStateOf(0) }
    var launchTick by remember { mutableIntStateOf(0) }
    var sheetKind by remember { mutableStateOf<HomeSheetKind?>(null) }
    var senseTick by remember { mutableIntStateOf(0) }
    val senses = remember { HomeSenses(context, prefs) }
    val focus = LocalFocusManager.current
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()

    // A new home starts with the phone's own Phone, Messages, Email and Settings pinned, once
    // (Kev, 2026-12-06). It waits for the app list, and what is unpinned later stays unpinned.
    LaunchedEffect(apps.isNotEmpty()) {
        if (apps.isEmpty() || prefs.startersDone()) return@LaunchedEffect
        val roles = withContext(Dispatchers.IO) { StarterApps.roles(context) }
        pinKeys = prefs.seedPins(StarterPins.fill(prefs.pins(), roles, apps.map { it.entry }))
    }

    // M1K3's own settings (the face, sounds, haptics), read from its file on each return.
    // Null until the first read: the 3D face is never built on a guess.
    val settings by produceState<MainSettings?>(null, resumed) {
        // A read that fails (the file is mid-write) keeps what the home already had.
        withContext(Dispatchers.IO) { MainSettingsPeek.read(context) }?.let { value = it }
    }
    val latestSettings by rememberUpdatedState(settings)
    val haptics = rememberHapticFeedback()
    val feedback = remember(haptics) { HomeFeedback(haptics) { latestSettings ?: MainSettings(sounds = false, haptics = false) } }
    val touch: (Touch) -> Unit = remember(feedback) { feedback::touch }
    // Refused twice, Android answers "no" at once and shows nothing. An answer that fast means no
    // prompt was shown, so the app's own settings page is the only way left to say yes.
    var askedAtMs by remember { mutableStateOf(0L) }
    val askPermission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { answers ->
            // The Place sense asks for precise and approximate together, and "Approximate" is a yes:
            // read as a refusal, a quick answer would open the app's settings page on the person.
            val approximate = answers[android.Manifest.permission.ACCESS_COARSE_LOCATION] == true
            val granted = answers.isNotEmpty() && (answers.values.all { it } || approximate)
            senseTick++
            if (!granted && android.os.SystemClock.elapsedRealtime() - askedAtMs < SILENT_REFUSAL_MS) {
                runCatching {
                    context.startActivity(
                        android.content
                            .Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:${context.packageName}"))
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                }
            }
        }

    // The last look around, held in memory only: what Bluetooth heard and what the network
    // answered. A look runs while its panel is open and its sense is on, and at no other time.
    var nearby by remember { mutableStateOf<Looked<NearbySummary?>?>(null) }
    var network by remember { mutableStateOf<Looked<NetworkSummary>?>(null) }
    var looking by remember { mutableStateOf<HomeSheetKind?>(null) }
    var lookTick by remember { mutableIntStateOf(0) }
    // The street lookup for the place the phone is at: which place it is running or last failed
    // for. Held by the process, not this screen (StreetLookups): a turn of the phone mid-lookup
    // must not put the offer back and send the position a second time.
    val streetLooking by StreetLookups.looking.collectAsState()
    val streetFailed by StreetLookups.failed.collectAsState()
    val streetsSaved by StreetLookups.saved.collectAsState()
    // Starts at the count as this screen found it, so a screen that comes back does not chime
    // again for a street saved before it.
    var streetsSeen by remember { mutableIntStateOf(StreetLookups.saved.value) }
    LaunchedEffect(streetsSaved) {
        if (streetsSaved != streetsSeen) {
            streetsSeen = streetsSaved
            feedback.play(Earcon.SAVE)
            senseTick++
        }
    }
    LaunchedEffect(sheetKind, senseTick, lookTick) {
        val kind = sheetKind
        try {
            when {
                kind == HomeSheetKind.NEARBY && senses.state(Sense.NEARBY) == SenseState.ON && !nearby.within(LOOK_AGAIN_MS) -> {
                    looking = kind
                    nearby = Looked(senses.around.nearby(), android.os.SystemClock.elapsedRealtime())
                }

                kind == HomeSheetKind.NETWORK && senses.state(Sense.NETWORK) == SenseState.ON && !network.within(LOOK_AGAIN_MS) -> {
                    looking = kind
                    network = Looked(senses.around.network(), android.os.SystemClock.elapsedRealtime())
                }
            }
        } finally {
            looking = null
        }
    }

    // Home pressed on home: everything folds back to the plain home.
    LaunchedEffect(homePressed) {
        query = ""
        drawerOpen = false
        sheetKind = null
        focus.clearFocus()
    }
    // The face is lively for a moment when the home comes back or is touched, then rests
    // (it never freezes while it can be seen: FacePaces);
    // the backdrop, which costs far less, runs a while longer.
    LaunchedEffect(resumed, wakeTick) {
        faceAwake = true
        delay(FACE_AWAKE_MS)
        faceAwake = false
    }
    LaunchedEffect(resumed, wakeTick) {
        lifeAwake = true
        delay(LIFE_AWAKE_MS)
        lifeAwake = false
    }
    LaunchedEffect(backdrop) { onShowWallpaper(backdrop == HomeBackdrop.WALLPAPER) }
    // One reading per return (a no-op while the place sense is off).
    DisposableEffect(resumed) {
        val request = senses.freshenPlace { senseTick++ }
        onDispose { request?.cancel() }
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
    val calendar = remember(now) { Calendar.getInstance().apply { timeInMillis = now } }
    val hour = calendar.get(Calendar.HOUR_OF_DAY)
    val byKey = remember(apps) { apps.associateBy { it.entry.key } }
    val iconPx = with(LocalDensity.current) { 46.dp.roundToPx() }
    val tint = palette.iconInk.toArgb()
    val plate = palette.iconPlate.toArgb()
    val icons by produceState(emptyMap<String, ImageBitmap>(), apps, tint, plate) {
        value = withContext(Dispatchers.IO) { apps.mapNotNull { a -> catalog.icon(a, iconPx, tint, plate)?.let { a.entry.key to it } }.toMap() }
    }

    // Everything the home senses, read off the main thread on each return, each minute and
    // each switch. Templates only, no model.
    val sensed by produceState<HomeReading?>(null, now, resumed, senseTick, apps) {
        value =
            withContext(Dispatchers.IO) {
                HomeReading(
                    vitals = DeviceVitalsReader.read(context),
                    nextEvent = senses.nextEvent(),
                    triage = null,
                    badges = emptyMap(),
                    usage = senses.usageToday(),
                    here = senses.here(),
                    states = Sense.entries.filter(senses::available).associateWith { senses.state(it) },
                    hourOfDay = Calendar.getInstance().get(Calendar.HOUR_OF_DAY),
                    brain = MainSettingsPeek.brainLine(context),
                    preciseAllowed = senses.preciseAllowed(),
                    preciseDeclined = prefs.preciseDeclined(),
                ).let { read ->
                    // The day's trail: a NAMED place the home is opened at is noted by its id, and the
                    // line is written from the names as they are now. Nothing is kept while the sense
                    // is off (here() is null then) or for a place with no name.
                    val today = java.time.LocalDate.now().toEpochDay()
                    val named = read.here?.takeIf { it.name != null }
                    // Yesterday's trail, or any once Place no longer reads, comes off the disk first.
                    val kept = prefs.trail(today, placeReads = SenseConsent.reads(senses.state(Sense.PLACE)))
                    val trail = if (named != null) prefs.visit(named.id, today) else kept
                    val places = prefs.places()
                    read.copy(
                        placeLine =
                            if (read.here == null) null else PlaceTrail.says(trail, today) { id -> places.firstOrNull { it.id == id }?.name },
                    )
                }
            }
    }
    // What is waiting has its own, cheap reading: a busy group chat must not re-read two days
    // of usage events each time it buzzes (pre-push review, 2026-12-06).
    val notes by HomeNotificationListener.notes.collectAsState()
    val waitingNow by produceState<Pair<Triage?, Map<String, Int>>>(null to emptyMap(), notes, senseTick) {
        value = withContext(Dispatchers.IO) { senses.triage() to senses.badges() }
    }
    // A State, so the callbacks below (remembered across readings) always see the latest.
    val reading by remember { derivedStateOf { sensed?.copy(triage = waitingNow.first, badges = waitingNow.second) } }

    // Ties in the list go to what you open from home, then to what you use (the usage sense, when on).
    val weight: (AppEntry) -> Long = { entry ->
        val pkg = entry.key.substringBefore('/')
        prefs.launches(entry.key) * 10 + (reading?.minutesByPackage?.get(pkg) ?: 0L)
    }

    fun tile(app: LaunchableApp) =
        HomeTile(
            app.entry,
            pinned = app.entry.key in pinKeys,
            icon = icons[app.entry.key],
            waiting = reading?.badges?.get(app.component.packageName) ?: 0,
        )

    // What is usually opened from home at this place and time of day (Habits), pins left out.
    // Only a place Kev named has habits of its own; anywhere else shares one count (Habits.placeFor).
    val placeId = Habits.placeFor(reading?.here?.id, reading?.here?.name)
    val band = DayBand.of(hour)
    val usualKeys =
        remember(placeId, band, pinKeys, apps, launchTick) {
            val (hereNow, here) = prefs.habits(placeId, band)
            Habits.usual(hereNow, here, exclude = pinKeys.toSet())
        }

    // The app list's suggestions: opened lately from home, then used most; what the home already shows is left out.
    val suggestedKeys =
        remember(apps, pinKeys, usualKeys, launchTick, drawerOpen) {
            AppSuggestions
                .suggest(
                    apps.map { it.entry },
                    use = { AppUse(weight(it), prefs.lastOpened(it.key)) },
                    nowMs = System.currentTimeMillis(),
                    exclude = pinKeys.toSet() + usualKeys,
                ).map { it.key }
        }

    val callbacks =
        remember(apps, pinKeys) {
            object : HomeCallbacks {
                override fun onQuery(text: String) {
                    query = text
                }

                override fun onSubmit() {
                    when (val action = HomeQueryRouter.submit(query, apps.map { it.entry }, weight)) {
                        is HomeAction.Open -> onOpen(action.app, null)
                        is HomeAction.Ask -> onAsk(action.text)
                        null -> Unit
                    }
                }

                override fun onOpen(
                    entry: AppEntry,
                    from: Rect?,
                ) {
                    val app = byKey[entry.key] ?: return
                    prefs.recordOpen(
                        entry.key,
                        Habits.placeFor(reading?.here?.id, reading?.here?.name),
                        DayBand.of(Calendar.getInstance().get(Calendar.HOUR_OF_DAY)),
                    )
                    launchTick++
                    // The app opens out of its own icon.
                    val bounds = from?.let { android.graphics.Rect(it.left.toInt(), it.top.toInt(), it.right.toInt(), it.bottom.toInt()) }
                    val options =
                        bounds?.let {
                            ActivityOptions.makeClipRevealAnimation(view, it.left, it.top, it.width(), it.height()).toBundle()
                        }
                    runCatching { catalog.launch(app, bounds, options) }
                    query = ""
                    drawerOpen = false
                    sheetKind = null
                }

                override fun onAsk(text: String) {
                    askM1K3(
                        context,
                        text,
                        facts =
                            reading?.facts(
                                nearby = nearby?.takeIf { it.within(AroundReader.FRESH_MS) && senses.state(Sense.NEARBY) == SenseState.ON }?.found,
                                network = network?.takeIf { it.within(AroundReader.FRESH_MS) && senses.state(Sense.NETWORK) == SenseState.ON }?.found,
                            ),
                    )
                    query = ""
                }

                override fun onTalk() {
                    runCatching {
                        context.startActivity(
                            Intent(LaunchShortcut.TALK.action)
                                .setClassName(context.packageName, LaunchShortcut.TALK_ENTRY)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            fade(context),
                        )
                    }
                }

                override fun onOpenM1K3() {
                    runCatching {
                        context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
                            context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), fade(context))
                        }
                    }
                    sheetKind = null
                }

                override fun onOpenSettings() = openM1K3At(LaunchShortcut.SETTINGS)

                override fun onLook() = openM1K3At(LaunchShortcut.LOOK)

                override fun onRecord() = openM1K3At(LaunchShortcut.RECORD)

                /** M1K3's own app, at one of its screens (the app reads the action: MainActivity.handleShortcut). */
                private fun openM1K3At(shortcut: LaunchShortcut) {
                    runCatching {
                        context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
                            context.startActivity(it.setAction(shortcut.action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), fade(context))
                        }
                    }
                    sheetKind = null
                }

                override fun onTogglePin(entry: AppEntry) {
                    val before = pinKeys.size
                    pinKeys = prefs.togglePin(entry.key)
                    // A pin kept sounds like something stored.
                    if (pinKeys.size > before) feedback.play(Earcon.SAVE)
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
                    // The home's heartbeat, heard.
                    feedback.play(Earcon.THINKING_TICK)
                }

                override fun onBackdropTouched(
                    x: Float,
                    y: Float,
                ) {
                    wakeTick++
                    // A live wallpaper hears the tap, as it would on any launcher.
                    if (backdrop == HomeBackdrop.WALLPAPER) {
                        runCatching {
                            WallpaperManager
                                .getInstance(context)
                                .sendWallpaperCommand(view.windowToken, WallpaperManager.COMMAND_TAP, x.toInt(), y.toInt(), 0, null)
                        }
                    }
                }

                override fun onSheet(sheet: HomeSheetKind?) {
                    sheetKind = sheet
                    if (sheet != null) {
                        focus.clearFocus()
                        drawerOpen = false
                    }
                }

                override fun onSense(
                    sense: Sense,
                    on: Boolean,
                ) {
                    prefs.setSense(sense, on)
                    if (sense == Sense.NOTIFICATIONS) HomeNotificationListener.refresh()
                    // The switch first, then the system's grant (SenseConsent).
                    if (on && !senses.granted(sense)) onGrant(sense)
                    if (on && sense == Sense.PLACE) senses.freshenPlace { senseTick++ }
                    senseTick++
                }

                override fun onGrant(sense: Sense) {
                    val permissions = senses.permissionsFor(sense)
                    if (permissions.isNotEmpty()) {
                        askedAtMs = android.os.SystemClock.elapsedRealtime()
                        askPermission.launch(permissions.toTypedArray())
                    } else {
                        senses.grantIntent(sense)?.let { runCatching { context.startActivity(it) } }
                    }
                }

                override fun onAppListLayout(layout: AppListLayout) {
                    prefs.setAppListLayout(layout)
                    appListLayout = layout
                }

                override fun onBackdrop(choice: HomeBackdrop) {
                    prefs.setBackdrop(choice)
                    backdrop = choice
                }

                override fun onChooseWallpaper() {
                    runCatching {
                        context.startActivity(
                            Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), "Choose a wallpaper").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }
                }

                override fun onLifeWallpaper() {
                    // The system's own preview: it asks home, lock screen or both, and sets nothing until told.
                    runCatching {
                        context.startActivity(
                            Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
                                .putExtra(
                                    WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                                    android.content.ComponentName(context, LifeWallpaperService::class.java),
                                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    }
                }

                override fun onLookAgain(kind: HomeSheetKind) {
                    if (kind == HomeSheetKind.NEARBY) nearby = null
                    if (kind == HomeSheetKind.NETWORK) network = null
                    lookTick++
                }

                override fun onNamePlace(name: String) {
                    val here = reading?.here ?: return
                    // A spot with no name yet gets an id of its own under a precise reading
                    // (Places.idForNew): by its square, a second place a street away replaced the first.
                    val id = if (here.place == null) Places.idForNew(here.lat, here.lon, here.accuracyMetres, prefs.places()) else here.id
                    prefs.namePlace(id, name, here.lat, here.lon, here.accuracyMetres)
                    focus.clearFocus()
                    feedback.play(Earcon.SAVE)
                    senseTick++
                }

                override fun onAllowPrecise() {
                    askedAtMs = android.os.SystemClock.elapsedRealtime()
                    askPermission.launch(senses.permissionsFor(Sense.PLACE).toTypedArray())
                }

                override fun onPinHere() {
                    val here = reading?.here ?: return
                    val place = here.place ?: return
                    prefs.pinPlace(place.id, here.lat, here.lon, here.accuracyMetres)
                    feedback.play(Earcon.SAVE)
                    senseTick++
                }

                override fun onKeepApproximate() {
                    prefs.setPreciseDeclined()
                    senseTick++
                }

                override fun onLookUpStreet() {
                    // The place's own saved pin is what is sent, on this tap (PlaceAddress).
                    val place = reading?.here?.place?.takeIf { PlaceAddress.offered(it) } ?: return
                    StreetLookups.lookUp(context, prefs, place)
                }

                override fun onForgetStreet() {
                    val place = reading?.here?.place ?: return
                    prefs.forgetPlaceAddress(place.id)
                    senseTick++
                }

                override fun onNameNewPlace(name: String) {
                    val here = reading?.here ?: return
                    // Only a precise reading can place a new spot beside a rough place. A vague one
                    // would name it by its square, which is the rough place's own id: that place
                    // would be renamed where it stood (pre-push review, 2026-12-07).
                    if (name.isBlank() || !Places.canPlaceNewSpot(here.accuracyMetres)) return
                    prefs.namePlace(Places.idForNew(here.lat, here.lon, here.accuracyMetres, prefs.places()), name, here.lat, here.lon, here.accuracyMetres)
                    focus.clearFocus()
                    feedback.play(Earcon.SAVE)
                    senseTick++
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
    val here = reading?.here

    CompositionLocalProvider(LocalTouchFeedback provides touch) {
        MaTheme(accent = rememberSystemAccent()) {
            HomeContent(
                ui =
                    HomeUi(
                        // The phone's own 12/24-hour setting, and a date in its language's order.
                        time =
                            android.text.format.DateFormat
                                .getTimeFormat(context)
                                .format(Date(now)),
                        date =
                            android.text.format.DateFormat
                                .format(android.text.format.DateFormat.getBestDateTimePattern(java.util.Locale.getDefault(), "EEEEdMMMM"), now)
                                .toString(),
                        place = here?.name,
                        query = query,
                        rows = rows,
                        pins = pinKeys.mapNotNull { byKey[it] }.map(::tile),
                        usual = usualKeys.mapNotNull { byKey[it] }.map(::tile),
                        usualLabel =
                            when {
                                here?.name != null -> "Usually at ${here.name}"
                                else -> "Usually around now"
                            },
                        all = apps.map(::tile),
                        suggested = suggestedKeys.mapNotNull { byKey[it] }.map(::tile),
                        weight = weight,
                        drawerOpen = drawerOpen,
                        appListLayout = appListLayout,
                        facePace =
                            FacePaces.of(
                                inFront = lifecycleState.isAtLeast(Lifecycle.State.RESUMED),
                                covered = drawerOpen || sheetKind != null,
                                awake = faceAwake,
                                saver = batterySaver,
                            ),
                        lifeAwake = lifeAwake,
                        inFront = lifecycleState.isAtLeast(Lifecycle.State.STARTED),
                        look = SeasonalLook.on(calendar.get(Calendar.MONTH) + 1, calendar.get(Calendar.DAY_OF_MONTH)),
                        face = settings?.face ?: FaceChoice.PIXEL_FACE,
                        backdrop = backdrop,
                        pulse = reading?.pulse().orEmpty(),
                        day = reading?.dayCard(),
                        brief = reading?.brief().orEmpty(),
                        around = reading?.aroundChips(nearby, network).orEmpty(),
                        arrival = resumed,
                        sheet =
                            when (sheetKind) {
                                HomeSheetKind.DAY -> reading?.daySheet()
                                HomeSheetKind.SENSES -> reading?.sensesSheet()
                                HomeSheetKind.LOOK -> HomeSheet.Look(backdrop, settings?.face ?: FaceChoice.default, settings?.sounds ?: true)
                                HomeSheetKind.HERE, HomeSheetKind.NEARBY, HomeSheetKind.NETWORK ->
                                    sheetKind?.let { reading?.aroundSheet(it, nearby, network, looking == it, streetLooking, streetFailed) }
                                null -> null
                            },
                    ),
                on = callbacks,
            )
        }
    }
}

/** One read of everything the home senses; the cards, the panels and an ask's facts are drawn from it. */
private data class HomeReading(
    val vitals: DeviceVitals,
    val nextEvent: NextEvent?,
    val triage: Triage?,
    val badges: Map<String, Int>,
    val usage: HomeSenses.UsageToday?,
    val here: HomeSenses.Here?,
    val states: Map<Sense, SenseState>,
    val hourOfDay: Int,
    /** "Today: Work, then Home.", once the day has been to two named places (PlaceTrail). */
    val placeLine: String? = null,
    /** Whether the phone gives M1K3 precise readings (the person's answer to the Place sense's prompt). */
    val preciseAllowed: Boolean = false,
    /** The person said to keep the sense approximate: precise is not offered again. */
    val preciseDeclined: Boolean = false,
    /** "Big, awake": which brain the chat is set to and whether it is in memory (BrainPresence). */
    val brain: String? = null,
) {
    val minutesByPackage get() = usage?.minutesByPackage.orEmpty()

    private val wellbeing get() = usage?.let { Wellbeing.note(it.heartbeat, it.yesterdayByNowMinutes, hourOfDay) }

    /** Under the clock: the phone's state and the next event. The day and what waits have their own places. */
    fun pulse(): List<String> = DayPulse.lines(PulseInput(vitals = vitals, nextEvent = nextEvent))

    /** What an ask from home carries for its one turn (TurnFacts). A place goes only by the name Kev gave it. */
    fun facts(
        nearby: NearbySummary? = null,
        network: NetworkSummary? = null,
    ): String? =
        TurnFacts.render(
            PulseInput(
                nearby = nearby,
                network = network,
                vitals = vitals,
                nextEvent = nextEvent,
                screenTime = usage?.screenTime,
                triage = triage,
                heartbeat = usage?.heartbeat,
                place = here?.name,
                placeAddress = here?.place?.address,
            ),
        )

    fun dayCard(): DayCard {
        val day = usage
        if (day == null) {
            val waits = states[Sense.USAGE] == SenseState.NEEDS_GRANT
            return DayCard(
                levels = List(DayHeartbeat.HOURS) { 0 },
                nowHour = hourOfDay,
                headline = "",
                footer = if (waits) "Screen time needs your OK in Settings." else "Switch on Screen time and the day draws itself here.",
                invite = true,
            )
        }
        val top = day.screenTime.topApps.firstOrNull()
        return DayCard(
            levels = day.heartbeat.minutesByHour.map(DayHeartbeat::level),
            nowHour = hourOfDay,
            headline = Durations.short(day.heartbeat.totalMinutes),
            footer = wellbeing ?: if (top == null) "A quiet day so far." else "Mostly $top.",
        )
    }

    /** Who is waiting, the mail, the rest and where the day has been (HomeBrief). */
    fun brief(): List<BriefLine> = HomeBrief.lines(triage, placeLine)

    fun daySheet(): HomeSheet.Day {
        val day = usage
        val stats =
            buildList {
                if (day != null) {
                    add("Screen time" to Durations.short(day.heartbeat.totalMinutes))
                    add("Pickups" to day.heartbeat.pickups.toString())
                    add("Longest stretch" to Durations.short(day.heartbeat.longestStretchMinutes))
                    day.yesterdayByNowMinutes?.let { add("By this time yesterday" to Durations.short(it)) }
                }
            }
        val waiting =
            triage?.let { sorted ->
                NoteKind.entries.mapNotNull { kind ->
                    val w = sorted.of(kind)
                    val words =
                        when (kind) {
                            NoteKind.PEOPLE -> "from people"
                            NoteKind.MAIL -> if (w.count == 1) "email" else "emails"
                            NoteKind.EVENTS -> if (w.count == 1) "event" else "events"
                            NoteKind.UPDATES -> if (w.count == 1) "update" else "updates"
                            NoteKind.QUIET -> "quiet"
                        }
                    if (w.count == 0) null else Triple(words, w.count, w.apps.take(4).joinToString(", "))
                }
            }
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
                            DeviceVitals.Network.WIFI -> "Wi-Fi"
                            DeviceVitals.Network.CELLULAR -> if (v.metered) "Mobile data" else "Mobile"
                            DeviceVitals.Network.OTHER -> "Connected"
                            DeviceVitals.Network.NONE -> "Offline"
                            DeviceVitals.Network.UNKNOWN -> "Unknown"
                        },
                )
                add("Temperature" to if (v.hot) "Running hot" else "Normal")
                brain?.let { add("Brain" to it) }
            }
        val on = states.filterValues { it == SenseState.ON }.keys.map { senseTitle(it) }
        val knows =
            listOf(
                if (on.isEmpty()) "No senses are on." else "Sensing now: ${on.joinToString(", ")}.",
                // Since 2026-12-07 M1K3 keeps what the person asks it to (Settings > Memories). The
                // home has no database to count them with, so it says the rule, not a number.
                "M1K3 remembers only what you ask it to. Memories and chats stay in M1K3, on this phone.",
                "The home keeps what you pin, what you open from it and when, and the names you give places. " +
                    "That stays on this phone, out of backups.",
            )
        return HomeSheet.Day(
            card = dayCard(),
            stats = stats,
            topApps = day?.topApps.orEmpty(),
            waiting = waiting.orEmpty(),
            here = here?.let { PlaceRow(it.name) },
            vitals = rows,
            knows = knows,
        )
    }

    fun sensesSheet(): HomeSheet.Senses =
        HomeSheet.Senses(
            Sense.entries.filter { it in states }.map { sense ->
                SenseRow(sense = sense, title = senseTitle(sense), detail = senseDetail(sense), state = states[sense] ?: SenseState.OFF)
            },
        )

    private fun senseDetail(sense: Sense): String =
        when (sense) {
            Sense.USAGE -> "Screen time by the hour, pickups, and the apps you use most. Ranks the app list."
            Sense.CALENDAR -> "Your next event in the coming day: its title and time."
            Sense.NOTIFICATIONS -> "What is waiting, sorted into people, events, updates and quiet ones. Never their words."
            Sense.PLACE ->
                // "never sent anywhere" was true until a place could have its street looked up
                // (PlaceAddress, 2026-12-07): that one tap sends that one place's position.
                "Where the phone is, to learn what you open where. Read on the phone and sent nowhere, unless you ask " +
                    "for a pinned place's street: that one lookup sends that place's position. Only a place you name is " +
                    "kept. Precise location tells places a street apart; approximate treats anywhere within about 2 km " +
                    "of a named place as that place."
            Sense.NEARBY ->
                "Counts the Bluetooth devices in range when you press Nearby: how many, how close, which are yours. " +
                    "Other people's are counted and never named. It listens for a few seconds and connects to nothing."
            Sense.NETWORK ->
                "Says how the phone is connected and, on Wi-Fi, counts what answers on the local network when you press " +
                    "Network: speakers, printers, computers. It asks that network only, for a few seconds, and names nothing."
        }

    /** The look-around buttons: each shows its last answer while that is fresh, its name otherwise. */
    fun aroundChips(
        nearby: Looked<NearbySummary?>?,
        network: Looked<NetworkSummary>?,
    ): List<AroundChip> =
        buildList {
            add(AroundChip(HomeSheetKind.HERE, here?.name ?: "Here"))
            if (Sense.NEARBY in states) {
                val heard = nearby?.takeIf { it.within(AroundReader.FRESH_MS) && states[Sense.NEARBY] == SenseState.ON }?.found
                add(AroundChip(HomeSheetKind.NEARBY, heard?.let { "${it.total} nearby" } ?: "Nearby"))
            }
            val seen = network?.takeIf { it.within(AroundReader.FRESH_MS) && states[Sense.NETWORK] == SenseState.ON }?.found
            add(AroundChip(HomeSheetKind.NETWORK, seen?.takeIf { it.things > 0 }?.let { "${it.things} on network" } ?: "Network"))
        }

    fun aroundSheet(
        kind: HomeSheetKind,
        nearby: Looked<NearbySummary?>?,
        network: Looked<NetworkSummary>?,
        looking: Boolean,
        /** The id of the place a street lookup is running for, and of the one it last failed for. */
        streetLooking: String? = null,
        streetFailed: String? = null,
    ): HomeSheet.Around =
        when (kind) {
            HomeSheetKind.NEARBY -> {
                val heard = nearby?.found
                HomeSheet.Around(
                    kind = kind,
                    sense = Sense.NEARBY,
                    state = states[Sense.NEARBY] ?: SenseState.OFF,
                    about = senseDetail(Sense.NEARBY),
                    headline = if (nearby == null) "Looking…" else heard?.headline ?: "Bluetooth is off, so there is nothing to hear.",
                    lines = heard?.lines.orEmpty(),
                    looking = looking,
                    canLook = true,
                )
            }

            HomeSheetKind.NETWORK -> {
                HomeSheet.Around(
                    kind = kind,
                    sense = Sense.NETWORK,
                    state = states[Sense.NETWORK] ?: SenseState.OFF,
                    about = senseDetail(Sense.NETWORK),
                    headline = network?.found?.headline ?: "Looking…",
                    lines = network?.found?.lines.orEmpty(),
                    looking = looking,
                    canLook = true,
                )
            }

            else -> {
                val name = here?.name
                HomeSheet.Around(
                    kind = HomeSheetKind.HERE,
                    sense = Sense.PLACE,
                    state = states[Sense.PLACE] ?: SenseState.OFF,
                    about = senseDetail(Sense.PLACE),
                    headline =
                        when {
                            here == null -> "No reading yet. Outdoors it takes a minute; indoors it can take longer."
                            name == null -> "M1K3 has no name for this place. Name it, and the home learns what you open here from then on."
                            else -> "This is $name."
                        },
                    here = here?.let { PlaceRow(it.name) },
                    // An approximate reading, or a place named from one met with a precise reading.
                    placeHint = Places.hint(here?.place, here?.accuracyMetres, preciseAllowed, preciseDeclined),
                    canPlaceNewSpot = Places.canPlaceNewSpot(here?.accuracyMetres),
                    // A pinned place shows its street, or offers to look it up (the one thing here that leaves the phone).
                    street =
                        here?.place?.let { place ->
                            when {
                                place.address != null -> StreetRow(address = place.address)
                                PlaceAddress.offered(place) -> StreetRow(looking = streetLooking == place.id, failed = streetFailed == place.id)
                                else -> null
                            }
                        },
                    // How sure the reading is, in round numbers: it is what "at a place" turns on.
                    lines = listOfNotNull(Places.readingNote(here?.accuracyMetres)),
                )
            }
        }

    private fun senseTitle(sense: Sense): String =
        when (sense) {
            Sense.USAGE -> "Screen time"
            Sense.CALENDAR -> "Calendar"
            Sense.NOTIFICATIONS -> "Notifications"
            Sense.PLACE -> "Place"
            Sense.NEARBY -> "Nearby"
            Sense.NETWORK -> "Network"
        }
}

/** Something a look found, and when (on the phone's uptime clock). */
private data class Looked<T>(
    val found: T,
    val atMs: Long,
)

private fun Looked<*>?.within(ms: Long): Boolean = this != null && android.os.SystemClock.elapsedRealtime() - atMs < ms

/** A panel opened again this soon shows the last look; later it looks again. */
private const val LOOK_AGAIN_MS = 60_000L

/** The quiet cross-fade M1K3 opens with from the home. */
private fun fade(context: Context) = ActivityOptions.makeCustomAnimation(context, android.R.anim.fade_in, android.R.anim.fade_out).toBundle()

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
            fade(context),
        )
    }
}

/** The face runs a frame clock while awake, so it is brief. */
private const val FACE_AWAKE_MS = 6_000L

/** A permission answer quicker than this came with no prompt: Android has stopped asking. */
private const val SILENT_REFUSAL_MS = 450L

/** The Life field ticks twice a second: cheap, but not for a screen nobody is touching. */
private const val LIFE_AWAKE_MS = 45_000L

// ===== Previews (am start … PreviewActivity --es composable app.m1k3.ai.assistant.home.HomeScreenKt.<name>) =====

private val previewApps =
    listOf("Calendar", "Camera", "Gmail", "Google Maps", "Messages", "Photos", "Settings", "Spotify", "YouTube")
        .map { HomeTile(AppEntry(it, "pkg/$it"), waiting = if (it == "Messages") 2 else 0) }

private object NoCallbacks : HomeCallbacks

private val previewDay =
    DayCard(
        levels = listOf(0, 0, 0, 0, 0, 0, 0, 2, 3, 1, 1, 0, 2, 4, 2, 1, 1, 3, 2, 0, 0, 0, 0, 0),
        nowHour = 18,
        headline = "2h 10m",
        footer = "40m lighter than this time yesterday.",
    )

private val previewBrief =
    listOf(
        BriefLine(BriefKind.PEOPLE, "2 from people · Messages", lit = true),
        BriefLine(BriefKind.MAIL, "3 emails in Gmail"),
        BriefLine(BriefKind.PLACE, "Today: Work, then Home."),
    )

private fun previewHome() =
    HomeUi(
        time = "18:41",
        date = "Sunday 6 December",
        place = "Home",
        pulse = listOf("Dinner with Aoife in 45 min."),
        look = SeasonalLook.CHRISTMAS,
        pins = previewApps.filter { it.entry.label in setOf("Camera", "Google Maps", "Messages", "Spotify") },
        usual = previewApps.filter { it.entry.label in setOf("YouTube", "Photos", "Gmail") },
        usualLabel = "Usually at Home",
        all = previewApps,
        day = previewDay,
        brief = previewBrief,
    )

@Preview(widthDp = 412, heightDp = 892)
@Composable
fun HomeRestPreview() {
    MaTheme { HomeContent(previewHome(), NoCallbacks) }
}

@Preview(widthDp = 412, heightDp = 892)
@Composable
fun HomeFreshPreview() {
    MaTheme {
        HomeContent(
            HomeUi(
                time = "09:41",
                date = "Sunday 6 December",
                pulse = listOf("72% battery."),
                all = previewApps,
                day = DayCard(List(24) { 0 }, 9, "", "Switch on Screen time and the day draws itself here.", invite = true),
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
            previewHome().copy(query = "spo", rows = listOf(HomeRow.App(previewApps.first { it.entry.label == "Spotify" }), HomeRow.Ask("spo"))),
            NoCallbacks,
        )
    }
}

@Preview(widthDp = 412, heightDp = 892)
@Composable
fun HomeTypingAskPreview() {
    MaTheme {
        HomeContent(
            previewHome().copy(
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
    MaTheme { HomeContent(previewHome().copy(drawerOpen = true), NoCallbacks) }
}

@Preview(widthDp = 412, heightDp = 892)
@Composable
fun HomeDayPreview() {
    MaTheme {
        HomeContent(
            previewHome().copy(
                sheet =
                    HomeSheet.Day(
                        card = previewDay,
                        stats = listOf("Screen time" to "2h 10m", "Pickups" to "34", "Longest stretch" to "48m", "By this time yesterday" to "2h 50m"),
                        topApps = listOf("Spotify" to 52, "Google Maps" to 31, "Messages" to 18),
                        waiting = listOf(Triple("from people", 2, "Messages, WhatsApp"), Triple("updates", 5, "Gmail, Bank"), Triple("quiet", 12, "Shop")),
                        here = PlaceRow("Home"),
                        vitals = listOf("Battery" to "72%", "Storage" to "61% used", "Network" to "Wi-Fi"),
                        knows = listOf("Sensing now: Screen time, Notifications, Place.", "M1K3 remembers only what you ask it to."),
                    ),
            ),
            NoCallbacks,
        )
    }
}

@Preview(widthDp = 412, heightDp = 892)
@Composable
fun HomeLookPreview() {
    MaTheme {
        HomeContent(previewHome().copy(sheet = HomeSheet.Look(HomeBackdrop.LIFE, FaceChoice.PHOSPHOR_FOX, sounds = true)), NoCallbacks)
    }
}

@Preview(widthDp = 412, heightDp = 892)
@Composable
fun HomeSensesPreview() {
    MaTheme {
        HomeContent(
            previewHome().copy(
                sheet =
                    HomeSheet.Senses(
                        listOf(
                            SenseRow(Sense.USAGE, "Screen time", "Screen time by the hour, pickups, and the apps you use most.", SenseState.ON),
                            SenseRow(Sense.NOTIFICATIONS, "Notifications", "What is waiting, sorted. Never their words.", SenseState.NEEDS_GRANT),
                            SenseRow(Sense.CALENDAR, "Calendar", "Your next event in the coming day.", SenseState.OFF),
                            SenseRow(Sense.PLACE, "Place", "Where the phone is, by places you name.", SenseState.OFF),
                        ),
                    ),
            ),
            NoCallbacks,
        )
    }
}
