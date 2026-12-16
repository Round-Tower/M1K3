package app.m1k3.ai.assistant.chat

import app.m1k3.ai.assistant.ai.BrainIdleClock
import app.m1k3.ai.assistant.history.ConversationRepository
import app.m1k3.ai.assistant.mocks.MockBaseLlmEngine
import app.m1k3.ai.assistant.mocks.MockDeviceInfoProvider
import app.m1k3.ai.assistant.mocks.NoTools
import app.m1k3.ai.assistant.mocks.TestPreferencesStore
import app.m1k3.ai.assistant.mocks.WordsOnly
import app.m1k3.ai.assistant.test.TestDatabaseFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

/*
 * Signed: Kev + claude-opus-5.5, 2026-12-06
 * Prior: none (new file).
 * Context: M1K3 Home. The chat tells the app's BrainIdleClock when it is quiet and when a turn runs;
 * the window restarts after every turn, and clearing the chat frees nothing early.
 * Confidence: 0.85.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatScreenViewModelBrainIdleTest {
    private val testDispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun TestScope.viewModel(engine: MockBaseLlmEngine): ChatScreenViewModel {
        val database = TestDatabaseFactory.createInMemoryDatabase()
        return ChatScreenViewModel(
            toolRegistry = NoTools,
            processLlmOutput = WordsOnly,
            aiEngine = engine,
            conversationRepo = ConversationRepository(database),
            database = database,
            deviceInfo = MockDeviceInfoProvider.midRange(),
            preferences = TestPreferencesStore(),
            projectId = "test_project",
            memoryManager = null,
            brainIdle =
                BrainIdleClock(
                    scope = backgroundScope,
                    idleMs = 1_000L,
                    wallClockMs = { testScheduler.currentTime },
                    memorySignals = emptyFlow(),
                ),
        )
    }

    @Test
    fun `the window restarts after a turn and the brain sleeps when it passes`() =
        runTest(testDispatcher) {
            val engine = MockBaseLlmEngine.withGreeting()
            val vm = viewModel(engine)
            vm.initializeEngine()
            runCurrent()
            advanceTimeBy(900)
            vm.updateInputText("hello")
            vm.sendMessage()
            runCurrent()
            // 900 ms quiet before the turn + 500 after it: past the first window, not the second.
            advanceTimeBy(500)
            runCurrent()
            assertEquals(0, engine.sleepCallCount)

            advanceTimeBy(600)
            runCurrent()
            assertEquals(1, engine.sleepCallCount)
        }
}
