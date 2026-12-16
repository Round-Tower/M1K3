package app.m1k3.ai.assistant.chat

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
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/**
 * A finished answer keeps what M1K3 thought and how long it took, so "Thought for 4s" can be shown and the
 * reasoning opened again. It never could be: the only code that kept the time was on a path the app did not
 * run, and the chat's tests ran on that path until 2026-12-16, so nothing noticed.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-16. Prior: none (new file).
 * Confidence: 0.8 (the state the pill is drawn from; the pill itself hides a thought of under a second).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatScreenViewModelThinkingTest {
    private val testDispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun viewModel(engine: MockBaseLlmEngine): ChatScreenViewModel {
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
        )
    }

    @Test
    fun `a finished answer keeps the thinking and how long it took`() =
        runTest {
            val engine = MockBaseLlmEngine().apply { setStreamingTokens(listOf("<think>", "weighing it up", "</think>", "Half nine.")) }
            val vm = viewModel(engine)
            vm.initializeEngine()
            advanceUntilIdle()

            vm.updateInputText("what time is it in Cork")
            vm.sendMessage()
            advanceUntilIdle()

            val answer = vm.uiState.value.messages.last()
            assertEquals("Half nine.", answer.text)
            assertEquals("weighing it up", answer.thinkingContent)
            assertNotNull(answer.thinkingDurationMs)
        }

    @Test
    fun `an answer with no thinking has none to show`() =
        runTest {
            val engine = MockBaseLlmEngine().apply { setStreamingTokens(listOf("Half ", "nine.")) }
            val vm = viewModel(engine)
            vm.initializeEngine()
            advanceUntilIdle()

            vm.updateInputText("what time is it in Cork")
            vm.sendMessage()
            advanceUntilIdle()

            val answer = vm.uiState.value.messages.last()
            assertEquals("Half nine.", answer.text)
            assertNull(answer.thinkingContent)
            assertNull(answer.thinkingDurationMs)
        }
}
