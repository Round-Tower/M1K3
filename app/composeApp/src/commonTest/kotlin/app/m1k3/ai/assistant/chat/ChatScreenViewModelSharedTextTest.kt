package app.m1k3.ai.assistant.chat

import app.m1k3.ai.assistant.database.MaDatabase
import app.m1k3.ai.assistant.history.ConversationRepository
import app.m1k3.ai.assistant.mocks.MockBaseLlmEngine
import app.m1k3.ai.assistant.mocks.MockDeviceInfoProvider
import app.m1k3.ai.assistant.mocks.NoTools
import app.m1k3.ai.assistant.mocks.TestPreferencesStore
import app.m1k3.ai.assistant.mocks.WordsOnly
import app.m1k3.ai.assistant.test.TestDatabaseFactory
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
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-opus-5.5, 2026-12-06
 * Prior: none (new file).
 * Context: M1K3 Home hands an ask to the chat, which often arrives before the brain has loaded (the
 * emulator's first home ask failed with "Engine not initialized"). Shared text waits for the brain;
 * if the brain can't load, the text waits in the composer instead of being lost.
 * Confidence: 0.85.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatScreenViewModelSharedTextTest {
    private val testDispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun viewModel(
        engine: MockBaseLlmEngine,
        database: MaDatabase = TestDatabaseFactory.createInMemoryDatabase(),
    ): ChatScreenViewModel =
        ChatScreenViewModel(
            toolRegistry = NoTools,
            processLlmOutput = WordsOnly,
            aiEngine = engine,
            conversationRepo = ConversationRepository(database),
            database = database,
            deviceInfo = MockDeviceInfoProvider.midRange(),
            preferences = TestPreferencesStore(),
            projectId = "test_project",
            memoryManager = null,
        )

    @Test
    fun `text that arrives before the brain loads waits for it`() =
        runTest(testDispatcher) {
            val engine = MockBaseLlmEngine.withGreeting()
            val vm = viewModel(engine)
            runCurrent()

            vm.sendSharedText("what day is it?")
            runCurrent()
            assertEquals(0, engine.generateCallCount + engine.streamingCallCount)

            vm.initializeEngine()
            advanceUntilIdle()
            assertTrue(engine.generateCallCount + engine.streamingCallCount > 0, "the ask was never answered")
            assertTrue(vm.uiState.value.messages.any { it.isUser && it.text == "what day is it?" })
        }

    @Test
    fun `text for a brain that fails to load waits in the composer`() =
        runTest(testDispatcher) {
            val engine = MockBaseLlmEngine().apply { setInitializeError(RuntimeException("no model")) }
            val vm = viewModel(engine)
            runCurrent()

            vm.sendSharedText("what day is it?")
            vm.initializeEngine()
            advanceUntilIdle()

            assertEquals(0, engine.generateCallCount + engine.streamingCallCount)
            assertEquals("what day is it?", vm.uiState.value.inputText)
        }

    // Pre-push review, 2026-12-06: two asks during a cold load both ran at once, the second
    // streaming into the first's answer.
    @Test
    fun `two asks during a load are answered one after the other`() =
        runTest(testDispatcher) {
            val engine = MockBaseLlmEngine.withGreeting()
            val vm = viewModel(engine)
            runCurrent()
            vm.sendSharedText("first?")
            vm.sendSharedText("second?")
            vm.initializeEngine()
            advanceUntilIdle()

            val users = vm.uiState.value.messages.filter { it.isUser }.map { it.text }
            assertEquals(listOf("first?", "second?"), users)
            val texts = vm.uiState.value.messages.map { if (it.isUser) "Q" else "A" }
            assertEquals(listOf("Q", "A", "Q", "A"), texts.takeLast(4), "each question gets its own answer")
        }

    @Test
    fun `an ask for a brain that can't load never overwrites a typed draft`() =
        runTest(testDispatcher) {
            val engine = MockBaseLlmEngine().apply { setInitializeError(RuntimeException("no model")) }
            val vm = viewModel(engine)
            runCurrent()
            vm.updateInputText("my own words")
            vm.sendSharedText("what day is it?")
            vm.initializeEngine()
            advanceUntilIdle()

            assertEquals("my own words", vm.uiState.value.inputText)
        }

    // Kev's Pixel, 2026-12-10 to 12-12: four asks from M1K3 Home logged "SYSTEM: 0 chars". The app
    // had opened cold on an older chat, and the prompt was only primed for an empty one.
    @Test
    fun `an ask into a chat resumed on a cold start still carries the system prompt`() =
        runTest(testDispatcher) {
            val database = TestDatabaseFactory.createInMemoryDatabase()
            val first = viewModel(MockBaseLlmEngine.withGreeting(), database)
            first.initializeEngine()
            first.sendSharedText("hello there")
            advanceUntilIdle()

            // The app is opened again: the chat is shown before any brain has loaded.
            val engine = MockBaseLlmEngine.withGreeting()
            val vm = viewModel(engine, database)
            runCurrent()
            assertTrue(vm.uiState.value.messages.isNotEmpty(), "the older chat should be on screen")

            vm.sendSharedText("what day is it?")
            vm.initializeEngine()
            advanceUntilIdle()

            val prompt = engine.lastPrompt.orEmpty()
            assertTrue("M1K3" in prompt, "the turn ran with no system prompt: $prompt")
        }
}
