package app.m1k3.ai.assistant.onboarding

import app.m1k3.ai.domain.ai.M1K3Tier
import app.m1k3.ai.domain.avatar.FaceChoice
import app.m1k3.ai.domain.avatar.LifeMood
import app.m1k3.ai.domain.chat.AnswerStyle
import app.m1k3.ai.domain.memory.MemoryRide
import app.m1k3.ai.domain.tts.VoicePackState

/**
 * OnboardingUiState — State machine for the first-launch experience.
 *
 * Two steps, as on the iPhone app:
 * 1. [OnboardingStep.YourEngine] — "Pick a brain." (the device's recommendation is marked).
 * 2. [OnboardingStep.Awakening] — the brain downloads and wakes under the face. While it
 *    does, the person sets the rest up: a face, and M1K3's own voice if they want it.
 *    The chat opens when they say so ([isComplete]), never before the brain is in ([brainReady]).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-05 — [face], [voice] and [brainReady]. Kev: "we need a
 * proper onboarding polish pass too - especially to allow downloads so M1K3 is setup nicely".
 * Prior: Unknown (this file carried no signature). Confidence 0.75.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-05 (third pass) — [lifeMood]: the Life field behind
 * first run quickens while the brain downloads (Kev: "onboarding needs Conways game too").
 */
data class OnboardingUiState(
    val step: OnboardingStep = OnboardingStep.YourEngine,
    /** Recommended tier for this device */
    val recommendedTier: M1K3Tier? = null,
    /** Tier the user actually chose (defaults to recommendedTier) */
    val selectedTier: M1K3Tier? = null,
    val downloadState: OnboardingDownloadState = OnboardingDownloadState.Idle,
    /** The face picked during setup; saved as it is picked. */
    val face: FaceChoice = FaceChoice.default,
    /** M1K3's own voice: offered during setup, downloaded only when asked for. */
    val voice: VoicePackState = VoicePackState.NotInstalled,
    /** Where M1K3's ears have got to, and whether they are offered: only on a phone whose language they know. */
    val ears: VoicePackState = VoicePackState.NotInstalled,
    val offerEars: Boolean = false,
    /** "About you", typed at first run: the name as typed, one line about the person, and how long they like answers. */
    val name: String = "",
    val about: String = "",
    val style: AnswerStyle = AnswerStyle.default,
    /** True once the person has said hello: the app can open the chat. */
    val isComplete: Boolean = false
) {
    /**
     * The picked brain's short name when it keeps what is typed about the person but does not
     * answer with it ("Mini"), or null for one that does (MemoryRide: Big).
     */
    val aboutKeptButUnusedBy: String? get() = MemoryRide.unusedBy(selectedTier)

    /** The brain is on the phone: "Say hello" can be pressed. */
    val brainReady: Boolean get() = downloadState is OnboardingDownloadState.Complete

    /** How fast the Life field behind first run moves: quicker while the brain is on its way, at rest otherwise. */
    val lifeMood: LifeMood
        get() =
            when (downloadState) {
                OnboardingDownloadState.Starting, is OnboardingDownloadState.Downloading -> LifeMood.THINKING
                else -> LifeMood.REST
            }
}

enum class OnboardingStep {
    YourEngine,
    Awakening
}

sealed class OnboardingDownloadState {
    data object Idle : OnboardingDownloadState()
    data object Starting : OnboardingDownloadState()
    data class Downloading(
        val progressPercent: Int,
        val downloadedMb: Int,
        val totalMb: Int
    ) : OnboardingDownloadState()
    data object Complete : OnboardingDownloadState()
    data class Failed(val error: String) : OnboardingDownloadState()
}
