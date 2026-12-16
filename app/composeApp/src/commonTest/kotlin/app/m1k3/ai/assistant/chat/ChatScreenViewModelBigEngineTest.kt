package app.m1k3.ai.assistant.chat

import app.m1k3.ai.assistant.ai.BaseLlmEngine
import app.m1k3.ai.assistant.history.ConversationRepository
import app.m1k3.ai.assistant.mocks.MockBaseLlmEngine
import app.m1k3.ai.assistant.mocks.MockDeviceInfoProvider
import app.m1k3.ai.assistant.mocks.NoTools
import app.m1k3.ai.assistant.mocks.TestPreferencesStore
import app.m1k3.ai.assistant.mocks.WordsOnly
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
 * The engine switcher, as the view model sees it: a pick is saved, Big is
 * reloaded through the engine factory (which reads the saved pick), and nothing
 * happens for a row that cannot run or on a platform that hands over no rows.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.8. Prior: none (new file).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 — a LiteRT row with no file now fetches it (two
 * cases), and the flag is `devBuild`: the menu is a developer's build's, not only a debuggable one's.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-10 — there is no flag now (Kev: "I think we need LiteRT
 * as standard"): every build has the rows. The no-menu case stays, as a platform that hands the
 * view model no rows.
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

    private val allRows = { BigEngineChoice.menu(liteRtFileOnDevice = true) }
    private val noLiteRtFile = { BigEngineChoice.menu(liteRtFileOnDevice = false) }
    private val noSecondEngine = { emptyList<BigEngineChoice.Option>() }

    @Test
    fun `the menu and the saved pick are in the state from the start`() =
        runTest {
            val prefs = TestPreferencesStore().apply { setString(BigEngineChoice.PREF_KEY, BigEngineChoice.LITERT_CPU.key) }
            val viewModel = createViewModel(prefs, menu = allRows)

            assertEquals(BigEngineChoice.LITERT_CPU, viewModel.uiState.value.bigEngine)
            assertEquals(3, viewModel.uiState.value.bigEngineMenu.size)
        }

    @Test
    fun `with no rows the state shows no menu and names llama cpp whatever was saved`() =
        runTest {
            val prefs = TestPreferencesStore().apply { setString(BigEngineChoice.PREF_KEY, BigEngineChoice.LITERT_GPU.key) }
            val viewModel = createViewModel(prefs, menu = noSecondEngine)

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

    // Found by the pre-push review, 2026-12-10: Big set up through a LiteRT row has no GGUF, and
    // a later tap on Big (from Lil, or from Settings) fetched 3.1 GB that LiteRT never reads.
    @Test
    fun `a tap on Big fetches nothing when LiteRT answers for it and its file is here`() =
        runTest {
            val prefs = TestPreferencesStore().apply { setString(BigEngineChoice.PREF_KEY, BigEngineChoice.LITERT_GPU.key) }
            val built = mutableListOf<LlmModel>()
            var downloads = 0
            val viewModel =
                createViewModel(
                    prefs,
                    menu = allRows,
                    initialModel = LlmModel.Qwen35_2B,
                    engineFactory = {
                        built += it
                        MockBaseLlmEngine()
                    },
                    isModelDownloaded = { it != LlmModel.Gemma4_E2B },
                    downloadModel = { _, _ ->
                        downloads += 1
                        DownloadHandle { }
                    },
                )
            viewModel.initializeEngine()
            advanceUntilIdle()

            viewModel.switchModel(LlmModel.Gemma4_E2B)
            advanceUntilIdle()

            assertEquals(0, downloads)
            assertEquals(listOf<LlmModel>(LlmModel.Gemma4_E2B), built)
            assertEquals(LlmModel.Gemma4_E2B, viewModel.uiState.value.currentModel)
        }

    // The pre-push review, 2026-12-10: the retry fetched the right file but left the "needs a
    // model" screen up for the whole fetch, hiding its progress and its failure.
    @Test
    fun `retry on a Big with no file waits for the fetch, then Big comes up on LiteRT`() =
        runTest {
            val prefs = TestPreferencesStore()
            val engine = MockBaseLlmEngine().apply { setInitializeError(IllegalStateException("no model file")) }
            val built = mutableListOf<LlmModel>()
            var onDevice = false
            var report: ((ModelDownloadState) -> Unit)? = null
            val viewModel =
                createViewModel(
                    prefs,
                    menu = { BigEngineChoice.menu(liteRtFileOnDevice = onDevice) },
                    aiEngine = engine,
                    initialModel = LlmModel.Gemma4_E2B,
                    engineFactory = {
                        built += it
                        MockBaseLlmEngine()
                    },
                    isModelDownloaded = { false },
                    downloadModel = { _, onState ->
                        report = onState
                        DownloadHandle { }
                    },
                )
            viewModel.initializeEngine()
            advanceUntilIdle()

            viewModel.retryEngineInit()
            advanceUntilIdle()
            assertTrue(viewModel.uiState.value.engineState is EngineState.Loading, "it waits: ${viewModel.uiState.value.engineState}")

            // The chat screen starts the engine again whenever it leaves the failed screen. With
            // the file still coming there is nothing to load, and trying would fail straight back.
            val loads = engine.initializeCallCount
            viewModel.initializeEngine()
            advanceUntilIdle()
            assertEquals(loads, engine.initializeCallCount)
            assertTrue(viewModel.uiState.value.engineState is EngineState.Loading)
            assertEquals(null, prefs.getString(BigEngineChoice.PREF_KEY, null))

            onDevice = true
            report?.invoke(ModelDownloadState.Complete(LlmModel.Gemma4_E2B_LiteRt.displayName))
            advanceUntilIdle()

            assertEquals(BigEngineChoice.NEW_BIG.key, prefs.getString(BigEngineChoice.PREF_KEY, null))
            assertEquals(listOf<LlmModel>(LlmModel.Gemma4_E2B), built)
            assertTrue(viewModel.uiState.value.engineState is EngineState.Ready, "${viewModel.uiState.value.engineState}")
        }

    @Test
    fun `while Big waits for its file another brain can be switched to, and stays when the file lands`() =
        runTest {
            val prefs = TestPreferencesStore()
            val built = mutableListOf<LlmModel>()
            var report: ((ModelDownloadState) -> Unit)? = null
            val viewModel =
                createViewModel(
                    prefs,
                    menu = noLiteRtFile,
                    aiEngine = MockBaseLlmEngine().apply { setInitializeError(IllegalStateException("no model file")) },
                    initialModel = LlmModel.Gemma4_E2B,
                    engineFactory = {
                        built += it
                        MockBaseLlmEngine()
                    },
                    isModelDownloaded = { it != LlmModel.Gemma4_E2B },
                    downloadModel = { _, onState ->
                        report = onState
                        DownloadHandle { }
                    },
                )
            viewModel.initializeEngine()
            advanceUntilIdle()
            viewModel.retryEngineInit()
            advanceUntilIdle()

            // Settings' brain rows are not disabled while the chat waits.
            viewModel.switchModel(LlmModel.Qwen35_2B)
            advanceUntilIdle()
            assertEquals(listOf<LlmModel>(LlmModel.Qwen35_2B), built)
            assertEquals(LlmModel.Qwen35_2B, viewModel.uiState.value.currentModel)

            report?.invoke(ModelDownloadState.Complete(LlmModel.Gemma4_E2B_LiteRt.displayName))
            advanceUntilIdle()

            assertEquals(LlmModel.Qwen35_2B, viewModel.uiState.value.currentModel)
            assertEquals(listOf<LlmModel>(LlmModel.Qwen35_2B), built)
            assertEquals(null, prefs.getString(BigEngineChoice.PREF_KEY, null))
        }

    @Test
    fun `a retry's fetch that fails says so, with the retry still there`() =
        runTest {
            val prefs = TestPreferencesStore()
            var report: ((ModelDownloadState) -> Unit)? = null
            val viewModel =
                createViewModel(
                    prefs,
                    menu = noLiteRtFile,
                    aiEngine = MockBaseLlmEngine().apply { setInitializeError(IllegalStateException("no model file")) },
                    initialModel = LlmModel.Gemma4_E2B,
                    isModelDownloaded = { false },
                    downloadModel = { _, onState ->
                        report = onState
                        DownloadHandle { }
                    },
                )
            viewModel.initializeEngine()
            advanceUntilIdle()
            viewModel.retryEngineInit()
            advanceUntilIdle()

            report?.invoke(ModelDownloadState.Failed(LlmModel.Gemma4_E2B_LiteRt.displayName, "no network"))
            advanceUntilIdle()

            val state = viewModel.uiState.value.engineState
            assertTrue(state is EngineState.Failed, "it should stop and say so, was $state")
            assertTrue("no network" in state.error.message, state.error.message)
            assertEquals(null, prefs.getString(BigEngineChoice.PREF_KEY, null))
        }

    // The bot's pass on 108bd87c, 2026-12-10: the wait was only ever ended by the fetch, so a
    // brain switched to meanwhile was treated as "nothing is loading" for as long as the fetch ran.
    @Test
    fun `a brain switched to while Big waited is loading, so a second switch waits for it`() =
        runTest {
            val built = mutableListOf<LlmModel>()
            val viewModel =
                createViewModel(
                    TestPreferencesStore(),
                    menu = noLiteRtFile,
                    aiEngine = MockBaseLlmEngine().apply { setInitializeError(IllegalStateException("no model file")) },
                    initialModel = LlmModel.Gemma4_E2B,
                    engineFactory = {
                        built += it
                        MockBaseLlmEngine()
                    },
                    isModelDownloaded = { it != LlmModel.Gemma4_E2B },
                    downloadModel = { _, _ -> DownloadHandle { } },
                )
            viewModel.initializeEngine()
            advanceUntilIdle()
            viewModel.retryEngineInit()
            advanceUntilIdle()

            // Lil is picked and has not come up yet; a tap on Mini now would load it beside Lil.
            viewModel.switchModel(LlmModel.Qwen35_2B)
            viewModel.switchModel(LlmModel.Qwen35_0B8)
            advanceUntilIdle()

            assertEquals(listOf<LlmModel>(LlmModel.Qwen35_2B), built)
            assertEquals(LlmModel.Qwen35_2B, viewModel.uiState.value.currentModel)
            assertTrue(viewModel.uiState.value.engineState is EngineState.Ready, "${viewModel.uiState.value.engineState}")
        }

    @Test
    fun `a brain switched to while Big waited keeps answering when Big's fetch then fails`() =
        runTest {
            var report: ((ModelDownloadState) -> Unit)? = null
            val viewModel =
                createViewModel(
                    TestPreferencesStore(),
                    menu = noLiteRtFile,
                    aiEngine = MockBaseLlmEngine().apply { setInitializeError(IllegalStateException("no model file")) },
                    initialModel = LlmModel.Gemma4_E2B,
                    isModelDownloaded = { it != LlmModel.Gemma4_E2B },
                    downloadModel = { _, onState ->
                        report = onState
                        DownloadHandle { }
                    },
                )
            viewModel.initializeEngine()
            advanceUntilIdle()
            viewModel.retryEngineInit()
            advanceUntilIdle()
            viewModel.switchModel(LlmModel.Qwen35_2B)
            advanceUntilIdle()
            assertTrue(viewModel.uiState.value.engineState is EngineState.Ready)

            report?.invoke(ModelDownloadState.Failed(LlmModel.Gemma4_E2B_LiteRt.displayName, "no network"))
            advanceUntilIdle()

            // The fetch was for a brain the chat has left: Lil is up and must not be called failed.
            assertEquals(LlmModel.Qwen35_2B, viewModel.uiState.value.currentModel)
            assertTrue(viewModel.uiState.value.engineState is EngineState.Ready, "${viewModel.uiState.value.engineState}")
        }

    // Picking a brain that has to be FETCHED while Big waits is not the same case: the chat is
    // still on a brain with nothing to read, now waiting on the other file. The wait must go on
    // (and end on the failed screen if that fetch stops), so the flag is kept there on purpose.
    @Test
    fun `while Big waits, a brain that must be fetched takes over the wait, and its failure says so`() =
        runTest {
            val asked = mutableListOf<LlmModel>()
            val cancelled = mutableListOf<LlmModel>()
            val reports = mutableMapOf<LlmModel, (ModelDownloadState) -> Unit>()
            val engine = MockBaseLlmEngine().apply { setInitializeError(IllegalStateException("no model file")) }
            val viewModel =
                createViewModel(
                    TestPreferencesStore(),
                    menu = noLiteRtFile,
                    aiEngine = engine,
                    initialModel = LlmModel.Gemma4_E2B,
                    isModelDownloaded = { false },
                    downloadModel = { model, onState ->
                        asked += model
                        reports[model] = onState
                        DownloadHandle { cancelled += model }
                    },
                )
            viewModel.initializeEngine()
            advanceUntilIdle()
            viewModel.retryEngineInit()
            advanceUntilIdle()

            viewModel.switchModel(LlmModel.Qwen35_2B)
            advanceUntilIdle()
            assertEquals(listOf<LlmModel>(LlmModel.Gemma4_E2B_LiteRt, LlmModel.Qwen35_2B), asked)
            assertEquals(listOf<LlmModel>(LlmModel.Gemma4_E2B_LiteRt), cancelled)

            // Still nothing to load: the screen's own start of the engine holds off.
            val loads = engine.initializeCallCount
            viewModel.initializeEngine()
            advanceUntilIdle()
            assertEquals(loads, engine.initializeCallCount)
            assertTrue(viewModel.uiState.value.engineState is EngineState.Loading, "${viewModel.uiState.value.engineState}")

            reports.getValue(LlmModel.Qwen35_2B)(ModelDownloadState.Failed(LlmModel.Qwen35_2B.displayName, "no network"))
            advanceUntilIdle()

            val state = viewModel.uiState.value.engineState
            assertTrue(state is EngineState.Failed, "a wait with no end otherwise, was $state")
            assertTrue("no network" in state.error.message, state.error.message)
        }

    // The other end of the same wait (owed from the passes on #972's last head, which saw only the
    // Failed end pinned): when the replacement's file lands, the wait is over, that brain is built
    // and comes up Ready, and a second tap after it has something to wait for.
    @Test
    fun `while Big waits, a brain that must be fetched takes over the wait, and comes up when its file lands`() =
        runTest {
            val prefs = TestPreferencesStore()
            val asked = mutableListOf<LlmModel>()
            val built = mutableListOf<LlmModel>()
            val onPhone = mutableSetOf<LlmModel>()
            val reports = mutableMapOf<LlmModel, (ModelDownloadState) -> Unit>()
            val viewModel =
                createViewModel(
                    prefs,
                    menu = noLiteRtFile,
                    aiEngine = MockBaseLlmEngine().apply { setInitializeError(IllegalStateException("no model file")) },
                    initialModel = LlmModel.Gemma4_E2B,
                    engineFactory = {
                        built += it
                        MockBaseLlmEngine()
                    },
                    isModelDownloaded = { it in onPhone },
                    downloadModel = { model, onState ->
                        asked += model
                        reports[model] = onState
                        DownloadHandle { }
                    },
                )
            viewModel.initializeEngine()
            advanceUntilIdle()
            viewModel.retryEngineInit()
            advanceUntilIdle()

            viewModel.switchModel(LlmModel.Qwen35_2B)
            advanceUntilIdle()
            assertEquals(listOf<LlmModel>(LlmModel.Gemma4_E2B_LiteRt, LlmModel.Qwen35_2B), asked)
            assertEquals(emptyList<LlmModel>(), built)
            assertTrue(viewModel.uiState.value.engineState is EngineState.Loading, "${viewModel.uiState.value.engineState}")

            onPhone += LlmModel.Qwen35_2B
            reports.getValue(LlmModel.Qwen35_2B)(ModelDownloadState.Complete(LlmModel.Qwen35_2B.displayName))
            advanceUntilIdle()

            assertEquals(listOf<LlmModel>(LlmModel.Qwen35_2B), built)
            assertEquals(LlmModel.Qwen35_2B, viewModel.uiState.value.currentModel)
            assertTrue(viewModel.uiState.value.engineState is EngineState.Ready, "${viewModel.uiState.value.engineState}")
            // Big's own fetch was replaced, so nothing of Big's was saved by the way.
            assertEquals(null, prefs.getString(BigEngineChoice.PREF_KEY, null))
        }

    @Test
    fun `a tap on Big while another brain is still loading starts LiteRT's fetch all the same`() =
        runTest {
            val asked = mutableListOf<LlmModel>()
            val viewModel =
                createViewModel(
                    TestPreferencesStore(),
                    menu = noLiteRtFile,
                    initialModel = LlmModel.Qwen35_2B,
                    isModelDownloaded = { it != LlmModel.Gemma4_E2B },
                    downloadModel = { model, _ ->
                        asked += model
                        DownloadHandle { }
                    },
                )
            // Not initialised: the engine state is Loading (Settings' Big row can be tapped then).

            viewModel.switchModel(LlmModel.Gemma4_E2B)
            advanceUntilIdle()

            assertEquals(listOf<LlmModel>(LlmModel.Gemma4_E2B_LiteRt), asked)
        }

    @Test
    fun `a saved GPU pick with no file at all fetches LiteRT's file and stays GPU`() =
        runTest {
            val prefs = TestPreferencesStore().apply { setString(BigEngineChoice.PREF_KEY, BigEngineChoice.LITERT_GPU.key) }
            val asked = mutableListOf<LlmModel>()
            var onDevice = false
            var report: ((ModelDownloadState) -> Unit)? = null
            val viewModel =
                createViewModel(
                    prefs,
                    menu = { BigEngineChoice.menu(liteRtFileOnDevice = onDevice) },
                    initialModel = LlmModel.Qwen35_2B,
                    isModelDownloaded = { it != LlmModel.Gemma4_E2B },
                    downloadModel = { model, onState ->
                        asked += model
                        report = onState
                        DownloadHandle { }
                    },
                )
            viewModel.initializeEngine()
            advanceUntilIdle()

            viewModel.switchModel(LlmModel.Gemma4_E2B)
            advanceUntilIdle()
            assertEquals(listOf<LlmModel>(LlmModel.Gemma4_E2B_LiteRt), asked)

            onDevice = true
            report?.invoke(ModelDownloadState.Complete(LlmModel.Gemma4_E2B_LiteRt.displayName))
            advanceUntilIdle()

            assertEquals(BigEngineChoice.LITERT_GPU.key, prefs.getString(BigEngineChoice.PREF_KEY, null))
            assertEquals(BigEngineChoice.LITERT_GPU, viewModel.uiState.value.bigEngine)
            assertEquals(LlmModel.Gemma4_E2B, viewModel.uiState.value.currentModel)
        }

    @Test
    fun `a tap on Big while a GPU row's fetch is running does not turn the pick into CPU`() =
        runTest {
            val prefs = TestPreferencesStore()
            val asked = mutableListOf<LlmModel>()
            var onDevice = false
            var report: ((ModelDownloadState) -> Unit)? = null
            val viewModel =
                createViewModel(
                    prefs,
                    menu = { BigEngineChoice.menu(liteRtFileOnDevice = onDevice) },
                    initialModel = LlmModel.Qwen35_2B,
                    isModelDownloaded = { it != LlmModel.Gemma4_E2B },
                    downloadModel = { model, onState ->
                        asked += model
                        report = onState
                        DownloadHandle { }
                    },
                )
            viewModel.initializeEngine()
            advanceUntilIdle()

            viewModel.pickBigEngine(BigEngineChoice.LITERT_GPU)
            advanceUntilIdle()
            viewModel.switchModel(LlmModel.Gemma4_E2B)
            advanceUntilIdle()
            assertEquals(1, asked.size)

            onDevice = true
            report?.invoke(ModelDownloadState.Complete(LlmModel.Gemma4_E2B_LiteRt.displayName))
            advanceUntilIdle()

            assertEquals(BigEngineChoice.LITERT_GPU.key, prefs.getString(BigEngineChoice.PREF_KEY, null))
        }

    @Test
    fun `a tap on Big with nothing to read and no way to fetch does nothing`() =
        runTest {
            val built = mutableListOf<LlmModel>()
            val viewModel =
                createViewModel(
                    TestPreferencesStore(),
                    menu = noLiteRtFile,
                    initialModel = LlmModel.Qwen35_2B,
                    engineFactory = {
                        built += it
                        MockBaseLlmEngine()
                    },
                    isModelDownloaded = { it != LlmModel.Gemma4_E2B },
                    downloadModel = null,
                )
            viewModel.initializeEngine()
            advanceUntilIdle()

            viewModel.switchModel(LlmModel.Gemma4_E2B)
            advanceUntilIdle()

            assertTrue(built.isEmpty(), "a Big with no file must not be loaded: $built")
            assertEquals(LlmModel.Qwen35_2B, viewModel.uiState.value.currentModel)
        }

    @Test
    fun `retry with no way to fetch a file runs the load again and claims nothing else`() =
        runTest {
            val engine = MockBaseLlmEngine().apply { setInitializeError(IllegalStateException("no model file")) }
            val viewModel =
                createViewModel(
                    TestPreferencesStore(),
                    menu = noLiteRtFile,
                    aiEngine = engine,
                    initialModel = LlmModel.Gemma4_E2B,
                    isModelDownloaded = { false },
                    downloadModel = null,
                )
            viewModel.initializeEngine()
            advanceUntilIdle()
            val before = engine.initializeCallCount

            viewModel.retryEngineInit()
            advanceUntilIdle()

            assertEquals(before + 1, engine.initializeCallCount)
        }

    @Test
    fun `a tap on Big still fetches its llama cpp file when llama cpp was chosen on purpose`() =
        runTest {
            val fetched = mutableListOf<LlmModel>()
            for (menu in listOf(allRows, noLiteRtFile)) {
                val prefs = TestPreferencesStore().apply { setString(BigEngineChoice.PREF_KEY, BigEngineChoice.LLAMA_CPP.key) }
                val viewModel =
                    createViewModel(
                        prefs,
                        menu = menu,
                        initialModel = LlmModel.Qwen35_2B,
                        isModelDownloaded = { it != LlmModel.Gemma4_E2B },
                        downloadModel = { model, _ ->
                            fetched += model
                            DownloadHandle { }
                        },
                    )
                viewModel.initializeEngine()
                advanceUntilIdle()

                viewModel.switchModel(LlmModel.Gemma4_E2B)
                advanceUntilIdle()
                assertEquals(BigEngineChoice.LLAMA_CPP.key, prefs.getString(BigEngineChoice.PREF_KEY, null))
            }
            assertEquals(listOf<LlmModel>(LlmModel.Gemma4_E2B, LlmModel.Gemma4_E2B), fetched)
        }

    // Kev, 2026-12-10: "yes - i think bigs default should be lite RT".
    @Test
    fun `a Big set up from nothing in the chat fetches LiteRT's file, and LiteRT is saved when it lands`() =
        runTest {
            val prefs = TestPreferencesStore()
            val built = mutableListOf<LlmModel>()
            val asked = mutableListOf<LlmModel>()
            var onDevice = false
            var report: ((ModelDownloadState) -> Unit)? = null
            val viewModel =
                createViewModel(
                    prefs,
                    menu = { BigEngineChoice.menu(liteRtFileOnDevice = onDevice) },
                    initialModel = LlmModel.Qwen35_2B,
                    engineFactory = {
                        built += it
                        MockBaseLlmEngine()
                    },
                    isModelDownloaded = { it != LlmModel.Gemma4_E2B },
                    downloadModel = { model, onState ->
                        asked += model
                        report = onState
                        DownloadHandle { }
                    },
                )
            viewModel.initializeEngine()
            advanceUntilIdle()

            viewModel.switchModel(LlmModel.Gemma4_E2B)
            advanceUntilIdle()

            assertEquals(listOf<LlmModel>(LlmModel.Gemma4_E2B_LiteRt), asked)
            assertEquals(null, prefs.getString(BigEngineChoice.PREF_KEY, null))
            assertTrue(built.isEmpty())

            onDevice = true
            report?.invoke(ModelDownloadState.Complete(LlmModel.Gemma4_E2B_LiteRt.displayName))
            advanceUntilIdle()

            assertEquals(BigEngineChoice.NEW_BIG.key, prefs.getString(BigEngineChoice.PREF_KEY, null))
            assertEquals(listOf<LlmModel>(LlmModel.Gemma4_E2B), built)
            assertEquals(LlmModel.Gemma4_E2B, viewModel.uiState.value.currentModel)
            assertEquals(BigEngineChoice.NEW_BIG, viewModel.uiState.value.bigEngine)
        }

    @Test
    fun `a phone that already holds Big's llama cpp file is left on it by a tap on Big`() =
        runTest {
            val prefs = TestPreferencesStore()
            var downloads = 0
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
                    isModelDownloaded = { true },
                    downloadModel = { _, _ ->
                        downloads += 1
                        DownloadHandle { }
                    },
                )
            viewModel.initializeEngine()
            advanceUntilIdle()

            viewModel.switchModel(LlmModel.Gemma4_E2B)
            advanceUntilIdle()

            assertEquals(0, downloads)
            assertEquals(null, prefs.getString(BigEngineChoice.PREF_KEY, null))
            assertEquals(BigEngineChoice.LLAMA_CPP, viewModel.uiState.value.bigEngine)
            assertEquals(listOf<LlmModel>(LlmModel.Gemma4_E2B), built)
        }

    // The challenger, 2026-12-10: Big saved as the brain with no file on the phone (settings
    // restored from a backup, say) fails to load, and the retry button fetched the 3.1 GB GGUF.
    @Test
    fun `retry on a Big with no file at all fetches LiteRT's file, not the llama cpp one`() =
        runTest {
            val prefs = TestPreferencesStore()
            val asked = mutableListOf<LlmModel>()
            val deleted = mutableListOf<LlmModel>()
            val viewModel =
                createViewModel(
                    prefs,
                    menu = noLiteRtFile,
                    aiEngine = MockBaseLlmEngine().apply { setInitializeError(IllegalStateException("no model file")) },
                    initialModel = LlmModel.Gemma4_E2B,
                    isModelDownloaded = { false },
                    downloadModel = { model, _ ->
                        asked += model
                        DownloadHandle { }
                    },
                    deleteModel = {
                        deleted += it
                        true
                    },
                )
            viewModel.initializeEngine()
            advanceUntilIdle()
            assertTrue(viewModel.uiState.value.engineState is EngineState.Failed)
            assertEquals(false, viewModel.retryLoadsWithoutFetching())

            viewModel.retryEngineInit()
            advanceUntilIdle()

            assertEquals(listOf<LlmModel>(LlmModel.Gemma4_E2B_LiteRt), asked)
            assertTrue(deleted.isEmpty(), "nothing is thrown away on the way: $deleted")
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
    fun `a LiteRT row whose file is missing fetches it, and the pick is saved only when it has arrived`() =
        runTest {
            // 2026-12-07: the optimized build cannot be handed a file over adb (no run-as), so the
            // row itself fetches Big's LiteRT file. The brain is still Big when it lands.
            val prefs = TestPreferencesStore()
            val built = mutableListOf<LlmModel>()
            val asked = mutableListOf<LlmModel>()
            var onDevice = false
            var report: ((ModelDownloadState) -> Unit)? = null
            val viewModel =
                createViewModel(
                    prefs,
                    menu = { BigEngineChoice.menu(liteRtFileOnDevice = onDevice) },
                    initialModel = LlmModel.Gemma4_E2B,
                    engineFactory = {
                        built += it
                        MockBaseLlmEngine()
                    },
                    downloadModel = { model, onState ->
                        asked += model
                        report = onState
                        DownloadHandle { }
                    },
                )
            viewModel.initializeEngine()
            advanceUntilIdle()

            viewModel.pickBigEngine(BigEngineChoice.LITERT_GPU)
            advanceUntilIdle()

            assertEquals(listOf<LlmModel>(LlmModel.Gemma4_E2B_LiteRt), asked)
            assertEquals(null, prefs.getString(BigEngineChoice.PREF_KEY, null))
            assertEquals(BigEngineChoice.LLAMA_CPP, viewModel.uiState.value.bigEngine)
            assertTrue(built.isEmpty())

            onDevice = true
            report?.invoke(ModelDownloadState.Complete(LlmModel.Gemma4_E2B_LiteRt.displayName))
            advanceUntilIdle()

            assertEquals(BigEngineChoice.LITERT_GPU.key, prefs.getString(BigEngineChoice.PREF_KEY, null))
            assertEquals(BigEngineChoice.LITERT_GPU, viewModel.uiState.value.bigEngine)
            // Still Big: the audition model is a file, never the phone's brain.
            assertEquals(listOf<LlmModel>(LlmModel.Gemma4_E2B), built)
            assertEquals(LlmModel.Gemma4_E2B, viewModel.uiState.value.currentModel)
            assertTrue(
                viewModel.uiState.value.bigEngineMenu
                    .all { it.available },
            )
        }

    @Test
    fun `a LiteRT fetch that fails leaves llama cpp answering and nothing saved`() =
        runTest {
            val prefs = TestPreferencesStore()
            var built = 0
            var report: ((ModelDownloadState) -> Unit)? = null
            val viewModel =
                createViewModel(
                    prefs,
                    menu = noLiteRtFile,
                    initialModel = LlmModel.Gemma4_E2B,
                    engineFactory = {
                        built += 1
                        MockBaseLlmEngine()
                    },
                    downloadModel = { _, onState ->
                        report = onState
                        DownloadHandle { }
                    },
                )
            viewModel.initializeEngine()
            advanceUntilIdle()

            viewModel.pickBigEngine(BigEngineChoice.LITERT_CPU)
            advanceUntilIdle()
            report?.invoke(ModelDownloadState.Failed(LlmModel.Gemma4_E2B_LiteRt.displayName, "no network"))
            advanceUntilIdle()

            assertEquals(0, built)
            assertEquals(null, prefs.getString(BigEngineChoice.PREF_KEY, null))
            assertEquals(BigEngineChoice.LLAMA_CPP, viewModel.uiState.value.bigEngine)
            assertEquals(LlmModel.Gemma4_E2B, viewModel.uiState.value.currentModel)
        }

    // Gap audit, 2026-12-07: a LiteRT load that failed left the pick saved, so every launch failed
    // again, and the only button on the screen deleted Big's 3.1 GB llama.cpp file and fetched it anew.
    @Test
    fun `a LiteRT pick that will not load puts Big back on llama cpp and says so`() =
        runTest {
            val prefs = TestPreferencesStore()
            val built = mutableListOf<String?>()
            var deleted = 0
            val viewModel =
                createViewModel(
                    prefs,
                    menu = allRows,
                    initialModel = LlmModel.Gemma4_E2B,
                    engineFactory = {
                        // The factory reads the saved pick, as the app's does.
                        val pick = prefs.getString(BigEngineChoice.PREF_KEY, null)
                        built += pick
                        MockBaseLlmEngine().apply {
                            if (pick ==
                                BigEngineChoice.LITERT_GPU.key
                            ) {
                                setInitializeError(IllegalStateException("no OpenCL"))
                            }
                        }
                    },
                    deleteModel = {
                        deleted += 1
                        true
                    },
                )
            viewModel.initializeEngine()
            advanceUntilIdle()

            viewModel.pickBigEngine(BigEngineChoice.LITERT_GPU)
            advanceUntilIdle()

            assertEquals(listOf<String?>(BigEngineChoice.LITERT_GPU.key, BigEngineChoice.LLAMA_CPP.key), built)
            assertEquals(BigEngineChoice.LLAMA_CPP.key, prefs.getString(BigEngineChoice.PREF_KEY, null))
            assertEquals(BigEngineChoice.LLAMA_CPP, viewModel.uiState.value.bigEngine)
            assertTrue(viewModel.uiState.value.engineState is EngineState.Ready)
            assertEquals(LlmModel.Gemma4_E2B, viewModel.uiState.value.currentModel)
            assertEquals(0, deleted)
            val said =
                viewModel.uiState.value.error
                    ?.message
                    .orEmpty()
            assertTrue("LiteRT · GPU" in said && "llama.cpp" in said, said)
        }

    @Test
    fun `a saved LiteRT pick that will not load at launch falls back too`() =
        runTest {
            val prefs = TestPreferencesStore().apply { setString(BigEngineChoice.PREF_KEY, BigEngineChoice.LITERT_CPU.key) }
            var built = 0
            val viewModel =
                createViewModel(
                    prefs,
                    menu = allRows,
                    aiEngine = MockBaseLlmEngine().apply { setInitializeError(IllegalStateException("bad file")) },
                    initialModel = LlmModel.Gemma4_E2B,
                    engineFactory = {
                        built += 1
                        MockBaseLlmEngine()
                    },
                )

            viewModel.initializeEngine()
            advanceUntilIdle()

            assertEquals(1, built)
            assertEquals(BigEngineChoice.LLAMA_CPP.key, prefs.getString(BigEngineChoice.PREF_KEY, null))
            assertTrue(viewModel.uiState.value.engineState is EngineState.Ready)
            // Still said after the reload: a fallback keeps the chat, so nothing clears the line.
            assertTrue(
                viewModel.uiState.value.error
                    ?.message
                    .orEmpty()
                    .contains("LiteRT · CPU"),
            )
        }

    // Pre-push review, 2026-12-07: nothing pinned "the chat is kept", and the branch with no
    // llama.cpp file started a 3.1 GB download nobody asked for, then cleared the chat when it landed.
    @Test
    fun `a fallback keeps what was written in the chat`() =
        runTest {
            val prefs = TestPreferencesStore()
            val viewModel = createViewModel(prefs, menu = allRows, initialModel = LlmModel.Gemma4_E2B)
            viewModel.initializeEngine()
            advanceUntilIdle()
            viewModel.updateInputText("remember the milk")
            viewModel.sendMessage()
            advanceUntilIdle()
            val written = viewModel.uiState.value.messages
            assertTrue(written.any { it.isUser && it.text == "remember the milk" }, "the message should be in the chat")

            // A LiteRT pick that stops loading (a system update, say), met by the retry button.
            prefs.setString(BigEngineChoice.PREF_KEY, BigEngineChoice.LITERT_GPU.key)
            viewModel.retryEngineInit()
            advanceUntilIdle()

            assertEquals(BigEngineChoice.LLAMA_CPP.key, prefs.getString(BigEngineChoice.PREF_KEY, null))
            assertEquals(
                written.map { it.text },
                viewModel.uiState.value.messages
                    .map { it.text },
            )
        }

    // Until 2026-12-10 a LiteRT load that failed on a phone with no llama.cpp file saved llama.cpp
    // and stopped on a screen whose one button fetched that 3.1 GB file. That was a rule for a
    // phone whose Big had STARTED on llama.cpp. A new Big is LiteRT's now and has no such file:
    // seen on an emulator the same day, the GPU row (no OpenCL there) left no way back to CPU.
    @Test
    fun `with no llama cpp file on the phone GPU steps down to CPU on the same file and says so`() =
        runTest {
            val prefs = TestPreferencesStore().apply { setString(BigEngineChoice.PREF_KEY, BigEngineChoice.LITERT_GPU.key) }
            var downloads = 0
            val built = mutableListOf<String?>()
            val viewModel =
                createViewModel(
                    prefs,
                    menu = allRows,
                    aiEngine = MockBaseLlmEngine().apply { setInitializeError(IllegalStateException("no OpenCL")) },
                    initialModel = LlmModel.Gemma4_E2B,
                    engineFactory = {
                        built += prefs.getString(BigEngineChoice.PREF_KEY, null)
                        MockBaseLlmEngine()
                    },
                    isModelDownloaded = { false },
                    downloadModel = { _, _ ->
                        downloads += 1
                        DownloadHandle { }
                    },
                )

            viewModel.initializeEngine()
            advanceUntilIdle()

            assertEquals(0, downloads)
            assertEquals(BigEngineChoice.LITERT_CPU.key, prefs.getString(BigEngineChoice.PREF_KEY, null))
            assertEquals(BigEngineChoice.LITERT_CPU, viewModel.uiState.value.bigEngine)
            assertEquals(listOf<String?>(BigEngineChoice.LITERT_CPU.key), built)
            assertTrue(viewModel.uiState.value.engineState is EngineState.Ready, "${viewModel.uiState.value.engineState}")
            val said =
                viewModel.uiState.value.error
                    ?.message
                    .orEmpty()
            assertTrue("LiteRT · GPU" in said && "LiteRT · CPU" in said, said)
        }

    @Test
    fun `with no llama cpp file on the phone a CPU load that fails keeps the pick, and retry loads again without a fetch`() =
        runTest {
            val prefs = TestPreferencesStore().apply { setString(BigEngineChoice.PREF_KEY, BigEngineChoice.LITERT_CPU.key) }
            var downloads = 0
            val deleted = mutableListOf<LlmModel>()
            val engine = MockBaseLlmEngine().apply { setInitializeError(IllegalStateException("short of memory")) }
            val viewModel =
                createViewModel(
                    prefs,
                    menu = allRows,
                    aiEngine = engine,
                    initialModel = LlmModel.Gemma4_E2B,
                    isModelDownloaded = { false },
                    downloadModel = { _, _ ->
                        downloads += 1
                        DownloadHandle { }
                    },
                    deleteModel = {
                        deleted += it
                        true
                    },
                )

            viewModel.initializeEngine()
            advanceUntilIdle()

            assertEquals(0, downloads)
            assertEquals(BigEngineChoice.LITERT_CPU.key, prefs.getString(BigEngineChoice.PREF_KEY, null))
            val state = viewModel.uiState.value.engineState
            assertTrue(state is EngineState.Failed, "it should stop and say so, was $state")
            assertTrue("short of memory" in state.error.message, state.error.message)

            // The button on that screen tries the load again. It fetches nothing and deletes nothing:
            // LiteRT's file is whole, and the llama.cpp file was never this phone's. The button
            // says so ("Try again", where a refetch says "Download again").
            assertTrue(viewModel.retryLoadsWithoutFetching())
            val loads = engine.initializeCallCount
            viewModel.retryEngineInit()
            advanceUntilIdle()

            assertEquals(loads + 1, engine.initializeCallCount)
            assertEquals(0, downloads)
            assertTrue(deleted.isEmpty(), "$deleted")
            assertEquals(BigEngineChoice.LITERT_CPU.key, prefs.getString(BigEngineChoice.PREF_KEY, null))
        }

    @Test
    fun `fetching the file of the brain the chat is already on keeps the chat`() =
        runTest {
            // "Download again" reloads the same brain: not a change of brain, so nothing written
            // may be cleared when the file lands (it used to start a new chat).
            val prefs = TestPreferencesStore()
            var report: ((ModelDownloadState) -> Unit)? = null
            val viewModel =
                createViewModel(
                    prefs,
                    menu = allRows,
                    initialModel = LlmModel.Gemma4_E2B,
                    downloadModel = { _, onState ->
                        report = onState
                        DownloadHandle { }
                    },
                    deleteModel = { true },
                )
            viewModel.initializeEngine()
            advanceUntilIdle()
            viewModel.updateInputText("remember the milk")
            viewModel.sendMessage()
            advanceUntilIdle()
            val written =
                viewModel.uiState.value.messages
                    .map { it.text }
            assertTrue("remember the milk" in written)

            viewModel.retryEngineInit()
            advanceUntilIdle()
            report?.invoke(ModelDownloadState.Complete(LlmModel.Gemma4_E2B.displayName))
            advanceUntilIdle()

            assertTrue(viewModel.uiState.value.engineState is EngineState.Ready)
            assertEquals(
                written,
                viewModel.uiState.value.messages
                    .map { it.text },
            )
        }

    @Test
    fun `a brain picked while another brain's file is fetching is the one that stays`() =
        runTest {
            // Tap a LiteRT row (2.6 GB starts), then choose Lil: when the file lands it must not
            // pull the chat over to Big and clear what was written on Lil.
            val prefs = TestPreferencesStore()
            var report: ((ModelDownloadState) -> Unit)? = null
            val viewModel =
                createViewModel(
                    prefs,
                    menu = noLiteRtFile,
                    initialModel = LlmModel.Gemma4_E2B,
                    downloadModel = { _, onState ->
                        report = onState
                        DownloadHandle { }
                    },
                )
            viewModel.initializeEngine()
            advanceUntilIdle()
            viewModel.pickBigEngine(BigEngineChoice.LITERT_CPU)
            advanceUntilIdle()
            viewModel.switchModel(LlmModel.Qwen35_2B)
            advanceUntilIdle()
            assertEquals(LlmModel.Qwen35_2B, viewModel.uiState.value.currentModel)

            report?.invoke(ModelDownloadState.Complete(LlmModel.Gemma4_E2B_LiteRt.displayName))
            advanceUntilIdle()

            assertEquals(LlmModel.Qwen35_2B, viewModel.uiState.value.currentModel)
            assertEquals(null, prefs.getString(BigEngineChoice.PREF_KEY, null))
            assertEquals(null, viewModel.uiState.value.modelDownload)
        }

    @Test
    fun `the last LiteRT row touched during the fetch is the one that is saved`() =
        runTest {
            // One file serves both rows. CPU starts the fetch, then GPU is touched: the second
            // touch used to be dropped ("already downloading") and CPU was saved when it landed.
            val prefs = TestPreferencesStore()
            var report: ((ModelDownloadState) -> Unit)? = null
            var downloads = 0
            val viewModel =
                createViewModel(
                    prefs,
                    menu = noLiteRtFile,
                    initialModel = LlmModel.Gemma4_E2B,
                    downloadModel = { _, onState ->
                        downloads += 1
                        report = onState
                        DownloadHandle { }
                    },
                )
            viewModel.initializeEngine()
            advanceUntilIdle()
            viewModel.pickBigEngine(BigEngineChoice.LITERT_CPU)
            advanceUntilIdle()
            viewModel.pickBigEngine(BigEngineChoice.LITERT_GPU)
            advanceUntilIdle()
            assertEquals(1, downloads)
            assertEquals(null, prefs.getString(BigEngineChoice.PREF_KEY, null))

            report?.invoke(ModelDownloadState.Complete(LlmModel.Gemma4_E2B_LiteRt.displayName))
            advanceUntilIdle()

            assertEquals(BigEngineChoice.LITERT_GPU.key, prefs.getString(BigEngineChoice.PREF_KEY, null))
            assertEquals(BigEngineChoice.LITERT_GPU, viewModel.uiState.value.bigEngine)
        }

    @Test
    fun `a brain tap while an engine row's file is fetching does not drop the pick that started it`() =
        runTest {
            // On Lil with LiteRT saved and Big's llama.cpp file missing: the llama.cpp row starts
            // the fetch, then Big is tapped in the brain list. The tap asks for the same file, and
            // must not swap the pending pick for one that saves nothing (Big would load on LiteRT).
            val prefs = TestPreferencesStore().apply { setString(BigEngineChoice.PREF_KEY, BigEngineChoice.LITERT_GPU.key) }
            var report: ((ModelDownloadState) -> Unit)? = null
            val viewModel =
                createViewModel(
                    prefs,
                    menu = allRows,
                    initialModel = LlmModel.Qwen35_2B,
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
            viewModel.switchModel(LlmModel.Gemma4_E2B)
            advanceUntilIdle()

            report?.invoke(ModelDownloadState.Complete(LlmModel.Gemma4_E2B.displayName))
            advanceUntilIdle()

            assertEquals(BigEngineChoice.LLAMA_CPP.key, prefs.getString(BigEngineChoice.PREF_KEY, null))
            assertEquals(BigEngineChoice.LLAMA_CPP, viewModel.uiState.value.bigEngine)
        }

    @Test
    fun `llama cpp chosen while LiteRT's file is still coming is what stays when it lands`() =
        runTest {
            // Big on llama.cpp; a LiteRT row starts the fetch; then the llama.cpp row is touched:
            // "never mind". The file may land, but it must not pull Big over to LiteRT.
            val prefs = TestPreferencesStore()
            var report: ((ModelDownloadState) -> Unit)? = null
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
                    downloadModel = { _, onState ->
                        report = onState
                        DownloadHandle { }
                    },
                )
            viewModel.initializeEngine()
            advanceUntilIdle()
            viewModel.pickBigEngine(BigEngineChoice.LITERT_CPU)
            advanceUntilIdle()
            viewModel.pickBigEngine(BigEngineChoice.LLAMA_CPP)
            advanceUntilIdle()
            val builtBefore = built

            report?.invoke(ModelDownloadState.Complete(LlmModel.Gemma4_E2B_LiteRt.displayName))
            advanceUntilIdle()

            assertEquals(null, prefs.getString(BigEngineChoice.PREF_KEY, null))
            assertEquals(BigEngineChoice.LLAMA_CPP, viewModel.uiState.value.bigEngine)
            assertEquals(builtBefore, built)
            assertEquals(null, viewModel.uiState.value.modelDownload)
        }

    @Test
    fun `an eval run never touches the saved engine pick`() =
        runTest {
            val prefs = TestPreferencesStore().apply { setString(BigEngineChoice.PREF_KEY, BigEngineChoice.LITERT_GPU.key) }
            var built = 0
            val viewModel =
                createViewModel(
                    prefs,
                    menu = allRows,
                    aiEngine = MockBaseLlmEngine().apply { setInitializeError(IllegalStateException("out of memory")) },
                    initialModel = LlmModel.Gemma4_E2B,
                    engineFactory = {
                        built += 1
                        MockBaseLlmEngine()
                    },
                )
            try {
                app.m1k3.ai.assistant.eval.EvalAudition.running = true
                viewModel.initializeEngine()
                advanceUntilIdle()
            } finally {
                app.m1k3.ai.assistant.eval.EvalAudition.running = false
            }

            assertEquals(BigEngineChoice.LITERT_GPU.key, prefs.getString(BigEngineChoice.PREF_KEY, null))
            assertEquals(0, built)
            assertTrue(viewModel.uiState.value.engineState is EngineState.Failed)
        }

    @Test
    fun `a llama cpp load that fails is still a failure, with nothing to fall back to`() =
        runTest {
            val prefs = TestPreferencesStore()
            val viewModel =
                createViewModel(
                    prefs,
                    menu = allRows,
                    aiEngine = MockBaseLlmEngine().apply { setInitializeError(IllegalStateException("bad file")) },
                    initialModel = LlmModel.Gemma4_E2B,
                )

            viewModel.initializeEngine()
            advanceUntilIdle()

            assertTrue(viewModel.uiState.value.engineState is EngineState.Failed)
        }

    @Test
    fun `a row whose file is missing does nothing when there is no way to fetch it`() =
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
        deleteModel: ((LlmModel) -> Boolean)? = null,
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
            downloadModel = downloadModel,
            deleteModel = deleteModel,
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
