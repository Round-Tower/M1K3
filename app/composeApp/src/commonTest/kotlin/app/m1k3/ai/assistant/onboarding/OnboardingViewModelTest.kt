package app.m1k3.ai.assistant.onboarding

import app.m1k3.ai.domain.ai.BigEngineChoice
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * TDD Tests for OnboardingViewModel.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class OnboardingViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()

    @BeforeTest
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    // ===== Helpers =====

    private fun fakePrefs() = FakePreferences()

    private var voiceAsks = 0
    private var earAsks = 0

    private fun vmFor(
        deviceTier: DeviceTier = DeviceTier.HIGH_END,
        downloadFlow: Flow<OnboardingDownloadState> = flowOf(),
        prefs: PreferencesStoreInterface = fakePrefs(),
        voice: Flow<VoicePackState> = flowOf(VoicePackState.NotInstalled),
        ears: Flow<VoicePackState> = flowOf(VoicePackState.NotInstalled),
    ) = OnboardingViewModel(
        getDeviceTier = { deviceTier },
        downloadModel = { downloadFlow },
        prefs = prefs,
        voiceState = voice,
        installVoice = { voiceAsks += 1 },
        earsState = ears,
        installEars = { earAsks += 1 },
        offerEars = true,
    )

    // ===== Initial state =====

    @Test
    fun `it opens on the brain pick`() {
        assertEquals(OnboardingStep.YourEngine, vmFor().uiState.value.step)
    }

    @Test
    fun `initial download state is Idle`() {
        assertIs<OnboardingDownloadState.Idle>(vmFor().uiState.value.downloadState)
    }

    @Test
    fun `the recommended brain is known on arrival`() {
        assertIs<M1K3Tier.Lil>(vmFor(deviceTier = DeviceTier.BUDGET).uiState.value.recommendedTier)
    }

    // ===== The recommendation =====

    @Test
    fun `FLAGSHIP maps to Big M1K3`() {
        val vm = vmFor(deviceTier = DeviceTier.FLAGSHIP)
        assertIs<M1K3Tier.Big>(vm.uiState.value.recommendedTier)
    }

    @Test
    fun `HIGH_END maps to Big M1K3`() {
        val vm = vmFor(deviceTier = DeviceTier.HIGH_END)
        assertIs<M1K3Tier.Big>(vm.uiState.value.recommendedTier)
    }

    @Test
    fun `BUDGET maps to Lil M1K3`() {
        val vm = vmFor(deviceTier = DeviceTier.BUDGET)
        assertIs<M1K3Tier.Lil>(vm.uiState.value.recommendedTier)
    }

    @Test
    fun `LOW_END maps to Mini M1K3`() {
        val vm = vmFor(deviceTier = DeviceTier.LOW_END)
        assertIs<M1K3Tier.Mini>(vm.uiState.value.recommendedTier)
    }

    @Test
    fun `recommended tier is also selected by default`() {
        val vm = vmFor(deviceTier = DeviceTier.BUDGET)
        assertEquals(vm.uiState.value.recommendedTier, vm.uiState.value.selectedTier)
    }

    // ===== Tier selection =====

    @Test
    fun `onTierSelected updates selectedTier`() {
        val vm = vmFor()
        vm.onTierSelected(M1K3Tier.Mini)
        assertIs<M1K3Tier.Mini>(vm.uiState.value.selectedTier)
    }

    @Test
    fun `tier selection does not change recommendedTier`() {
        val vm = vmFor(deviceTier = DeviceTier.HIGH_END)
        val recommended = vm.uiState.value.recommendedTier
        vm.onTierSelected(M1K3Tier.Mini)
        assertEquals(recommended, vm.uiState.value.recommendedTier)
    }

    // ===== Picking a brain =====

    @Test
    fun `picking a brain selects it and starts its download at once`() = runTest {
        val asked = mutableListOf<LlmModel>()
        val vm = OnboardingViewModel(
            getDeviceTier = { DeviceTier.HIGH_END },
            downloadModel = { model -> asked += model; flowOf(OnboardingDownloadState.Starting) },
            prefs = fakePrefs()
        )
        vm.onBrainPicked(M1K3Tier.Mini)
        assertIs<M1K3Tier.Mini>(vm.uiState.value.selectedTier)
        assertEquals(OnboardingStep.Awakening, vm.uiState.value.step)
        assertEquals(listOf(M1K3Tier.Mini.model), asked)
    }

    @Test
    fun `a second pick while one is downloading is ignored`() = runTest {
        val asked = mutableListOf<LlmModel>()
        val vm = OnboardingViewModel(
            getDeviceTier = { DeviceTier.HIGH_END },
            downloadModel = { model -> asked += model; flowOf(OnboardingDownloadState.Starting) },
            prefs = fakePrefs()
        )
        vm.onBrainPicked(M1K3Tier.Mini)
        vm.onBrainPicked(M1K3Tier.Big)
        assertIs<M1K3Tier.Mini>(vm.uiState.value.selectedTier)
        assertEquals(1, asked.size)
    }

    @Test
    fun `after a failed download another brain can be picked`() = runTest {
        val asked = mutableListOf<LlmModel>()
        val vm = OnboardingViewModel(
            getDeviceTier = { DeviceTier.HIGH_END },
            downloadModel = { model ->
                asked += model
                flowOf(if (asked.size == 1) OnboardingDownloadState.Failed("no room") else OnboardingDownloadState.Starting)
            },
            prefs = fakePrefs()
        )
        vm.onBrainPicked(M1K3Tier.Big)
        assertIs<OnboardingDownloadState.Failed>(vm.uiState.value.downloadState)

        vm.onPickAnother()
        assertEquals(OnboardingStep.YourEngine, vm.uiState.value.step)
        assertIs<OnboardingDownloadState.Idle>(vm.uiState.value.downloadState)

        vm.onBrainPicked(M1K3Tier.Mini)
        assertIs<M1K3Tier.Mini>(vm.uiState.value.selectedTier)
        assertEquals(2, asked.size)
    }

    // Kev, 2026-12-10: "yes - i think bigs default should be lite RT".
    @Test
    fun `a new Big fetches LiteRT's file, and LiteRT is saved with the tier when it lands`() = runTest {
        val asked = mutableListOf<LlmModel>()
        val prefs = fakePrefs()
        val vm = OnboardingViewModel(
            getDeviceTier = { DeviceTier.HIGH_END },
            downloadModel = { model -> asked += model; flowOf(OnboardingDownloadState.Complete) },
            prefs = prefs,
        )
        vm.onBrainPicked(M1K3Tier.Big)

        assertEquals(listOf<LlmModel>(LlmModel.Gemma4_E2B_LiteRt), asked)
        val saved = PrefsBrainConfigStore(prefs).read()
        assertEquals(M1K3Tier.Big, saved.tier)
        assertEquals(BigEngineChoice.NEW_BIG, saved.bigEngine)
    }

    @Test
    fun `the engine is not saved before the file has arrived, and try again asks for the same file`() = runTest {
        val asked = mutableListOf<LlmModel>()
        val prefs = fakePrefs()
        val vm = OnboardingViewModel(
            getDeviceTier = { DeviceTier.HIGH_END },
            downloadModel = { model -> asked += model; flowOf(OnboardingDownloadState.Failed("no room")) },
            prefs = prefs,
        )
        vm.onBrainPicked(M1K3Tier.Big)
        assertEquals(null, prefs.getString(BigEngineChoice.PREF_KEY, null))

        vm.retryDownload()

        assertEquals(List<LlmModel>(2) { LlmModel.Gemma4_E2B_LiteRt }, asked)
        assertEquals(null, prefs.getString(BigEngineChoice.PREF_KEY, null))
    }

    @Test
    fun `a phone that already holds Big's llama cpp file keeps it, and no engine is saved`() = runTest {
        val asked = mutableListOf<LlmModel>()
        val prefs = fakePrefs()
        val vm = OnboardingViewModel(
            getDeviceTier = { DeviceTier.HIGH_END },
            downloadModel = { model -> asked += model; flowOf(OnboardingDownloadState.Complete) },
            prefs = prefs,
            isModelOnPhone = { it == LlmModel.Gemma4_E2B },
        )
        vm.onBrainPicked(M1K3Tier.Big)

        assertEquals(listOf<LlmModel>(LlmModel.Gemma4_E2B), asked)
        assertEquals(null, prefs.getString(BigEngineChoice.PREF_KEY, null))
    }

    @Test
    fun `llama cpp chosen before, as a restored backup can hold it, fetches Big's llama cpp file`() = runTest {
        val asked = mutableListOf<LlmModel>()
        val prefs = fakePrefs().apply {
            setString(BigEngineChoice.PREF_KEY, BigEngineChoice.LLAMA_CPP.key)
        }
        val vm = OnboardingViewModel(
            getDeviceTier = { DeviceTier.HIGH_END },
            downloadModel = { model -> asked += model; flowOf(OnboardingDownloadState.Complete) },
            prefs = prefs,
        )
        vm.onBrainPicked(M1K3Tier.Big)

        assertEquals(listOf<LlmModel>(LlmModel.Gemma4_E2B), asked)
        assertEquals("llama_cpp", prefs.getString(BigEngineChoice.PREF_KEY, null))
    }

    @Test
    fun `Mini and Lil save no engine`() = runTest {
        for (tier in listOf(M1K3Tier.Mini, M1K3Tier.Lil)) {
            val asked = mutableListOf<LlmModel>()
            val prefs = fakePrefs()
            val vm = OnboardingViewModel(
                getDeviceTier = { DeviceTier.HIGH_END },
                downloadModel = { model -> asked += model; flowOf(OnboardingDownloadState.Complete) },
                prefs = prefs,
            )
            vm.onBrainPicked(tier)
            assertEquals(listOf(tier.model), asked)
            assertEquals(null, prefs.getString(BigEngineChoice.PREF_KEY, null))
        }
    }

    @Test
    fun `there is no way back to the list while a download is running`() = runTest {
        val vm = vmFor(downloadFlow = flowOf(OnboardingDownloadState.Downloading(10, 28, 280)))
        vm.onBrainPicked(M1K3Tier.Mini)
        vm.onPickAnother()
        assertEquals(OnboardingStep.Awakening, vm.uiState.value.step)
    }

    @Test
    fun `try again does nothing unless the download failed`() = runTest {
        val asked = mutableListOf<LlmModel>()
        val vm = OnboardingViewModel(
            getDeviceTier = { DeviceTier.HIGH_END },
            downloadModel = { model -> asked += model; flowOf(OnboardingDownloadState.Downloading(10, 28, 280)) },
            prefs = fakePrefs()
        )
        vm.onBrainPicked(M1K3Tier.Mini)
        vm.retryDownload()
        vm.retryDownload()
        assertEquals(1, asked.size)
    }

    // The card a brain is picked on names its size and says the download starts on the pick
    // (OnboardingScreen): the pick is the person's yes, and it is written down for the file that
    // will really be fetched, because the download manager refuses any file with no yes on record.
    @Test
    fun `picking a brain is the yes to its download, for the file that is really fetched`() = runTest {
        val accepted = mutableListOf<LlmModel>()
        val fetched = mutableListOf<LlmModel>()
        fun vm() = OnboardingViewModel(
            getDeviceTier = { DeviceTier.HIGH_END },
            downloadModel = { model ->
                assertEquals(listOf(model), accepted.takeLast(1), "accepted before it is fetched")
                fetched += model
                flowOf(OnboardingDownloadState.Downloading(10, 28, 280))
            },
            prefs = fakePrefs(),
            acceptDownload = { accepted += it },
        )
        vm().onBrainPicked(M1K3Tier.Lil)
        vm().onBrainPicked(M1K3Tier.Big)
        assertEquals(listOf(LlmModel.Qwen35_2B, LlmModel.Gemma4_E2B_LiteRt), fetched)
        assertEquals(fetched, accepted)
    }

    @Test
    fun `nothing is accepted before a brain is picked`() = runTest {
        val accepted = mutableListOf<LlmModel>()
        OnboardingViewModel(getDeviceTier = { DeviceTier.HIGH_END }, downloadModel = { flowOf() }, prefs = fakePrefs(), acceptDownload = { accepted += it })
        assertEquals(emptyList(), accepted)
    }

    // ===== Install → Awakening =====

    @Test
    fun `onInstallConfirmed transitions to Awakening`() = runTest {
        val vm = vmFor(
            deviceTier = DeviceTier.BUDGET,
            downloadFlow = flowOf(OnboardingDownloadState.Complete)
        )
        vm.onInstallConfirmed()
        assertEquals(OnboardingStep.Awakening, vm.uiState.value.step)
    }

    // ===== Download flow =====

    @Test
    fun `the brain arriving does not open the chat by itself`() = runTest {
        // Setup goes on under the download (a face, the voice); the person says when they are done.
        val vm = vmFor(downloadFlow = flowOf(OnboardingDownloadState.Complete))
        vm.onInstallConfirmed()

        assertTrue(vm.uiState.value.brainReady)
        assertFalse(vm.uiState.value.isComplete)
    }

    @Test
    fun `say hello opens the chat once the brain is ready`() = runTest {
        val vm = vmFor(downloadFlow = flowOf(OnboardingDownloadState.Complete))
        vm.onInstallConfirmed()

        vm.onSayHello()

        assertTrue(vm.uiState.value.isComplete)
    }

    @Test
    fun `say hello does nothing while the brain is still arriving`() = runTest {
        val vm = vmFor(downloadFlow = flowOf(OnboardingDownloadState.Downloading(50, 310, 620)))
        vm.onInstallConfirmed()

        vm.onSayHello()

        assertFalse(vm.uiState.value.brainReady)
        assertFalse(vm.uiState.value.isComplete)
    }

    @Test
    fun `successful download sets downloadState to Complete`() = runTest {
        val vm = vmFor(
            downloadFlow = flowOf(OnboardingDownloadState.Complete)
        )
        vm.onInstallConfirmed()
        assertIs<OnboardingDownloadState.Complete>(vm.uiState.value.downloadState)
    }

    @Test
    fun `failed download sets downloadState to Failed`() = runTest {
        val vm = vmFor(
            downloadFlow = flowOf(OnboardingDownloadState.Failed("Network error"))
        )
        vm.onInstallConfirmed()
        val state = vm.uiState.value.downloadState as OnboardingDownloadState.Failed
        assertEquals("Network error", state.error)
    }

    @Test
    fun `in-progress download updates progressPercent`() = runTest {
        val vm = vmFor(
            downloadFlow = flowOf(
                OnboardingDownloadState.Downloading(50, 310, 620)
            )
        )
        vm.onInstallConfirmed()
        val state = vm.uiState.value.downloadState as OnboardingDownloadState.Downloading
        assertEquals(50, state.progressPercent)
    }

    // ===== Preferences =====

    @Test
    fun `completed download persists ONBOARDING_COMPLETE`() = runTest {
        val prefs = fakePrefs()
        val vm = vmFor(
            prefs = prefs,
            downloadFlow = flowOf(OnboardingDownloadState.Complete)
        )
        vm.onInstallConfirmed()
        assertTrue(prefs.getBoolean(PreferenceKeys.ONBOARDING_COMPLETE, false))
    }

    @Test
    fun `a view model made after the brain already arrived opens the chat at once`() = runTest {
        // The app was killed on the setup step and brought back with its saved state: the brain is
        // in and the pick is saved, so this must never show "Pick a brain." again.
        val prefs = fakePrefs()
        prefs.setBoolean(PreferenceKeys.ONBOARDING_COMPLETE, true)

        val vm = vmFor(prefs = prefs)

        assertTrue(vm.uiState.value.isComplete)
    }

    @Test
    fun `a first run does not open the chat before anything is picked`() = runTest {
        assertFalse(vmFor().uiState.value.isComplete)
    }

    @Test
    fun `completed download persists Lil tier key for BUDGET device`() = runTest {
        val prefs = fakePrefs()
        val vm = vmFor(
            deviceTier = DeviceTier.BUDGET,
            prefs = prefs,
            downloadFlow = flowOf(OnboardingDownloadState.Complete)
        )
        vm.onInstallConfirmed()
        assertEquals("lil", prefs.getString(PreferenceKeys.SELECTED_M1K3_TIER, null))
    }

    // ===== Setting M1K3 up while the brain downloads: a face and the voice =====
    // Kev, 2026-12-05: "we need a proper onboarding polish pass too - especially to allow
    // downloads so M1K3 is setup nicely".

    @Test
    fun `the face offered first is the one the app would show anyway`() {
        assertEquals(FaceChoice.default, vmFor().uiState.value.face)
    }

    @Test
    fun `a face picked during setup is saved where Settings and the chat read it`() = runTest {
        val prefs = fakePrefs()
        val vm = vmFor(prefs = prefs, downloadFlow = flowOf(OnboardingDownloadState.Downloading(10, 50, 500)))
        vm.onInstallConfirmed()

        vm.onFacePicked(FaceChoice.PIXEL_FACE)

        assertEquals(FaceChoice.PIXEL_FACE, vm.uiState.value.face)
        assertEquals(FaceChoice.PIXEL_FACE.key, prefs.getString(FaceChoice.PREF_KEY, null))
    }

    @Test
    fun `asking for the voice starts its download`() = runTest {
        val vm = vmFor()

        vm.onVoiceWanted()

        assertEquals(1, voiceAsks)
    }

    // Kev, 2026-12-31: "it's not on the on-boarding screen".
    @Test
    fun `the ears are offered in setup, fetched only when asked for, and only once`() = runTest {
        val vm = vmFor()
        assertTrue(vm.uiState.value.offerEars)
        assertEquals(0, earAsks)
        vm.onEarsWanted()
        assertEquals(1 to 0, earAsks to voiceAsks)
        vmFor(ears = flowOf(VoicePackState.Installed)).onEarsWanted()
        vmFor(ears = flowOf(VoicePackState.Downloading(0.2f))).onEarsWanted()
        assertEquals(1, earAsks)
        vmFor(ears = flowOf(VoicePackState.Failed("It stopped."))).onEarsWanted()
        assertEquals(2, earAsks)
    }

    @Test
    fun `nothing is downloaded for the voice unless it is asked for`() = runTest {
        val vm = vmFor(downloadFlow = flowOf(OnboardingDownloadState.Complete))
        vm.onInstallConfirmed()
        vm.onSayHello()

        assertEquals(0, voiceAsks)
    }

    @Test
    fun `the voice's progress is shown as it downloads`() = runTest {
        val vm = vmFor(voice = flowOf(VoicePackState.Downloading(0.5f)))

        assertEquals(VoicePackState.Downloading(0.5f), vm.uiState.value.voice)
    }

    @Test
    fun `a voice that is downloading or installed is not asked for twice`() = runTest {
        vmFor(voice = flowOf(VoicePackState.Downloading(0.2f))).onVoiceWanted()
        vmFor(voice = flowOf(VoicePackState.Installed)).onVoiceWanted()

        assertEquals(0, voiceAsks)
    }

    @Test
    fun `a voice download that failed can be asked for again`() = runTest {
        val vm = vmFor(voice = flowOf(VoicePackState.Failed("The download stopped.")))

        vm.onVoiceWanted()

        assertEquals(1, voiceAsks)
    }

    @Test
    fun `the voice never holds up hello`() = runTest {
        val vm =
            vmFor(
                downloadFlow = flowOf(OnboardingDownloadState.Complete),
                voice = flowOf(VoicePackState.Downloading(0.1f)),
            )
        vm.onInstallConfirmed()

        vm.onSayHello()

        assertTrue(vm.uiState.value.isComplete)
    }

    // ===== About you (Kev, 2026-12-15: "user name, a little about them, and chat output style") =====

    private fun aboutVm(
        prefs: PreferencesStoreInterface = fakePrefs(),
        kept: MutableList<String> = mutableListOf(),
        download: Flow<OnboardingDownloadState> = flowOf(OnboardingDownloadState.Complete),
    ) = OnboardingViewModel(
        getDeviceTier = { DeviceTier.HIGH_END },
        downloadModel = { download },
        prefs = prefs,
        keepAboutYou = { kept += it },
    )

    @Test
    fun `a book that will not keep the line does not stop the chat opening`() {
        val vm =
            OnboardingViewModel(
                getDeviceTier = { DeviceTier.HIGH_END },
                downloadModel = { flowOf(OnboardingDownloadState.Complete) },
                prefs = fakePrefs(),
                keepAboutYou = { error("disk full") },
            )
        vm.onBrainPicked(M1K3Tier.Big)
        vm.onAboutTyped("I'm a nurse and I work nights")
        vm.onSayHello()
        assertTrue(vm.uiState.value.isComplete)
    }

    @Test
    fun `a name typed at first run is saved at once, where the chat reads it`() {
        val prefs = fakePrefs()
        val vm = aboutVm(prefs)
        vm.onNameTyped("  Niamh ")
        assertEquals("Niamh", prefs.getString(PreferenceKeys.USER_NAME, null))
        assertEquals("  Niamh ", vm.uiState.value.name)
    }

    @Test
    fun `the answer length picked at first run is saved at once`() {
        val prefs = fakePrefs()
        val vm = aboutVm(prefs)
        assertEquals(AnswerStyle.BALANCED, vm.uiState.value.style)
        vm.onStylePicked(AnswerStyle.SHORT)
        assertEquals("short", prefs.getString(AnswerStyle.PREF_KEY, null))
        assertEquals(AnswerStyle.SHORT, vm.uiState.value.style)
    }

    @Test
    fun `what the person says about themselves is kept as a memory, once, when they say hello`() = runTest {
        val kept = mutableListOf<String>()
        val vm = aboutVm(kept = kept)
        vm.onBrainPicked(M1K3Tier.Big)
        vm.onAboutTyped("I'm a nurse and I work nights")
        assertTrue(kept.isEmpty(), "nothing is kept while it is still being typed")
        vm.onSayHello()
        vm.onSayHello()
        assertEquals(listOf("I'm a nurse and I work nights"), kept)
    }

    @Test
    fun `nothing typed is nothing kept, and a long line is held to a memory's length`() = runTest {
        val kept = mutableListOf<String>()
        val vm = aboutVm(kept = kept)
        vm.onBrainPicked(M1K3Tier.Big)
        vm.onAboutTyped("   ")
        vm.onSayHello()
        assertTrue(kept.isEmpty())

        val long = aboutVm()
        long.onAboutTyped("x".repeat(1_000))
        assertEquals(KeptMemory.MAX_CHARS, long.uiState.value.about.length)
    }

    @Test
    fun `only a brain that uses memories is said to use what is typed`() = runTest {
        val vm = aboutVm()
        vm.onTierSelected(M1K3Tier.Big)
        assertEquals(null, vm.uiState.value.aboutKeptButUnusedBy)
        vm.onTierSelected(M1K3Tier.Mini)
        assertEquals("Mini", vm.uiState.value.aboutKeptButUnusedBy)
    }

}

// ---------------------------------------------------------------------------
// Test double
// ---------------------------------------------------------------------------

private class FakePreferences : PreferencesStoreInterface {
    private val bools = mutableMapOf<String, Boolean>()
    private val strings = mutableMapOf<String, String?>()
    private val ints = mutableMapOf<String, Int>()

    override fun getBoolean(key: String, default: Boolean) = bools[key] ?: default
    override fun setBoolean(key: String, value: Boolean) { bools[key] = value }
    override fun observeBoolean(key: String, default: Boolean) =
        kotlinx.coroutines.flow.flowOf(bools[key] ?: default)

    override fun getString(key: String, default: String?) = strings[key] ?: default
    override fun setString(key: String, value: String?) { strings[key] = value }

    override fun getInt(key: String, default: Int) = ints[key] ?: default
    override fun setInt(key: String, value: Int) { ints[key] = value }

    override fun contains(key: String) = bools.containsKey(key) ||
            strings.containsKey(key) || ints.containsKey(key)
    override fun remove(key: String) { bools.remove(key); strings.remove(key); ints.remove(key) }
    override fun clear() { bools.clear(); strings.clear(); ints.clear() }
}
