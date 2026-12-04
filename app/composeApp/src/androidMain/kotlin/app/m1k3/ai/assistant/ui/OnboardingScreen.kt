package app.m1k3.ai.assistant.ui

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.m1k3.ai.assistant.avatar.AvatarState
import app.m1k3.ai.assistant.avatar.PixelFaceAvatar
import app.m1k3.ai.assistant.design.components.BrainArrivalRow
import app.m1k3.ai.assistant.design.components.brainArrivalFacts
import app.m1k3.ai.assistant.design.components.pixelStyle
import app.m1k3.ai.assistant.design.tokens.MaColors
import app.m1k3.ai.assistant.design.tokens.MaTypography
import app.m1k3.ai.assistant.onboarding.OnboardingDownloadState
import app.m1k3.ai.assistant.onboarding.OnboardingStep
import app.m1k3.ai.assistant.onboarding.OnboardingUiState
import app.m1k3.ai.assistant.onboarding.OnboardingViewModel
import app.m1k3.ai.domain.ai.M1K3Tier
import app.m1k3.ai.domain.chat.BrainArrival
import kotlinx.coroutines.delay
import org.koin.androidx.compose.koinViewModel

/**
 * First run, in the iPhone app's shape (`OnboardingView.swift`): the face over
 * a near-black gradient, the wordmark, then "Pick a brain." Picking one starts
 * its download, and the brain arrives under the face (the pixel-block bar and
 * one typed line at a time) before the chat opens.
 *
 * What is M1K3's here is the face, the wordmark and the download row. The
 * cards and the retry button are plain system controls (doctrine 1 and 2).
 *
 * Not here yet, and on the iPhone: the "Pick a face." step (Android has no
 * face setting to write to), and "No download" for a phone whose own model can
 * answer as Mini.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.7. Seen on the
 * emulator; not on a phone. Prior: Unknown (the three-step orange screen this
 * replaces carried no signature).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-04 (later, from the code review) —
 * a failed download can go back to the list ("Pick another brain"), the bar
 * reads megabytes so it is never empty while bytes arrive, and the typed line
 * respects reduce motion. Confidence unchanged; not yet seen on a phone.
 */
@Composable
fun OnboardingScreen(
    onComplete: () -> Unit,
    viewModel: OnboardingViewModel = koinViewModel(),
) {
    val state by viewModel.uiState.collectAsState()

    // The arrival beat ("Mini is ready", the full bar) holds before the chat opens.
    LaunchedEffect(state.isComplete) {
        if (state.isComplete) {
            delay(BrainArrival.ARRIVAL_HOLD_MS)
            onComplete()
        }
    }

    Box(
        modifier =
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0xFF0D0D1C), Color.Black))),
    ) {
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
            PixelFaceAvatar(
                state = AvatarState(),
                modifier = Modifier.size(width = 208.dp, height = 176.dp).alpha(0.85f),
            )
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
                    OnboardingStep.YourEngine -> PickBrain(state = state, onPick = viewModel::onBrainPicked)
                    OnboardingStep.Awakening ->
                        BrainArriving(state = state, onRetry = viewModel::retryDownload, onPickAnother = viewModel::onPickAnother)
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
                onClick = { onPick(tier) },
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
                Button(onClick = onRetry) { Text("Try again") }
                TextButton(onClick = onPickAnother) { Text("Pick another brain") }
            }

            else -> {
                val (phase, facts) = arrival(download)
                BrainArrivalRow(phase = phase, name = name, sees = false, facts = facts, animate = !reduceMotion)
            }
        }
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
