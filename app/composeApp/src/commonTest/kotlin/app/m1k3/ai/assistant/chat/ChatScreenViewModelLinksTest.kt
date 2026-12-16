// Signed: Kev + claude-fable-5.2, 2026-12-16. Prior: none (new file).
// Context: a link in M1K3's answer is tappable only when its turn held nothing from outside (LinkOpenPolicy), and
// the message carries that in memory only. A chat reloaded from History keeps no record of how a turn was answered,
// so its links are not tappable. Confidence: 0.8.
package app.m1k3.ai.assistant.chat

import app.m1k3.ai.assistant.history.ConversationRepository
import app.m1k3.ai.assistant.mocks.MockBaseLlmEngine
import app.m1k3.ai.assistant.mocks.MockDeviceInfoProvider
import app.m1k3.ai.assistant.mocks.TestPreferencesStore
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

    private fun viewModel(database: app.m1k3.ai.assistant.database.MaDatabase) =
        ChatScreenViewModel(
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
    fun `a plain answer with tools off is marked plain, so its link may be tapped`() =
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
}
