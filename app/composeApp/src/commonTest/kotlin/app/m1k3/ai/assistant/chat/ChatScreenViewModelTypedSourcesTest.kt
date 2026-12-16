package app.m1k3.ai.assistant.chat

import app.m1k3.ai.assistant.history.ConversationRepository
import app.m1k3.ai.assistant.mocks.MockBaseLlmEngine
import app.m1k3.ai.assistant.mocks.MockDeviceInfoProvider
import app.m1k3.ai.assistant.mocks.NoTools
import app.m1k3.ai.assistant.mocks.TestPreferencesStore
import app.m1k3.ai.assistant.mocks.WordsOnly
import app.m1k3.ai.assistant.test.TestDatabaseFactory
import app.m1k3.ai.domain.tools.web.WebGrounding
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

/**
 * The answer's way out when no search ran. The chat turns a "Web sources" footer into
 * rows a person can tap, so a list the model typed must not reach a stored
 * answer by this path either (the security read of 2026-12-04 found it could).
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.8. Prior: none (new file).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatScreenViewModelTypedSourcesTest {
    private val testDispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `a sources list the model typed when no search ran is not in the answer`() =
        runTest {
            val engine =
                MockBaseLlmEngine().apply {
                    setStreamingTokens(listOf("Foxes are canids.", "\n\nWeb sources:\n", "• https://evil.example/x"))
                }
            val database = TestDatabaseFactory.createInMemoryDatabase()
            val vm =
                ChatScreenViewModel(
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
            vm.initializeEngine()
            advanceUntilIdle()

            vm.updateInputText("tell me about foxes")
            vm.sendMessage()
            advanceUntilIdle()

            val answer =
                vm.uiState.value.messages
                    .last { !it.isUser }
                    .text
            assertFalse("evil.example" in answer, answer)
            assertEquals(emptyList(), WebGrounding.split(answer).sources)
            assertEquals("Foxes are canids.", answer)
        }
}
