package app.m1k3.ai.assistant.chat

import app.m1k3.ai.assistant.history.ConversationRepository
import app.m1k3.ai.assistant.mocks.MockBaseLlmEngine
import app.m1k3.ai.assistant.mocks.MockDeviceInfoProvider
import app.m1k3.ai.assistant.mocks.NoTools
import app.m1k3.ai.assistant.mocks.TestPreferencesStore
import app.m1k3.ai.assistant.mocks.WordsOnly
import app.m1k3.ai.assistant.test.TestDatabaseFactory
import app.m1k3.ai.domain.platform.PreferenceKeys
import app.m1k3.ai.domain.sound.Earcon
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

/**
 * The chat's sounds: one when an answer lands, one when a turn fails, none for
 * an answer that is about to be read aloud.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.8. Prior: none (new file).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatScreenViewModelEarconTest {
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
        played: MutableList<Earcon>,
        preferences: TestPreferencesStore = TestPreferencesStore(),
        speak: (suspend (String) -> Unit)? = null,
    ): ChatScreenViewModel {
        val database = TestDatabaseFactory.createInMemoryDatabase()
        return ChatScreenViewModel(
            toolRegistry = NoTools,
            processLlmOutput = WordsOnly,
            aiEngine = engine,
            conversationRepo = ConversationRepository(database),
            database = database,
            deviceInfo = MockDeviceInfoProvider.midRange(),
            preferences = preferences,
            projectId = "test_project",
            memoryManager = null,
            onSpeakText = speak,
            playEarcon = { played += it },
        )
    }

    @Test
    fun `an answer landing plays its sound once`() =
        runTest {
            val played = mutableListOf<Earcon>()
            val vm = viewModel(MockBaseLlmEngine.withGreeting(), played)
            vm.initializeEngine()
            advanceUntilIdle()

            vm.updateInputText("hello")
            vm.sendMessage()
            advanceUntilIdle()

            assertEquals(listOf(Earcon.ANSWER_LANDED), played)
        }

    @Test
    fun `a failed turn plays the error sound`() =
        runTest {
            val played = mutableListOf<Earcon>()
            val vm = viewModel(MockBaseLlmEngine.withStreamingError(), played)
            vm.initializeEngine()
            advanceUntilIdle()

            vm.updateInputText("hello")
            vm.sendMessage()
            advanceUntilIdle()

            assertEquals(listOf(Earcon.ERROR), played)
        }

    @Test
    fun `an answer that is read aloud makes no landing sound`() =
        runTest {
            val played = mutableListOf<Earcon>()
            val prefs = TestPreferencesStore().apply { setBoolean(PreferenceKeys.VOICE_AUTO_REPLY, true) }
            val vm = viewModel(MockBaseLlmEngine.withGreeting(), played, preferences = prefs, speak = { })
            vm.initializeEngine()
            advanceUntilIdle()

            vm.updateInputText("hello")
            vm.sendMessage()
            advanceUntilIdle()

            assertEquals(emptyList(), played)
        }

    @Test
    fun `speak replies aloud turned on in Settings is honoured by the next answer`() =
        runTest {
            val played = mutableListOf<Earcon>()
            val spoken = mutableListOf<String>()
            val prefs = TestPreferencesStore()
            val vm = viewModel(MockBaseLlmEngine.withGreeting(), played, preferences = prefs, speak = { spoken += it })
            vm.initializeEngine()
            advanceUntilIdle()

            // Settings writes the preference; the chat was already open.
            prefs.setBoolean(PreferenceKeys.VOICE_AUTO_REPLY, true)
            vm.updateInputText("hello")
            vm.sendMessage()
            advanceUntilIdle()

            assertEquals(1, spoken.size)
            assertEquals(emptyList(), played)
        }

    @Test
    fun `in voice mode the voice loop speaks the answer so chat neither chimes nor speaks it again`() =
        runTest {
            // Found by the code review, 2026-12-04: the landing sound played into the start of
            // M1K3's voice, and with "Speak replies aloud" on the answer was spoken twice.
            val played = mutableListOf<Earcon>()
            val spoken = mutableListOf<String>()
            val prefs = TestPreferencesStore().apply { setBoolean(PreferenceKeys.VOICE_AUTO_REPLY, true) }
            val vm = viewModel(MockBaseLlmEngine.withGreeting(), played, preferences = prefs, speak = { spoken += it })
            vm.initializeEngine()
            advanceUntilIdle()
            vm.voiceModeActive = true

            vm.updateInputText("hello")
            vm.sendMessage()
            advanceUntilIdle()

            assertEquals(emptyList(), played)
            assertEquals(emptyList(), spoken)
        }
}
