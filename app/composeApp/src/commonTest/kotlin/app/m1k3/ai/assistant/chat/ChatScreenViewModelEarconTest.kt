package app.m1k3.ai.assistant.chat

import app.m1k3.ai.assistant.history.ConversationRepository
import app.m1k3.ai.assistant.mocks.MockBaseLlmEngine
import app.m1k3.ai.assistant.mocks.MockDeviceInfoProvider
import app.m1k3.ai.assistant.mocks.NoTools
import app.m1k3.ai.assistant.mocks.TestPreferencesStore
import app.m1k3.ai.assistant.mocks.WordsOnly
import app.m1k3.ai.assistant.test.TestDatabaseFactory
import app.m1k3.ai.domain.chat.LongWork
import app.m1k3.ai.domain.platform.PreferenceKeys
import app.m1k3.ai.domain.sound.Earcon
import app.m1k3.ai.domain.voice.SpokenAnswer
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
        work: BackgroundWork? = null,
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
            backgroundWork = work,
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

    // Kev's Pixel log, 2026-12-17: with "speak replies aloud" on, three answers that made a page were read out tag
    // by tag, two minutes each ("voice does still read some html tags and CSS").
    @Test
    fun `an answer with a page, read aloud, says the page is on screen and never reads its code`() =
        runTest {
            val spoken = mutableListOf<String>()
            val prefs = TestPreferencesStore().apply { setBoolean(PreferenceKeys.VOICE_AUTO_REPLY, true) }
            val engine = MockBaseLlmEngine().apply { setStreamingTokens(listOf("Here it is.\n```html\n<style>h1 { color: red; }</style>\n<h1>Dogs</h1>\n```")) }
            val vm = viewModel(engine, mutableListOf(), preferences = prefs, speak = { spoken += it })
            vm.initializeEngine()
            advanceUntilIdle()

            vm.updateInputText("hello")
            vm.sendMessage()
            advanceUntilIdle()

            assertEquals(listOf("Here it is.\n${SpokenAnswer.ON_SCREEN}"), spoken)
        }

    // Kev, build 19: "Ear cons / heads up when M1K3 is working or starting something long form".
    @Test
    fun `long work makes the working sound as it starts, and a quick answer does not`() =
        runTest {
            val played = mutableListOf<Earcon>()
            val vm = viewModel(MockBaseLlmEngine.withGreeting(), played)
            vm.initializeEngine()
            advanceUntilIdle()

            vm.updateInputText("Write me a snake game")
            vm.sendMessage()
            advanceUntilIdle()
            assertEquals(Earcon.THINKING_TICK, played.first())
            assertEquals(Earcon.ANSWER_LANDED, played.last())

            played.clear()
            vm.updateInputText("hello")
            vm.sendMessage()
            advanceUntilIdle()
            assertEquals(listOf(Earcon.ANSWER_LANDED), played)
        }

    // Kev, build 19: "Background work notification". The phone froze M1K3 the moment it left the screen.
    @Test
    fun `long work is kept going out of sight from send to landing, and a quick answer is not`() =
        runTest {
            val told = mutableListOf<String>()
            val work =
                object : BackgroundWork {
                    override fun started(kind: LongWork.Kind) {
                        told += "started $kind"
                    }

                    override fun finished(
                        kind: LongWork.Kind,
                        landed: Boolean,
                    ) {
                        told += "finished $kind landed=$landed"
                    }
                }
            val game = MockBaseLlmEngine().apply { setStreamingTokens(listOf("Here:\n```html\n<canvas></canvas>\n```")) }
            val vm = viewModel(game, mutableListOf(), work = work)
            vm.initializeEngine()
            advanceUntilIdle()

            vm.updateInputText("Write me a snake game")
            vm.sendMessage()
            advanceUntilIdle()
            assertEquals(listOf("started CODE", "finished CODE landed=true"), told)

            // Long work that came back with no code is not said to be ready.
            told.clear()
            game.setStreamingTokens(listOf("Sorry, I can't help with that."))
            vm.updateInputText("Write me a snake game")
            vm.sendMessage()
            advanceUntilIdle()
            assertEquals(listOf("started CODE", "finished CODE landed=false"), told)

            told.clear()
            vm.updateInputText("hello")
            vm.sendMessage()
            advanceUntilIdle()
            assertEquals(emptyList(), told)
        }

    @Test
    fun `long work that fails still ends its card`() =
        runTest {
            val told = mutableListOf<String>()
            val work =
                object : BackgroundWork {
                    override fun started(kind: LongWork.Kind) {
                        told += "started"
                    }

                    override fun finished(
                        kind: LongWork.Kind,
                        landed: Boolean,
                    ) {
                        told += "finished landed=$landed"
                    }
                }
            val vm = viewModel(MockBaseLlmEngine.withStreamingError(), mutableListOf(), work = work)
            vm.initializeEngine()
            advanceUntilIdle()

            vm.updateInputText("Write me a snake game")
            vm.sendMessage()
            advanceUntilIdle()
            assertEquals(listOf("started", "finished landed=false"), told)
        }
}
