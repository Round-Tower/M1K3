package app.m1k3.ai.assistant.chat

import app.m1k3.ai.assistant.ai.BaseLlmEngine
import app.m1k3.ai.assistant.ai.LiveBrain
import app.m1k3.ai.assistant.eval.EvalAudition
import app.m1k3.ai.assistant.history.ConversationRepository
import app.m1k3.ai.assistant.mocks.MockBaseLlmEngine
import app.m1k3.ai.assistant.mocks.MockDeviceInfoProvider
import app.m1k3.ai.assistant.mocks.NoTools
import app.m1k3.ai.assistant.mocks.TestPreferencesStore
import app.m1k3.ai.assistant.mocks.WordsOnly
import app.m1k3.ai.assistant.test.TestDatabaseFactory
import app.m1k3.ai.domain.ai.BigEngineChoice
import app.m1k3.ai.domain.ai.BrainConfig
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
import kotlin.test.assertSame
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-07
 * Prior: none (new file).
 * Context: Kev, 2026-12-07: "let's persist the model choice across opens and the inference
 * engine". Only onboarding saved the tier: a brain picked in the chat was gone at the next open,
 * and Big's LiteRT pick lay unused on a phone set up as Lil. The brain is saved when it is up,
 * never before (a brain that will not load must not be what the next open tries).
 * Confidence: 0.8 (the rule, against a mock engine; a restart is seen on the emulator).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatScreenViewModelBrainConfigTest {
    private val testDispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private val allRows = { BigEngineChoice.menu(liteRtFileOnDevice = true) }

    private fun savedTier(prefs: TestPreferencesStore) = prefs.getString(BrainConfig.TIER_KEY, null)

    @Test
    fun `a brain picked in the chat is the brain at the next open`() =
        runTest {
            val prefs = TestPreferencesStore().apply { setString(BrainConfig.TIER_KEY, "lil") }
            val viewModel = createViewModel(prefs, initialModel = LlmModel.Qwen35_2B)
            viewModel.initializeEngine()
            advanceUntilIdle()

            viewModel.switchModel(LlmModel.Qwen35_0B8)
            advanceUntilIdle()

            assertTrue(viewModel.uiState.value.engineState is EngineState.Ready)
            assertEquals("mini", savedTier(prefs))
        }

    @Test
    fun `a brain that would not load is not saved`() =
        runTest {
            val prefs = TestPreferencesStore().apply { setString(BrainConfig.TIER_KEY, "lil") }
            val viewModel =
                createViewModel(
                    prefs,
                    initialModel = LlmModel.Qwen35_2B,
                    engineFactory = { MockBaseLlmEngine().apply { setInitializeError(RuntimeException("no file")) } },
                )
            viewModel.initializeEngine()
            advanceUntilIdle()

            viewModel.switchModel(LlmModel.Qwen35_0B8)
            advanceUntilIdle()

            assertTrue(viewModel.uiState.value.engineState is EngineState.Failed)
            assertEquals("lil", savedTier(prefs))
        }

    @Test
    fun `an engine picked for Big on a phone set up as Lil makes Big the saved brain`() =
        runTest {
            // The gap: the pick was saved, the tier was not, so the next open was Lil and the
            // LiteRT pick answered nothing.
            val prefs = TestPreferencesStore().apply { setString(BrainConfig.TIER_KEY, "lil") }
            val viewModel = createViewModel(prefs, initialModel = LlmModel.Qwen35_2B)
            viewModel.initializeEngine()
            advanceUntilIdle()

            viewModel.pickBigEngine(BigEngineChoice.LITERT_GPU)
            advanceUntilIdle()

            assertEquals(BrainConfig.fromSaved("big", "litert_gpu"), BrainConfig.fromSaved(savedTier(prefs), prefs.getString(BrainConfig.BIG_ENGINE_KEY, null)))
        }

    @Test
    fun `an eval run saves no brain`() =
        runTest {
            val prefs = TestPreferencesStore().apply { setString(BrainConfig.TIER_KEY, "lil") }
            val viewModel = createViewModel(prefs, initialModel = LlmModel.Qwen35_2B)
            viewModel.initializeEngine()
            advanceUntilIdle()
            val wasRunning = EvalAudition.running
            try {
                EvalAudition.running = true
                viewModel.switchModel(LlmModel.Gemma4_E2B)
                advanceUntilIdle()
            } finally {
                EvalAudition.running = wasRunning
            }

            assertEquals(LlmModel.Gemma4_E2B, viewModel.uiState.value.currentModel)
            assertEquals("lil", savedTier(prefs))
        }

    @Test
    fun `the brain already saved is left as it is when the chat opens on it`() =
        runTest {
            val prefs = TestPreferencesStore().apply { setString(BrainConfig.TIER_KEY, "big") }
            val viewModel = createViewModel(prefs, initialModel = LlmModel.Gemma4_E2B)
            viewModel.initializeEngine()
            advanceUntilIdle()

            assertEquals("big", savedTier(prefs))
        }

    @Test
    fun `the app's live brain follows a switch, so a chat opened later gets the brain that is loaded`() =
        runTest {
            // Back at the chat's root and in again built a new chat on the launch engine, which
            // the switch had released; the brain switched to stayed loaded with nobody holding it.
            val launch = MockBaseLlmEngine()
            val live = LiveBrain(LlmModel.Qwen35_2B, launch)
            val mini = MockBaseLlmEngine()
            val viewModel =
                createViewModel(
                    TestPreferencesStore(),
                    initialModel = live.model,
                    aiEngine = live.engine as MockBaseLlmEngine,
                    engineFactory = { mini },
                    onBrainBuilt = live::becomes,
                )
            viewModel.initializeEngine()
            advanceUntilIdle()

            viewModel.switchModel(LlmModel.Qwen35_0B8)
            advanceUntilIdle()

            assertEquals(LlmModel.Qwen35_0B8, live.model)
            assertSame(mini, live.engine)
            assertEquals(1, launch.releaseCallCount)
        }

    // From the pre-push review, 2026-12-07.

    @Test
    fun `a chat that opens on a brain nobody saved yet saves it once it is up`() =
        runTest {
            // A switch whose chat was left mid-load: the app's live brain is Mini, the saved one
            // still Lil. The next chat in this process opens on Mini, and must leave it saved.
            val prefs = TestPreferencesStore().apply { setString(BrainConfig.TIER_KEY, "lil") }
            val viewModel = createViewModel(prefs, initialModel = LlmModel.Qwen35_0B8)

            viewModel.initializeEngine()
            advanceUntilIdle()

            assertEquals("mini", savedTier(prefs))
        }

    @Test
    fun `a first load that fails saves nothing`() =
        runTest {
            val prefs = TestPreferencesStore().apply { setString(BrainConfig.TIER_KEY, "lil") }
            val broken = MockBaseLlmEngine().apply { setInitializeError(RuntimeException("no file")) }
            val viewModel = createViewModel(prefs, initialModel = LlmModel.Qwen35_0B8, aiEngine = broken)

            viewModel.initializeEngine()
            advanceUntilIdle()

            assertEquals("lil", savedTier(prefs))
        }

    @Test
    fun `when GPU gives up and Big's other file is not here, the app's brain is no longer the engine that failed`() =
        runTest {
            // Since 2026-12-10 the pick steps down to LiteRT · CPU on the file that is here (it
            // used to go back to llama.cpp and stop to ask for a 3.1 GB file). What this pins is
            // unchanged: a chat opened later in this process must not be handed the engine that failed.
            val prefs =
                TestPreferencesStore().apply {
                    setString(BrainConfig.TIER_KEY, "big")
                    setString(BrainConfig.BIG_ENGINE_KEY, BigEngineChoice.LITERT_GPU.key)
                }
            val failed = MockBaseLlmEngine().apply { setInitializeError(RuntimeException("no OpenCL")) }
            val live = LiveBrain(LlmModel.Gemma4_E2B, failed)
            val fresh = MockBaseLlmEngine()
            val viewModel =
                createViewModel(
                    prefs,
                    initialModel = live.model,
                    aiEngine = failed,
                    engineFactory = { fresh },
                    onBrainBuilt = live::becomes,
                    isModelDownloaded = { false },
                )

            viewModel.initializeEngine()
            advanceUntilIdle()

            assertEquals(BigEngineChoice.LITERT_CPU.key, prefs.getString(BrainConfig.BIG_ENGINE_KEY, null))
            assertTrue(viewModel.uiState.value.engineState is EngineState.Ready)
            assertSame(fresh, live.engine)
            assertEquals(1, failed.releaseCallCount)
        }

    private fun createViewModel(
        preferences: TestPreferencesStore,
        initialModel: LlmModel,
        engineFactory: ((LlmModel) -> BaseLlmEngine)? = { MockBaseLlmEngine() },
        aiEngine: MockBaseLlmEngine = MockBaseLlmEngine(),
        onBrainBuilt: ((LlmModel, BaseLlmEngine) -> Unit)? = null,
        isModelDownloaded: ((LlmModel) -> Boolean)? = null,
    ): ChatScreenViewModel {
        val database = TestDatabaseFactory.createInMemoryDatabase()
        return ChatScreenViewModel(
            toolRegistry = NoTools,
            processLlmOutput = WordsOnly,
            aiEngine = aiEngine,
            conversationRepo = ConversationRepository(database),
            database = database,
            deviceInfo = MockDeviceInfoProvider.midRange(),
            preferences = preferences,
            projectId = "test_project",
            memoryManager = null,
            engineFactory = engineFactory,
            isModelDownloaded = isModelDownloaded,
            initialModel = initialModel,
            bigEngineMenu = allRows,
            onBrainBuilt = onBrainBuilt,
        )
    }
}
