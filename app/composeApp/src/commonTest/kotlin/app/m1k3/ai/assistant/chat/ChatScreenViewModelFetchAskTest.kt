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
import app.m1k3.ai.domain.download.StoredDownloadConsent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A brain's file is fetched only after a yes that named its size.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-11. Prior: none (new file). Confidence 0.8: the rule at
 * every way into a fetch from the chat's view model, over a stand-in downloader.
 * Context: Kev, 2026-12-11: "downloads should be handled via the user accepting them". One touch on
 * a brain's row in Settings fetched over a gigabyte, and "Download again" deleted a file and
 * fetched 2.6 GB, with no size said.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatScreenViewModelFetchAskTest {
    private val testDispatcher = StandardTestDispatcher()
    private var accepted = emptySet<String>()
    private val consent = StoredDownloadConsent({ accepted }, { accepted = it })
    private val fetched = mutableListOf<LlmModel>()
    private var report: ((ModelDownloadState) -> Unit)? = null
    private val deleted = mutableListOf<LlmModel>()
    private val onPhone = mutableSetOf<LlmModel>(LlmModel.Qwen35_0B8)

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun viewModel(
        initialModel: LlmModel = LlmModel.Qwen35_0B8,
        menu: () -> List<BigEngineChoice.Option> = { BigEngineChoice.menu(liteRtFileOnDevice = false) },
        aiEngine: MockBaseLlmEngine = MockBaseLlmEngine(),
        prefs: TestPreferencesStore = TestPreferencesStore(),
    ): ChatScreenViewModel {
        val database = TestDatabaseFactory.createInMemoryDatabase()
        return ChatScreenViewModel(
            toolRegistry = NoTools,
            processLlmOutput = WordsOnly,
            aiEngine = aiEngine,
            conversationRepo = ConversationRepository(database),
            database = database,
            deviceInfo = MockDeviceInfoProvider.midRange(),
            preferences = prefs,
            projectId = "test_project",
            memoryManager = null,
            engineFactory = { MockBaseLlmEngine() as BaseLlmEngine },
            isModelDownloaded = { it in onPhone },
            downloadModel = { model, onState ->
                fetched += model
                report = onState
                DownloadHandle { }
            },
            deleteModel = { model -> deleted += model; onPhone.remove(model) },
            initialModel = initialModel,
            bigEngineMenu = menu,
            fetchConsent = consent,
        )
    }

    @Test
    fun `a touch on a brain that is not on the phone asks first and fetches nothing`() =
        runTest {
            val viewModel = viewModel()
            viewModel.initializeEngine()
            advanceUntilIdle()

            viewModel.switchModel(LlmModel.Qwen35_2B)
            advanceUntilIdle()

            assertEquals(FetchAsk(file = LlmModel.Qwen35_2B, brain = LlmModel.Qwen35_2B), viewModel.uiState.value.fetchAsk)
            assertTrue(fetched.isEmpty())
            assertEquals(LlmModel.Qwen35_0B8, viewModel.uiState.value.currentModel)
            assertTrue(viewModel.uiState.value.engineState is EngineState.Ready, "the brain in use is left answering")
            assertFalse(consent.isAccepted(LlmModel.Qwen35_2B.id))
        }

    @Test
    fun `a yes is written down and the fetch begins`() =
        runTest {
            val viewModel = viewModel()
            viewModel.initializeEngine()
            advanceUntilIdle()
            viewModel.switchModel(LlmModel.Qwen35_2B)
            advanceUntilIdle()

            viewModel.acceptFetch()
            advanceUntilIdle()

            assertNull(viewModel.uiState.value.fetchAsk)
            assertTrue(consent.isAccepted(LlmModel.Qwen35_2B.id))
            assertEquals(listOf<LlmModel>(LlmModel.Qwen35_2B), fetched)
        }

    @Test
    fun `not now leaves everything as it was`() =
        runTest {
            val viewModel = viewModel()
            viewModel.initializeEngine()
            advanceUntilIdle()
            viewModel.switchModel(LlmModel.Qwen35_2B)
            advanceUntilIdle()

            viewModel.declineFetch()
            advanceUntilIdle()

            assertNull(viewModel.uiState.value.fetchAsk)
            assertTrue(fetched.isEmpty())
            assertFalse(consent.isAccepted(LlmModel.Qwen35_2B.id))
            assertEquals(LlmModel.Qwen35_0B8, viewModel.uiState.value.currentModel)
            // And a second yes with nothing asked does nothing.
            viewModel.acceptFetch()
            advanceUntilIdle()
            assertTrue(fetched.isEmpty())
        }

    @Test
    fun `a brain that is on the phone switches with nothing asked`() =
        runTest {
            onPhone += LlmModel.Qwen35_2B
            val viewModel = viewModel()
            viewModel.initializeEngine()
            advanceUntilIdle()

            viewModel.switchModel(LlmModel.Qwen35_2B)
            advanceUntilIdle()

            assertNull(viewModel.uiState.value.fetchAsk)
            assertEquals(LlmModel.Qwen35_2B, viewModel.uiState.value.currentModel)
            assertTrue(fetched.isEmpty())
        }

    @Test
    fun `a new Big asks for the file it would really fetch, which is LiteRT's`() =
        runTest {
            val viewModel = viewModel()
            viewModel.initializeEngine()
            advanceUntilIdle()

            viewModel.switchModel(LlmModel.Gemma4_E2B)
            advanceUntilIdle()

            assertEquals(FetchAsk(file = LlmModel.Gemma4_E2B_LiteRt, brain = LlmModel.Gemma4_E2B), viewModel.uiState.value.fetchAsk)
            assertTrue(fetched.isEmpty())

            viewModel.acceptFetch()
            advanceUntilIdle()
            assertEquals(listOf<LlmModel>(LlmModel.Gemma4_E2B_LiteRt), fetched)
            assertTrue(consent.isAccepted(LlmModel.Gemma4_E2B_LiteRt.id))
        }

    @Test
    fun `download again asks before it deletes or fetches anything`() =
        runTest {
            // A brain whose file is here and will not load: the retry throws it away and fetches it again.
            onPhone += LlmModel.Qwen35_2B
            val broken = MockBaseLlmEngine().apply { setInitializeError(IllegalStateException("will not load")) }
            val viewModel = viewModel(initialModel = LlmModel.Qwen35_2B, aiEngine = broken)
            viewModel.initializeEngine()
            advanceUntilIdle()
            assertTrue(viewModel.uiState.value.engineState is EngineState.Failed)

            viewModel.retryEngineInit()
            advanceUntilIdle()

            assertEquals(FetchAsk(file = LlmModel.Qwen35_2B, brain = LlmModel.Qwen35_2B, again = true), viewModel.uiState.value.fetchAsk)
            assertTrue(deleted.isEmpty(), "nothing is thrown away before the yes")
            assertTrue(fetched.isEmpty())
            assertTrue(viewModel.uiState.value.engineState is EngineState.Failed, "the screen that asked is still the screen")

            viewModel.acceptFetch()
            advanceUntilIdle()
            assertEquals(listOf<LlmModel>(LlmModel.Qwen35_2B), deleted)
            assertEquals(listOf<LlmModel>(LlmModel.Qwen35_2B), fetched)
        }

    @Test
    fun `a LiteRT row asks like any other, though it says the size itself`() =
        runTest {
            // The row reads "Touch to fetch its model file · about 2.6 GB", and names no host: one
            // rule for every brain file is simpler to hold than a row that counts as its own yes.
            onPhone += LlmModel.Gemma4_E2B
            val viewModel = viewModel(initialModel = LlmModel.Gemma4_E2B)
            viewModel.initializeEngine()
            advanceUntilIdle()

            viewModel.pickBigEngine(BigEngineChoice.LITERT_CPU)
            advanceUntilIdle()

            assertEquals(FetchAsk(file = LlmModel.Gemma4_E2B_LiteRt, brain = LlmModel.Gemma4_E2B), viewModel.uiState.value.fetchAsk)
            assertTrue(fetched.isEmpty())
            viewModel.acceptFetch()
            advanceUntilIdle()
            assertEquals(listOf<LlmModel>(LlmModel.Gemma4_E2B_LiteRt), fetched)
        }

    @Test
    fun `the llama cpp row with no file says no size, so it asks`() =
        runTest {
            val prefs = TestPreferencesStore().apply { setString(BigEngineChoice.PREF_KEY, BigEngineChoice.LITERT_CPU.key) }
            val viewModel = viewModel(initialModel = LlmModel.Gemma4_E2B, menu = { BigEngineChoice.menu(liteRtFileOnDevice = true) }, prefs = prefs)
            viewModel.initializeEngine()
            advanceUntilIdle()

            viewModel.pickBigEngine(BigEngineChoice.LLAMA_CPP)
            advanceUntilIdle()

            assertEquals(FetchAsk(file = LlmModel.Gemma4_E2B, brain = LlmModel.Gemma4_E2B), viewModel.uiState.value.fetchAsk)
            assertTrue(fetched.isEmpty())
            viewModel.acceptFetch()
            advanceUntilIdle()
            assertEquals(listOf<LlmModel>(LlmModel.Gemma4_E2B), fetched)
        }

    @Test
    fun `a yes left on record by an earlier try does not skip the ask on a new touch`() =
        runTest {
            // A fetch that stopped a week ago, or an onboarding pick that was abandoned: the touch
            // today is a new question, and gigabytes do not start on it unasked.
            consent.accept(LlmModel.Qwen35_2B.id)
            val viewModel = viewModel()
            viewModel.initializeEngine()
            advanceUntilIdle()

            viewModel.switchModel(LlmModel.Qwen35_2B)
            advanceUntilIdle()

            assertEquals(FetchAsk(file = LlmModel.Qwen35_2B, brain = LlmModel.Qwen35_2B), viewModel.uiState.value.fetchAsk)
            assertTrue(fetched.isEmpty())
        }

    @Test
    fun `a download that stops takes its yes back`() =
        runTest {
            val viewModel = viewModel()
            viewModel.initializeEngine()
            advanceUntilIdle()
            viewModel.switchModel(LlmModel.Qwen35_2B)
            viewModel.acceptFetch()
            advanceUntilIdle()
            assertTrue(consent.isAccepted(LlmModel.Qwen35_2B.id))

            report!!(ModelDownloadState.Failed(LlmModel.Qwen35_2B.displayName, "No connection."))
            runCurrent()

            assertFalse(consent.isAccepted(LlmModel.Qwen35_2B.id))
        }

    @Test
    fun `the ask says when a yes would stop another brain's download`() =
        runTest {
            val viewModel = viewModel()
            viewModel.initializeEngine()
            advanceUntilIdle()
            viewModel.switchModel(LlmModel.Qwen35_2B)
            viewModel.acceptFetch()
            advanceUntilIdle()

            viewModel.switchModel(LlmModel.Gemma4_E2B)
            advanceUntilIdle()

            assertEquals(
                FetchAsk(file = LlmModel.Gemma4_E2B_LiteRt, brain = LlmModel.Gemma4_E2B, stops = LlmModel.Qwen35_2B),
                viewModel.uiState.value.fetchAsk,
            )
            viewModel.acceptFetch()
            advanceUntilIdle()
            assertFalse(consent.isAccepted(LlmModel.Qwen35_2B.id), "the yes to the first goes with its download")
            assertTrue(consent.isAccepted(LlmModel.Gemma4_E2B_LiteRt.id))
        }

    @Test
    fun `after a yes to download again, the screen's own load does not bring the failed screen back`() =
        runTest {
            // Found by the pre-push review: the yes set Loading, the chat screen came back and
            // started a load of the file just thrown away, and that load failed over the download.
            onPhone += LlmModel.Qwen35_2B
            val broken = MockBaseLlmEngine().apply { setInitializeError(IllegalStateException("will not load")) }
            val viewModel = viewModel(initialModel = LlmModel.Qwen35_2B, aiEngine = broken)
            viewModel.initializeEngine()
            advanceUntilIdle()
            viewModel.retryEngineInit()
            viewModel.acceptFetch()
            advanceUntilIdle()

            viewModel.initializeEngine() // what ChatScreen does as soon as the failed screen is gone
            advanceUntilIdle()

            assertTrue(viewModel.uiState.value.engineState is EngineState.Loading, "waiting for the file, not failed: ${viewModel.uiState.value.engineState}")
            assertEquals(listOf<LlmModel>(LlmModel.Qwen35_2B), deleted)
            assertEquals(listOf<LlmModel>(LlmModel.Qwen35_2B), fetched)
        }

    @Test
    fun `an ask left unanswered goes when the brain is changed another way`() =
        runTest {
            onPhone += LlmModel.Gemma4_E2B
            val viewModel = viewModel(menu = { BigEngineChoice.menu(liteRtFileOnDevice = false) })
            viewModel.initializeEngine()
            advanceUntilIdle()
            viewModel.switchModel(LlmModel.Qwen35_2B) // asks
            assertEquals(LlmModel.Qwen35_2B, viewModel.uiState.value.fetchAsk?.file)

            // Big's llama.cpp file is on the phone and saved as its engine: a switch with nothing to fetch.
            viewModel.pickBigEngine(BigEngineChoice.LLAMA_CPP)
            advanceUntilIdle()

            assertNull(viewModel.uiState.value.fetchAsk)
            viewModel.acceptFetch() // a yes to an ask that is gone fetches nothing
            advanceUntilIdle()
            assertTrue(fetched.isEmpty())
        }
}
