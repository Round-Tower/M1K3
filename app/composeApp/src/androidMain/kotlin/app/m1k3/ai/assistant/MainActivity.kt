package app.m1k3.ai.assistant

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContentScope
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NamedNavArgument
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDeepLink
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import app.m1k3.ai.assistant.app.InitializationState
import app.m1k3.ai.assistant.app.InitializationViewModel
import app.m1k3.ai.assistant.avatar.LocalSharedAvatarVM
import app.m1k3.ai.assistant.avatar.rememberAvatarViewModel
import app.m1k3.ai.assistant.chat.ChatScreenViewModel
import app.m1k3.ai.assistant.chat.collectAsState
import app.m1k3.ai.assistant.chat.greeterOnThisPhone
import app.m1k3.ai.assistant.chat.isReady
import app.m1k3.ai.assistant.database.MaDatabase
import app.m1k3.ai.assistant.design.haptics.ProvideTouchFeedback
import app.m1k3.ai.assistant.design.theme.MaTheme
import app.m1k3.ai.assistant.design.tokens.LocalReadingMode
import app.m1k3.ai.assistant.eval.EvalHarness
import app.m1k3.ai.assistant.history.ChatShare
import app.m1k3.ai.assistant.hud.VoiceHudHub
import app.m1k3.ai.assistant.hud.VoiceHudService
import app.m1k3.ai.assistant.navigation.Screen
import app.m1k3.ai.assistant.passages.NotesSearchStore
import app.m1k3.ai.assistant.sound.MannerlySpeaker
import app.m1k3.ai.assistant.sound.SpeakingState
import app.m1k3.ai.assistant.stt.AndroidSttEngine
import app.m1k3.ai.assistant.ui.ArtifactSheet
import app.m1k3.ai.assistant.ui.BrainFetchAsk
import app.m1k3.ai.assistant.ui.ChatScreen
import app.m1k3.ai.assistant.ui.DocumentsScreen
import app.m1k3.ai.assistant.ui.HistoryScreen
import app.m1k3.ai.assistant.ui.LicensesScreen
import app.m1k3.ai.assistant.ui.LookMedia
import app.m1k3.ai.assistant.ui.MemoriesScreen
import app.m1k3.ai.assistant.ui.OnboardingScreen
import app.m1k3.ai.assistant.ui.ScreenChange
import app.m1k3.ai.assistant.ui.SettingsScreen
import app.m1k3.ai.assistant.ui.VoiceScreen
import app.m1k3.ai.assistant.utils.Logger
import app.m1k3.ai.assistant.voice.Speaker
import app.m1k3.ai.assistant.voice.VoiceLoopController
import app.m1k3.ai.assistant.voice.runVoiceTurn
import app.m1k3.ai.domain.ai.BrainConfig
import app.m1k3.ai.domain.ai.ThinkingPolicy
import app.m1k3.ai.domain.chat.ReadingMode
import app.m1k3.ai.domain.home.HomeAsk
import app.m1k3.ai.domain.launch.LaunchShortcut
import app.m1k3.ai.domain.launch.SharedIn
import app.m1k3.ai.domain.memory.MemoryRide
import app.m1k3.ai.domain.platform.PreferenceKeys
import app.m1k3.ai.domain.platform.PreferencesStoreInterface
import app.m1k3.ai.domain.voice.VoiceControls
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import org.koin.core.parameter.parametersOf
import app.m1k3.ai.assistant.chat.isQuietChat

/**
 * M1K3 - MainActivity
 *
 * Chat is the app. One NavigationStack-equivalent back stack rooted on Chat;
 * Settings, Memories, Documents, Conversations, and Licenses are workspace
 * rooms pushed onto it. No drawer, no bottom nav — each destination owns its
 * own top bar (see macos/M1K3iOSApp/RootView.swift for the shape this mirrors).
 *
 * Minimalist demo showcasing:
 * - Privacy-first architecture (on-device chat; user-initiated network only — see ADR-0006)
 * - Encrypted database foundation
 * - Beautiful Material 3 design
 * - Full Koin DI with koinViewModel()
 */
class MainActivity : ComponentActivity() {
    companion object {
        /**
         * How long M1K3 spent behind other apps, measured as it comes back and taken once by the chat (TimeAway.Absence).
         * Kev + claude-opus-5.5, 2026-12-17: "new chat after time away please pal".
         */
        val away = app.m1k3.ai.domain.chat.TimeAway.Absence()

        private val _sharedText = MutableStateFlow<String?>(null)
        val sharedText: StateFlow<String?> = _sharedText.asStateFlow()

        fun consumeSharedText(): String? {
            val text = _sharedText.value
            _sharedText.value = null
            return text
        }

        /** M1K3 Home's facts for the pending ask (TurnFacts); taken once, with its text. */
        @Volatile
        private var pendingFacts: String? = null

        fun consumeTurnFacts(): String? = pendingFacts.also { pendingFacts = null }

        /**
         * Whether the pending text is the person's own words (typed on M1K3 Home) and not text
         * another app shared; taken once, with its text. Only their own words can be a say-so
         * that keeps a memory (2026-12-07).
         */
        @Volatile
        private var pendingOwnWords: Boolean = false

        fun consumeOwnWords(): Boolean = pendingOwnWords.also { pendingOwnWords = false }

        // Launcher shortcuts and the phone's card. Kev + claude-opus-5.5, 2026-12-05, for these
        // lines and the ones marked "shortcut" or "card" below; Prior: Unknown (this file is unsigned).
        // Context: Kev's goal: "Notifications / OS HUD and Audio Playing, Background support, Launcher
        // Support". Confidence 0.7: the shortcut and the card are phone checks.
        private val _shortcut = MutableStateFlow<LaunchShortcut?>(null)

        /** A launcher shortcut that opened M1K3 and is not acted on yet. */
        val shortcut: StateFlow<LaunchShortcut?> = _shortcut.asStateFlow()

        fun consumeShortcut(): LaunchShortcut? = _shortcut.value.also { _shortcut.value = null }

        /** Set when a Talk action came from somewhere other than the home screen: voice mode opens paused. */
        @Volatile
        private var voicePaused = false

        fun consumeVoicePaused(): Boolean = voicePaused.also { voicePaused = false }

        /**
         * Set when voice mode was opened by the Talk shortcut or the phone's assist trigger, not by a tap inside
         * M1K3: the person has asked to be heard now, so M1K3 does not say hello first (ADR 0011).
         */
        @Volatile
        private var voiceByShortcut = false

        fun consumeVoiceByShortcut(): Boolean = voiceByShortcut.also { voiceByShortcut = false }

        private val _askFocus = MutableStateFlow(false)

        /** True while the Ask shortcut wants the keyboard on the chat's composer, until the composer takes it. */
        val askFocus: StateFlow<Boolean> = _askFocus.asStateFlow()

        fun requestAskFocus() {
            _askFocus.value = true
        }

        fun consumeAskFocus() {
            _askFocus.value = false
        }

        /** Set when Look was pressed on M1K3 Home: the chat opens its Look panel once. */
        private val _lookAsked = MutableStateFlow(false)
        val lookAsked: StateFlow<Boolean> = _lookAsked.asStateFlow()

        fun requestLook() {
            _lookAsked.value = true
        }

        fun consumeLook() {
            _lookAsked.value = false
        }
    }

    private val notesSearch: NotesSearchStore by inject()
    private val hudHub: VoiceHudHub by inject()
    private val speakingState: SpeakingState by inject()
    private val logger = Logger.withTag("MainActivity")

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // A photo left by a run that died mid-capture goes; a restored run may still be owed its own.
        if (savedInstanceState == null) LookMedia.clearLent(this)
        // A chat shared earlier left one unencrypted copy for the app that was picked: it does
        // not outlive the next fresh open of M1K3 (ChatShare, 2026-12-07).
        if (savedInstanceState == null) ChatShare.clear(this)

        // Enable edge-to-edge with explicit dark system bar styles.
        //
        // SystemBarStyle.dark(Color.TRANSPARENT) means:
        //   - Status bar  : transparent, icons are always WHITE (light content)
        //   - Nav bar     : transparent, icons are always WHITE
        //
        // We do NOT use SystemBarStyle.auto() because that injects a translucent
        // dark scrim behind the nav bar on light-content screens, which breaks our
        // AMOLED black immersive design. Our background (#000000) already provides
        // sufficient contrast for gesture handles.
        //
        // enforceContrast = false suppresses the API 29+ automatic dark scrim that
        // the OS would otherwise draw over a fully transparent nav bar.
        //
        // MurphySig: https://murphysig.dev — API 21-36 confirmed approach.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )

        // Koin and the log file start in M1K3Application (once per process, before any entry).

        // The notes model: loaded when its file is here, picked up again when a fetch the person
        // accepted is unfinished, and otherwise left alone. Until 2026-12-11 this line FETCHED the
        // file, at every launch, with nothing shown (Kev: "downloads should be handled via the
        // user accepting them").
        notesSearch.start()

        // A recreated activity (rotation) or a Recents relaunch carries the old intent: not a new share, a
        // new ask or a new shortcut.
        // Review: Kev + claude-fable-5.2, 2026-12-16 — the share is under the same guard now (it was read
        // again on every recreation: text shared on a cold start was asked a second time when the phone
        // was turned), and its text is read by SharedIn, which also takes a selection ("Ask M1K3").
        // Confidence 0.8: asked once across two turns of the emulator's screen; on no phone.
        val freshLaunch = savedInstanceState == null && (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) == 0
        if (freshLaunch) {
            handleShareIntent(intent)
            handleHomeAsk(intent)
            handleShortcut(intent)
        }

        // card: the phone's card comes up when M1K3 speaks or voice mode opens (the service then
        // follows it, and ends itself when nothing is left to show).
        // Only while M1K3 is in front (code review, 2026-12-17, Kev + claude-opus-5.5): a start from behind cannot be
        // given the microphone, and asking from there is what took it away on Kev's Pixel. Coming back to the front
        // starts it again with the card on screen, so the microphone is asked for afresh; behind, the running
        // service follows the cards itself.
        lifecycleScope.launch {
            repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
                VoiceHudService
                    .cards(hudHub, speakingState)
                    .collect { card -> if (card != null) VoiceHudService.startIfWanted(this@MainActivity, front = true) }
            }
        }

        // tools/eval/android's launch contract — a strict no-op on an ordinary
        // launch (no m1k3.eval.* extras); see EvalHarness's KDoc for why this
        // must run BEFORE the normal setContent below, not alongside it.
        if (EvalHarness
                .installFromIntent(this, intent)
        ) {
            return
        }

        setContent {
            MaApp()
        }
    }

    override fun onStart() {
        super.onStart()
        // Measured here, as M1K3 comes back, so time spent in it afterwards (Settings, History) is not time away.
        away.back(at = kotlin.time.Clock.System.now().toEpochMilliseconds())
    }

    override fun onStop() {
        super.onStop()
        // A turn of the phone stops and starts the activity in a moment: that is not time away, and is read as none.
        away.left(at = kotlin.time.Clock.System.now().toEpochMilliseconds())
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShareIntent(intent)
        handleHomeAsk(intent)
        handleShortcut(intent)
    }

    /** shortcut: Talk or Ask from the launcher. */
    private fun handleShortcut(intent: Intent?) {
        val shortcut = LaunchShortcut.from(intent?.action, intent?.component?.className) ?: return
        // MainActivity is exported, so any app in front can send Talk: only the private alias opens the mic at once.
        val fromLauncher = LaunchShortcut.listensAtOnce(intent?.component?.className)
        logger.i { "Opened from the $shortcut shortcut (through M1K3's own entry: $fromLauncher)" }
        if (shortcut == LaunchShortcut.TALK) {
            voicePaused = !fromLauncher
            voiceByShortcut = true
        }
        _shortcut.value = shortcut
        // Acted on once: a rotation or a return from Recents must not open it again. The assist
        // entry is told by its component, not its action, so the component goes too, and with it
        // everything the system attached to the launch: M1K3 keeps nothing the trigger handed over.
        // Review: Kev + claude-fable-5.2, 2026-12-07 — the phone's assist trigger is Talk
        // (LaunchShortcut.ASSIST_ENTRY; ADR 0011). Confidence 0.75: seen on the emulator's Android 16.
        val viaAssist = intent?.component?.className == LaunchShortcut.ASSIST_ENTRY
        val acted = if (viaAssist) Intent(Intent.ACTION_MAIN) else Intent(intent).setAction(Intent.ACTION_MAIN)
        setIntent(acted.setClass(this, MainActivity::class.java))
    }

    /**
     * An ask typed on M1K3 Home, through the private `.HomeAsk` alias: sent like a
     * share, then the intent is cleared so a rotation or Recents can't send it twice.
     * Kev + claude-opus-5.5, 2026-12-06 (M1K3 Home). Confidence 0.8.
     */
    private fun handleHomeAsk(intent: Intent?) {
        val text =
            HomeAsk.textFrom(
                component = intent?.component?.className,
                text = intent?.getStringExtra(HomeAsk.EXTRA_TEXT),
            ) ?: return
        logger.i { "Asked from M1K3 Home (${text.length} chars)" }
        pendingFacts =
            HomeAsk.factsFrom(
                component = intent?.component?.className,
                facts = intent?.getStringExtra(HomeAsk.EXTRA_FACTS),
            )
        pendingOwnWords = true
        _sharedText.value = text
        setIntent(
            Intent(intent).setAction(Intent.ACTION_MAIN).apply {
                removeExtra(HomeAsk.EXTRA_TEXT)
                removeExtra(HomeAsk.EXTRA_FACTS)
            },
        )
    }

    /** Text from another app: Share, or "Ask M1K3" over a selection ([SharedIn]). */
    private fun handleShareIntent(intent: Intent?) {
        // Another app packed these extras, and one packed badly throws as it is opened: that is no text,
        // not a crash on the way in.
        val text =
            runCatching {
                SharedIn.text(
                    action = intent?.action,
                    mimeType = intent?.type,
                    sent = intent?.getStringExtra(Intent.EXTRA_TEXT),
                    selected = intent?.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT),
                )
            }.getOrNull() ?: return
        logger.i { "Received text from another app (${text.length} chars)" }
        // Another app's text never carries a home ask's facts (pre-push review, 2026-12-06), and is
        // never the person's own words.
        pendingFacts = null
        pendingOwnWords = false
        _sharedText.value = text
    }
}

/**
 * One of M1K3's screens, on a backing of its own. Without one a screen is drawn straight onto whatever is
 * under it, and while two screens change places (a back swipe most of all) the one behind shows through
 * the one in front: Settings with the chat's words between its rows.
 * Kev + claude-fable-5.2, 2026-12-17 (seen frame by frame in a recording of the emulator). Prior: Unknown.
 */
private fun NavGraphBuilder.screen(
    route: String,
    arguments: List<NamedNavArgument> = emptyList(),
    deepLinks: List<NavDeepLink> = emptyList(),
    content: @Composable AnimatedContentScope.(NavBackStackEntry) -> Unit,
) = composable(route, arguments = arguments, deepLinks = deepLinks) { entry ->
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { content(entry) }
}

/**
 * MaApp - Main application composable with initialization management
 *
 * Uses InitializationViewModel to handle database and knowledge base setup.
 * Shows loading, success, or error states based on initialization progress.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MaApp() {
    // One theme decision, made once, at the true root — every branch below
    // (onboarding, loading, error, the real app) used to reach for its own
    // MaTheme, or none at all, and the composables in between (this Box) had
    // no Surface to paint on, so they fell through to the native window
    // background instead of M1K3's dark scheme (finding: "no theme
    // decision" — macos/docs/DESIGN_DOCTRINE.md principle 4).
    MaTheme(accent = app.m1k3.ai.assistant.design.theme.rememberSystemAccent()) {
        androidx.compose.material3.Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            // Every button under here is felt and heard (design/feedback/TouchFeel.kt).
            ProvideTouchFeedback { MaAppBody() }
        }
    }
}

@Composable
private fun MaAppBody() {
    val prefs = koinInject<app.m1k3.ai.assistant.platform.PreferencesStoreInterface>()
    // Saveable, not just remembered: the pref turns true when the brain lands, while the person
    // is still on the setup step. A rotation or a dark-mode switch there must keep the setup
    // step up until "Say hello", not re-read the pref and open the chat by itself.
    var onboardingComplete by androidx.compose.runtime.saveable.rememberSaveable {
        mutableStateOf(
            prefs.getBoolean(PreferenceKeys.ONBOARDING_COMPLETE, false),
        )
    }

    if (!onboardingComplete) {
        OnboardingScreen(
            onComplete = { onboardingComplete = true },
        )
        return
    }

    val initViewModel = koinViewModel<InitializationViewModel>()
    // collectAsStateWithLifecycle stops collection when the app is backgrounded,
    // preventing wasted work during the init flow while the screen is off.
    val initState by initViewModel.state.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        initViewModel.initialize()
    }

    when (val state = initState) {
        is InitializationState.NotStarted -> {
            // Show nothing or splash
        }

        is InitializationState.Loading -> {
            // TODO: Create proper loading screen
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(state.message, style = MaterialTheme.typography.bodyLarge)
            }
        }

        is InitializationState.Success -> {
            MaAppContent()
        }

        is InitializationState.Error -> {
            // TODO: Create proper error screen with retry
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Initialization failed: ${state.message}")
                    TextButton(onClick = { initViewModel.retry() }) {
                        Text("Retry")
                    }
                }
            }
        }
    }
}

/**
 * MaAppContent - Main app UI after successful initialization.
 *
 * One NavigationStack-equivalent back stack rooted on Chat. No app-level
 * Scaffold/drawer — every destination owns its own top bar.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MaAppContent() {
    val database = koinInject<MaDatabase>()

    MaTheme(accent = app.m1k3.ai.assistant.design.theme.rememberSystemAccent()) {
        val navController = rememberNavController()
        val appAvatarVM = rememberAvatarViewModel()

        CompositionLocalProvider(LocalSharedAvatarVM provides appAvatarVM) {
            // shortcut: Talk opens voice mode, Ask brings the chat back with the keyboard up.
            // A share or a home ask that arrives on another screen brings the chat forward to answer it.
            val pendingText by MainActivity.sharedText.collectAsStateWithLifecycle()
            LaunchedEffect(pendingText) {
                if (pendingText != null && navController.currentDestination?.route != Screen.Chat.route) {
                    navController.popBackStack(Screen.Chat.route, inclusive = false)
                }
            }
            val shortcut by MainActivity.shortcut.collectAsStateWithLifecycle()
            LaunchedEffect(shortcut) {
                when (MainActivity.consumeShortcut()) {
                    LaunchShortcut.TALK -> {
                        if (navController.currentDestination?.route != Screen.VoiceMode.route) {
                            navController.navigate(Screen.VoiceMode.route) {
                                popUpTo(Screen.Chat.route)
                                launchSingleTop = true
                            }
                        } else {
                            // Voice mode is open already and nothing new opens to read these: left set, they
                            // would be read by the next opening, from inside the app, which would then start
                            // paused or without its welcome.
                            MainActivity.consumeVoicePaused()
                            MainActivity.consumeVoiceByShortcut()
                        }
                    }

                    LaunchShortcut.ASK -> {
                        navController.popBackStack(Screen.Chat.route, inclusive = false)
                        MainActivity.requestAskFocus()
                    }

                    // M1K3 Home's gear: Settings over the chat, so Back returns to the chat.
                    LaunchShortcut.SETTINGS -> {
                        if (navController.currentDestination?.route != Screen.Settings.route) {
                            navController.navigate(Screen.Settings.route) {
                                popUpTo(Screen.Chat.route)
                                launchSingleTop = true
                            }
                        }
                    }

                    // M1K3 Home's dash and the recorder's card: the recorder over the chat, waiting. Record is
                    // still the person's to press. Signed: Kev + claude-fable-5.2, 2026-12-09. Prior: Unknown.
                    LaunchShortcut.RECORD -> {
                        if (navController.currentDestination?.route != Screen.Recorder.route) {
                            navController.navigate(Screen.Recorder.route) {
                                popUpTo(Screen.Chat.route)
                                launchSingleTop = true
                            }
                        }
                    }

                    // M1K3 Home's Look: the chat, with its Look panel open. The person still picks the picture.
                    LaunchShortcut.LOOK -> {
                        navController.popBackStack(Screen.Chat.route, inclusive = false)
                        MainActivity.requestLook()
                    }

                    null -> {}
                }
            }
            NavHost(
                navController = navController,
                startDestination = Screen.Chat.route,
                // The library's own change between screens is a 700 ms cross-fade, which reads as a
                // wait. Ours is short: the new screen comes forward a little, the old one goes.
                // Signed (these four lines and micLevel below): Kev + claude-fable-5.2, 2026-12-06.
                // Prior: Unknown. Confidence 0.6 (ScreenChange.kt).
                enterTransition = { ScreenChange.enter() },
                exitTransition = { ScreenChange.exit() },
                // Going back is one change, however it is asked for: the arrow and a back key (pop), and a
                // back swipe (predictive pop), which the library would otherwise shrink and fade.
                // Kev + claude-fable-5.2, 2026-12-17 (ScreenChange.kt).
                popEnterTransition = { ScreenChange.backEnter() },
                popExitTransition = { ScreenChange.backExit() },
                predictivePopEnterTransition = { ScreenChange.backEnter() },
                predictivePopExitTransition = { swipeEdge -> ScreenChange.backExit(swipeEdge) },
            ) {
                screen(Screen.Chat.route) {
                    // Read when the chat comes on screen, like the face: Settings is another
                    // destination, so a new reading mode is seen on the way back.
                    val readingPrefs = koinInject<app.m1k3.ai.domain.platform.PreferencesStoreInterface>()
                    val readingMode =
                        remember {
                            ReadingMode.fromKey(
                                readingPrefs.getString(ReadingMode.PREF_KEY, null),
                            )
                        }
                    CompositionLocalProvider(LocalReadingMode provides readingMode) {
                        ChatScreen(
                            onNavigateToSettings = { navController.navigate(Screen.Settings.route) },
                            onNavigateToVoiceMode = { navController.navigate(Screen.VoiceMode.route) },
                            onNavigateToRecorder = { navController.navigate(Screen.Recorder.route) },
                            projectId = "default",
                        )
                    }
                }

                screen(Screen.VoiceMode.route) {
                    // Same ChatScreenViewModel instance Chat is using — a voice
                    // turn runs through the exact path typed chat uses
                    // (runVoiceTurn), no second turn mechanism.
                    val chatViewModel =
                        koinViewModel<ChatScreenViewModel>(
                            viewModelStoreOwner = navController.getBackStackEntry(Screen.Chat.route),
                        ) { parametersOf("default") }
                    val context = LocalContext.current
                    val speaker = koinInject<Speaker>()
                    val scope = rememberCoroutineScope()
                    val sttEngine = remember { AndroidSttEngine(context) }
                    val controller =
                        remember {
                            VoiceLoopController(
                                stt = sttEngine,
                                speaker = speaker,
                                runTurn = { question ->
                                    runVoiceTurn(
                                        question = question,
                                        uiState = chatViewModel.uiState,
                                        updateInputText = chatViewModel::updateInputText,
                                        sendMessage = chatViewModel::sendMessage,
                                        early = ::sayEarly,
                                    )
                                },
                                stopTurn = chatViewModel::stopGeneration,
                                quietChat = { chatViewModel.uiState.value.messages.isQuietChat() },
                                scope = scope,
                            )
                        }
                    DisposableEffect(Unit) {
                        // While this screen is up its loop speaks the answers; chat must not speak them too.
                        chatViewModel.voiceModeActive = true
                        onDispose {
                            chatViewModel.voiceModeActive = false
                            sttEngine.release()
                        }
                    }
                    // card: the phone's card follows this loop and its buttons drive it.
                    val hud = koinInject<VoiceHudHub>()
                    LaunchedEffect(controller) { controller.state.collect { hud.voice.value = it } }
                    // A call or headphones out stopped M1K3: pause, rather than reopen the mic as if it had been heard.
                    val mannerly = koinInject<MannerlySpeaker>()
                    LaunchedEffect(controller) { mannerly.interruptions.collect { controller.pause() } }
                    DisposableEffect(controller) {
                        hud.controls =
                            object : VoiceHudHub.VoiceControls {
                                override fun stop() = controller.interrupt()

                                override fun talk() {
                                    controller.begin()
                                }

                                override fun mute() = controller.mute()

                                override fun end() {
                                    controller.exit()
                                    if (navController.currentDestination?.route == Screen.VoiceMode.route) navController.navigateUp()
                                }
                            }
                        onDispose {
                            hud.controls = null
                            hud.voice.value = null
                        }
                    }
                    // How this opening of voice mode came about is read once and kept through a turn of the
                    // phone: a paused opening does not start listening because the screen was rebuilt.
                    val autoListen = rememberSaveable { !MainActivity.consumeVoicePaused() }
                    val byShortcut = rememberSaveable { MainActivity.consumeVoiceByShortcut() }
                    // M1K3 says a few words as voice mode opens from inside the app (Greeting), then listens.
                    // Only the name the person gave is said, and the hello is counted when it was spoken.
                    val helloPrefs: PreferencesStoreInterface = koinInject()
                    val voiceGreeter = remember(helloPrefs) { greeterOnThisPhone(helloPrefs) }
                    val chatState by chatViewModel.collectAsState()
                    // Thinking in voice mode, switched on the screen itself and only while the brain thinks
                    // (VoiceControls.think). Each turn reads it as it starts, so a switch takes the next answer.
                    var voiceThinks by remember { mutableStateOf(ThinkingPolicy.voiceThinks) }
                    VoiceScreen(
                        controller = controller,
                        onExit = { navController.navigateUp() },
                        autoListen = autoListen,
                        brainReady = chatState.engineState.isReady,
                        micLevel = sttEngine.level,
                        speechOverNetwork = sttEngine.mayUseNetwork,
                        welcome =
                            if (byShortcut) {
                                null
                            } else {
                                { voiceGreeter.voice(helloPrefs.getString(PreferenceKeys.USER_NAME, null)) }
                            },
                        onWelcomed = voiceGreeter::said,
                        think =
                            VoiceControls.think(
                                brainThinks = ThinkingPolicy.enabled(chatState.currentModel),
                                voiceThinks = voiceThinks,
                            ),
                        onThink = { on ->
                            voiceThinks = on
                            ThinkingPolicy.voiceThinks = on
                            helloPrefs.setBoolean(ThinkingPolicy.VOICE_PREF_KEY, on)
                        },
                        audible = koinInject<SpeakingState>().audible,
                        // The last answer's follow-up, once it is whole (Kev, 2026-12-18: "in chat and voice mode").
                        followUp =
                            chatState.messages
                                .lastOrNull()
                                ?.takeIf { !it.isUser }
                                ?.followUp,
                        onFollowUp = controller::choose,
                    )
                    // A page a spoken ask made opens over voice mode, as it would over the chat (madePage): voice
                    // says it is on screen, so it has to be. Kev, build 19: "Artefacts should automatically open".
                    chatState.openArtifact?.let { page -> ArtifactSheet(artifact = page, onClose = chatViewModel::closeArtifact) }
                }

                screen(Screen.Settings.route) {
                    // Same ChatScreenViewModel instance Chat is using (Chat's back
                    // stack entry never pops while Settings is pushed on top), so
                    // picking a brain here calls the exact mechanism the in-chat
                    // model picker uses — no second source of truth.
                    val chatViewModel =
                        koinViewModel<ChatScreenViewModel>(
                            viewModelStoreOwner = navController.getBackStackEntry(Screen.Chat.route),
                        ) { parametersOf("default") }
                    val chatUiState by chatViewModel.collectAsState()
                    // A pick here that needs a file asks first, on this screen (the chat's own ask
                    // is under Settings and would not be seen).
                    BrainFetchAsk(
                        ask = chatUiState.fetchAsk,
                        onYes = chatViewModel::acceptFetch,
                        onNo = chatViewModel::declineFetch,
                    )
                    SettingsScreen(
                        currentModel = chatUiState.currentModel,
                        brainDownload = chatUiState.modelDownload,
                        onSelectBrain = { model -> chatViewModel.switchModel(model) },
                        onNavigateToMemories = { navController.navigate(Screen.Memories.route) },
                        onNavigateToDocuments = { navController.navigate(Screen.Documents.route) },
                        onNavigateToRecorder = { navController.navigate(Screen.Recorder.route) },
                        onNavigateToConversations = { navController.navigate(Screen.History.route) },
                        onNavigateToLicenses = { navController.navigate(Screen.Licenses.route) },
                    )
                }

                screen(Screen.Memories.route) {
                    // The chat's own view model, for the brain in use: one that keeps memories but
                    // does not answer with them is named on the screen (MemoryRide, ADR 0012).
                    val chatViewModel =
                        koinViewModel<ChatScreenViewModel>(
                            viewModelStoreOwner = navController.getBackStackEntry(Screen.Chat.route),
                        ) { parametersOf("default") }
                    val chatUiState by chatViewModel.collectAsState()
                    MemoriesScreen(
                        onBack = { navController.navigateUp() },
                        unusedBy =
                            MemoryRide.unusedBy(
                                BrainConfig
                                    .tierFor(chatUiState.currentModel),
                            ),
                    )
                }

                screen(Screen.Documents.route) {
                    // "Ask about this" puts the document in the chat's hand and goes back to the
                    // chat, past Settings: every question there is read from it until it is put down.
                    val chatViewModel =
                        koinViewModel<ChatScreenViewModel>(
                            viewModelStoreOwner = navController.getBackStackEntry(Screen.Chat.route),
                        ) { parametersOf("default") }
                    DocumentsScreen(
                        onBack = { navController.navigateUp() },
                        onAsk = { id, title ->
                            chatViewModel.readDocument(id, title)
                            navController.popBackStack(Screen.Chat.route, inclusive = false)
                        },
                    )
                }

                // The recorder (Kev, 2026-12-09: "would love a recorder with a beautiful visualizer,
                // transcription, and everything pushed into memory"). It opens waiting: nothing is
                // recorded until Record is pressed there.
                screen(Screen.Recorder.route) {
                    app.m1k3.ai.assistant.ui.recorder
                        .RecorderScreen(onBack = { navController.navigateUp() })
                }

                screen(Screen.History.route) {
                    // The chat's own view model (as Settings takes it): a chat picked here is opened
                    // in the chat and carried on there. Until 2026-12-07 a tap led to a placeholder.
                    val chatViewModel =
                        koinViewModel<ChatScreenViewModel>(
                            viewModelStoreOwner = navController.getBackStackEntry(Screen.Chat.route),
                        ) { parametersOf("default") }
                    HistoryScreen(
                        projectId = "default",
                        onBackClick = { navController.navigateUp() },
                        onConversationClick = { conversationId ->
                            // Not opened while an answer is being written: stay here, on the list.
                            if (chatViewModel.openConversation(conversationId)) {
                                navController.popBackStack(Screen.Chat.route, inclusive = false)
                            }
                        },
                    )
                }

                screen(Screen.Licenses.route) {
                    LicensesScreen(onBack = { navController.navigateUp() })
                }
            }
        }
    }
}
