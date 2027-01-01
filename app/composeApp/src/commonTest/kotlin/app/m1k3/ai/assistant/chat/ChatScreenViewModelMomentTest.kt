package app.m1k3.ai.assistant.chat

import app.m1k3.ai.assistant.history.ConversationRepository
import app.m1k3.ai.assistant.mocks.MockBaseLlmEngine
import app.m1k3.ai.assistant.mocks.MockDeviceInfoProvider
import app.m1k3.ai.assistant.mocks.NoTools
import app.m1k3.ai.assistant.mocks.TestPreferencesStore
import app.m1k3.ai.assistant.mocks.WordsOnly
import app.m1k3.ai.assistant.passages.SqlDelightPassageRepository
import app.m1k3.ai.assistant.test.TestDatabaseFactory
import app.m1k3.ai.domain.ai.LlmModel
import app.m1k3.ai.domain.passages.Passage
import app.m1k3.ai.domain.passages.Source
import app.m1k3.ai.domain.passages.SourceKind
import app.m1k3.ai.domain.passages.usecases.RetrievePassagesUseCase
import app.m1k3.ai.domain.recorder.Moment
import kotlinx.coroutines.CompletableDeferred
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

/** "Hear it" under an answer. Signed: Kev + claude-opus-5-6, 2026-12-31. Prior: none (new file). Confidence 0.85. */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatScreenViewModelMomentTest {
    @BeforeTest
    fun setup() = Dispatchers.setMain(StandardTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    private val moment = Moment(5_000, "Voice note, 9 Dec, 21:05", 24_000)
    private val asked = mutableListOf<Pair<String, String>>()
    private val note = "Ring Dermot about the garden invoice before Friday."

    private suspend fun viewModel(find: suspend (String, String) -> Moment?): ChatScreenViewModel {
        val database = TestDatabaseFactory.createInMemoryDatabase()
        val passages = SqlDelightPassageRepository(database, ioDispatcher = Dispatchers.Main)
        passages
            .saveSource(
                Source("s", "recording:5000", SourceKind.TRANSCRIPT, moment.title, note.length, 1, 1),
                listOf(Passage("s_0", "s", 0, note, 8, 1)),
            ).getOrThrow()
        return ChatScreenViewModel(
            toolRegistry = NoTools,
            processLlmOutput = WordsOnly,
            aiEngine = MockBaseLlmEngine().apply { setStreamingTokens(listOf("Ring Dermot before Friday.")) },
            conversationRepo = ConversationRepository(database),
            database = database,
            deviceInfo = MockDeviceInfoProvider.midRange(),
            preferences = TestPreferencesStore(),
            projectId = "test_project",
            memoryManager = null,
            initialModel = LlmModel.Gemma4_E2B,
            passageRetriever = RetrievePassagesUseCase(passages),
            offerFollowUps = { false },
            findMoment = { question, answer ->
                asked += question to answer
                find(question, answer)
            },
        ).also { it.initializeEngine() }
    }

    private fun ChatScreenViewModel.ask(words: String) {
        updateInputText(words)
        sendMessage()
    }

    @Test
    fun `an answer that read a recording is given its moment`() =
        runTest {
            val vm = viewModel { _, _ -> moment }
            advanceUntilIdle()
            vm.ask(note.dropLast(1))
            advanceUntilIdle()
            assertEquals(listOf(note.dropLast(1) to "Ring Dermot before Friday."), asked)
            assertEquals(moment, vm.uiState.value.messages.last().moment)
        }

    @Test
    fun `an answer that read nothing of theirs is never looked for`() =
        runTest {
            val vm = viewModel { _, _ -> moment }
            advanceUntilIdle()
            vm.ask("What is the capital of Australia?")
            advanceUntilIdle()
            assertEquals(emptyList(), asked)
            assertNull(vm.uiState.value.messages.last().moment)
        }

    @Test
    fun `a moment found late goes to its own answer, not to the one after`() =
        runTest {
            val slow = CompletableDeferred<Moment?>()
            val vm = viewModel { _, _ -> slow.await() }
            advanceUntilIdle()
            vm.ask(note.dropLast(1))
            advanceUntilIdle()
            vm.ask("What is the capital of Australia?")
            advanceUntilIdle()
            slow.complete(moment)
            advanceUntilIdle()
            val answers = vm.uiState.value.messages.filter { !it.isUser && it.text.isNotBlank() }
            assertEquals(moment, answers[answers.lastIndex - 1].moment)
            assertNull(answers.last().moment)
        }
}
