package app.m1k3.ai.assistant.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.m1k3.ai.assistant.platform.PreferenceKeys
import app.m1k3.ai.domain.ai.LlmModel
import app.m1k3.ai.domain.ai.M1K3Tier
import app.m1k3.ai.domain.platform.DeviceTier
import app.m1k3.ai.domain.platform.PreferencesStoreInterface
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * OnboardingViewModel — Orchestrates the first-launch experience.
 *
 * @param getDeviceTier Returns the [DeviceTier] for this device
 * @param downloadModel Downloads a model, emitting [OnboardingDownloadState] progress.
 *        The DI layer adapts from [DownloadProgress] (androidMain) to [OnboardingDownloadState]
 *        (commonMain) so this ViewModel stays KMP-safe.
 * @param prefs Persistent key-value store for completion flag
 */
class OnboardingViewModel(
    private val getDeviceTier: () -> DeviceTier,
    private val downloadModel: (LlmModel) -> Flow<OnboardingDownloadState>,
    private val prefs: PreferencesStoreInterface
) : ViewModel() {

    // First run opens on the brain pick, with this device's recommendation already in hand
    // (the iPhone app's first screen is "Pick a brain." too; there is no welcome page to tap past).
    private val _uiState = MutableStateFlow(
        M1K3Tier.forDevice(getDeviceTier()).let { recommended ->
            OnboardingUiState(recommendedTier = recommended, selectedTier = recommended)
        }
    )
    val uiState: StateFlow<OnboardingUiState> = _uiState.asStateFlow()

    // ===== Step navigation =====

    /** Picking a brain starts its download at once: the card says so. A second pick mid-download is ignored. */
    fun onBrainPicked(tier: M1K3Tier) {
        if (_uiState.value.step != OnboardingStep.YourEngine) return
        onTierSelected(tier)
        onInstallConfirmed()
    }

    fun onTierSelected(tier: M1K3Tier) {
        _uiState.update { it.copy(selectedTier = tier) }
    }

    fun onInstallConfirmed() {
        val tier = _uiState.value.selectedTier ?: return
        _uiState.update { it.copy(step = OnboardingStep.Awakening) }
        startDownload(tier.model)
    }

    // ===== Download =====

    private var downloadJob: Job? = null

    private fun startDownload(model: LlmModel) {
        downloadJob?.cancel()
        _uiState.update { it.copy(downloadState = OnboardingDownloadState.Starting) }

        downloadJob = viewModelScope.launch {
            downloadModel(model).collect { progress ->
                _uiState.update { it.copy(downloadState = progress) }

                if (progress is OnboardingDownloadState.Complete) {
                    prefs.setString(
                        PreferenceKeys.SELECTED_M1K3_TIER,
                        tierToKey(_uiState.value.selectedTier)
                    )
                    prefs.setBoolean(PreferenceKeys.ONBOARDING_COMPLETE, true)
                    _uiState.update { it.copy(isComplete = true) }
                }
            }
        }
    }

    /** "Try again" after a failure. Ignored otherwise: a second tap must not start a second download. */
    fun retryDownload() {
        if (_uiState.value.downloadState !is OnboardingDownloadState.Failed) return
        val tier = _uiState.value.selectedTier ?: return
        startDownload(tier.model)
    }

    /**
     * Back to the list after a failure: the brain that was picked may never fit
     * (no room, or too big for this connection), and retrying it for ever was the
     * only exit. Only after a failure: stopping a download that is running needs
     * a cancel on the download itself, which this view model does not have.
     */
    fun onPickAnother() {
        if (_uiState.value.downloadState !is OnboardingDownloadState.Failed) return
        downloadJob?.cancel()
        downloadJob = null
        _uiState.update { it.copy(step = OnboardingStep.YourEngine, downloadState = OnboardingDownloadState.Idle) }
    }

    // ===== Helpers =====

    private fun tierToKey(tier: M1K3Tier?): String = when (tier) {
        is M1K3Tier.Mini -> "mini"
        is M1K3Tier.Lil  -> "lil"
        is M1K3Tier.Big  -> "big"
        null             -> "lil"
    }
}
