package app.m1k3.ai.assistant.chat

import app.m1k3.ai.assistant.database.MaDatabase
import app.m1k3.ai.assistant.history.ConversationRepository
import app.m1k3.ai.assistant.mocks.MockBaseLlmEngine
import app.m1k3.ai.assistant.mocks.MockDeviceInfoProvider
import app.m1k3.ai.assistant.mocks.NoTools
import app.m1k3.ai.assistant.mocks.TestPreferencesStore
import app.m1k3.ai.assistant.mocks.WordsOnly
import app.m1k3.ai.assistant.test.TestDatabaseFactory
import app.m1k3.ai.domain.chat.Greeter
import app.m1k3.ai.domain.platform.PreferenceKeys
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * An empty chat opens with a hello, and the hello is furniture: it is not a message, it is not kept, and no
 * brain is sent it (Kev, 2026-12-16: "greeting on new chat").
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-16. Prior: none (new file).
 * Confidence: 0.8 (the view model's state and what it stores and sends; how the line is drawn is not here).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatScreenViewModelGreetingTest {
    private val testDispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** A morning, with the day's hello still to be said. */
    private class Day(
        var hour: Int = 8,
        var today: Long = 20_000L,
    ) {
        var kept: String? = null
        var hellos = 0
        val greeter =
            Greeter(
                read = { kept },
                write = {
                    kept = it
                    hellos++
                },
                hour = { hour },
                today = { today },
            )
    }

    private fun viewModel(
        day: Day,
        engine: MockBaseLlmEngine = MockBaseLlmEngine.withGreeting(),
        database: MaDatabase = TestDatabaseFactory.createInMemoryDatabase(),
        name: String? = "Kev",
        /** What the phone's account would have M1K3 call the person, when they gave no name. */
        guessed: String? = null,
    ) = ChatScreenViewModel(
        toolRegistry = NoTools,
        processLlmOutput = WordsOnly,
        aiEngine = engine,
        conversationRepo = ConversationRepository(database),
        database = database,
        deviceInfo = MockDeviceInfoProvider.midRange(),
        preferences = TestPreferencesStore().apply { if (name != null) setString(PreferenceKeys.USER_NAME, name) },
        projectId = "test_project",
        memoryManager = null,
        userNameProvider = { guessed },
        greeter = day.greeter,
    )

    @Test
    fun `an empty chat opens with a hello`() =
        runTest {
            val vm = viewModel(Day())
            vm.initializeEngine()
            advanceUntilIdle()

            assertEquals("Morning, Kev. What are we making?", vm.uiState.value.hello)
            assertTrue(vm.uiState.value.messages.isEmpty())
        }

    @Test
    fun `the hello does not wait for a brain`() =
        runTest {
            val vm = viewModel(Day())
            advanceUntilIdle()

            assertNotNull(vm.uiState.value.hello)
        }

    @Test
    fun `the hello is not a message - it is not kept, and no brain is sent it`() =
        runTest {
            val database = TestDatabaseFactory.createInMemoryDatabase()
            val engine = MockBaseLlmEngine.withGreeting()
            val vm = viewModel(Day(), engine = engine, database = database)
            vm.initializeEngine()
            advanceUntilIdle()
            val hello = assertNotNull(vm.uiState.value.hello)

            vm.updateInputText("what is a fox")
            vm.sendMessage()
            advanceUntilIdle()

            assertFalse("What are we making" in engine.lastPrompt.orEmpty(), engine.lastPrompt)
            val stored = database.messageQueries.getMessagesForProject("test_project").executeAsList()
            assertEquals(listOf("user", "assistant"), stored.map { it.role })
            assertTrue(stored.none { hello in it.content })
            assertTrue(vm.uiState.value.messages.none { hello in it.text })
            assertNull(vm.uiState.value.hello)
        }

    @Test
    fun `a new chat is greeted, differently, and not with good morning again`() =
        runTest {
            val vm = viewModel(Day())
            vm.initializeEngine()
            advanceUntilIdle()
            val first = vm.uiState.value.hello
            vm.helloLanded()
            vm.updateInputText("what is a fox")
            vm.sendMessage()
            advanceUntilIdle()

            vm.startNewChat()
            advanceUntilIdle()

            val second = assertNotNull(vm.uiState.value.hello)
            assertFalse(vm.uiState.value.greetingLanded)
            assertNotEquals(first, second)
            assertFalse(second.startsWith("Morning"), second)
            assertFalse("Kev" in second, second)
        }

    @Test
    fun `asking for a new chat in a chat that is still empty says nothing new`() =
        runTest {
            val day = Day()
            val vm = viewModel(day)
            vm.initializeEngine()
            advanceUntilIdle()
            val first = vm.uiState.value.hello
            vm.helloLanded()

            vm.startNewChat()
            advanceUntilIdle()
            vm.helloLanded()
            vm.startNewChat()
            advanceUntilIdle()

            assertEquals(first, vm.uiState.value.hello)
            // Typed in once: the same line is not typed, felt and read out again.
            assertTrue(vm.uiState.value.greetingLanded)
            assertEquals(1, day.hellos)
        }

    @Test
    fun `a hello nobody saw uses nothing up`() =
        runTest {
            // An eval asks its question before the line has been typed in; a brain still arriving has the space.
            val database = TestDatabaseFactory.createInMemoryDatabase()
            val day = Day()
            val vm = viewModel(day, database = database)
            vm.initializeEngine()
            advanceUntilIdle()
            val first = vm.uiState.value.hello

            vm.updateInputText("what is a fox")
            vm.sendMessage()
            advanceUntilIdle()
            vm.helloLanded() // too late: there is no hello on screen to have landed
            vm.startNewChat()
            advanceUntilIdle()

            assertEquals(0, day.hellos)
            assertNull(day.kept)
            assertEquals(first, vm.uiState.value.hello)
        }

    @Test
    fun `a hello said aloud first is not typed in again as the day's first`() =
        runTest {
            // The chat opened and its line was worked out, but voice mode was opened before it was typed in,
            // and M1K3 said good morning there. Back on the chat, the line still waiting is not that one.
            val day = Day()
            val vm = viewModel(day)
            advanceUntilIdle()
            assertTrue(vm.uiState.value.hello.orEmpty().startsWith("Morning, Kev."))

            day.greeter.voice("Kev")
            day.greeter.said()
            vm.helloForToday()

            val waiting = assertNotNull(vm.uiState.value.hello)
            assertFalse(waiting.startsWith("Morning"), waiting)
            vm.helloLanded()
            assertEquals(2, day.hellos)
        }

    @Test
    fun `a chat left open overnight is greeted afresh in the morning`() =
        runTest {
            val day = Day(hour = 21)
            val vm = viewModel(day)
            advanceUntilIdle()
            assertEquals("Evening, Kev. How did the day go?", vm.uiState.value.hello)
            vm.helloLanded()

            // Looked at again the same evening: the same line, already there.
            vm.helloForToday()
            assertEquals("Evening, Kev. How did the day go?", vm.uiState.value.hello)
            assertTrue(vm.uiState.value.greetingLanded)

            day.today += 1
            day.hour = 8
            vm.helloForToday()

            // The day's hello again, by name (which of the morning's asks follows it moves on from last night's).
            assertTrue(vm.uiState.value.hello.orEmpty().startsWith("Morning, Kev. "), vm.uiState.value.hello)
            assertFalse(vm.uiState.value.greetingLanded)
        }

    // Pre-push review, 2026-12-17: a hello's day turns at five. A line worked out at five to, and typed in
    // at ten past (the keyboard was up), was counted for the new day and used up its "Morning, Kev."
    @Test
    fun `a line that waited past five is not counted for the day it was not written for`() =
        runTest {
            val day = Day(hour = 1)
            day.greeter.voice("Kev")
            day.greeter.said() // last night's hello, said aloud
            val vm = viewModel(day)
            advanceUntilIdle()
            assertFalse(vm.uiState.value.hello.orEmpty().startsWith("Morning"))

            day.hour = 5 // five o'clock came while the line waited
            vm.helloLanded()

            // Not counted: the line on screen is the morning's now, and it is still to land.
            assertEquals(1, day.hellos)
            assertTrue(vm.uiState.value.hello.orEmpty().startsWith("Morning, Kev."), vm.uiState.value.hello)
            assertFalse(vm.uiState.value.greetingLanded)

            vm.helloLanded()
            assertEquals(2, day.hellos)
            assertFalse(day.greeter.chat("Kev").startsWith("Morning"))
        }

    @Test
    fun `a chat left open from the evening is not greeted again in the small hours`() =
        runTest {
            val day = Day(hour = 21)
            val vm = viewModel(day)
            advanceUntilIdle()
            val evening = vm.uiState.value.hello
            vm.helloLanded()

            day.today += 1
            day.hour = 1
            vm.helloForToday()

            assertEquals(evening, vm.uiState.value.hello)
            assertTrue(vm.uiState.value.greetingLanded)
        }

    @Test
    fun `a chat with something in it is not greeted when the day turns`() =
        runTest {
            val day = Day()
            val vm = viewModel(day)
            vm.initializeEngine()
            advanceUntilIdle()
            vm.updateInputText("what is a fox")
            vm.sendMessage()
            advanceUntilIdle()

            day.today += 1
            vm.helloForToday()

            assertNull(vm.uiState.value.hello)
        }

    @Test
    fun `the hello is there when the last chat is opened inside the constructor`() {
        // On a phone the main dispatcher runs the opening of the last chat at once, before the constructor
        // has finished: whatever the hello needs must exist by then (it did not, and no hello was shown).
        Dispatchers.setMain(UnconfinedTestDispatcher())

        val vm = viewModel(Day())

        assertEquals("Morning, Kev. What are we making?", vm.uiState.value.hello)
    }

    @Test
    fun `a chat with something said in it is opened without a hello`() =
        runTest {
            val database = TestDatabaseFactory.createInMemoryDatabase()
            val day = Day()
            val vm = viewModel(day, database = database)
            vm.initializeEngine()
            advanceUntilIdle()
            vm.updateInputText("what is a fox")
            vm.sendMessage()
            advanceUntilIdle()

            // The app opened again: it shows the last chat, and M1K3 does not talk over it.
            val again = viewModel(day, database = database)
            again.initializeEngine()
            advanceUntilIdle()

            assertTrue(again.uiState.value.messages.isNotEmpty())
            assertNull(again.uiState.value.hello)
            assertEquals(0, day.hellos)
        }

    @Test
    fun `with no name known the hello is still whole`() =
        runTest {
            val vm = viewModel(Day(), name = null)
            advanceUntilIdle()

            assertEquals("Morning. What are we making?", vm.uiState.value.hello)
        }

    @Test
    fun `only a name the person gave is said - a guess from the phone's account is not`() =
        runTest {
            val vm = viewModel(Day(), name = null, guessed = "Kpmmmurphy")
            advanceUntilIdle()

            assertEquals("Morning. What are we making?", vm.uiState.value.hello)
        }
}
