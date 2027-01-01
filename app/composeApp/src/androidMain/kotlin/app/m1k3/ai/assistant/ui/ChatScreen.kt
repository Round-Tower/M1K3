package app.m1k3.ai.assistant.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.UnfoldMore
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.currentStateAsState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.m1k3.ai.assistant.MainActivity
import app.m1k3.ai.assistant.app.InitializationViewModel
import app.m1k3.ai.assistant.avatar.AvatarActivity
import app.m1k3.ai.assistant.avatar.ChatBackdrop
import app.m1k3.ai.assistant.avatar.EmotionDetector
import app.m1k3.ai.assistant.avatar.FoxForce
import app.m1k3.ai.assistant.avatar.LocalSharedAvatarVM
import app.m1k3.ai.assistant.avatar.ToolEmotionMap
import app.m1k3.ai.assistant.avatar.WORDMARK_HEIGHT_FRACTION
import app.m1k3.ai.assistant.avatar.foxSteering
import app.m1k3.ai.assistant.chat.ChatMessage
import app.m1k3.ai.assistant.chat.ChatScreenViewModel
import app.m1k3.ai.assistant.chat.ContextWindowState
import app.m1k3.ai.assistant.chat.ChatSurface
import app.m1k3.ai.assistant.chat.EngineState
import app.m1k3.ai.assistant.chat.chatSurface
import app.m1k3.ai.assistant.chat.GenerationState
import app.m1k3.ai.assistant.chat.ModelDownloadState
import app.m1k3.ai.assistant.chat.brainArrival
import app.m1k3.ai.assistant.chat.collectAsState
import app.m1k3.ai.assistant.chat.isGenerating
import app.m1k3.ai.assistant.chat.isInputEnabled
import app.m1k3.ai.assistant.chat.isQuietChat
import app.m1k3.ai.assistant.chat.leftByBrainChange
import app.m1k3.ai.assistant.chat.isReady
import app.m1k3.ai.assistant.chat.toEmoji
import app.m1k3.ai.assistant.chat.toUserMessage
import app.m1k3.ai.assistant.design.components.BrainArrivalRow
import app.m1k3.ai.assistant.design.components.LocalOpenArtifact
import app.m1k3.ai.assistant.design.components.LocalOpenWebSource
import app.m1k3.ai.assistant.design.components.M1K3Wordmark
import app.m1k3.ai.assistant.design.components.MaChatBubbleAI
import app.m1k3.ai.assistant.design.components.MaChatBubbleUser
import app.m1k3.ai.assistant.design.components.ThinkingPill
import app.m1k3.ai.assistant.design.components.ToolCallPill
import app.m1k3.ai.assistant.design.components.brainArrivalFacts
import app.m1k3.ai.assistant.design.feedback.clickableFelt
import app.m1k3.ai.assistant.design.feedback.feel
import app.m1k3.ai.assistant.design.feedback.feelChange
import app.m1k3.ai.assistant.design.haptics.rememberHapticFeedback
import app.m1k3.ai.assistant.design.theme.MaTheme
import app.m1k3.ai.assistant.design.tokens.MaColors
import app.m1k3.ai.assistant.design.tokens.MaRadius
import app.m1k3.ai.assistant.design.tokens.MaSpacing
import app.m1k3.ai.assistant.design.tokens.MaTypography
import app.m1k3.ai.assistant.ui.components.ChatContextBar
import app.m1k3.ai.assistant.ui.components.ChatContextBarState
import app.m1k3.ai.assistant.ui.components.ChatInputBar
import app.m1k3.ai.assistant.ui.components.ReadingChip
import app.m1k3.ai.assistant.ui.components.ChatInputBarContainer
import app.m1k3.ai.assistant.ui.components.ChatMessageList
import app.m1k3.ai.assistant.ui.components.ContextWindowIndicator
import app.m1k3.ai.assistant.ui.components.GreetingLine
import app.m1k3.ai.domain.ai.BigEngineChoice
import app.m1k3.ai.domain.ai.LlmModel
import app.m1k3.ai.domain.ai.M1K3Tier
import app.m1k3.ai.domain.ai.SystemBrainResolver
import app.m1k3.ai.domain.ai.ThinkingPolicy
import app.m1k3.ai.domain.avatar.FaceChoice
import app.m1k3.ai.domain.chat.BrainArrival
import app.m1k3.ai.domain.chat.BrainWordmark
import app.m1k3.ai.domain.chat.ChatError
import app.m1k3.ai.domain.chat.LinkOpenPolicy
import app.m1k3.ai.domain.platform.PreferencesStoreInterface
import app.m1k3.ai.domain.recorder.RecorderCopy
import app.m1k3.ai.domain.settings.SettingsCopy
import app.m1k3.ai.domain.sound.Touch
import app.m1k3.ai.domain.stt.SpeechWhere
import app.m1k3.ai.domain.stt.SttState
import app.m1k3.ai.domain.stt.isListening
import org.jetbrains.compose.ui.tooling.preview.Preview
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf
import androidx.compose.runtime.collectAsState as collectFlowAsState

/**
 * M1K3 AI - Chat Screen
 *
 * Beautiful chat interface with live AI responses.
 * 100% local inference - privacy first!
 *
 * **Architecture:**
 * - Uses ChatScreenViewModel for state management
 * - Delegates to extracted components (ChatInputBar, ChatBackdrop, etc.)
 * - Minimal UI logic - ViewModel handles business logic
 *
 * **Responsibilities:**
 * - Compose UI layout
 * - Event delegation to ViewModel
 * - Avatar state synchronization
 *
 * Review: Kev + claude-sonnet-5-6, 2026-12-31: no bright face, success buzz or long-work permission ask in a quiet
 * chat (#1045). Prior: Unknown. Confidence 0.6: not seen on a screen.
 * Review: Kev + claude-sonnet-5-6, 2026-12-31: a failed brain no longer covers a quiet chat or strands an ask from
 * Home ([chatSurface]); no new-chat warning for a quiet chat. Confidence 0.6: the screen is not seen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    onNavigateToSettings: () -> Unit = {},
    onNavigateToVoiceMode: () -> Unit = {},
    onNavigateToRecorder: () -> Unit = {},
    onClearConversationClick: (() -> Unit)? = null,
    projectId: String = "default",
) {
    rememberCoroutineScope()
    val listState = rememberLazyListState()
    val context = LocalContext.current
    val viewModel =
        koinViewModel<ChatScreenViewModel> {
            parametersOf(projectId)
        }

    // Avatar state management - use shared app-level ViewModel from CompositionLocal
    val avatarVM = LocalSharedAvatarVM.current

    val uiState by viewModel.collectAsState()
    var inputFocused by remember { mutableStateOf(false) }
    val haptics = rememberHapticFeedback()

    // Speech-to-Text engine
    val sttEngine = rememberSpeechEngine()
    val recordings: app.m1k3.ai.assistant.recorder.FileRecordingShelf = org.koin.compose.koinInject()
    val sttState by sttEngine.state.collectFlowAsState()
    val speechOverNetwork by sttEngine.mayUseNetwork.collectFlowAsState()

    // Cleanup STT on dispose
    DisposableEffect(sttEngine) {
        onDispose { sttEngine.release() }
    }

    // Back on screen, by any way back (the arrow, the gesture, a chat picked in the history): if
    // the chat that was open was deleted there meanwhile, an empty new one takes its place.
    LaunchedEffect(Unit) { viewModel.ensureChatStillThere() }

    // In front again: after an hour behind other apps the chat gives way to a new one (Kev, 2026-12-17: "new chat
    // after time away please pal"); a return within the app (History, Settings) is not time away, since the
    // leaving is taken once. An empty chat left open since yesterday says today's hello.
    LifecycleResumeEffect(Unit) {
        app.m1k3.ai.assistant.MainActivity.away
            .take()
            ?.let { viewModel.freshAfterTimeAway(awayMs = it) }
        viewModel.helloForToday()
        onPauseOrDispose { }
    }

    // When STT produces a result, populate the input field
    LaunchedEffect(sttState) {
        when (val state = sttState) {
            is SttState.Result -> {
                haptics.success()
                viewModel.updateInputText(state.text)
            }

            is SttState.Error -> {
                haptics.error()
            }

            else -> {}
        }
    }

    // onClearConversationClick wired below — button placed in input row

    // M1K3's voice making a sound (SpeakingState.audible): the face talks then, and only then.
    val audible by org.koin.compose.koinInject<app.m1k3.ai.assistant.sound.SpeakingState>().audible.collectAsState()
    val heardNow = rememberUpdatedState(audible)
    if (avatarVM != null) {
        LaunchedEffect(audible) {
            if (audible) {
                avatarVM.startSpeaking()
            } else if (avatarVM.currentActivity == AvatarActivity.SPEAKING && !uiState.generationState.isGenerating) {
                // A gap between two sentences is not the end: settle only once the voice has stayed quiet.
                kotlinx.coroutines.delay(800)
                avatarVM.returnToIdle()
            }
        }
    }

    // Long work says when it is ready (WorkService) only where M1K3 may post a notification: asked once, at the first
    // long ask, when the reason is plain. Kev, build 19: "Background work notification". Kev + claude-opus-5.5, 2026-12-17.
    val askNotifications =
        androidx.activity.compose.rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
        ) { granted -> app.m1k3.ai.assistant.utils.Logger.withTag("ChatScreen").i { "Notifications for long work: granted=$granted" } }
    val lastAsk = uiState.messages.lastOrNull { it.isUser }?.text
    LaunchedEffect(uiState.generationState is GenerationState.Thinking, lastAsk) {
        if (uiState.generationState !is GenerationState.Thinking || lastAsk == null) return@LaunchedEffect
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) return@LaunchedEffect
        if (app.m1k3.ai.domain.chat.LongWork.of(lastAsk) == null) return@LaunchedEffect
        // No ask to be told about long work after clear words, or in a quiet chat.
        if (app.m1k3.ai.domain.care.CrisisReply.cue(lastAsk) != null || uiState.messages.isQuietChat()) return@LaunchedEffect
        val granted =
            androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
        val asked = context.getSharedPreferences(WORK_PREFS, android.content.Context.MODE_PRIVATE)
        if (granted || asked.getBoolean(ASKED_NOTIFICATIONS, false)) return@LaunchedEffect
        // Marked as asked only once the ask is on screen: one that could not be shown is asked again next time.
        runCatching { askNotifications.launch(android.Manifest.permission.POST_NOTIFICATIONS) }
            .onSuccess { asked.edit().putBoolean(ASKED_NOTIFICATIONS, true).apply() }
    }

    // No bright face and no success buzz in a chat that has had the fixed crisis reply (the Mac's rule).
    // Kev + claude-sonnet-5-6, 2026-12-31. Prior: Unknown. Confidence 0.6: not seen on a screen.
    val quiet = uiState.messages.isQuietChat()

    // Sync avatar with generation state + haptics on state transitions
    if (avatarVM != null) {
        LaunchedEffect(uiState.generationState) {
            when (val genState = uiState.generationState) {
                is GenerationState.Thinking -> {
                    avatarVM.startThinking()
                }

                is GenerationState.Streaming -> {
                    // Writing, not talking: the mouth moves for M1K3's voice alone (the effect on [audible] below).
                    chatFaceWhileWriting(genState)?.takeIf { it != avatarVM.currentActivity }?.let(avatarVM::setActivity)
                    // Real-time emotion detection from streaming text —
                    // avatar reacts to what the model is saying as it generates.
                    // Detect directly (not processMessage) to avoid polluting
                    // conversation history with cumulative partial fragments.
                    val detection =
                        EmotionDetector
                            .detectEmotion(genState.partialText)
                    if (!quiet && detection.confidence > 0.3f) {
                        avatarVM.setEmotion(detection.emotion, detection.intensity)
                    }
                }

                is GenerationState.Complete -> {
                    if (!quiet) {
                        haptics.success()
                        avatarVM.processMessage(genState.finalText, isUserMessage = false)
                        kotlinx.coroutines.delay(2000)
                    }
                    // An answer being read aloud keeps its face talking; the effect on [audible] settles it after.
                    if (!heardNow.value) avatarVM.returnToIdle()
                }

                is GenerationState.Failed -> {
                    haptics.error()
                    avatarVM.showError("Generation failed")
                    kotlinx.coroutines.delay(2000)
                    avatarVM.returnToIdle()
                }

                else -> {}
            }
        }
    } else {
        // No avatar VM — still fire haptics on generation events
        LaunchedEffect(uiState.generationState) {
            when (uiState.generationState) {
                is GenerationState.Complete -> {
                    if (!quiet) haptics.success()
                }

                is GenerationState.Failed -> {
                    haptics.error()
                }

                else -> {}
            }
        }
    }

    // Tool-driven avatar emotion — the avatar reacts when a tool fires.
    // Runs AFTER the Complete handler's returnToIdle delay so the emotion
    // lingers long enough for the user to see it.
    if (avatarVM != null) {
        val executedCount = uiState.toolState.executedTools.size
        LaunchedEffect(executedCount) {
            if (executedCount == 0) return@LaunchedEffect
            val latest = uiState.toolState.executedTools.lastOrNull() ?: return@LaunchedEffect
            kotlinx.coroutines.delay(2200) // let the Complete handler's returnToIdle settle
            val emotion =
                ToolEmotionMap.emotionFor(
                    toolId = latest.toolId,
                    category = null,
                    success = latest.isSuccess,
                )
            avatarVM.setEmotion(emotion, intensity = 0.9f)
        }
    }

    // Shared text (ACTION_SEND) and asks from M1K3 Home, whenever they arrive: the chat is
    // often already open when one does (it used to be read once, at first composition).
    // Above the screen below that returns early: clear words from Home are read and answered with no brain.
    val pendingText by MainActivity.sharedText.collectAsStateWithLifecycle()
    LaunchedEffect(pendingText) {
        if (pendingText != null) MainActivity.consumeSharedText()?.let { viewModel.sendSharedText(it, MainActivity.consumeTurnFacts(), ownWords = MainActivity.consumeOwnWords()) }
    }

    // Engine failed overlay — shown when model is missing or corrupt, never over the fixed crisis reply (chatSurface)
    val engineState = uiState.engineState
    if (engineState is EngineState.Failed && chatSurface(engineState, uiState.messages) == ChatSurface.NEEDS_BRAIN) {
        androidx.compose.foundation.layout.Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            androidx.compose.foundation.layout.Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier.padding(32.dp),
            ) {
                androidx.compose.material3.Text(
                    text = "M1K3 needs a model",
                    style = MaTypography.headlineSmall,
                    color = MaColors.textPrimary(),
                )
                androidx.compose.material3.Text(
                    text = engineState.error.toUserMessage(),
                    style = MaTypography.bodyMedium,
                    color = MaColors.textMuted(),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                androidx.compose.material3.Button(
                    onClick = feel { viewModel.retryEngineInit() },
                ) {
                    // The button says what it will do: load again when the file is here and whole
                    // (Big on LiteRT, since 2026-12-10), fetch otherwise. No notice lands here now:
                    // the fallback that stopped to ask for Big's llama.cpp file is gone.
                    androidx.compose.material3.Text(if (viewModel.retryLoadsWithoutFetching()) "Try again" else "Download again")
                }
            }
        }
        // "Download again" asks before it deletes or fetches, and this screen returns before the
        // chat's own ask is drawn: without this one the button did nothing to the eye (pre-push
        // review, 2026-12-11).
        BrainFetchAsk(ask = uiState.fetchAsk, onYes = viewModel::acceptFetch, onNo = viewModel::declineFetch)
        return@ChatScreen
    }

    // Initialize AI engine
    // Not a retry of a load that failed: that is the person's button.
    LaunchedEffect(Unit) {
        if (viewModel.uiState.value.engineState !is EngineState.Failed) viewModel.initializeEngine()
    }

    // Look and listen: from the eye above, or from M1K3 Home's Look button.
    var lookOpen by rememberSaveable { mutableStateOf(false) }
    val lookAsked by MainActivity.lookAsked.collectAsStateWithLifecycle()
    LaunchedEffect(lookAsked) {
        if (lookAsked) {
            lookOpen = true
            MainActivity.consumeLook()
        }
    }
    if (lookOpen) {
        LookPanel(
            viewModel = viewModel,
            currentModel = uiState.currentModel,
            onClose = { lookOpen = false },
            onOpenSettings = onNavigateToSettings,
            bigEngine = uiState.bigEngine,
        )
    }

    // Stick-to-bottom: true when the last visible item is one of the last
    // few entries, so we only auto-scroll if the user hasn't wandered up
    // to read older messages.
    val stickToBottom by remember {
        androidx.compose.runtime.derivedStateOf {
            val info = listState.layoutInfo
            val total = info.totalItemsCount
            if (total == 0) {
                true
            } else {
                val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: -1
                lastVisible >= total - 2
            }
        }
    }

    // Auto-scroll when new messages arrive (only if user is near bottom).
    LaunchedEffect(uiState.messages.size) {
        if (uiState.messages.isNotEmpty() && stickToBottom) {
            runCatching { listState.animateScrollToItem(uiState.messages.size - 1) }
        }
    }

    // Stream-stick: while tokens are streaming and the user is near bottom,
    // keep the last message pinned as new content pushes it upward.
    LaunchedEffect(uiState.generationState, uiState.messages.size) {
        if (uiState.generationState.isGenerating && stickToBottom && uiState.messages.isNotEmpty()) {
            runCatching { listState.scrollToItem(uiState.messages.size - 1) }
        }
    }

    // Chip-stick: a chip under the answer (search, read) is the list's last row, and landed behind
    // the composer. Once an answer is finished and its end is already on screen, the list's end is
    // brought up over the composer. A long answer being read from its top is left where it is.
    // Kev + claude-opus-5.5, 2026-12-15: seen on the m1k3_dev emulator. Confidence 0.6, by eye.
    LaunchedEffect(uiState.generationState.isGenerating, uiState.messages.size) {
        if (!uiState.generationState.isGenerating && stickToBottom && uiState.messages.isNotEmpty()) {
            kotlinx.coroutines.delay(CHIP_SETTLE_MS)
            val info = listState.layoutInfo
            val last = info.totalItemsCount - 1
            if (last >= 0 && info.visibleItemsInfo.any { it.index == last }) runCatching { listState.animateScrollToItem(last) }
        }
    }

    // Focus-stick: when the user taps into the input, surface the most
    // recent message so the keyboard doesn't obscure where they were.
    LaunchedEffect(inputFocused) {
        if (inputFocused && uiState.messages.isNotEmpty()) {
            runCatching { listState.animateScrollToItem(uiState.messages.size - 1) }
        }
    }

    // Dictation-into-the-field toggle — a DIFFERENT job from the toolbar's
    // full-screen "Voice mode" (below): this types by voice, it doesn't hold
    // a spoken conversation. It listens with whatever rememberSpeechEngine picked.
    val dictationToggle: (() -> Unit)? =
        if (sttEngine.isAvailable()) {
            {
                if (sttState.isListening) sttEngine.stopListening() else sttEngine.startListening()
            }
        } else {
            null
        }

    val currentBrainCaption =
        M1K3Tier
            .all()
            .find { it.model == uiState.currentModel }
            ?.displayName
            ?.removeSuffix(" M1K3")
            ?: uiState.currentModel.displayName

    val collectedAvatarState by (avatarVM?.avatarState ?: kotlinx.coroutines.flow.MutableStateFlow(null))
        .collectFlowAsState()
    val avatarState =
        collectedAvatarState ?: app.m1k3.ai.assistant.avatar
            .AvatarState()
    val preConversation = uiState.messages.none { it.isUser }
    val composing = inputFocused || uiState.inputText.isNotEmpty()
    val arrival = uiState.brainArrival()
    // The offer to be the phone's home: only on a quiet, empty chat (HomeNudge decides when). While it
    // is up it has the wordmark's place, so the two never sit on each other on a short screen.
    // Signed (the offer, and the model-with-engine lines in the brain menu): Kev + claude-fable-5.2,
    // 2026-12-06. Prior: Unknown. Confidence 0.7 (HomeNudgeCard.kt, M1K3Tier.answeredBy).
    // Review: Kev + claude-fable-5.2, 2026-12-07 — the brain menu's engine rows show on a developer's
    // build (they were a debuggable build's), a LiteRT row whose file is missing can be touched to
    // fetch it, and the Look panel is told which engine answers. Confidence 0.65: not yet seen on a phone.
    val homeNudge = rememberHomeNudge()
    val nudging =
        homeNudge.offered && preConversation && !composing && arrival == null && !sttState.isListening &&
            // "The download stopped" has that space, and is the more pressing thing to read.
            uiState.modelDownload !is ModelDownloadState.Failed
    // The offer to be the phone's assistant takes the same place, after the home's has had its turn
    // (AssistantOffer: one offer at a time). Kev + claude-fable-5.2, 2026-12-07.
    val assistantOffer = rememberAssistantOffer(homeOffered = homeNudge.offered)
    val offeringAssistant =
        assistantOffer.offered && preConversation && !composing && arrival == null && !sttState.isListening &&
            uiState.modelDownload !is ModelDownloadState.Failed
    AssistantStepsSheet(assistantOffer)

    // The face is the backdrop for the whole chat (the iPhone app's layout):
    // it sits under a see-through top bar and the transcript scrolls over it.
    // A sideways drag on an empty chat turns the fox; once there are messages the face is a
    // backdrop to read over, and the chat keeps every touch.
    val foxSteer =
        remember {
            app.m1k3.ai.assistant.avatar
                .FoxSteer()
        }
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(MaColors.bgPrimary())
                .foxSteering(foxSteer, enabled = preConversation && !composing),
    ) {
        // Read when the chat comes on screen: Settings is another destination, so a
        // new pick is seen on the way back.
        val facePrefs: PreferencesStoreInterface = org.koin.compose.koinInject()
        // The web source a person tapped, while its page is open. Not saved: a page never reopens by itself.
        var openPage by remember { mutableStateOf<String?>(null) }
        // The page or code a person tapped Open on lives in the ViewModel, so a rotation does not close its sheet and a
        // big page is never put in the saved-state Bundle.
        val openArtifact = uiState.openArtifact
        val face =
            remember {
                FaceChoice
                    .fromKey(facePrefs.getString(FaceChoice.PREF_KEY, null))
            }
        // Debug builds: the brain chip's menu can force the fox on, to measure what it costs on this phone.
        // Held in memory only, never saved (FoxForce), and shared with voice mode. FoxForce.forced is the
        // one rule, a debuggable build only (Kev + claude-opus-5.5, 2026-12-05, #945's follow-ups).
        var forceFox by FoxForce::on
        ChatBackdrop(
            face = face,
            forceFox = FoxForce.forced(context),
            steer = foxSteer,
            state = avatarState,
            // "Resident", not "free to type": the input locks during every answer, and a
            // flag that flips per turn would tear the 3D view down and build it again.
            brainReady = uiState.engineState.isReady,
            // A transcript on screen is something to read, whether or not M1K3 is still
            // writing it: the face stays back for as long as there are messages over it.
            // (The iPhone rule recedes for thinking, generating and typing; seen on the
            // Pixel, a full-bright face behind finished answers made them hard to read.)
            isReading = uiState.generationState.isGenerating || !preConversation,
            isTyping = composing,
        )
        Scaffold(
            topBar = {
                TopAppBar(
                    // No title: the wordmark lives under the face on an empty chat;
                    // once chatting, the transcript owns the screen.
                    title = {},
                    navigationIcon = {
                        IconButton(
                            // No "are you sure": nothing is deleted. The chat it leaves is kept, and
                            // is in Settings ▸ chats (until 2026-12-07 this deleted every chat).
                            onClick = feel { viewModel.startNewChat() },
                            enabled = uiState.messages.isNotEmpty() && !uiState.generationState.isGenerating,
                        ) {
                            Icon(Icons.Default.Edit, contentDescription = "New chat")
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = feel(Touch.QUIET, onNavigateToVoiceMode),
                            enabled = uiState.isInputEnabled,
                        ) {
                            Icon(Icons.Default.GraphicEq, contentDescription = "Voice mode")
                        }
                        // The recorder, waiting. Signed: Kev + claude-fable-5.2, 2026-12-09. Prior: Unknown.
                        // Kev, 2026-12-09: "a button to start it from the launcher, or main chat ui".
                        IconButton(onClick = feel(Touch.QUIET, onNavigateToRecorder)) {
                            Icon(Icons.Default.RadioButtonChecked, contentDescription = RecorderCopy.OPEN_SAYS)
                        }
                        IconButton(onClick = feel(Touch.QUIET) { lookOpen = true }) {
                            Icon(Icons.Default.Visibility, contentDescription = "Look and listen")
                        }
                        IconButton(onClick = feel(onClick = onNavigateToSettings)) {
                            Icon(Icons.Default.Settings, contentDescription = "Settings")
                        }
                    },
                    colors =
                        TopAppBarDefaults.topAppBarColors(
                            containerColor = androidx.compose.ui.graphics.Color.Transparent,
                            scrolledContainerColor = androidx.compose.ui.graphics.Color.Transparent,
                        ),
                )
            },
            containerColor = androidx.compose.ui.graphics.Color.Transparent,
        ) { scaffoldPadding ->
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(top = scaffoldPadding.calculateTopPadding()),
            ) {
                // Layer 1: Messages list (behind overlays)
                // Note: ContextWindowIndicator retired — its % lives in the
                // ChatContextBar footer now (one signal, one place).
                Column(modifier = Modifier.fillMaxSize()) {
                    // Messages list
                    // A tapped web source opens in the private page viewer, over the chat.
                    androidx.compose.runtime.CompositionLocalProvider(
                        LocalOpenWebSource provides { url -> openPage = url },
                        LocalOpenArtifact provides { artifact -> viewModel.openArtifact(artifact) },
                    ) {
                        ChatMessageList(
                            messages = uiState.messages,
                            isGenerating = uiState.generationState.isGenerating,
                            listState = listState,
                            onSpeak = { text -> viewModel.speakMessage(text) },
                            generationState = uiState.generationState,
                            // A draft, not a send: the person reads what would leave the phone first.
                            onSearchWeb = { text -> viewModel.updateInputText(text) },
                            webSearchOn = viewModel.isWebSearchOn(),
                            onReadPage = if (viewModel.canReadPages) { url -> viewModel.readSource(url) } else null,
                            canHear = { recordings.has(it.startedAt) },
                            onHear = { moment ->
                                app.m1k3.ai.assistant.ui.recorder.RecorderOpening.at = moment
                                onNavigateToRecorder()
                            },
                            onFollowUp = { words ->
                                avatarVM?.processMessage(words, isUserMessage = true)
                                viewModel.sendFollowUp(words)
                            },
                            // Not while a search or a page is being fetched: nothing is thinking yet
                            // (review, 2026-12-15: Kev + claude-opus-5.5).
                            waitingLabel =
                                SettingsCopy.THINKING_WAIT.takeIf {
                                    ThinkingPolicy.enabled(uiState.currentModel) && !uiState.toolState.isExecuting
                                },
                        )
                    }
                    openPage?.let { url -> PrivatePage(url = url, onClose = { openPage = null }) }
                    openArtifact?.let { artifact -> ArtifactSheet(artifact = artifact, onClose = { viewModel.closeArtifact() }) }
                }

                // Under the face, at the iPhone app's 66.5%: the wordmark on an empty
                // chat (gone once chatting or composing), and the brain's download
                // or wake-up while there is one. One place for that state, here.
                Column(
                    modifier =
                        Modifier
                            .fillMaxSize()
                            .padding(horizontal = MaSpacing.lg),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(MaSpacing.lg),
                ) {
                    // Anchored from the top, so the wordmark does not move when the row under it comes and goes.
                    Spacer(Modifier.fillMaxHeight(WORDMARK_HEIGHT_FRACTION - 0.07f))
                    AnimatedVisibility(
                        visible = preConversation && !composing && !nudging && !offeringAssistant,
                        enter = fadeIn(),
                        exit = fadeOut(),
                    ) {
                        M1K3Wordmark(
                            tag =
                                BrainWordmark
                                    .tag(currentBrainCaption, elsewhere = false),
                        )
                    }
                    // M1K3's hello, under its name, on the same quiet, empty chat the wordmark shows on. A brain
                    // on its way in has this space first; the hello waits for it. Behind the keyboard, an offer
                    // or dictation it stays composed and clear (so nothing under it jumps), and waits to be
                    // typed; it waits too while M1K3 is not in front (Home pressed mid-line), so a line is
                    // never finished, felt and counted where nobody saw it.
                    uiState.hello?.takeIf { arrival == null }?.let { hello ->
                        val inFront =
                            androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
                                .currentStateAsState()
                                .value
                                .isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
                        val helloShown = !composing && !nudging && !offeringAssistant && !sttState.isListening
                        val helloAlpha by androidx.compose.animation.core.animateFloatAsState(
                            targetValue = if (helloShown) 1f else 0f,
                            label = "hello",
                        )
                        val touch = app.m1k3.ai.assistant.design.feedback.LocalTouchFeedback.current
                        val helloView = androidx.compose.ui.platform.LocalView.current
                        GreetingLine(
                            text = hello,
                            modifier = Modifier.graphicsLayer { alpha = helloAlpha },
                            landed = uiState.greetingLanded,
                            active = helloShown && inFront,
                            // As the last letter lands, once: felt, read out by a screen reader, and counted.
                            onLanded = {
                                touch(Touch.HELLO)
                                app.m1k3.ai.assistant.ui.components.announceHello(helloView, hello)
                                viewModel.helloLanded()
                            },
                        )
                    }
                    // Before a conversation the arrival has the space under the face. Once
                    // there is a transcript it moves to one line beside the brain chip.
                    AnimatedVisibility(visible = arrival != null && preConversation, enter = fadeIn(), exit = fadeOut()) {
                        arrival?.let { status ->
                            BrainArrivalRow(
                                phase = status.phase,
                                name = status.name,
                                // Only a brain with a projector looks (Big, since #956); said of the brain arriving.
                                sees = status.sees,
                                facts = status.facts,
                            )
                        }
                    }
                    if (preConversation) {
                        (uiState.modelDownload as? ModelDownloadState.Failed)?.let { failed ->
                            Text(
                                text = "The download stopped. ${failed.error}",
                                style = MaTypography.bodySmall,
                                color = MaColors.Error,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                modifier = Modifier.semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite },
                            )
                        }
                    }
                }

                // Bottom overlay: context bar + input bar with gradient
                val partialTranscript = (sttState as? SttState.Listening)?.partialText ?: ""
                val contextBarState =
                    ChatContextBarState.from(
                        uiState = uiState,
                        isListening = sttState.isListening,
                        partialTranscript = partialTranscript,
                    )
                // The composer sits straight on the backdrop, as on the iPhone app:
                // no card around it, just a fade to black so text scrolling under
                // it stays readable.
                Column(
                    modifier =
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(
                                androidx.compose.ui.graphics.Brush.verticalGradient(
                                    0f to androidx.compose.ui.graphics.Color.Transparent,
                                    0.28f to MaColors.bgPrimary().copy(alpha = 0.94f),
                                    1f to MaColors.bgPrimary(),
                                ),
                            ).navigationBarsPadding()
                            .imePadding()
                            .padding(top = MaSpacing.xl, bottom = MaSpacing.xs),
                ) {
                    // Dictation surface: while the mic is live, the transcript gets a
                    // roomy caption at the top of the island instead of being crammed
                    // into the input placeholder (iOS-style, less constrained).
                    AnimatedVisibility(
                        visible = sttState.isListening,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically(),
                    ) {
                        Column {
                            DictationCaption(partialTranscript)
                            // Kev, 2026-12-17: "M1K3 should warn on network voice" (SpeechWhere).
                            if (speechOverNetwork) {
                                Text(
                                    text = SpeechWhere.NOTICE,
                                    style = MaTypography.bodySmall,
                                    color = MaColors.textMuted(),
                                    textAlign = TextAlign.Center,
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = MaSpacing.lg)
                                            .testTag("chat_network_notice"),
                                )
                            }
                        }
                    }
                    // While an answer is read aloud: one tap stops it. "Speak replies aloud" in
                    // Settings is the switch for good; this is for the one you don't want to hear.
                    // Signed (this block): Kev + claude-opus-5.5, 2026-12-05 · Prior: Unknown · Kev: "we also
                    // need a way to stop the auto narration as sometimes I don't want to hear it all".
                    // Confidence 0.8.
                    AnimatedVisibility(
                        visible = uiState.isSpeaking,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically(),
                    ) {
                        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            androidx.compose.material3.AssistChip(
                                onClick = feel(onClick = viewModel::stopSpeaking),
                                label = { Text("Stop reading") },
                                leadingIcon = {
                                    Icon(
                                        Icons.Default.Stop,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                },
                                modifier = Modifier.testTag("stop_reading"),
                            )
                        }
                    }
                    // It rides the composer's stack, so it can never sit under the brain chip.
                    HomeNudgeCard(
                        nudge = homeNudge,
                        show = nudging,
                        modifier = Modifier.padding(horizontal = MaSpacing.lg).padding(bottom = MaSpacing.sm),
                    )
                    AssistantOfferCard(
                        offer = assistantOffer,
                        show = offeringAssistant,
                        modifier = Modifier.padding(horizontal = MaSpacing.lg).padding(bottom = MaSpacing.sm),
                    )
                    // A quiet chat is drawn though no brain would load: why, and the way to try again, are said here.
                    (engineState as? EngineState.Failed)?.let { failed ->
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = MaSpacing.lg),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = failed.error.toUserMessage(),
                                style = MaTypography.bodySmall,
                                color = MaColors.textMuted(),
                                textAlign = TextAlign.Center,
                            )
                            androidx.compose.material3.TextButton(
                                onClick = feel { viewModel.retryEngineInit() },
                                modifier = Modifier.testTag("brain_retry"),
                            ) {
                                Text(if (viewModel.retryLoadsWithoutFetching()) "Try again" else "Download again")
                            }
                        }
                    }
                    BrainChip(
                        current = uiState.currentModel,
                        engine = uiState.bigEngine,
                        engineMenu = uiState.bigEngineMenu,
                        forceFox = forceFox,
                        onForceFox = { on -> forceFox = on },
                        onPickEngine = { choice ->
                            viewModel.pickBigEngine(choice)
                        },
                        // Only with a ready brain and nothing generating: a switch while one
                        // is still loading would load a second model beside it.
                        enabled = uiState.isInputEnabled,
                        hasChat = leftByBrainChange(uiState.messages),
                        // With a transcript on screen the row under the face is hidden, so
                        // the download or wake-up is said here instead.
                        status =
                            if (preConversation) {
                                null
                            } else {
                                arrival?.line
                                    ?: (uiState.modelDownload as? ModelDownloadState.Failed)?.let { "The download stopped. ${it.error}" }
                            },
                        statusIsError = uiState.modelDownload is ModelDownloadState.Failed,
                        onPick = { model ->
                            viewModel.switchModel(model)
                        },
                        modifier = Modifier.padding(start = MaSpacing.md, end = MaSpacing.md, bottom = MaSpacing.xs),
                    )
                    // A document in hand (Documents → Ask): every question is read from it alone.
                    uiState.reading?.let { reading ->
                        ReadingChip(
                            reading = reading,
                            onPutDown = viewModel::stopReading,
                            modifier = Modifier.padding(start = MaSpacing.md, end = MaSpacing.md, bottom = MaSpacing.xs),
                        )
                    }
                    // The launcher's Ask shortcut (Kev + claude-opus-5.5, 2026-12-05; Prior: Unknown).
                    val askFocus by MainActivity.askFocus
                        .collectAsState()
                    ChatInputBar(
                        focusNow = askFocus,
                        onFocusTaken = MainActivity::consumeAskFocus,
                        text = uiState.inputText,
                        onTextChange = { viewModel.updateInputText(it) },
                        onSend = {
                            avatarVM?.processMessage(uiState.inputText, isUserMessage = true)
                            viewModel.sendMessage()
                        },
                        enabled = uiState.isInputEnabled,
                        isListening = sttState.isListening,
                        onMicClick = dictationToggle,
                        // The DictationCaption above now carries the live transcript, so
                        // the pill just shows a steady "Listening…" (no duplicate text).
                        listeningPartialText = "",
                        onFocusChanged = { focused -> inputFocused = focused },
                        isGenerating = uiState.generationState.isGenerating,
                        onStop = { viewModel.stopGeneration() },
                    )
                    ChatContextBar(
                        state = contextBarState,
                        availableModels = LlmModel.all(),
                        onModelSwitch = { model ->
                            haptics.medium()
                            viewModel.switchModel(model)
                        },
                        enabled = uiState.isInputEnabled,
                    )
                }

                // A brain's file is never fetched before this is answered (ChatScreenViewModel.askThenFetch).
                BrainFetchAsk(ask = uiState.fetchAsk, onYes = viewModel::acceptFetch, onNo = viewModel::declineFetch)

                // Error dialog — haptic on appear
                uiState.error?.let { error ->
                    LaunchedEffect(error) {
                        haptics.error()
                    }
                    ErrorSnackbar(
                        error = error,
                        onDismiss = {
                            viewModel.clearError()
                        },
                    )
                }

                // Clear conversation dialog
            }
        }
    }

    // Expose clear callback to parent (legacy hook — parent may show its own dialog)
    LaunchedEffect(onClearConversationClick) {
        // This registers the callback - when parent calls it, we show the dialog
    }
}

/**
 * Error Snackbar - Shows error messages.
 */
@Composable
private fun ErrorSnackbar(
    error: ChatError,
    onDismiss: () -> Unit,
) {
    Snackbar(
        modifier = Modifier.padding(16.dp),
        action = {
            TextButton(onClick = feel(onClick = onDismiss)) {
                Text("Dismiss", color = MaColors.White)
            }
        },
        containerColor = MaColors.Error,
        contentColor = MaColors.White,
    ) {
        Text("${error.toEmoji()} ${error.toUserMessage()}")
    }
}

/**
 * ChatBubble - Renders a single message bubble or status card.
 */
@Composable
fun ChatBubble(
    message: ChatMessage,
    onSpeak: ((String) -> Unit)? = null,
    isStreaming: Boolean = false,
    isThinking: Boolean = false,
) {
    when {
        // No welcome/status card — chat shows messages, nothing else
        // (macos/docs/DESIGN_DOCTRINE.md principle 7). `isStatusMessage`
        // is never set anymore (see ChatScreenViewModel.primeSystemPrompt);
        // an old persisted status row just falls through and renders as a
        // plain assistant bubble rather than vanishing.
        message.isUser -> {
            MaChatBubbleUser(
                text = message.text,
                timestamp = message.timestamp,
            )
        }

        else -> {
            MaChatBubbleAI(
                text = message.text,
                timestamp = message.timestamp,
                inferenceStats = message.inferenceStats,
                isError = message.isError,
                ragSources = message.ragSources,
                // A link is tappable only when this answer's turn held nothing from outside (false when unknown).
                linksTappable = LinkOpenPolicy.mayTap(fromPerson = false, plainTurn = message.plainTurn),
                onSpeak =
                    if (onSpeak != null) {
                        { onSpeak(message.text) }
                    } else {
                        null
                    },
                thinkingPill =
                    if (!message.thinkingContent.isNullOrEmpty() || isThinking) {
                        {
                            ThinkingPill(
                                thinkingContent = message.thinkingContent,
                                isThinking = isThinking,
                                thinkingDurationMs = message.thinkingDurationMs,
                                modifier = Modifier.padding(bottom = 4.dp),
                            )
                        }
                    } else {
                        null
                    },
                toolCallsPill =
                    if (message.toolResults.isNotEmpty()) {
                        {
                            ToolCallPill(
                                toolResults = message.toolResults,
                                isExecuting = false,
                                modifier = Modifier.padding(bottom = 4.dp),
                            )
                        }
                    } else {
                        null
                    },
                isStreaming = isStreaming,
            )
        }
    }
}

/**
 * The status line above the composer: which brain is answering, and a menu to
 * change it. The iPhone app's status-line chip. A brain that is not on the
 * device yet downloads when it is picked, and the row under the face shows it.
 */
@Composable
private fun BrainChip(
    current: LlmModel,
    /** The engine that answers for Big, and the engine menu's rows (every build has them since 2026-12-10). */
    engine: BigEngineChoice,
    engineMenu: List<BigEngineChoice.Option>,
    /** A developer's build only: the 3D fox is shown whatever the memory gate says. */
    forceFox: Boolean,
    onForceFox: (Boolean) -> Unit,
    onPickEngine: (BigEngineChoice) -> Unit,
    enabled: Boolean,
    hasChat: Boolean,
    status: String?,
    statusIsError: Boolean,
    onPick: (LlmModel) -> Unit,
    modifier: Modifier = Modifier,
) {
    var open by remember { mutableStateOf(false) }
    // A Debug build names the model that answers for each tier in the menu (Kev, 2026-12-06).
    val devBuild = rememberDevBuild()
    val miniBrain = org.koin.compose.koinInject<SystemBrainResolver>().current
    // Changing brain starts a new chat (the one on screen is kept in the chats list), so
    // with a chat on screen the pick is confirmed first.
    var pending by remember { mutableStateOf<M1K3Tier?>(null) }
    var pendingEngine by remember { mutableStateOf<BigEngineChoice?>(null) }
    val tiers = M1K3Tier.all()
    val onBig = current == M1K3Tier.Big.model
    val name =
        (tiers.find { it.model == current }?.displayName?.removeSuffix(" M1K3") ?: current.displayName) +
            // The chip says which engine is under Big, so a measurement is never read off the wrong one.
            if (onBig && engineMenu.isNotEmpty()) " · ${engine.label}" else ""
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MaSpacing.sm),
    ) {
        Box {
            Row(
                modifier =
                    Modifier
                        // The capsule stays small; the touch target around it is 48 dp.
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(50))
                        .clickableFelt(
                            enabled = enabled,
                            role = androidx.compose.ui.semantics.Role.Button,
                            onClickLabel = "Change brain",
                        ) { open = true }
                        .background(androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerHigh)
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                        .testTag("brain_chip"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Memory,
                    contentDescription = null,
                    tint = MaColors.textSecondary(),
                    modifier = Modifier.size(14.dp),
                )
                Text(text = name, style = MaTypography.labelMedium, color = MaColors.textSecondary())
                Icon(
                    imageVector = Icons.Default.UnfoldMore,
                    contentDescription = null,
                    tint = MaColors.textMuted(),
                    modifier = Modifier.size(14.dp),
                )
            }
            androidx.compose.material3.DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                tiers.forEach { tier ->
                    androidx.compose.material3.DropdownMenuItem(
                        text = {
                            Column {
                                Text(tier.displayName.removeSuffix(" M1K3"), style = MaTypography.bodyLarge)
                                Text(
                                    if (tier.looksAndListens) "${tier.tagline} · sees and hears" else tier.tagline,
                                    style = MaTypography.bodySmall,
                                    color = MaColors.textMuted(),
                                )
                                if (devBuild) {
                                    Text(tier.answeredBy(miniBrain, engine), style = MaTypography.labelSmall, color = MaColors.textMuted())
                                }
                            }
                        },
                        trailingIcon = {
                            if (tier.model == current) Icon(Icons.Default.Check, contentDescription = "Selected")
                        },
                        onClick =
                            feel(Touch.PICK) {
                                open = false
                                when {
                                    tier.model == current -> Unit
                                    hasChat -> pending = tier
                                    else -> onPick(tier.model)
                                }
                            },
                    )
                }
                if (engineMenu.isNotEmpty()) {
                    androidx.compose.material3.HorizontalDivider()
                    Text(
                        text = "Big runs on",
                        style = MaTypography.labelMedium,
                        color = MaColors.textMuted(),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                    engineMenu.forEach { option ->
                        val selected = onBig && option.choice == engine
                        androidx.compose.material3.DropdownMenuItem(
                            // A LiteRT row with no file is a row that fetches it (pickBigEngine).
                            modifier = Modifier.testTag("big_engine_${option.choice.key}"),
                            text = {
                                Column {
                                    Text(option.choice.label, style = MaTypography.bodyLarge)
                                    if (!option.available) {
                                        Text(BigEngineChoice.FETCH_HINT, style = MaTypography.bodySmall, color = MaColors.textMuted())
                                    }
                                }
                            },
                            trailingIcon = {
                                if (selected) Icon(Icons.Default.Check, contentDescription = "Selected")
                            },
                            onClick =
                                feel(Touch.PICK) {
                                    open = false
                                    when {
                                        selected -> Unit
                                        hasChat -> pendingEngine = option.choice
                                        else -> onPickEngine(option.choice)
                                    }
                                },
                        )
                    }
                }
                // The fox switch is a developer's: it sat inside the engine section while that was
                // a developer's too (until 2026-12-10), and FoxForce ignores it in a store build.
                if (devBuild) {
                    androidx.compose.material3.HorizontalDivider()
                    androidx.compose.material3.DropdownMenuItem(
                        modifier = Modifier.testTag("debug_force_fox"),
                        text = {
                            Column {
                                Text("Developer · Force the 3D fox", style = MaTypography.bodyLarge)
                                Text(
                                    "Skips the memory check until the app restarts. For measuring what the fox costs.",
                                    style = MaTypography.bodySmall,
                                    color = MaColors.textMuted(),
                                )
                            }
                        },
                        trailingIcon = {
                            if (forceFox) Icon(Icons.Default.Check, contentDescription = "On")
                        },
                        onClick =
                            feel {
                                open = false
                                onForceFox(!forceFox)
                            },
                    )
                }
            }
        }
        if (status != null) {
            Text(
                text = status,
                style = MaTypography.labelMedium,
                color = if (statusIsError) MaColors.Error else MaColors.textSecondary(),
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite },
            )
        }
    }
    pending?.let { tier ->
        val short = tier.displayName.removeSuffix(" M1K3")
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("Switch to $short?") },
            text = { Text("Changing brain starts a new chat. This one is kept in your chats.") },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick =
                        feel {
                            pending = null
                            onPick(tier.model)
                        },
                ) { Text("Switch") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = feel { pending = null }) { Text("Keep this chat") }
            },
        )
    }
    pendingEngine?.let { choice ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { pendingEngine = null },
            title = { Text("Run Big on ${choice.label}?") },
            text = { Text("Changing engine starts a new chat. This one is kept in your chats.") },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick =
                        feel {
                            pendingEngine = null
                            onPickEngine(choice)
                        },
                ) { Text("Switch") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = feel { pendingEngine = null }) { Text("Keep this chat") }
            },
        )
    }
}

// ============================================================
// Previews
// ============================================================

@Preview
@Composable
private fun ChatScreenEmptyPreview() {
    MaTheme {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(MaColors.BgPrimary),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                ChatMessageList(
                    messages = emptyList(),
                    isGenerating = false,
                    listState = rememberLazyListState(),
                )
            }

            ChatInputBarContainer(
                inputBar = {
                    ChatInputBar(
                        text = "",
                        onTextChange = {},
                        onSend = {},
                        enabled = true,
                    )
                },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

@Preview
@Composable
private fun ChatScreenWithMessagesPreview() {
    MaTheme {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(MaColors.BgPrimary),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                ChatMessageList(
                    messages =
                        listOf(
                            ChatMessage(
                                text = "What is machine learning?",
                                isUser = true,
                                timestamp = System.currentTimeMillis(),
                            ),
                            ChatMessage(
                                text = "Machine learning is a subset of artificial intelligence that enables systems to learn and improve from experience without being explicitly programmed.",
                                isUser = false,
                                timestamp = System.currentTimeMillis(),
                                inferenceStats = "⚡ 42 tokens in 2.3s",
                            ),
                        ),
                    isGenerating = false,
                    listState = rememberLazyListState(),
                )
            }

            ChatInputBarContainer(
                inputBar = {
                    ChatInputBar(
                        text = "",
                        onTextChange = {},
                        onSend = {},
                        enabled = true,
                    )
                },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

@Preview
@Composable
private fun ChatScreenGeneratingPreview() {
    MaTheme {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .background(MaColors.BgPrimary),
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                ContextWindowIndicator(
                    state =
                        ContextWindowState(
                            historyMessageCount = 5,
                            historyTokens = 500,
                            maxContextTokens = 4096,
                            deviceTier = "High-end",
                        ),
                )

                ChatMessageList(
                    messages =
                        listOf(
                            ChatMessage(
                                text = "Explain quantum computing",
                                isUser = true,
                                timestamp = System.currentTimeMillis(),
                            ),
                        ),
                    isGenerating = true,
                    listState = rememberLazyListState(),
                )
            }

            ChatInputBarContainer(
                inputBar = {
                    ChatInputBar(
                        text = "",
                        onTextChange = {},
                        onSend = {},
                        enabled = false,
                    )
                },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }
}

/**
 * The live dictation surface shown at the top of the input island while the
 * mic is listening: a pulsing accent dot + the growing transcript, given room
 * to breathe (up to a few lines) rather than clipped into the input pill.
 */
@Composable
private fun DictationCaption(partial: String) {
    val infinite = rememberInfiniteTransition(label = "dictation")
    val dotAlpha by infinite.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec =
            infiniteRepeatable(
                animation = tween(700),
                repeatMode = RepeatMode.Reverse,
            ),
        label = "dotAlpha",
    )
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(start = MaSpacing.base, end = MaSpacing.base, top = MaSpacing.md, bottom = MaSpacing.xs),
        horizontalArrangement = Arrangement.spacedBy(MaSpacing.sm),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier =
                Modifier
                    .padding(top = 6.dp)
                    .size(9.dp)
                    .alpha(dotAlpha)
                    .clip(RoundedCornerShape(50))
                    .background(MaColors.accent()),
        )
        Text(
            text = partial.ifBlank { "Listening…" },
            style = MaTypography.titleMedium,
            color = if (partial.isBlank()) MaColors.textMuted() else MaColors.textPrimary(),
            maxLines = 4,
        )
    }
}

/** How long a finished answer's chip is given to be laid out before the list is moved to show it. */
private const val CHIP_SETTLE_MS = 150L

/**
 * The chat face while an answer is being written: thinking before the first word and while it reasons, writing once
 * words come, and nothing to change otherwise. Talking is for M1K3's voice alone ([app.m1k3.ai.assistant.sound.
 * SpeakingState.audible]): the mouth moved through a minute of writing on Kev's Pixel, long before a word was said.
 * Signed: Kev + claude-opus-5.5, 2026-12-17. Prior: Unknown. Confidence 0.7: the look of GENERATING is for the Pixel.
 */
internal fun chatFaceWhileWriting(state: GenerationState): AvatarActivity? =
    when (state) {
        is GenerationState.Thinking -> AvatarActivity.THINKING
        is GenerationState.Streaming -> if (state.isThinking) AvatarActivity.THINKING else AvatarActivity.GENERATING
        else -> null
    }

private const val WORK_PREFS = "m1k3_work"
private const val ASKED_NOTIFICATIONS = "asked_notifications_for_work"
