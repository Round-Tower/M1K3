package app.m1k3.ai.assistant.chat

import app.m1k3.ai.assistant.history.ConversationRepository
import app.m1k3.ai.assistant.mocks.MockBaseLlmEngine
import app.m1k3.ai.assistant.mocks.MockDeviceInfoProvider
import app.m1k3.ai.assistant.mocks.NoTools
import app.m1k3.ai.assistant.mocks.TestPreferencesStore
import app.m1k3.ai.assistant.mocks.WordsOnly
import app.m1k3.ai.assistant.test.TestDatabaseFactory
import kotlinx.coroutines.CompletableDeferred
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
import kotlin.test.assertTrue

/**
 * An answer being read aloud can be cut short: a stop while it reads, and a new message
 * silences the old answer.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-05
 * Prior: none (new file)
 * Context: Kev: "we also need a way to stop the auto narration as sometimes I don't want to hear
 * it all". "Speak replies aloud" could be switched off in Settings, but nothing stopped one answer.
 * Confidence: 0.85
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatScreenViewModelStopSpeakingTest {
    private val testDispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** A voice that reads until it is stopped. */
    private class LongVoice {
        val finished = CompletableDeferred<Unit>()
        var stops = 0
        val spoken = mutableListOf<String>()

        suspend fun speak(text: String) {
            spoken += text
            finished.await()
        }

        suspend fun stop() {
            stops++
        }
    }

    private fun viewModel(voice: LongVoice): ChatScreenViewModel {
        val database = TestDatabaseFactory.createInMemoryDatabase()
        return ChatScreenViewModel(
            toolRegistry = NoTools,
            processLlmOutput = WordsOnly,
            aiEngine = MockBaseLlmEngine.withGreeting(),
            conversationRepo = ConversationRepository(database),
            database = database,
            deviceInfo = MockDeviceInfoProvider.midRange(),
            preferences = TestPreferencesStore(),
            projectId = "test_project",
            memoryManager = null,
            onSpeakText = voice::speak,
            onStopSpeech = voice::stop,
        )
    }

    @Test
    fun `an answer being read can be stopped`() =
        runTest {
            val voice = LongVoice()
            val vm = viewModel(voice)
            vm.speakMessage("a long answer")
            runCurrent()
            assertTrue(vm.uiState.value.isSpeaking)

            vm.stopSpeaking()
            advanceUntilIdle()

            assertEquals(1, voice.stops, "the voice itself is told to stop")
            assertFalse(vm.uiState.value.isSpeaking)
        }

    @Test
    fun `a new message silences the answer still being read`() =
        runTest {
            val voice = LongVoice()
            val vm = viewModel(voice)
            vm.initializeEngine()
            advanceUntilIdle()
            vm.speakMessage("the last answer")
            runCurrent()

            vm.updateInputText("next question")
            vm.sendMessage()
            advanceUntilIdle()

            assertEquals(1, voice.stops)
            assertFalse(vm.uiState.value.isSpeaking)
        }

    @Test
    fun `a stop with nothing being read touches no voice`() =
        runTest {
            val voice = LongVoice()
            val vm = viewModel(voice)

            vm.stopSpeaking()
            advanceUntilIdle()

            assertEquals(0, voice.stops)
        }

    @Test
    fun `reading a second answer stops the first rather than talking over it`() =
        runTest {
            val voice = LongVoice()
            val vm = viewModel(voice)
            vm.speakMessage("first")
            runCurrent()

            vm.speakMessage("second")
            runCurrent()

            assertEquals(1, voice.stops)
            assertEquals(listOf("first", "second"), voice.spoken)
            assertTrue(vm.uiState.value.isSpeaking, "the second is being read")
        }
}
