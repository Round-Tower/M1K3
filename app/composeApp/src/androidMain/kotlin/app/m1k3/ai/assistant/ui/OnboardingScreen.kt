package app.m1k3.ai.assistant.ui

import app.m1k3.ai.assistant.avatar.FoxPreviewImage
import app.m1k3.ai.assistant.avatar.LifeBackdrop
import app.m1k3.ai.domain.avatar.FirstRunFace
import app.m1k3.ai.domain.memory.MemoriesCopy
import app.m1k3.ai.domain.sound.Touch
import app.m1k3.ai.assistant.design.feedback.clickableFelt
import app.m1k3.ai.assistant.design.feedback.feel
import app.m1k3.ai.assistant.design.feedback.feelChange
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.m1k3.ai.assistant.avatar.AvatarState
import app.m1k3.ai.assistant.avatar.PixelFaceAvatar
import app.m1k3.ai.assistant.design.components.BrainArrivalRow
import app.m1k3.ai.assistant.design.components.brainArrivalFacts
import app.m1k3.ai.assistant.design.components.pixelStyle
import app.m1k3.ai.assistant.design.theme.MaTheme
import app.m1k3.ai.assistant.design.tokens.MaColors
import app.m1k3.ai.assistant.design.tokens.MaTypography
import app.m1k3.ai.assistant.onboarding.OnboardingDownloadState
import app.m1k3.ai.assistant.onboarding.OnboardingStep
import app.m1k3.ai.assistant.onboarding.OnboardingUiState
import app.m1k3.ai.assistant.onboarding.OnboardingViewModel
import app.m1k3.ai.assistant.onboarding.OnboardingVoiceOffer
import app.m1k3.ai.domain.ai.M1K3Tier
import app.m1k3.ai.domain.avatar.FaceChoice
import app.m1k3.ai.domain.chat.AnswerStyle
import app.m1k3.ai.domain.chat.BrainArrival
import app.m1k3.ai.domain.ear.EarCopy
import app.m1k3.ai.domain.tts.KokoroVoicePack
import app.m1k3.ai.domain.tts.VoicePackState
import org.koin.androidx.compose.koinViewModel

/**
 * First run, in the iPhone app's shape (`M1K3iOSApp/OnboardingScreen.swift`): the face over
 * a near-black gradient, the wordmark, then "Pick a brain." Picking one starts
 * its download, and the brain arrives under the face (the pixel-block bar and
 * one typed line at a time) before the chat opens.
 *
 * What is M1K3's here is the face, the wordmark and the download row. The
 * cards and the retry button are plain system controls (doctrine 1 and 2).
 *
 * Not here yet, and on the iPhone: "No download" for a phone whose own model
 * can answer as Mini.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.7. Seen on the
 * emulator; not on a phone. Prior: Unknown (the three-step orange screen this
 * replaces carried no signature).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-04 (later, from the code review) —
 * a failed download can go back to the list ("Pick another brain"), the bar
 * reads megabytes so it is never empty while bytes arrive, and the typed line
 * respects reduce motion. Confidence unchanged; not yet seen on a phone.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-05 — the time the brain takes to
 * download is now used: "Pick a face." (the iPhone's second step, which Android
 * can have now that it has a face setting) and an offer of M1K3's own voice,
 * fetched only if asked for. The chat opens on "Say hello", not by itself.
 * Kev: "we need a proper onboarding polish pass too - especially to allow
 * downloads so M1K3 is setup nicely". Offering the voice here is my reading of
 * that. Confidence 0.7: seen on an emulator, not on a phone.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-05 (third pass) — Kev: "onboarding needs
 * Conways game too" and "haptics / earcons on every button". The Life field runs
 * behind first run, dimmed as it is behind a chat with text, quicker while the
 * brain downloads. A pick ticks and "Say hello" plays the done chord, as on the
 * iPhone. Seen on an emulator; not heard or felt by anyone yet.
 *
 * Review: Kev + claude-opus-5.5, 2026-12-05 (fox pass) — the Life field keeps clear
 * of the face's box (Kev: "it seems the pixelation draws over the avatar too").
 * Confidence unchanged.
 *
 * Review: Kev + claude-opus-5.5, 2026-12-15 — Kev: "a setting / onboarding step with our user
 * context - user name, a little about them, and chat output style" and "adding the fox to the
 * onboarding - it doesn't switch when I selected it". While the brain downloads there is now
 * "About you" (a name, one line kept as a memory, how long answers are), all optional, and the
 * face at the top is the one picked: a picture of the fox, since the 3D one needs a loaded brain.
 * Seen on an emulator; not on a phone.
 *
 * Review: Kev + claude-opus-5-6, 2026-12-31 — M1K3's ears have a card under the voice's (Kev, on his Pixel: "it's not on the
 * on-boarding screen"), on a phone whose first language they know. Confidence 0.75.
 */
@Composable
fun OnboardingScreen(
    onComplete: () -> Unit,
    viewModel: OnboardingViewModel = koinViewModel(),
) {
    val state by viewModel.uiState.collectAsState()

    // "Say hello" was pressed: the brain is in, so the chat opens at once.
    LaunchedEffect(state.isComplete) {
        if (state.isComplete) onComplete()
    }

    OnboardingContent(
        state = state,
        onPick = viewModel::onBrainPicked,
        onRetry = viewModel::retryDownload,
        onPickAnother = viewModel::onPickAnother,
        onFace = viewModel::onFacePicked,
        onVoice = viewModel::onVoiceWanted,
        onEars = viewModel::onEarsWanted,
        onHello = viewModel::onSayHello,
        onName = viewModel::onNameTyped,
        onAbout = viewModel::onAboutTyped,
        onStyle = viewModel::onStylePicked,
    )
}

/** The Life field's brightness behind first run: the chat's value for when there is text over it. */
private const val ONBOARDING_LIFE_DIM = 0.6f

/** First run as a drawing of its state: no view model, so each state can be previewed. */
@Composable
internal fun OnboardingContent(
    state: OnboardingUiState,
    onPick: (M1K3Tier) -> Unit,
    onRetry: () -> Unit,
    onPickAnother: () -> Unit,
    onFace: (FaceChoice) -> Unit,
    onVoice: () -> Unit,
    onHello: () -> Unit,
    onName: (String) -> Unit = {},
    onAbout: (String) -> Unit = {},
    onStyle: (AnswerStyle) -> Unit = {},
    onEars: () -> Unit = {},
) {
    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0xFF0D0D1C), Color.Black))),
    ) {
        // Conway's Game of Life behind first run, as behind the chat and voice mode (Kev, 2026-12-05:
        // "onboarding needs Conways game too"). Dimmed, because this screen is mostly words; still for
        // reduce motion and battery saver.
        val context = androidx.compose.ui.platform.LocalContext.current
        val motionAllowed =
            androidx.compose.runtime.remember(context) {
                !app.m1k3.ai.assistant.avatar.animationsOff(context) && !app.m1k3.ai.assistant.avatar.powerSaving(context)
            }
        var faceBounds by androidx.compose.runtime.remember {
            androidx.compose.runtime.mutableStateOf<androidx.compose.ui.geometry.Rect?>(null)
        }
        LifeBackdrop(
            mood = state.lifeMood,
            animate = motionAllowed,
            dim = ONBOARDING_LIFE_DIM,
            keepClearOf = faceBounds,
        )
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(40.dp))
            // The face that was picked, not always the pixel face: picking the fox here changed
            // nothing on screen (Kev, 2026-12-15). The fox is a picture of it (FoxPreview); the 3D
            // one needs a loaded brain, and first run has none yet.
            val faceBox =
                Modifier
                    .size(width = 208.dp, height = 176.dp)
                    .alpha(0.85f)
                    .onGloballyPositioned { faceBounds = it.boundsInRoot() }
            when (FirstRunFace.of(state.face)) {
                FirstRunFace.PIXEL_FACE -> PixelFaceAvatar(state = AvatarState(), modifier = faceBox)
                FirstRunFace.FOX_PICTURE ->
                    FoxPreviewImage(modifier = faceBox.testTag("onboarding_fox_picture"), animate = motionAllowed)
                FirstRunFace.NOTHING -> Spacer(faceBox)
            }
            Spacer(Modifier.height(20.dp))
            Text(
                text = "M1K3",
                style = pixelStyle(size = 34.sp, letterSpacing = 3.sp),
                modifier = Modifier.semantics { heading() },
            )
            Spacer(Modifier.height(28.dp))

            AnimatedContent(
                targetState = state.step,
                transitionSpec = { fadeIn(tween(350)) togetherWith fadeOut(tween(200)) },
                label = "onboarding-step",
                modifier = Modifier.widthIn(max = 520.dp),
            ) { step ->
                when (step) {
                    OnboardingStep.YourEngine -> PickBrain(state = state, onPick = onPick)
                    OnboardingStep.Awakening ->
                        Column(verticalArrangement = Arrangement.spacedBy(24.dp)) {
                            BrainArriving(state = state, onRetry = onRetry, onPickAnother = onPickAnother)
                            // A failed download has its own two buttons; setup comes back when a brain is on its way.
                            if (state.downloadState !is OnboardingDownloadState.Failed) {
                                SetUpWhileWaiting(
                                    state = state,
                                    onFace = onFace,
                                    onVoice = onVoice,
                                    onEars = onEars,
                                    onHello = onHello,
                                    onName = onName,
                                    onAbout = onAbout,
                                    onStyle = onStyle,
                                )
                            }
                        }
                }
            }

            Spacer(Modifier.weight(1f))
            Row(
                modifier = Modifier.padding(vertical = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = null,
                    tint = MaColors.textMuted(),
                    modifier = Modifier.size(12.dp),
                )
                Text("Private by design", style = MaTypography.labelMedium, color = MaColors.textMuted())
            }
        }
    }
}

@Composable
private fun PickBrain(
    state: OnboardingUiState,
    onPick: (M1K3Tier) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "Pick a brain.",
            style = MaTypography.titleLarge,
            color = MaColors.textPrimary(),
            modifier = Modifier.padding(bottom = 4.dp).semantics { heading() },
        )
        M1K3Tier.all().forEach { tier ->
            BrainCard(
                tier = tier,
                suggested = tier == state.recommendedTier,
                onClick = feel(Touch.PICK) { onPick(tier) },
            )
        }
    }
}

@Composable
private fun BrainCard(
    tier: M1K3Tier,
    suggested: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    val name = tier.displayName.removeSuffix(" M1K3")
    Column(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(Color.White.copy(alpha = if (suggested) 0.12f else 0.07f))
                .border(1.dp, Color.White.copy(alpha = if (suggested) 0.32f else 0.14f), shape)
                .clickable(role = Role.Button, onClickLabel = "Pick $name", onClick = onClick)
                .padding(horizontal = 18.dp, vertical = 14.dp)
                .testTag("brain_card_${name.lowercase()}"),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(name, style = MaTypography.titleMedium, color = MaColors.textPrimary())
            if (suggested) {
                Text("Suggested for this phone", style = MaTypography.labelMedium, color = MaColors.textSecondary())
            }
        }
        Text(tier.tagline, style = MaTypography.bodyMedium, color = MaColors.textSecondary())
        Text(
            text = "${BrainArrival.sizeLabel(tier.downloadSizeMb)} one-time download, starts when you pick it",
            style = MaTypography.labelMedium,
            color = MaColors.textMuted(),
        )
    }
}

@Composable
private fun BrainArriving(
    state: OnboardingUiState,
    onRetry: () -> Unit,
    onPickAnother: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val reduceMotion = androidx.compose.runtime.remember(context) { app.m1k3.ai.assistant.avatar.animationsOff(context) }
    val name = state.selectedTier?.displayName?.removeSuffix(" M1K3") ?: "M1K3"
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        when (val download = state.downloadState) {
            is OnboardingDownloadState.Failed -> {
                Text(
                    text = "The download stopped.",
                    style = MaTypography.titleMedium,
                    color = MaColors.textPrimary(),
                )
                Text(
                    text = download.error,
                    style = MaTypography.bodySmall,
                    color = MaColors.textSecondary(),
                    textAlign = TextAlign.Center,
                )
                Button(onClick = feel(onClick = onRetry)) { Text("Try again") }
                TextButton(onClick = feel(onClick = onPickAnother)) { Text("Pick another brain") }
            }

            else -> {
                val (phase, facts) = arrival(download)
                BrainArrivalRow(phase = phase, name = name, sees = false, facts = facts, animate = !reduceMotion)
            }
        }
    }
}

/**
 * What there is to do while the brain downloads: pick a face, take the voice or
 * leave it, and say hello when the brain is in.
 */
@Composable
private fun SetUpWhileWaiting(
    state: OnboardingUiState,
    onFace: (FaceChoice) -> Unit,
    onVoice: () -> Unit,
    onEars: () -> Unit,
    onHello: () -> Unit,
    onName: (String) -> Unit,
    onAbout: (String) -> Unit,
    onStyle: (AnswerStyle) -> Unit,
) {
    val name = state.selectedTier?.displayName?.removeSuffix(" M1K3") ?: "M1K3"
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "Pick a face.",
            style = MaTypography.titleLarge,
            color = MaColors.textPrimary(),
            modifier = Modifier.padding(bottom = 4.dp).semantics { heading() },
        )
        Row(
            modifier = Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FaceChoice.picker().forEach { choice ->
                val selected = choice == state.face
                val shape = RoundedCornerShape(14.dp)
                Box(
                    modifier =
                        Modifier
                            .weight(1f)
                            .heightIn(min = 56.dp)
                            .clip(shape)
                            .background(Color.White.copy(alpha = if (selected) 0.16f else 0.07f))
                            .border(if (selected) 2.dp else 1.dp, Color.White.copy(alpha = if (selected) 0.7f else 0.14f), shape)
                            .selectable(selected = selected, role = Role.RadioButton, onClick = feel(Touch.PICK) { onFace(choice) })
                            .padding(horizontal = 8.dp, vertical = 12.dp)
                            .testTag("onboarding_face_${choice.key}"),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = choice.displayName,
                        style = MaTypography.labelLarge,
                        color = MaColors.textPrimary(),
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
        Text(
            text = state.face.footer,
            style = MaTypography.bodySmall,
            color = MaColors.textMuted(),
            textAlign = TextAlign.Center,
        )

        Spacer(Modifier.height(4.dp))
        AboutYou(state = state, onName = onName, onAbout = onAbout, onStyle = onStyle)
        Spacer(Modifier.height(4.dp))
        OfferCard(OnboardingVoiceOffer.TITLE, OnboardingVoiceOffer.of(state.voice, KokoroVoicePack.sizeLabel), "onboarding_voice", onVoice)
        if (state.offerEars) OfferCard(EarCopy.TITLE, OnboardingVoiceOffer.ears(state.ears), "onboarding_ears", onEars)
        Spacer(Modifier.height(4.dp))

        Button(
            onClick = feel(Touch.DONE, onHello),
            enabled = state.brainReady,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("onboarding_hello"),
        ) { Text("Say hello") }
        if (!state.brainReady) {
            Text(
                text = "$name is still arriving.",
                style = MaTypography.bodySmall,
                color = MaColors.textMuted(),
            )
        }
    }
}

/**
 * Who M1K3 is talking to: a name, one line about them, and how long they like answers. All three
 * can be left alone, and all three can be changed later in Settings.
 */
@Composable
private fun AboutYou(
    state: OnboardingUiState,
    onName: (String) -> Unit,
    onAbout: (String) -> Unit,
    onStyle: (AnswerStyle) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().testTag("onboarding_about_you"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = "About you.",
            style = MaTypography.titleLarge,
            color = MaColors.textPrimary(),
            modifier = Modifier.padding(bottom = 2.dp).semantics { heading() },
        )
        Text(
            text = "Skip any of this. You can change it in Settings.",
            style = MaTypography.bodySmall,
            color = MaColors.textMuted(),
            textAlign = TextAlign.Center,
        )
        androidx.compose.material3.OutlinedTextField(
            value = state.name,
            onValueChange = onName,
            label = { Text("Your name") },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().testTag("onboarding_name"),
        )
        androidx.compose.material3.OutlinedTextField(
            value = state.about,
            onValueChange = onAbout,
            label = { Text("One thing M1K3 should know") },
            placeholder = { Text("I'm a nurse and I work nights") },
            supportingText = {
                Text(
                    state.aboutKeptButUnusedBy?.let { MemoriesCopy.unusedBy(it) }
                        ?: "Saved as a memory when you say hello. Settings has the list, to add to or delete.",
                )
            },
            maxLines = 3,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().testTag("onboarding_about"),
        )
        Text(
            text = "How long should answers be?",
            style = MaTypography.labelLarge,
            color = MaColors.textPrimary(),
            modifier = Modifier.padding(top = 4.dp),
        )
        Row(
            modifier = Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AnswerStyle.picker().forEach { choice ->
                val selected = choice == state.style
                val shape = RoundedCornerShape(14.dp)
                Box(
                    modifier =
                        Modifier
                            .weight(1f)
                            .heightIn(min = 56.dp)
                            .clip(shape)
                            .background(Color.White.copy(alpha = if (selected) 0.16f else 0.07f))
                            .border(if (selected) 2.dp else 1.dp, Color.White.copy(alpha = if (selected) 0.7f else 0.14f), shape)
                            .selectable(selected = selected, role = Role.RadioButton, onClick = feel(Touch.PICK) { onStyle(choice) })
                            .padding(horizontal = 8.dp, vertical = 12.dp)
                            .testTag("onboarding_style_${choice.key}"),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(choice.displayName, style = MaTypography.labelLarge, color = MaColors.textPrimary(), textAlign = TextAlign.Center)
                }
            }
        }
        Text(
            text = state.style.footer,
            style = MaTypography.bodySmall,
            color = MaColors.textMuted(),
            textAlign = TextAlign.Center,
        )
    }
}

/** M1K3's own voice, or its ears: the size first, then one button. Nothing is fetched until it is pressed. */
@Composable
private fun OfferCard(
    title: String,
    offer: OnboardingVoiceOffer,
    tag: String,
    onWanted: () -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(Color.White.copy(alpha = 0.07f))
                .border(1.dp, Color.White.copy(alpha = 0.14f), shape)
                .padding(start = 18.dp, end = 10.dp, top = 12.dp, bottom = 12.dp)
                .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaTypography.titleMedium, color = MaColors.textPrimary())
            Text(
                text = offer.detail,
                style = MaTypography.bodySmall,
                // Not the accent: an error must not read as good news.
                color = if (offer.failed) MaColors.Error else MaColors.textSecondary(),
            )
            offer.progress?.let { fraction ->
                androidx.compose.material3.LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp, end = 8.dp),
                )
            }
        }
        offer.action?.let { label -> TextButton(onClick = feel(onClick = onWanted)) { Text(label) } }
    }
}

private fun arrival(download: OnboardingDownloadState): Pair<BrainArrival.Phase, String?> =
    when (download) {
        is OnboardingDownloadState.Downloading -> {
            // From the megabytes when they are known: a whole-number percent sits at
            // 0 for the first 28 MB of Big, and a started download must not look stalled.
            val fraction =
                if (download.totalMb > 0) {
                    (download.downloadedMb.toDouble() / download.totalMb).coerceIn(0.0, 1.0)
                } else {
                    download.progressPercent / 100.0
                }
            val phase = BrainArrival.phase(downloadFraction = fraction, isLoading = true) ?: BrainArrival.Phase.Waking
            phase to brainArrivalFacts(fraction, download.downloadedMb.toLong(), download.totalMb.toLong())
        }

        OnboardingDownloadState.Complete -> BrainArrival.Phase.Arrived to null

        else -> BrainArrival.Phase.Fetching(0.0) to null
    }

// One preview per moment of first run; a phone or an emulator draws them too
// (`am start -n <app>/androidx.compose.ui.tooling.PreviewActivity --es composable <this file's class>.<name>`).

@Composable
private fun OnboardingPreview(state: OnboardingUiState) {
    MaTheme {
        OnboardingContent(state = state, onPick = {}, onRetry = {}, onPickAnother = {}, onFace = {}, onVoice = {}, onHello = {})
    }
}

private val previewBig = OnboardingUiState(recommendedTier = M1K3Tier.Big, selectedTier = M1K3Tier.Big)

@Preview
@Composable
internal fun OnboardingPickBrainPreview() = OnboardingPreview(previewBig)

@Preview
@Composable
internal fun OnboardingArrivingPreview() =
    OnboardingPreview(
        previewBig.copy(
            step = OnboardingStep.Awakening,
            downloadState = OnboardingDownloadState.Downloading(progressPercent = 38, downloadedMb = 1064, totalMb = 2800),
        ),
    )

@Preview
@Composable
internal fun OnboardingVoiceComingPreview() =
    OnboardingPreview(
        previewBig.copy(
            step = OnboardingStep.Awakening,
            downloadState = OnboardingDownloadState.Downloading(progressPercent = 71, downloadedMb = 1988, totalMb = 2800),
            face = FaceChoice.PIXEL_FACE,
            voice = VoicePackState.Downloading(0.42f),
        ),
    )

@Preview
@Composable
internal fun OnboardingReadyPreview() =
    OnboardingPreview(
        previewBig.copy(
            step = OnboardingStep.Awakening,
            downloadState = OnboardingDownloadState.Complete,
            voice = VoicePackState.Installed,
        ),
    )

@Preview
@Composable
internal fun OnboardingFoxAboutYouPreview() =
    OnboardingPreview(
        previewBig.copy(
            step = OnboardingStep.Awakening,
            downloadState = OnboardingDownloadState.Downloading(progressPercent = 38, downloadedMb = 1064, totalMb = 2800),
            face = FaceChoice.picker().first { FirstRunFace.of(it) == FirstRunFace.FOX_PICTURE },
            name = "Niamh",
            about = "I'm a nurse and I work nights",
            style = AnswerStyle.SHORT,
        ),
    )

@Preview
@Composable
internal fun OnboardingFailedPreview() =
    OnboardingPreview(
        previewBig.copy(
            step = OnboardingStep.Awakening,
            downloadState = OnboardingDownloadState.Failed("The download stopped. Check the connection and try again."),
        ),
    )
