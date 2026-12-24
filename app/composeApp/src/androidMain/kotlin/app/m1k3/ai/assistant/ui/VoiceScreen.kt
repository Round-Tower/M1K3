package app.m1k3.ai.assistant.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import app.m1k3.ai.assistant.avatar.AvatarActivity
import app.m1k3.ai.assistant.avatar.AvatarState
import app.m1k3.ai.assistant.avatar.FoxForce
import app.m1k3.ai.assistant.avatar.FoxSteer
import app.m1k3.ai.assistant.avatar.LifeBackdrop
import app.m1k3.ai.assistant.avatar.LocalSharedAvatarState
import app.m1k3.ai.assistant.avatar.LocalSharedAvatarVM
import app.m1k3.ai.assistant.avatar.PhosphorFoxHero
import app.m1k3.ai.assistant.avatar.foxSteering
import app.m1k3.ai.assistant.avatar.lifeMood
import app.m1k3.ai.assistant.design.feedback.clickableFelt
import app.m1k3.ai.assistant.design.feedback.feel
import app.m1k3.ai.assistant.design.feedback.feelChange
import app.m1k3.ai.assistant.design.theme.MaTheme
import app.m1k3.ai.assistant.design.tokens.MaColors
import app.m1k3.ai.assistant.design.tokens.MaTypography
import app.m1k3.ai.assistant.sound.EarconPlayer
import app.m1k3.ai.assistant.voice.VoiceLoopController
import app.m1k3.ai.domain.avatar.FaceChoice
import app.m1k3.ai.domain.avatar.PixelFace
import app.m1k3.ai.domain.platform.PreferencesStoreInterface
import app.m1k3.ai.domain.sound.EarconCues
import app.m1k3.ai.domain.sound.Touch
import app.m1k3.ai.domain.stt.SpeechWhere
import app.m1k3.ai.domain.voice.PoliteEndpoint
import app.m1k3.ai.domain.voice.VoiceBars
import app.m1k3.ai.domain.voice.VoiceControls
import app.m1k3.ai.domain.voice.VoiceLoopState
import app.m1k3.ai.domain.voice.VoiceMicAction
import app.m1k3.ai.domain.voice.VoiceThinkControl
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The full-screen caption a [VoiceLoopState] renders — verbatim from the iOS
 * shell (macos/M1K3iOSApp/VoiceScreen.swift) so voice mode reads the same on
 * every M1K3 surface.
 */
internal fun voiceCaptionText(state: VoiceLoopState): String =
    when (state) {
        is VoiceLoopState.Idle -> "Tap the mic to talk"
        is VoiceLoopState.Listening -> state.partial.ifEmpty { "Listening…" }
        is VoiceLoopState.AwaitingAnswer -> "Thinking…"
        is VoiceLoopState.Speaking -> state.answer
        is VoiceLoopState.Ended -> ""
    }

internal fun voiceAccessibilityLabel(state: VoiceLoopState): String =
    when (state) {
        is VoiceLoopState.Idle -> "Voice mode, microphone parked"
        is VoiceLoopState.Listening -> "Listening"
        is VoiceLoopState.AwaitingAnswer -> "Thinking"
        is VoiceLoopState.Speaking -> "Speaking"
        is VoiceLoopState.Ended -> "Voice mode ended"
    }

/** How long the mouth stays open after a sound ends: longer than the gap between two of M1K3's sentences. */
private const val SOUND_HOLD_MS = 600L

/**
 * What the face does for [state]. While an answer is being said it talks only while its voice is heard
 * ([soundedThisAnswer]: now, or a moment ago) and thinks otherwise: M1K3's voice can take seconds to make, long work
 * is written for a minute after its heads-up, and the mouth moved through both silences.
 */
internal fun voiceFaceActivity(
    state: VoiceLoopState,
    soundedThisAnswer: Boolean,
): AvatarActivity =
    when (state) {
        is VoiceLoopState.Listening -> AvatarActivity.LISTENING
        is VoiceLoopState.AwaitingAnswer -> AvatarActivity.THINKING
        is VoiceLoopState.Speaking -> if (soundedThisAnswer) AvatarActivity.SPEAKING else AvatarActivity.THINKING
        VoiceLoopState.Idle, VoiceLoopState.Ended -> AvatarActivity.IDLE
    }

/** Teach the spoken submit button only while it's actionable. */
internal fun showsPoliteHint(state: VoiceLoopState): Boolean = state is VoiceLoopState.Listening

/**
 * Voice-first mode, full screen: the pixel face IS the interface. A big live
 * avatar, one caption that tracks the loop state, and two buttons side by side
 * at the bottom, where a thumb is: the mic (talk, mute, interrupt) and Leave.
 * Everything routes through the package-TDD'd [VoiceLoopController]; this
 * holds the permission, the sounds and the avatar, and [VoiceScreenContent]
 * draws. Mirrors macos/M1K3iOSApp/VoiceScreen.swift.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-05, for the layout and the controls only.
 * Prior: Unknown (this file was unsigned; the loop wiring, sounds and captions are earlier work).
 * Context: Kev, of this screen on his Pixel: "it's hard to dismiss, mute and it's unbalanced in
 * layout". What was wrong, read from the code: the only way out was a bare X drawn 20dp from the
 * top corner with no inset, so it sat in the status bar; there was no mute at all, though the
 * loop has had one since August; and the face was pinned to the top with the caption under it
 * and an empty half screen above one button that came and went.
 * What changed: Leave and the mic are a pair at the bottom (the rules are [VoiceControls]), the
 * mic button stays put in every state, the face is centred in the space above the caption, the
 * caption follows a long answer instead of showing its first four lines, a tap on the face
 * wakes a parked mic, and everything keeps clear of the status and gesture bars.
 * Confidence: 0.7. Seen in every state on an emulator; not yet on Kev's phone or by his eye.
 *
 * Review: Kev + claude-opus-5.5, 2026-12-05 (fox pass) — the Life field keeps clear
 * of the face's box (Kev: "it seems the pixelation draws over the avatar too").
 * Confidence unchanged.
 *
 * Review: Kev + claude-opus-5.5, 2026-12-05 (security pass) — [autoListen]: voice mode
 * opened by a Talk action that the home screen did not send starts paused, so another
 * app cannot open the microphone by sending it. Confidence 0.8.
 *
 * Review: Kev + claude-opus-5.5, 2026-12-05 (fox in voice) — Kev: "voice mode always shows the pixel
 * face". It drew the pixel face whatever the choice and the memory said. The face is now the chat's
 * [PhosphorFoxHero], behind the same gate and debug switch, so the fox walks while M1K3 talks; a
 * sideways drag turns it, and a tap on the face still works the mic. Confidence 0.7: unseen on the Pixel.
 * Review: Kev + claude-opus-5.5, 2026-12-05 (#945's follow-ups) — the forced fox reads FoxForce.forced,
 * so a release build never forces it here either.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — with the face set to None the screen drew the
 * pixel face anyway (Kev: "when no avatar is enabled - voice mode should used out auto visualizer
 * too - the pixel face seems to default there"). It now draws a row of bars in the face's place:
 * the microphone's level while listening, a drawn swell while M1K3 speaks (`voiceBars`, VoiceBars).
 * Confidence 0.65: seen on the emulator; the Pixel's recogniser may report no level.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-17 — the pixel face here is the 3D one, as in the chat
 * (`fallbackSolid`). Seen on the emulator. Confidence unchanged.
 * Review: Kev + claude-opus-5.5, 2026-12-17 — [speechOverNetwork]: while it listens, voice mode says when what is
 * said may leave the phone (SpeechWhere). Kev: "M1K3 should warn on network voice". Confidence 0.75: seen in a
 * preview only; a phone that falls back to the network is not one we have.
 * Review: Kev + claude-opus-5.5, 2026-12-17 (evening) — [think]: the switch for thinking in voice mode, left of the
 * mic, there only while the brain thinks. Kev, testing build 18: "perhaps the voice screen should have this toggle -
 * it is slow". It was a Settings row for an afternoon. Confidence 0.7: seen in a preview; Kev has not tried it.
 * Review: Kev + claude-opus-5.5, 2026-12-17 (night) — [audible]: the face thinks until M1K3's voice makes its first
 * sound, then talks ([voiceFaceActivity]). Kev, build 19: "the speaking animation seems to click in too early".
 * Confidence 0.7: tested as a rule; the timing wants the Pixel.
 */
@Composable
fun VoiceScreen(
    controller: VoiceLoopController,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
    /** Whether listening starts at once (false: paused until Talk is tapped). */
    autoListen: Boolean = true,
    /** A brain is resident: the fox's gate never mounts it while one loads. */
    brainReady: Boolean = false,
    /** The microphone's level while listening, 0 to 1 (SttEngine.level), for the bars drawn when the face is None. */
    micLevel: kotlinx.coroutines.flow.StateFlow<Float>? = null,
    /** Whether what is said may leave the phone to be recognised (SttEngine.mayUseNetwork): said while listening. */
    speechOverNetwork: kotlinx.coroutines.flow.StateFlow<Boolean>? = null,
    /**
     * What M1K3 says as voice mode opens, before it listens (`Greeting.forVoice`); null to listen at once, as
     * when the phone's assist trigger or the Talk shortcut opened it. Asked for only when it is about to be
     * said, and said once: a later Talk just listens, and so does a turn of the phone.
     */
    welcome: (() -> String?)? = null,
    /** The welcome is being said (it was not refused with the microphone, or skipped). */
    onWelcomed: () -> Unit = {},
    /** The switch for thinking in voice mode ([VoiceControls.think]); null where the brain does not think. */
    think: VoiceThinkControl? = null,
    /** The switch was turned: on, Big thinks before a spoken answer from the next turn. */
    onThink: (Boolean) -> Unit = {},
    /** Whether M1K3's voice is making a sound (SpeakingState.audible): the mouth moves only then. Null: always. */
    audible: kotlinx.coroutines.flow.StateFlow<Boolean>? = null,
    /** The last answer's follow-up ([app.m1k3.ai.domain.chat.FollowUp]): a chip under the caption, to tap or simply say. */
    followUp: String? = null,
    /** The chip was tapped: its words are asked as if they were said ([VoiceLoopController.choose]). */
    onFollowUp: (String) -> Unit = {},
) {
    val state by controller.state.collectAsState()
    val facePrefs: PreferencesStoreInterface = org.koin.compose.koinInject()
    val face =
        remember {
            FaceChoice
                .fromKey(facePrefs.getString(FaceChoice.PREF_KEY, null))
        }
    val foxSteer = remember { FoxSteer() }
    val lastError by controller.lastError.collectAsState()
    val overNetwork by (speechOverNetwork ?: MutableStateFlow(false)).collectAsState()
    val context = LocalContext.current
    val avatarVM = LocalSharedAvatarVM.current
    val collectedAvatarState by (avatarVM?.avatarState ?: MutableStateFlow(null)).collectAsState()
    val avatarState = LocalSharedAvatarState.current ?: collectedAvatarState ?: AvatarState()

    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    // The welcome is for the way in, once: whichever of the two starts below runs first takes it, and a
    // screen built again (the phone turned) does not say it a second time.
    var welcomeTaken by rememberSaveable { mutableStateOf(false) }
    val beginWithWelcome: () -> Unit = {
        val words = if (welcomeTaken) null else welcome?.invoke()
        welcomeTaken = true
        if (controller.begin(words)) onWelcomed()
    }
    val permissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            hasMicPermission = granted
            if (granted) beginWithWelcome()
        }

    LaunchedEffect(Unit) {
        if (!autoListen) return@LaunchedEffect
        if (hasMicPermission) {
            beginWithWelcome()
        } else {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    // M1K3's short sounds for voice mode (EarconCues): a chime on the way in, a
    // mark when the mic opens again and when the user's turn ends, one on the
    // way out. The player holds the setting and the never-over-speech rule.
    val earcons: EarconPlayer = org.koin.compose.koinInject()
    val soundTrail = remember { VoiceSoundTrail() }
    LaunchedEffect(state) {
        EarconCues
            .forVoice(from = soundTrail.last, to = state, listensSoFar = soundTrail.listens)
            ?.let(earcons::play)
        if (state is VoiceLoopState.Listening && soundTrail.last !is VoiceLoopState.Listening) soundTrail.listens += 1
        soundTrail.last = state
    }

    DisposableEffect(Unit) {
        onDispose {
            // Closing the screen is how voice mode ends; the loop rarely shows Ended first.
            EarconCues
                .forVoice(from = soundTrail.last, to = VoiceLoopState.Ended, listensSoFar = soundTrail.listens)
                ?.let(earcons::play)
            controller.exit()
            // Leaving mid-turn (e.g. tapping X while still Listening/Speaking) would
            // otherwise strand the SHARED avatar state at that activity forever — the
            // hero back on Chat would stay tinted for a turn that never finished. The
            // state->activity LaunchedEffect above is torn down in the same dispose
            // pass, so it can't be trusted to observe a late Idle/Ended transition.
            avatarVM?.returnToIdle()
        }
    }

    // The mouth moves while M1K3's voice is heard, held a moment across the gap between two sentences. Not through
    // the minute of writing after a heads-up, which is still "Speaking" to the loop (code review, 2026-12-17).
    val soundNow by (audible ?: MutableStateFlow(true)).collectAsState()
    var sounded by remember { mutableStateOf(soundNow) }
    LaunchedEffect(soundNow) {
        if (soundNow) {
            sounded = true
        } else {
            kotlinx.coroutines.delay(SOUND_HOLD_MS)
            sounded = false
        }
    }
    if (avatarVM != null) {
        LaunchedEffect(state, sounded) {
            when (val activity = voiceFaceActivity(state, sounded)) {
                AvatarActivity.IDLE -> avatarVM.returnToIdle()
                else -> avatarVM.setActivity(activity)
            }
        }
    }

    val motionAllowed =
        remember(context, state) {
            !app.m1k3.ai.assistant.avatar
                .animationsOff(context) &&
                !app.m1k3.ai.assistant.avatar
                    .powerSaving(context)
        }
    val startListening: () -> Unit = {
        // The mic is the retry path too: a denied permission re-asks
        // instead of driving the recogniser into a permission error.
        if (hasMicPermission) {
            controller.begin()
        } else {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    VoiceScreenContent(
        state = state,
        lastError = lastError,
        overNetwork = overNetwork,
        think = think,
        onThink = onThink,
        followUp = followUp,
        onFollowUp = onFollowUp,
        avatarState = avatarState,
        motionAllowed = motionAllowed,
        brainReady = brainReady,
        wants3D = face.wants3D,
        // Face set to None: the sound is the picture (Kev, 2026-12-06).
        bars = if (face == FaceChoice.NONE) voiceBars(state, micLevel, motionAllowed) else null,
        forceFox = FoxForce.forced(context),
        foxSteer = foxSteer,
        onAction = { action ->
            when (action) {
                VoiceMicAction.START_LISTENING -> startListening()
                VoiceMicAction.MUTE -> controller.mute()
                VoiceMicAction.INTERRUPT -> controller.interrupt()
                VoiceMicAction.NONE -> Unit
            }
        },
        onLeave = onExit,
        modifier = modifier,
    )
}

/**
 * The voice screen as a drawing of its state: no controller, no permission, no
 * sound. From the top: the face, centred in whatever the rest leaves; the
 * caption in a block of fixed height, so the face does not jump as words
 * arrive; then the two buttons.
 */
@Composable
internal fun VoiceScreenContent(
    state: VoiceLoopState,
    lastError: String?,
    avatarState: AvatarState,
    motionAllowed: Boolean,
    onAction: (VoiceMicAction) -> Unit,
    onLeave: () -> Unit,
    modifier: Modifier = Modifier,
    brainReady: Boolean = false,
    wants3D: Boolean = false,
    forceFox: Boolean = false,
    foxSteer: FoxSteer? = null,
    /** The row of bars drawn in the face's place when the face is None; null draws the face. */
    bars: List<Float>? = null,
    /** What is said may leave the phone to be recognised: said while listening ([SpeechWhere.NOTICE]). */
    overNetwork: Boolean = false,
    /** The switch for thinking in voice mode, drawn left of the mic; null draws only the mic and Leave. */
    think: VoiceThinkControl? = null,
    onThink: (Boolean) -> Unit = {},
    /** The last answer's follow-up, a chip under the caption; null draws none. */
    followUp: String? = null,
    onFollowUp: (String) -> Unit = {},
) {
    val mic = VoiceControls.mic(state)
    val faceTap = VoiceControls.faceTap(state)

    Box(
        modifier =
            modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(listOf(MaColors.BgPrimary, MaColors.Black)),
                ),
    ) {
        // The Life field behind the face: quicker while M1K3 listens and
        // thinks, in between while it speaks, still for reduce motion and
        // battery saver.
        var faceBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
        // The 3D pixel face fills its box with cubes: the field keeps clear of the matrix itself, corners and all.
        var solidFace by remember { mutableStateOf(false) }
        LifeBackdrop(
            mood = avatarState.activity.lifeMood(),
            animate = motionAllowed,
            keepClearOf =
                faceBounds?.let {
                    if (solidFace) {
                        app.m1k3.ai.assistant.avatar
                            .pixelFaceSolidBounds(it)
                    } else {
                        it
                    }
                },
            keepClearToCorners = solidFace,
        )
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 24.dp)
                    .padding(top = 16.dp, bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .then(
                            // Only a button while a tap does something: a disabled one is read out as
                            // "disabled" over a face that is simply listening.
                            if (faceTap == VoiceMicAction.NONE) {
                                Modifier
                            } else {
                                Modifier.clickable(
                                    // No ripple: a flash across half the screen is not what a tap on a face looks like.
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClickLabel = VoiceControls.faceTapLabel(state),
                                    // Felt, not heard: the loop makes its own sound when the mic opens.
                                    onClick = feel(Touch.QUIET) { onAction(faceTap) },
                                )
                            },
                        ).foxSteering(foxSteer, enabled = motionAllowed)
                        .semantics { contentDescription = voiceAccessibilityLabel(state) },
                contentAlignment = Alignment.Center,
            ) {
                if (bars != null) {
                    LevelBars(
                        bars,
                        Modifier
                            .widthIn(max = FACE_MAX_WIDTH)
                            .fillMaxWidth()
                            .height(BARS_HEIGHT)
                            .onGloballyPositioned { faceBounds = it.boundsInRoot() },
                    )
                } else {
                    // The chat's face: the fox when the gate clears it, the pixel face when not.
                    PhosphorFoxHero(
                        state = avatarState,
                        brainReady = brainReady,
                        userEnabled = wants3D,
                        forced = forceFox,
                        animate = motionAllowed,
                        steer = foxSteer,
                        fallbackSolid = true,
                        onSolidFace = { solidFace = it },
                        modifier =
                            Modifier
                                .widthIn(max = FACE_MAX_WIDTH)
                                .fillMaxWidth()
                                .aspectRatio(PixelFace.COLS.toFloat() / PixelFace.ROWS)
                                .onGloballyPositioned { faceBounds = it.boundsInRoot() },
                    )
                }
            }

            // A block of one fixed height with its words at the bottom, next to the
            // buttons: the face above it never moves as the caption grows or shrinks.
            Column(
                // The block holds text, so it grows with the person's font size (up to double):
                // at a fixed height, large type left the caption no room under the hint.
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(CAPTION_BLOCK_HEIGHT * LocalDensity.current.fontScale.coerceIn(1f, 2f))
                        .padding(horizontal = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.Bottom),
            ) {
                val caption = voiceCaptionText(state)
                val scroll = rememberScrollState()
                // A long answer: follow the words being said, not the first four lines.
                LaunchedEffect(caption, scroll.maxValue) { scroll.animateScrollTo(scroll.maxValue) }
                Text(
                    text = caption,
                    style = MaTypography.titleMedium,
                    color = MaColors.textPrimary(),
                    textAlign = TextAlign.Center,
                    modifier =
                        Modifier
                            .weight(1f, fill = false)
                            .fadeTopEdge(visible = scroll.value > 0)
                            .verticalScroll(scroll)
                            .testTag("voice_caption"),
                )
                if (overNetwork && state is VoiceLoopState.Listening) {
                    Text(
                        text = SpeechWhere.NOTICE,
                        style = MaTypography.bodySmall,
                        color = MaColors.textMuted(),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.testTag("voice_network_notice"),
                    )
                }
                lastError?.let { error ->
                    Text(
                        text = error,
                        style = MaTypography.bodySmall,
                        // Not the accent: with Material You that can be green, and an error must not read as good news.
                        color = MaColors.Error,
                        textAlign = TextAlign.Center,
                    )
                }
                // Never spoken: the chip is the person's words, and saying them works as well as a tap.
                val shownFollowUp = VoiceControls.followUp(state, followUp)
                if (shownFollowUp != null) {
                    app.m1k3.ai.assistant.ui.components.FollowUpChip(
                        text = shownFollowUp,
                        onSend = { onFollowUp(shownFollowUp) },
                        modifier = Modifier.testTag("voice_follow_up"),
                    )
                }
                if (showsPoliteHint(state)) {
                    Text(
                        text = PoliteEndpoint.UI_HINT,
                        style = MaTypography.bodySmall,
                        color = MaColors.textMuted(),
                        textAlign = TextAlign.Center,
                    )
                }
            }

            Spacer(Modifier.height(20.dp))

            Row(
                // Three buttons sit closer: the mic stays in the middle, with room for a narrow phone.
                horizontalArrangement =
                    Arrangement.spacedBy(
                        if (think != null) CONTROL_GAP_THREE else CONTROL_GAP,
                        Alignment.CenterHorizontally,
                    ),
                verticalAlignment = Alignment.Top,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (think != null) {
                    VoiceControlButton(
                        icon = Icons.Default.Psychology,
                        label = think.label,
                        accessibilityLabel = think.accessibilityLabel,
                        enabled = true,
                        // On fills the button: the state is seen without reading the word.
                        tint = null,
                        filled = think.on,
                        onClick = feel(Touch.QUIET) { onThink(!think.on) },
                        tag = "voice_think",
                        switchState = think.stateDescription,
                    )
                }
                VoiceControlButton(
                    icon =
                        when {
                            mic.action == VoiceMicAction.INTERRUPT -> Icons.Default.Stop
                            mic.micIsLive -> Icons.Default.Mic
                            else -> Icons.Default.MicOff
                        },
                    label = mic.label,
                    accessibilityLabel = mic.accessibilityLabel,
                    enabled = mic.enabled,
                    // An open mic is red, as on the iPhone: the one colour on the screen that means "live".
                    tint = if (mic.micIsLive) MaColors.Error else null,
                    onClick = feel(Touch.QUIET) { onAction(mic.action) },
                    tag = "voice_mic",
                )
                VoiceControlButton(
                    icon = Icons.Default.Close,
                    label = VoiceControls.LEAVE_LABEL,
                    accessibilityLabel = VoiceControls.LEAVE_ACCESSIBILITY_LABEL,
                    enabled = true,
                    tint = null,
                    onClick = feel(Touch.QUIET, onLeave),
                    tag = "voice_leave",
                )
            }
        }
    }
}

/**
 * One of the round buttons, with the word for what a press does under it.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-09 — internal, with its size and gap: the recorder's
 * stage is drawn like voice mode's and uses the same buttons (Kev: "I was hoping for the recording
 * UI to look more like our voice mode"). Nothing about it changed. Confidence 0.9.
 */
@Composable
internal fun VoiceControlButton(
    icon: ImageVector,
    label: String,
    accessibilityLabel: String,
    enabled: Boolean,
    tint: Color?,
    onClick: () -> Unit,
    tag: String,
    /** Set for a switch: what it is set to, read after its name ("On, slower answers"). */
    switchState: String? = null,
    /** A switch that is on: the button is filled with the accent, and read as checked. */
    filled: Boolean = false,
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.widthIn(min = CONTROL_SIZE + 24.dp),
    ) {
        FilledTonalIconButton(
            onClick = onClick,
            enabled = enabled,
            colors =
                if (filled) {
                    IconButtonDefaults.filledTonalIconButtonColors(containerColor = MaColors.accent(), contentColor = MaColors.onAccent())
                } else {
                    IconButtonDefaults.filledTonalIconButtonColors()
                },
            modifier =
                Modifier
                    .size(CONTROL_SIZE)
                    .testTag(tag)
                    .semantics {
                        contentDescription = accessibilityLabel
                        role = if (switchState != null) Role.Switch else Role.Button
                        if (switchState != null) {
                            // Checkable, so TalkBack says on or off as a switch's state, and then what it costs.
                            toggleableState = ToggleableState(filled)
                            stateDescription = switchState
                        }
                    },
        ) {
            // The button carries the description; the icon and the word under it are for the eye.
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (tint != null && enabled) tint else androidx.compose.material3.LocalContentColor.current,
                modifier = Modifier.size(28.dp),
            )
        }
        Text(
            text = label,
            style = MaTypography.labelMedium,
            color = if (enabled) MaColors.textPrimary() else MaColors.textMuted(),
            maxLines = 1,
            modifier = Modifier.clearAndSetSemantics { },
        )
    }
}

/** The two buttons: big enough for a thumb, far enough apart not to be confused. */
internal val CONTROL_SIZE = 64.dp
internal val CONTROL_GAP = 40.dp

/** The gap with the switch for thinking beside them: three buttons and their words in 360 dp. */
private val CONTROL_GAP_THREE = 20.dp

/** The caption's block: room for five lines and the hint under them. */
private val CAPTION_BLOCK_HEIGHT = 156.dp

/**
 * The row voice mode draws with the face set to None (VoiceBars): the microphone's level while
 * listening; a drawn ripple or swell while M1K3 thinks or speaks, which holds still when motion
 * is off; flat at rest. Nothing ticks at rest or while listening: a new level is what redraws.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-06. Prior: none (new function).
 * Context: Kev, 2026-12-06: "when no avatar is enabled - voice mode should used out auto visualizer
 * too - the pixel face seems to default there". Confidence 0.65: seen on the emulator; whether the
 * Pixel's recogniser reports a level at all is unproven (it is optional for a recogniser).
 */
@Composable
private fun voiceBars(
    state: VoiceLoopState,
    micLevel: kotlinx.coroutines.flow.StateFlow<Float>?,
    motionAllowed: Boolean,
): List<Float> {
    val mode = VoiceBars.mode(state)
    var heard by remember { mutableStateOf(List(VoiceBars.BARS) { 0f }) }
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(mode, micLevel) {
        heard = List(VoiceBars.BARS) { 0f }
        if (mode == VoiceBars.Mode.LISTENING) micLevel?.collect { level -> heard = VoiceBars.heard(heard, level) }
    }
    LaunchedEffect(mode, motionAllowed) {
        val moves = mode == VoiceBars.Mode.THINKING || mode == VoiceBars.Mode.SPEAKING
        while (moves && motionAllowed) {
            kotlinx.coroutines.delay(BARS_TICK_MS)
            tick++
        }
    }
    return if (mode == VoiceBars.Mode.LISTENING) heard else VoiceBars.drawn(mode, tick)
}

private val BARS_HEIGHT = 120.dp
private const val BARS_TICK_MS = 70L

/** The face's ceiling on a tablet or a phone on its side; on a phone it takes the width. */
private val FACE_MAX_WIDTH = 420.dp

/** Lines scrolled off the top of the caption fade out instead of being cut through the middle. */
private fun Modifier.fadeTopEdge(visible: Boolean): Modifier =
    if (!visible) {
        this
    } else {
        graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(
                    brush = Brush.verticalGradient(0f to Color.Transparent, 0.3f to Color.Black),
                    blendMode = BlendMode.DstIn,
                )
            }
    }

/** Where voice mode's sounds have got to: the last state heard, and how often the mic has opened. Plain fields: nothing redraws for it. */
private class VoiceSoundTrail {
    var last: VoiceLoopState? = null
    var listens: Int = 0
}

// One preview per state: Android Studio draws them, and so does a phone or an emulator
// (`am start -n <app>/androidx.compose.ui.tooling.PreviewActivity --es composable <this file's class>.<name>`),
// which is how the layout was checked in the states that otherwise need a brain and a voice.

@Composable
private fun VoicePreview(
    state: VoiceLoopState,
    activity: AvatarActivity,
    lastError: String? = null,
    overNetwork: Boolean = false,
    think: VoiceThinkControl? = null,
    motion: Boolean = false,
    wants3D: Boolean = false,
) {
    MaTheme {
        VoiceScreenContent(
            state = state,
            lastError = lastError,
            overNetwork = overNetwork,
            think = think,
            avatarState = AvatarState(activity = activity),
            motionAllowed = motion,
            wants3D = wants3D,
            onAction = {},
            onLeave = {},
        )
    }
}

@Preview
@Composable
internal fun VoiceScreenIdlePreview() = VoicePreview(VoiceLoopState.Idle, AvatarActivity.IDLE)

@Preview
@Composable
internal fun VoiceScreenListeningPreview() =
    VoicePreview(VoiceLoopState.Listening("what's the weather doing tomorrow"), AvatarActivity.LISTENING)

@Preview
@Composable
internal fun VoiceScreenThinkingPreview() = VoicePreview(VoiceLoopState.AwaitingAnswer("what's the weather doing"), AvatarActivity.THINKING)

@Preview
@Composable
internal fun VoiceScreenSpeakingPreview() =
    VoicePreview(
        VoiceLoopState.Speaking(
            "Tomorrow starts dry and bright, with cloud building from the west through the afternoon. " +
                "Rain reaches you around six in the evening and stays overnight. It will be mild, about " +
                "eleven degrees, with a light south-westerly breeze. If you are cycling, the morning is the time to go. " +
                "Sunday looks better again: a clear, cold start and sunshine for most of the day.",
        ),
        AvatarActivity.SPEAKING,
    )

// The 3D face talking, in motion: its mouth opens and closes while M1K3 speaks. Open it on a device or the
// emulator with PreviewActivity to watch it (the IDE draws one still frame).
// Review: Kev + claude-opus-5.5, 2026-12-17 — new, for Kev's "the 3D face doesn't have a proper mouth talking
// animation like iOS". Six frames on the emulator showed the mouth open and close. Confidence 0.7.
@Preview
@Composable
internal fun VoiceScreenTalkingPreview() =
    VoicePreview(VoiceLoopState.Speaking("Tomorrow starts dry and bright."), AvatarActivity.SPEAKING, motion = true, wants3D = true)

@Preview
@Composable
internal fun VoiceScreenOverNetworkPreview() =
    VoicePreview(VoiceLoopState.Listening("what's on tomorrow"), AvatarActivity.LISTENING, overNetwork = true)

@Preview
@Composable
internal fun VoiceScreenThinkOnPreview() =
    VoicePreview(VoiceLoopState.Idle, AvatarActivity.IDLE, think = VoiceControls.think(brainThinks = true, voiceThinks = true))

@Preview
@Composable
internal fun VoiceScreenThinkOffPreview() =
    VoicePreview(VoiceLoopState.Idle, AvatarActivity.IDLE, think = VoiceControls.think(brainThinks = true, voiceThinks = false))

@Preview
@Composable
internal fun VoiceScreenErrorPreview() =
    VoicePreview(VoiceLoopState.Idle, AvatarActivity.IDLE, lastError = "I couldn't hear anything. Tap Talk to try again.")
