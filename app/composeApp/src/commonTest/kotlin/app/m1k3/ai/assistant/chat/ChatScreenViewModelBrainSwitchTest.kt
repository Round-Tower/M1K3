package app.m1k3.ai.assistant.chat

import app.m1k3.ai.assistant.ai.BaseLlmEngine
import app.m1k3.ai.assistant.history.ConversationRepository
import app.m1k3.ai.assistant.mocks.MockBaseLlmEngine
import app.m1k3.ai.assistant.mocks.MockDeviceInfoProvider
import app.m1k3.ai.assistant.mocks.NoTools
import app.m1k3.ai.assistant.mocks.TestPreferencesStore
import app.m1k3.ai.assistant.mocks.WordsOnly
import app.m1k3.ai.assistant.test.TestDatabaseFactory
import app.m1k3.ai.domain.ai.LlmModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Switching brains, retrying a load that failed, and reading an answer aloud. (This file was the "tools" test:
 * it also held the tests of a tools on/off switch that nothing in the app could flip. That switch and the older
 * chat path behind it went on 2026-12-16; the chat always runs the turn pipeline now.)
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatScreenViewModelBrainSwitchTest {
    private val testDispatcher = StandardTestDispatcher()
    private val testScope = TestScope()

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    // ===== Model Switch Tests =====

    @Test
    fun `switchModel updates currentModel in state`() =
        runTest {
            val viewModel =
                createViewModel(
                    preferences = TestPreferencesStore(),
                    engineFactory = { MockBaseLlmEngine() },
                )
            viewModel.initializeEngine()
            advanceUntilIdle()

            assertEquals(LlmModel.default, viewModel.uiState.value.currentModel)

            viewModel.switchModel(LlmModel.FalconH1_90M)
            advanceUntilIdle()

            assertEquals(LlmModel.FalconH1_90M, viewModel.uiState.value.currentModel)
        }

    @Test
    fun `a switch while the brain is still loading is ignored`() =
        runTest {
            var built = 0
            val viewModel =
                createViewModel(
                    preferences = TestPreferencesStore(),
                    engineFactory = {
                        built += 1
                        MockBaseLlmEngine()
                    },
                )
            // Not initialised yet: the engine state is still Loading.
            assertTrue(viewModel.uiState.value.engineState is EngineState.Loading)

            viewModel.switchModel(LlmModel.FalconH1_90M)
            advanceUntilIdle()

            assertEquals(LlmModel.default, viewModel.uiState.value.currentModel)
            assertEquals(0, built)
        }

    @Test
    fun `switchModel sets engine to Ready on success`() =
        runTest {
            val viewModel =
                createViewModel(
                    preferences = TestPreferencesStore(),
                    engineFactory = { MockBaseLlmEngine() },
                )
            viewModel.initializeEngine()
            advanceUntilIdle()

            viewModel.switchModel(LlmModel.FalconH1_90M)
            advanceUntilIdle()

            assertTrue(viewModel.uiState.value.engineState is EngineState.Ready)
        }

    @Test
    fun `switchModel sets engine to Failed when factory engine fails init`() =
        runTest {
            val viewModel =
                createViewModel(
                    preferences = TestPreferencesStore(),
                    engineFactory = {
                        MockBaseLlmEngine().apply {
                            setInitializeError(RuntimeException("Unsupported GGUF architecture"))
                        }
                    },
                )
            viewModel.initializeEngine()
            advanceUntilIdle()

            viewModel.switchModel(LlmModel.FalconH1_90M)
            advanceUntilIdle()

            assertTrue(viewModel.uiState.value.engineState is EngineState.Failed)
        }

    @Test
    fun `switchModel releases old engine`() =
        runTest {
            val originalEngine = MockBaseLlmEngine()
            val viewModel =
                createViewModel(
                    preferences = TestPreferencesStore(),
                    aiEngine = originalEngine,
                    engineFactory = { MockBaseLlmEngine() },
                )
            viewModel.initializeEngine()
            advanceUntilIdle()

            viewModel.switchModel(LlmModel.FalconH1_90M)
            advanceUntilIdle()

            assertEquals(1, originalEngine.releaseCallCount)
        }

    // ===== TTS Loading State Tests =====

    @Test
    fun `speakMessage sets isLoadingTts before synthesis`() =
        runTest {
            var capturedLoadingState = false
            // Use a lateinit pattern to capture loading state inside callback
            lateinit var vm: ChatScreenViewModel
            vm =
                createViewModel(
                    preferences = TestPreferencesStore(),
                    onSpeakText = { _ ->
                        capturedLoadingState = vm.uiState.value.isLoadingTts
                    },
                )

            vm.speakMessage("Hello")
            advanceUntilIdle()

            // During speak, isLoadingTts should have been true
            assertTrue(capturedLoadingState)
        }

    @Test
    fun `speakMessage clears isLoadingTts after synthesis`() =
        runTest {
            val viewModel =
                createViewModel(
                    preferences = TestPreferencesStore(),
                    onSpeakText = { /* no-op, completes instantly */ },
                )

            viewModel.speakMessage("Hello")
            advanceUntilIdle()

            assertFalse(viewModel.uiState.value.isLoadingTts)
        }

    // ===== Retry after a bad weights file =====

    @Test
    fun `retryEngineInit deletes the current weights and re-downloads instead of re-loading the same bytes`() =
        runTest {
            // The Pixel run (2026-08-21): a GGUF that downloaded fine but could not be
            // loaded. "Re-download model" re-ran init on the same file, forever.
            val deleted = mutableListOf<LlmModel>()
            val downloaded = mutableListOf<LlmModel>()
            val viewModel =
                createViewModel(
                    preferences = TestPreferencesStore(),
                    engineFactory = { MockBaseLlmEngine() },
                    downloadModel = { model, _ ->
                        downloaded += model
                        DownloadHandle {}
                    },
                    deleteModel = { model -> deleted += model; true },
                )

            viewModel.retryEngineInit()
            advanceUntilIdle()

            assertEquals(listOf(viewModel.uiState.value.currentModel), deleted)
            assertEquals(listOf(viewModel.uiState.value.currentModel), downloaded)
        }

    // ===== One download at a time =====

    @Test
    fun `picking a second brain cancels the first download and ignores its late progress`() =
        runTest {
            // Kev's Pixel (2026-08-22): "pulsing between Qwen & Gemma" — two concurrent
            // downloads each overwriting the same progress state, and the loser still
            // switching the brain when it finished.
            val cancelled = mutableListOf<LlmModel>()
            val callbacks = mutableMapOf<LlmModel, (ModelDownloadState) -> Unit>()
            val viewModel =
                createViewModel(
                    preferences = TestPreferencesStore(),
                    engineFactory = { MockBaseLlmEngine() },
                    downloadModel = { model, onProgress ->
                        callbacks[model] = onProgress
                        DownloadHandle { cancelled += model }
                    },
                    isModelDownloaded = { false },
                )

            viewModel.switchModel(LlmModel.Qwen35_0B8)
            viewModel.switchModel(LlmModel.Gemma4_E2B)
            advanceUntilIdle()

            assertEquals(listOf<LlmModel>(LlmModel.Qwen35_0B8), cancelled)

            // A straggling progress event from the cancelled download must not reach the UI.
            callbacks.getValue(LlmModel.Qwen35_0B8)(
                ModelDownloadState.InProgress(LlmModel.Qwen35_0B8.displayName, 50, 500, 1000),
            )
            callbacks.getValue(LlmModel.Gemma4_E2B)(
                ModelDownloadState.InProgress(LlmModel.Gemma4_E2B.displayName, 10, 200, 2000),
            )
            val shown = viewModel.uiState.value.modelDownload as ModelDownloadState.InProgress
            assertEquals(LlmModel.Gemma4_E2B.displayName, shown.modelName)

            // And its completion must not switch the brain out from under the user.
            callbacks.getValue(LlmModel.Qwen35_0B8)(ModelDownloadState.Complete(LlmModel.Qwen35_0B8.displayName))
            advanceUntilIdle()
            assertNotEquals(LlmModel.Qwen35_0B8, viewModel.uiState.value.currentModel)
        }

    // ===== Helper Methods =====

    /**
     * A brain still loading cannot be freed (its handle is not set yet), and the old load's end used to be read as the
     * new brain's: "ready" with nothing loaded, or "failed" over a brain that was fine. Found 2026-12-24.
     */
    @Test
    fun `a file that lands while another brain loads waits for that load, then swaps`() =
        runTest {
            val callbacks = mutableMapOf<LlmModel, (ModelDownloadState) -> Unit>()
            val first = MockBaseLlmEngine().apply { initializeDelayMs = 5_000 }
            val second = MockBaseLlmEngine().apply { initializeDelayMs = 5_000 }
            val viewModel =
                createViewModel(
                    preferences = TestPreferencesStore(),
                    aiEngine = first,
                    engineFactory = { second },
                    isModelDownloaded = { false },
                    downloadModel = { model, onProgress ->
                        callbacks[model] = onProgress
                        DownloadHandle { }
                    },
                )
            viewModel.initializeEngine()
            advanceTimeBy(1_000)
            viewModel.switchModel(LlmModel.Qwen35_0B8)
            callbacks.getValue(LlmModel.Qwen35_0B8)(ModelDownloadState.Complete(LlmModel.Qwen35_0B8.displayName))
            advanceTimeBy(5_000)

            assertEquals(false, first.releasedWhileLoading, "freed while it was still loading")
            assertTrue(viewModel.uiState.value.engineState is EngineState.Loading, "called ready before the new brain was up")

            advanceUntilIdle()
            assertEquals(LlmModel.Qwen35_0B8, viewModel.uiState.value.currentModel)
            assertTrue(viewModel.uiState.value.engineState is EngineState.Ready)
            assertEquals(1, first.releaseCallCount)
            assertEquals(0, second.releaseCallCount)
        }

    private fun createViewModel(
        preferences: TestPreferencesStore,
        aiEngine: MockBaseLlmEngine = MockBaseLlmEngine(),
        engineFactory: ((LlmModel) -> BaseLlmEngine)? = null,
        onSpeakText: (suspend (String) -> Unit)? = null,
        downloadModel: ModelDownloader? = null,
        deleteModel: ((LlmModel) -> Boolean)? = null,
        isModelDownloaded: ((LlmModel) -> Boolean)? = null,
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
            toolRegistry = NoTools,
            processLlmOutput = WordsOnly,
            engineFactory = engineFactory,
            onSpeakText = onSpeakText,
            downloadModel = downloadModel,
            deleteModel = deleteModel,
            isModelDownloaded = isModelDownloaded,
        )
    }
}
