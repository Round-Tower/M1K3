package app.m1k3.ai.assistant.onboarding

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.m1k3.ai.domain.ai.BigEngineChoice
import app.m1k3.ai.domain.ai.BrainConfig
import app.m1k3.ai.domain.ai.LlmModel
import app.m1k3.ai.domain.ai.M1K3Tier
import app.m1k3.ai.domain.ai.PrefsBrainConfigStore
import app.m1k3.ai.domain.avatar.FaceChoice
import app.m1k3.ai.domain.chat.AnswerStyle
import app.m1k3.ai.domain.memory.KeptMemory
import app.m1k3.ai.domain.platform.DeviceTier
import app.m1k3.ai.domain.platform.PreferenceKeys
import app.m1k3.ai.domain.platform.PreferencesStoreInterface
import app.m1k3.ai.domain.tts.VoicePackState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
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
 * @param voiceState Where M1K3's own voice has got to (not on the phone, downloading, installed).
 * @param installVoice Starts the voice's download. Called only when the person asks for it.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-05 — setup goes on under the brain's download: a face
 * ([onFacePicked]) and the voice ([onVoiceWanted]); the chat opens on [onSayHello], not by itself
 * when the download ends. Kev: "we need a proper onboarding polish pass too - especially to allow
 * downloads so M1K3 is setup nicely". The face step is the iPhone app's; offering the voice here
 * is my reading of "allow downloads". Prior: Unknown (unsigned file). Confidence 0.75.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 (later) — the tier is saved through `BrainConfig`, under the key and values it
 * always had (OnboardingViewModelTest still reads "lil" from the old key). Confidence 0.85.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-11 — the pick writes the person's yes to the download
 * ([acceptDownload]) before anything is fetched. Kev: "downloads should be handled via the user
 * accepting them". Confidence 0.8 (OnboardingViewModelTest).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-10 — a new Big fetches LiteRT's file and is saved as LiteRT
 * (Kev: "yes - i think bigs default should be lite RT"; `BigEngineChoice.setUp` is the rule). The
 * engine is saved with the tier, when the file has arrived. A phone that already holds Big's
 * llama.cpp file keeps it. Confidence 0.7: unit-tested; no phone has onboarded this way yet.
 *
 * Review: Kev + claude-opus-5-6, 2026-12-31 — M1K3's ears are offered beside the voice ([onEarsWanted]). Confidence 0.8.
 */
class OnboardingViewModel(
    private val getDeviceTier: () -> DeviceTier,
    private val downloadModel: (LlmModel) -> Flow<OnboardingDownloadState>,
    private val prefs: PreferencesStoreInterface,
    voiceState: Flow<VoicePackState> = flowOf(VoicePackState.NotInstalled),
    private val installVoice: () -> Unit = {},
    /** Where M1K3's ears have got to, and what starts their download, as for the voice. */
    earsState: Flow<VoicePackState> = flowOf(VoicePackState.NotInstalled),
    private val installEars: () -> Unit = {},
    /** Whether the ears know this phone's first language: they are offered only then. */
    private val offerEars: Boolean = false,
    /** Whether a model's file is already on this phone, whole (platform-injected; nothing is, on a first run). */
    private val isModelOnPhone: (LlmModel) -> Boolean = { false },
    /**
     * Writes down the person's yes to a file's download. Called only from the pick of a brain,
     * whose card names the size and says the download starts on the pick (and from "Try again"
     * on that same pick). The download manager refuses a file with no yes on record.
     */
    private val acceptDownload: (LlmModel) -> Unit = {},
    /**
     * Keeps one line the person typed about themselves, as a memory (the book is encrypted and
     * left out of backups; a settings field would be neither). Called once, on "Say hello".
     * Kev + claude-opus-5.5, 2026-12-15 (Kev: "user name, a little about them, and chat output style").
     */
    private val keepAboutYou: (String) -> Unit = {},
) : ViewModel() {

    // First run opens on the brain pick, with this device's recommendation already in hand
    // (the iPhone app's first screen is "Pick a brain." too; there is no welcome page to tap past).
    private val _uiState = MutableStateFlow(
        M1K3Tier.forDevice(getDeviceTier()).let { recommended ->
            OnboardingUiState(
                recommendedTier = recommended,
                selectedTier = recommended,
                face = FaceChoice.fromKey(prefs.getString(FaceChoice.PREF_KEY, null)),
                name = prefs.getString(PreferenceKeys.USER_NAME, null).orEmpty(),
                style = AnswerStyle.fromKey(prefs.getString(AnswerStyle.PREF_KEY, null)),
                offerEars = offerEars,
            )
        }
    )
    val uiState: StateFlow<OnboardingUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            voiceState.collect { voice -> _uiState.update { it.copy(voice = voice) } }
        }
        viewModelScope.launch {
            earsState.collect { ears -> _uiState.update { it.copy(ears = ears) } }
        }
        // A view model made when the brain has ALREADY arrived: the app was killed on the setup
        // step and brought back with its saved screen. There is nothing left to pick, so open
        // the chat; never "Pick a brain." a second time.
        if (prefs.getBoolean(PreferenceKeys.ONBOARDING_COMPLETE, false)) {
            _uiState.update { it.copy(isComplete = true) }
        }
    }

    // ===== Setting up under the download =====

    /** Saved at once, where Settings and the chat read it. */
    fun onFacePicked(face: FaceChoice) {
        prefs.setString(FaceChoice.PREF_KEY, face.key)
        _uiState.update { it.copy(face = face) }
    }

    /** "Get the voice": starts its download, unless it is already coming or here. */
    fun onVoiceWanted() {
        when (_uiState.value.voice) {
            VoicePackState.NotInstalled, is VoicePackState.Failed -> installVoice()
            is VoicePackState.Downloading, VoicePackState.Installed -> Unit
        }
    }

    /** "Get the ears": as [onVoiceWanted]. */
    fun onEarsWanted() {
        when (_uiState.value.ears) {
            VoicePackState.NotInstalled, is VoicePackState.Failed -> installEars()
            is VoicePackState.Downloading, VoicePackState.Installed -> Unit
        }
    }

    /** "Say hello": opens the chat. Only once the brain is in; a voice still downloading carries on behind it. */
    fun onSayHello() {
        if (!_uiState.value.brainReady || _uiState.value.isComplete) return
        // A book that will not take the line must not stop the chat opening: it can be typed again in Memories.
        _uiState.value.about.trim().takeIf { it.isNotEmpty() }?.let { line ->
            runCatching { keepAboutYou(line) }.onFailure { co.touchlab.kermit.Logger.withTag("Onboarding").w { "about-you line not kept: ${it::class.simpleName}" } }
        }
        _uiState.update { it.copy(isComplete = true) }
    }

    // ===== About you =====

    /** Saved at once, trimmed, where Settings and the chat read it. */
    fun onNameTyped(name: String) {
        prefs.setString(PreferenceKeys.USER_NAME, name.trim())
        _uiState.update { it.copy(name = name) }
    }

    /** One line about the person, held to a memory's length. Kept on [onSayHello], not while it is typed. */
    fun onAboutTyped(about: String) {
        _uiState.update { it.copy(about = about.take(KeptMemory.MAX_CHARS)) }
    }

    /** Saved at once, where the chat reads it. */
    fun onStylePicked(style: AnswerStyle) {
        prefs.setString(AnswerStyle.PREF_KEY, style.key)
        _uiState.update { it.copy(style = style) }
    }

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
        startDownload(tier)
    }

    // ===== Download =====

    private var downloadJob: Job? = null

    private fun startDownload(tier: M1K3Tier) {
        downloadJob?.cancel()
        _uiState.update { it.copy(downloadState = OnboardingDownloadState.Starting) }

        // Big's file depends on its engine: a new Big is LiteRT's, and fetches LiteRT's file.
        val bigEngine = if (tier == M1K3Tier.Big) bigSetUp().engine else null
        val liteRt = bigEngine != null && bigEngine != BigEngineChoice.LLAMA_CPP
        val model = if (liteRt) LlmModel.Gemma4_E2B_LiteRt else tier.model

        acceptDownload(model)
        downloadJob = viewModelScope.launch {
            downloadModel(model).collect { progress ->
                _uiState.update { it.copy(downloadState = progress) }

                if (progress is OnboardingDownloadState.Complete) {
                    val brain = PrefsBrainConfigStore(prefs)
                    brain.saveTier(_uiState.value.selectedTier ?: BrainConfig.FALLBACK_TIER)
                    // With the tier, and only now: an engine saved before its file is here would
                    // name an engine that cannot answer.
                    if (liteRt) bigEngine?.let(brain::saveBigEngine)
                    // Saved now, not at "Say hello": a phone that is put down here
                    // opens on the chat next time, with the brain it already has.
                    prefs.setBoolean(PreferenceKeys.ONBOARDING_COMPLETE, true)
                }
            }
        }
    }

    /** "Try again" after a failure. Ignored otherwise: a second tap must not start a second download. */
    fun retryDownload() {
        if (_uiState.value.downloadState !is OnboardingDownloadState.Failed) return
        val tier = _uiState.value.selectedTier ?: return
        startDownload(tier)
    }

    private fun bigSetUp() =
        BigEngineChoice.setUp(
            savedKey = prefs.getString(BigEngineChoice.PREF_KEY, null),
            ggufOnPhone = isModelOnPhone(LlmModel.Gemma4_E2B),
            liteRtOnPhone = isModelOnPhone(LlmModel.Gemma4_E2B_LiteRt),
        )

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

}
