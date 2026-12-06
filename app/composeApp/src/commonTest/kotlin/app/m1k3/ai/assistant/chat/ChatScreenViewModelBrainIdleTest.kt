package app.m1k3.ai.assistant.chat

import app.m1k3.ai.assistant.history.ConversationRepository
import app.m1k3.ai.assistant.mocks.MockBaseLlmEngine
import app.m1k3.ai.assistant.mocks.MockDeviceInfoProvider
import app.m1k3.ai.assistant.mocks.TestPreferencesStore
import app.m1k3.ai.assistant.test.TestDatabaseFactory
import app.m1k3.ai.domain.home.MemorySignal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.StandardTestDispatcher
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
 * Context: M1K3 Home. Kev: the brain loads when he asks and sleeps when idle. The chat owns the
 * timer because it knows which engine is live after a brain switch; each idle stretch restarts it,
 * and real memory pressure sleeps the brain at once. The engine wakes itself on the next turn.
 * Confidence: 0.8.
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

    private fun viewModel(
        engine: MockBaseLlmEngine,
        signals: MutableSharedFlow<MemorySignal> = MutableSharedFlow(),
    ): ChatScreenViewModel {
        val database = TestDatabaseFactory.createInMemoryDatabase()
        return ChatScreenViewModel(
            aiEngine = engine,
            conversationRepo = ConversationRepository(database),
            database = database,
            deviceInfo = MockDeviceInfoProvider.midRange(),
            preferences = TestPreferencesStore(),
            projectId = "test_project",
            memoryManager = null,
            brainIdleMs = 1_000L,
            memorySignals = signals,
        )
    }

    @Test
    fun `the brain sleeps once the idle window passes after a turn`() =
        runTest(testDispatcher) {
            val engine = MockBaseLlmEngine.withGreeting()
            val vm = viewModel(engine)
            vm.initializeEngine()
            runCurrent()
            vm.updateInputText("hello")
            vm.sendMessage()
            advanceTimeBy(500)
            runCurrent()
            assertEquals(0, engine.sleepCallCount)

            advanceTimeBy(1_500)
            runCurrent()
            assertEquals(1, engine.sleepCallCount)
        }

    @Test
    fun `memory pressure sleeps the brain at once, leaving the app does not`() =
        runTest(testDispatcher) {
            val engine = MockBaseLlmEngine.withGreeting()
            val signals = MutableSharedFlow<MemorySignal>()
            val vm = viewModel(engine, signals)
            vm.initializeEngine()
            runCurrent()

            signals.emit(MemorySignal.UI_HIDDEN)
            runCurrent()
            assertEquals(0, engine.sleepCallCount)

            signals.emit(MemorySignal.RUNNING_LOW)
            runCurrent()
            assertEquals(1, engine.sleepCallCount)
        }
}
