package app.m1k3.ai.assistant.chat

import app.m1k3.ai.assistant.ai.BaseLlmEngine
import app.m1k3.ai.assistant.ai.LookStopped
import app.m1k3.ai.assistant.ai.MediaCapable
import app.m1k3.ai.assistant.history.ConversationRepository
import app.m1k3.ai.assistant.mocks.MockBaseLlmEngine
import app.m1k3.ai.assistant.mocks.MockDeviceInfoProvider
import app.m1k3.ai.assistant.mocks.NoTools
import app.m1k3.ai.assistant.mocks.TestPreferencesStore
import app.m1k3.ai.assistant.mocks.WordsOnly
import app.m1k3.ai.assistant.test.TestDatabaseFactory
import app.m1k3.ai.domain.ai.MediaAnswer
import app.m1k3.ai.domain.ai.MediaKind
import app.m1k3.ai.domain.ai.MediaPrompts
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
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/*
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: none (new file).
 * Context: Kev, 2026-12-06: "I think we do need Vision on device". A picture (or a sound) becomes
 * one turn in the chat: what was asked, then what M1K3 saw. The picture itself is never kept;
 * the description is, as text, to read (a later turn is not given it).
 * Confidence: 0.75 (the turn is tested against a fake; what Gemma says is a device check).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatScreenViewModelMediaTest {
    private val testDispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    /** A brain that sees: the mock, plus a recorded media call. */
    private class Seeing(
        val inner: MockBaseLlmEngine,
        var ready: Boolean = true,
        var fails: Boolean = false,
        var stopped: Boolean = false,
    ) : BaseLlmEngine by inner,
        MediaCapable {
        var calls = 0
        var lastPrompt: String? = null
        var lastBytes = 0

        override fun projectorReady(): Boolean = ready

        override suspend fun describeMedia(
            media: ByteArray,
            prompt: String,
            maxTokens: Int,
            onToken: (String) -> Unit,
        ): Result<MediaAnswer.Said> {
            calls++
            lastPrompt = prompt
            lastBytes = media.size
            if (stopped) return Result.failure(LookStopped())
            if (fails) return Result.failure(RuntimeException("Could not take that in: media not understood"))
            onToken("A fox")
            onToken(" on a hill.")
            return Result.success(MediaAnswer.Said("A fox on a hill.", MediaKind.IMAGE))
        }
    }

    private fun viewModel(engine: BaseLlmEngine): ChatScreenViewModel {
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
    fun `a picture becomes a turn - what was asked, then what M1K3 saw`() =
        runTest(testDispatcher) {
            val engine = Seeing(MockBaseLlmEngine.withGreeting())
            val vm = viewModel(engine)
            vm.initializeEngine()
            advanceUntilIdle()

            vm.sendMedia(ByteArray(2048), question = "What animal is this?", kind = MediaKind.IMAGE)
            advanceUntilIdle()

            assertEquals(1, engine.calls)
            assertEquals("What animal is this?", engine.lastPrompt)
            assertEquals(2048, engine.lastBytes)
            val last = vm.uiState.value.messages.takeLast(2)
            assertTrue(last[0].isUser)
            assertEquals("[picture] What animal is this?", last[0].text)
            assertFalse(last[1].isUser)
            assertEquals("A fox on a hill.", last[1].text)
            assertFalse(vm.uiState.value.generationState.isGenerating)
        }

    @Test
    fun `with no question M1K3 is asked to describe it`() =
        runTest(testDispatcher) {
            val engine = Seeing(MockBaseLlmEngine.withGreeting())
            val vm = viewModel(engine)
            vm.initializeEngine()
            advanceUntilIdle()

            vm.sendMedia(ByteArray(10), question = "  ", kind = MediaKind.AUDIO)
            advanceUntilIdle()

            assertEquals(MediaPrompts.LISTEN, engine.lastPrompt)
            assertEquals("[sound] What do you hear?", vm.uiState.value.messages.last { it.isUser }.text)
        }

    @Test
    fun `a brain that cannot see is never handed the picture, and the chat says why`() =
        runTest(testDispatcher) {
            val plain = MockBaseLlmEngine.withGreeting()
            val vm = viewModel(plain)
            vm.initializeEngine()
            advanceUntilIdle()
            val before = vm.uiState.value.messages.size

            vm.sendMedia(ByteArray(10), question = "", kind = MediaKind.IMAGE)
            advanceUntilIdle()

            assertEquals(before, vm.uiState.value.messages.size, "nothing joins the chat")
            assertNotNull(vm.uiState.value.error)
            assertEquals(0, plain.generateCallCount + plain.streamingCallCount)
        }

    @Test
    fun `a seeing brain without its projector is not asked either`() =
        runTest(testDispatcher) {
            val engine = Seeing(MockBaseLlmEngine.withGreeting(), ready = false)
            val vm = viewModel(engine)
            vm.initializeEngine()
            advanceUntilIdle()

            vm.sendMedia(ByteArray(10), question = "", kind = MediaKind.IMAGE)
            advanceUntilIdle()

            assertEquals(0, engine.calls)
            assertNotNull(vm.uiState.value.error)
        }

    @Test
    fun `a look stopped before a word takes its empty answer away and is no error`() =
        runTest(testDispatcher) {
            // From the pre-push review, 2026-12-07: a stop came back as a failure, so the person
            // who pressed Stop got the error sound and a banner.
            val engine = Seeing(MockBaseLlmEngine.withGreeting(), stopped = true)
            val vm = viewModel(engine)
            vm.initializeEngine()
            advanceUntilIdle()

            vm.sendMedia(ByteArray(10), question = "", kind = MediaKind.IMAGE)
            advanceUntilIdle()

            assertTrue(vm.uiState.value.messages.last().isUser, "the empty answer is gone")
            assertEquals(null, vm.uiState.value.error)
            assertFalse(vm.uiState.value.generationState.isGenerating)
        }

    @Test
    fun `a look that fails takes its empty answer away and leaves the error`() =
        runTest(testDispatcher) {
            val engine = Seeing(MockBaseLlmEngine.withGreeting(), fails = true)
            val vm = viewModel(engine)
            vm.initializeEngine()
            advanceUntilIdle()

            vm.sendMedia(ByteArray(10), question = "", kind = MediaKind.IMAGE)
            advanceUntilIdle()

            assertTrue(vm.uiState.value.messages.last().isUser, "the empty answer is gone")
            assertNotNull(vm.uiState.value.error)
            assertFalse(vm.uiState.value.generationState.isGenerating)
        }

    @Test
    fun `a picture that arrives before the brain loads waits for it`() =
        runTest(testDispatcher) {
            val engine = Seeing(MockBaseLlmEngine.withGreeting())
            val vm = viewModel(engine)
            runCurrent()

            vm.sendMedia(ByteArray(10), question = "", kind = MediaKind.IMAGE)
            runCurrent()
            assertEquals(0, engine.calls)

            vm.initializeEngine()
            advanceUntilIdle()
            assertEquals(1, engine.calls)
        }
}
