package app.m1k3.ai.assistant.chat

import app.m1k3.ai.assistant.ai.BaseLlmEngine
import app.m1k3.ai.assistant.history.ConversationRepository
import app.m1k3.ai.assistant.mocks.MockBaseLlmEngine
import app.m1k3.ai.assistant.mocks.MockDeviceInfoProvider
import app.m1k3.ai.assistant.mocks.TestPreferencesStore
import app.m1k3.ai.assistant.test.TestDatabaseFactory
import app.m1k3.ai.domain.ai.BigEngineChoice
import app.m1k3.ai.domain.ai.LlmModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The debug engine switcher, as the view model sees it: a pick is saved, Big is
 * reloaded through the engine factory (which reads the saved pick), and nothing
 * happens for a row that cannot run or in a build with no menu.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.8. Prior: none (new file).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatScreenViewModelBigEngineTest {
    private val testDispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private val allRows = { BigEngineChoice.menu(debugBuild = true, liteRtFileOnDevice = true) }
    private val noLiteRtFile = { BigEngineChoice.menu(debugBuild = true, liteRtFileOnDevice = false) }
    private val releaseBuild = { BigEngineChoice.menu(debugBuild = false, liteRtFileOnDevice = true) }

    @Test
    fun `the menu and the saved pick are in the state from the start`() =
        runTest {
            val prefs = TestPreferencesStore().apply { setString(BigEngineChoice.PREF_KEY, BigEngineChoice.LITERT_CPU.key) }
            val viewModel = createViewModel(prefs, menu = allRows)

            assertEquals(BigEngineChoice.LITERT_CPU, viewModel.uiState.value.bigEngine)
            assertEquals(3, viewModel.uiState.value.bigEngineMenu.size)
        }

    @Test
    fun `a release build has no menu and answers on llama cpp whatever was saved`() =
        runTest {
            val prefs = TestPreferencesStore().apply { setString(BigEngineChoice.PREF_KEY, BigEngineChoice.LITERT_GPU.key) }
            val viewModel = createViewModel(prefs, menu = releaseBuild)

            assertTrue(
                viewModel.uiState.value.bigEngineMenu
                    .isEmpty(),
            )
            assertEquals(BigEngineChoice.LLAMA_CPP, viewModel.uiState.value.bigEngine)
        }

    @Test
    fun `a saved LiteRT pick whose file is gone reads as llama cpp`() =
        runTest {
            val prefs = TestPreferencesStore().apply { setString(BigEngineChoice.PREF_KEY, BigEngineChoice.LITERT_GPU.key) }
            val viewModel = createViewModel(prefs, menu = noLiteRtFile)

            assertEquals(BigEngineChoice.LLAMA_CPP, viewModel.uiState.value.bigEngine)
        }

    @Test
    fun `picking an engine saves it and reloads Big`() =
        runTest {
            val prefs = TestPreferencesStore()
            val built = mutableListOf<LlmModel>()
            val first = MockBaseLlmEngine()
            val viewModel =
                createViewModel(
                    prefs,
                    menu = allRows,
                    aiEngine = first,
                    initialModel = LlmModel.Gemma4_E2B,
                    engineFactory = {
                        built += it
                        MockBaseLlmEngine()
                    },
                )
            viewModel.initializeEngine()
            advanceUntilIdle()

            viewModel.pickBigEngine(BigEngineChoice.LITERT_GPU)
            advanceUntilIdle()

            assertEquals(BigEngineChoice.LITERT_GPU.key, prefs.getString(BigEngineChoice.PREF_KEY, null))
            // The brain is still Big: the factory decides which runtime reads it.
            assertEquals(listOf<LlmModel>(LlmModel.Gemma4_E2B), built)
            assertEquals(LlmModel.Gemma4_E2B, viewModel.uiState.value.currentModel)
            assertEquals(BigEngineChoice.LITERT_GPU, viewModel.uiState.value.bigEngine)
            assertTrue(viewModel.uiState.value.engineState is EngineState.Ready)
            assertEquals(1, first.releaseCallCount)
        }

    @Test
    fun `picking an engine from another brain switches to Big`() =
        runTest {
            val prefs = TestPreferencesStore()
            val built = mutableListOf<LlmModel>()
            val viewModel =
                createViewModel(
                    prefs,
                    menu = allRows,
                    initialModel = LlmModel.Qwen35_2B,
                    engineFactory = {
                        built += it
                        MockBaseLlmEngine()
                    },
                )
            viewModel.initializeEngine()
            advanceUntilIdle()

            viewModel.pickBigEngine(BigEngineChoice.LITERT_CPU)
            advanceUntilIdle()

            assertEquals(listOf<LlmModel>(LlmModel.Gemma4_E2B), built)
            assertEquals(LlmModel.Gemma4_E2B, viewModel.uiState.value.currentModel)
        }

    @Test
    fun `a LiteRT pick does not wait for the llama cpp file`() =
        runTest {
            val prefs = TestPreferencesStore()
            var built = 0
            var downloads = 0
            val viewModel =
                createViewModel(
                    prefs,
                    menu = allRows,
                    initialModel = LlmModel.Qwen35_2B,
                    engineFactory = {
                        built += 1
                        MockBaseLlmEngine()
                    },
                    // Big's GGUF is not on the device; the LiteRT file is (the menu says so).
                    isModelDownloaded = { it != LlmModel.Gemma4_E2B },
                    downloadModel = { _, _ ->
                        downloads += 1
                        DownloadHandle { }
                    },
                )
            viewModel.initializeEngine()
            advanceUntilIdle()

            viewModel.pickBigEngine(BigEngineChoice.LITERT_CPU)
            advanceUntilIdle()

            assertEquals(0, downloads)
            assertEquals(1, built)
        }

    @Test
    fun `the engine already answering is not reloaded`() =
        runTest {
            val prefs = TestPreferencesStore()
            var built = 0
            val viewModel =
                createViewModel(
                    prefs,
                    menu = allRows,
                    initialModel = LlmModel.Gemma4_E2B,
                    engineFactory = {
                        built += 1
                        MockBaseLlmEngine()
                    },
                )
            viewModel.initializeEngine()
            advanceUntilIdle()

            viewModel.pickBigEngine(BigEngineChoice.LLAMA_CPP)
            advanceUntilIdle()

            assertEquals(0, built)
        }

    @Test
    fun `a row whose file is missing does nothing`() =
        runTest {
            val prefs = TestPreferencesStore()
            var built = 0
            val viewModel =
                createViewModel(
                    prefs,
                    menu = noLiteRtFile,
                    initialModel = LlmModel.Gemma4_E2B,
                    engineFactory = {
                        built += 1
                        MockBaseLlmEngine()
                    },
                )
            viewModel.initializeEngine()
            advanceUntilIdle()

            viewModel.pickBigEngine(BigEngineChoice.LITERT_GPU)
            advanceUntilIdle()

            assertEquals(0, built)
            assertEquals(null, prefs.getString(BigEngineChoice.PREF_KEY, null))
            assertEquals(BigEngineChoice.LLAMA_CPP, viewModel.uiState.value.bigEngine)
        }

    @Test
    fun `a pick while the brain is still loading is ignored and not saved`() =
        runTest {
            val prefs = TestPreferencesStore()
            var built = 0
            val viewModel =
                createViewModel(
                    prefs,
                    menu = allRows,
                    initialModel = LlmModel.Gemma4_E2B,
                    engineFactory = {
                        built += 1
                        MockBaseLlmEngine()
                    },
                )
            // Not initialised: the engine state is Loading.

            viewModel.pickBigEngine(BigEngineChoice.LITERT_GPU)
            advanceUntilIdle()

            assertEquals(0, built)
            assertEquals(null, prefs.getString(BigEngineChoice.PREF_KEY, null))
        }

    private fun createViewModel(
        preferences: TestPreferencesStore,
        menu: () -> List<BigEngineChoice.Option>,
        aiEngine: MockBaseLlmEngine = MockBaseLlmEngine(),
        initialModel: LlmModel = LlmModel.default,
        engineFactory: ((LlmModel) -> BaseLlmEngine)? = { MockBaseLlmEngine() },
        isModelDownloaded: ((LlmModel) -> Boolean)? = null,
        downloadModel: ModelDownloader? = null,
    ): ChatScreenViewModel {
        val database = TestDatabaseFactory.createInMemoryDatabase()
        return ChatScreenViewModel(
            aiEngine = aiEngine,
            conversationRepo = ConversationRepository(database),
            database = database,
            deviceInfo = MockDeviceInfoProvider.midRange(),
            preferences = preferences,
            projectId = "test_project",
            memoryManager = null,
            engineFactory = engineFactory,
            isModelDownloaded = isModelDownloaded,
            downloadModel = downloadModel,
            initialModel = initialModel,
            bigEngineMenu = menu,
        )
    }

    @Test
    fun `llama cpp picked without its file is not saved until the file has arrived`() =
        runTest {
            // Found by the code review, 2026-12-04: the pick was saved before the download, so a
            // download that failed left the menu saying llama.cpp while LiteRT still answered.
            val prefs = TestPreferencesStore().apply { setString(BigEngineChoice.PREF_KEY, BigEngineChoice.LITERT_CPU.key) }
            var report: ((ModelDownloadState) -> Unit)? = null
            val viewModel =
                createViewModel(
                    prefs,
                    menu = allRows,
                    initialModel = LlmModel.Gemma4_E2B,
                    isModelDownloaded = { it != LlmModel.Gemma4_E2B },
                    downloadModel = { _, onState ->
                        report = onState
                        DownloadHandle { }
                    },
                )
            viewModel.initializeEngine()
            advanceUntilIdle()

            viewModel.pickBigEngine(BigEngineChoice.LLAMA_CPP)
            advanceUntilIdle()

            assertEquals(BigEngineChoice.LITERT_CPU.key, prefs.getString(BigEngineChoice.PREF_KEY, null))
            assertEquals(BigEngineChoice.LITERT_CPU, viewModel.uiState.value.bigEngine)

            report!!(ModelDownloadState.Failed("Big", "no network"))
            advanceUntilIdle()

            assertEquals(BigEngineChoice.LITERT_CPU.key, prefs.getString(BigEngineChoice.PREF_KEY, null))
            assertEquals(BigEngineChoice.LITERT_CPU, viewModel.uiState.value.bigEngine)
        }
}
