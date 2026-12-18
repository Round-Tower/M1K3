package app.m1k3.ai.assistant.chat

import app.m1k3.ai.assistant.history.ConversationRepository
import app.m1k3.ai.assistant.mocks.MockBaseLlmEngine
import app.m1k3.ai.assistant.mocks.MockDeviceInfoProvider
import app.m1k3.ai.assistant.mocks.NoTools
import app.m1k3.ai.assistant.mocks.TestPreferencesStore
import app.m1k3.ai.assistant.mocks.WordsOnly
import app.m1k3.ai.assistant.test.TestDatabaseFactory
import app.m1k3.ai.domain.read.ReadPrompt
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
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Asking about one of the person's documents from the chat (Kev, 2026-12-17: "documents M1K3 reads and remembers"):
 * a "Reading" chip in the composer, and every question while it is there is read from that document alone.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatScreenViewModelReadDocumentTest {
    private val testDispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private val library = mapOf("doc-1" to "Biscuit was born in 2019 in Cork.\n\nHe likes toast and long walks.")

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
            documentText = { id -> library[id] },
        )
    }

    @Test
    fun `with a document picked, each question is read from it, and the chip stays until closed`() =
        runTest {
            val engine = MockBaseLlmEngine().apply { setStreamingTokens(listOf("In 2019.")) }
            val vm = viewModel(engine)
            vm.initializeEngine()
            advanceUntilIdle()

            vm.readDocument(id = "doc-1", title = "Biscuit's diary")
            assertEquals(ReadingDocument("doc-1", "Biscuit's diary"), vm.uiState.value.reading)

            vm.updateInputText("When was he born?")
            vm.sendMessage()
            advanceUntilIdle()

            val prompt = engine.lastPrompt!!
            assertTrue(ReadPrompt.OPEN_MARKER in prompt && "born in 2019 in Cork" in prompt, prompt)
            assertTrue("When was he born?" in prompt)
            assertTrue(
                vm.uiState.value.messages
                    .last()
                    .text
                    .endsWith(ReadPrompt.citation("Biscuit's diary", cut = false)),
            )
            assertEquals(ReadingDocument("doc-1", "Biscuit's diary"), vm.uiState.value.reading)

            vm.stopReading()
            assertNull(vm.uiState.value.reading)
            vm.updateInputText("hello")
            vm.sendMessage()
            advanceUntilIdle()
            assertTrue(ReadPrompt.OPEN_MARKER !in engine.lastPrompt!!)
        }

    @Test
    fun `a document that is gone says so, and the chip goes`() =
        runTest {
            val engine = MockBaseLlmEngine().apply { setStreamingTokens(listOf("never")) }
            val vm = viewModel(engine)
            vm.initializeEngine()
            advanceUntilIdle()

            vm.readDocument(id = "deleted", title = "Old notes")
            vm.updateInputText("What's in it?")
            vm.sendMessage()
            advanceUntilIdle()

            assertNull(vm.uiState.value.reading)
            assertEquals(
                ReadingDocument.GONE,
                vm.uiState.value.messages
                    .last()
                    .text,
            )
            // A turn ends in Complete, or voice and the eval wait on it for minutes (review, 2026-12-17).
            val ended = vm.uiState.value.generationState
            assertTrue(ended is GenerationState.Complete && ended.finalText == ReadingDocument.GONE, "$ended")
            assertTrue(
                vm.uiState.value.messages
                    .last()
                    .readFromText,
                "a web search would be offered under GONE",
            )
        }

    @Test
    fun `a question in voice mode is a plain turn, because voice shows no chip to put the document down`() =
        runTest {
            val engine = MockBaseLlmEngine().apply { setStreamingTokens(listOf("Hello.")) }
            val vm = viewModel(engine)
            vm.initializeEngine()
            advanceUntilIdle()

            vm.readDocument(id = "doc-1", title = "Biscuit's diary")
            vm.voiceModeActive = true
            vm.updateInputText("hello")
            vm.sendMessage()
            advanceUntilIdle()

            assertTrue(ReadPrompt.OPEN_MARKER !in engine.lastPrompt!!, engine.lastPrompt!!)
        }
}
