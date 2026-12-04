package app.m1k3.ai.assistant.onboarding

import app.m1k3.ai.domain.ai.M1K3Tier

/**
 * OnboardingUiState — State machine for the first-launch experience.
 *
 * Two steps, as on the iPhone app:
 * 1. [OnboardingStep.YourEngine] — "Pick a brain." (the device's recommendation is marked).
 * 2. [OnboardingStep.Awakening] — the brain downloads and wakes under the face.
 */
data class OnboardingUiState(
    val step: OnboardingStep = OnboardingStep.YourEngine,
    /** Recommended tier for this device */
    val recommendedTier: M1K3Tier? = null,
    /** Tier the user actually chose (defaults to recommendedTier) */
    val selectedTier: M1K3Tier? = null,
    val downloadState: OnboardingDownloadState = OnboardingDownloadState.Idle,
    /** True once onboarding is complete and app can navigate to Chat */
    val isComplete: Boolean = false
)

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
