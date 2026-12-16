// Signed: Kev + claude-fable-5.2, 2026-12-16. Prior: none (new file).
// Context: a link in M1K3's answer is tappable only when its turn held nothing from outside (LinkOpenPolicy), and
// the message carries that in memory only. A chat reloaded from History keeps no record of how a turn was answered,
// so its links are not tappable. Confidence: 0.8.
// Review: Kev + claude-fable-5.2, 2026-12-16 (code review) — a turn with saved notes riding must NOT be plain (so a default
// of false cannot pass the plain test), and the open page sheet is the ViewModel's, so a rotation does not close it.
package app.m1k3.ai.assistant.chat

import app.m1k3.ai.assistant.database.MaDatabase
import app.m1k3.ai.assistant.history.ConversationRepository
import app.m1k3.ai.assistant.mocks.MockBaseLlmEngine
import app.m1k3.ai.assistant.mocks.MockDeviceInfoProvider
import app.m1k3.ai.assistant.mocks.NoTools
import app.m1k3.ai.assistant.mocks.TestPreferencesStore
import app.m1k3.ai.assistant.mocks.WordsOnly
import app.m1k3.ai.domain.chat.artifact.CodeArtifact
import app.m1k3.ai.domain.passages.Passage
import app.m1k3.ai.domain.passages.Source
import app.m1k3.ai.domain.passages.repositories.PassageRepository
import app.m1k3.ai.domain.passages.usecases.RetrievePassagesUseCase
import app.m1k3.ai.assistant.test.TestDatabaseFactory
import app.m1k3.ai.domain.platform.PreferenceKeys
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
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class ChatScreenViewModelLinksTest {
    private val testDispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun viewModel(database: MaDatabase) =
        ChatScreenViewModel(
            toolRegistry = NoTools,
            processLlmOutput = WordsOnly,
            aiEngine = MockBaseLlmEngine().apply { setStreamingTokens(listOf("See https://example.com/fox for more.")) },
            conversationRepo = ConversationRepository(database),
            database = database,
            deviceInfo = MockDeviceInfoProvider.midRange(),
            preferences = TestPreferencesStore(),
            projectId = "test_project",
            memoryManager = null,
            engineFactory = { MockBaseLlmEngine().apply { setStreamingTokens(listOf("See https://example.com/fox for more.")) } },
        )

    @Test
    fun `a plain answer on a phone with no tools is marked plain, so its link may be tapped`() =
        runTest(testDispatcher) {
            val vm = viewModel(TestDatabaseFactory.createInMemoryDatabase())
            vm.initializeEngine()
            advanceUntilIdle()

            vm.updateInputText("tell me about foxes")
            vm.sendMessage()
            advanceUntilIdle()

            val answer = vm.uiState.value.messages.last { !it.isUser }
            assertTrue("https://example.com/fox" in answer.text, answer.text)
            assertTrue(answer.plainTurn)
        }

    @Test
    fun `an answer in a chat opened again from History is not marked plain, so its links are words`() =
        runTest(testDispatcher) {
            val database = TestDatabaseFactory.createInMemoryDatabase()
            val vm = viewModel(database)
            vm.initializeEngine()
            advanceUntilIdle()
            vm.updateInputText("tell me about foxes")
            vm.sendMessage()
            advanceUntilIdle()
            val chat = ConversationRepository(database).getConversationsByProject("test_project").single().id
            vm.startNewChat()
            advanceUntilIdle()

            assertEquals(true, vm.openConversation(chat))
            advanceUntilIdle()

            val answer = vm.uiState.value.messages.last { !it.isUser }
            assertTrue("https://example.com/fox" in answer.text, answer.text)
            assertFalse(answer.plainTurn)
        }

    // ===== Notes riding the turn =====

    private class OneNote : PassageRepository {
        override suspend fun saveSource(source: Source, passages: List<Passage>): Result<Unit> = Result.success(Unit)

        override suspend fun getSource(id: String): Source? = null

        override suspend fun getAllSources(): List<Source> = emptyList()

        override suspend fun deleteSource(id: String): Result<Unit> = Result.success(Unit)

        override suspend fun getPassages(sourceId: String): List<Passage> = emptyList()

        override suspend fun searchPassages(query: String, limit: Int): List<Passage> =
            listOf(Passage(id = "p0", sourceId = "src", sequence = 0, content = "Foxes live in dens.", tokenCount = 5, totalPassagesInSource = 1))
    }

    @Test
    fun `an answer written with saved notes in the prompt is not plain, so its link is words`() =
        runTest(testDispatcher) {
            val database = TestDatabaseFactory.createInMemoryDatabase()
            val vm =
                ChatScreenViewModel(
                    toolRegistry = NoTools,
                    processLlmOutput = WordsOnly,
                    aiEngine = MockBaseLlmEngine().apply { setStreamingTokens(listOf("See https://example.com/fox for more.")) },
                    conversationRepo = ConversationRepository(database),
                    database = database,
                    deviceInfo = MockDeviceInfoProvider.midRange(),
                    preferences = TestPreferencesStore().apply { setBoolean(PreferenceKeys.RAG_ENABLED, true) },
                    projectId = "test_project",
                    memoryManager = null,
                    passageRetriever = RetrievePassagesUseCase(OneNote()),
                )
            vm.initializeEngine()
            advanceUntilIdle()

            vm.updateInputText("What do my notes say about foxes?")
            vm.sendMessage()
            advanceUntilIdle()

            val answer = vm.uiState.value.messages.last { !it.isUser }
            assertTrue(answer.ragSources != null, "the notes did ride this turn")
            assertFalse(answer.plainTurn)
        }

    // ===== The page sheet survives a rotation =====

    private val page = CodeArtifact("<p>hi</p>", CodeArtifact.Language.Html)

    @Test
    fun `the open page is the ViewModel's, so it is still there after the screen is rebuilt`() =
        runTest(testDispatcher) {
            val vm = viewModel(TestDatabaseFactory.createInMemoryDatabase())
            vm.initializeEngine()
            advanceUntilIdle()

            vm.openArtifact(page)

            assertEquals(page, vm.uiState.value.openArtifact)
            vm.closeArtifact()
            assertEquals(null, vm.uiState.value.openArtifact)
        }

    @Test
    fun `a new chat or another chat opened leaves no page sheet over it`() =
        runTest(testDispatcher) {
            val database = TestDatabaseFactory.createInMemoryDatabase()
            val vm = viewModel(database)
            vm.initializeEngine()
            advanceUntilIdle()
            vm.updateInputText("tell me about foxes")
            vm.sendMessage()
            advanceUntilIdle()
            val chat = ConversationRepository(database).getConversationsByProject("test_project").single().id

            vm.openArtifact(page)
            vm.startNewChat()
            advanceUntilIdle()
            assertEquals(null, vm.uiState.value.openArtifact)

            vm.openArtifact(page)
            assertEquals(true, vm.openConversation(chat))
            advanceUntilIdle()
            assertEquals(null, vm.uiState.value.openArtifact)
        }
}
