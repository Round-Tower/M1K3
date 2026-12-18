package app.m1k3.ai.assistant.chat

import app.m1k3.ai.assistant.history.ConversationRepository
import app.m1k3.ai.assistant.mocks.MockBaseLlmEngine
import app.m1k3.ai.assistant.mocks.MockDeviceInfoProvider
import app.m1k3.ai.assistant.mocks.NoTools
import app.m1k3.ai.assistant.mocks.TestPreferencesStore
import app.m1k3.ai.assistant.mocks.WordsOnly
import app.m1k3.ai.assistant.test.TestDatabaseFactory
import app.m1k3.ai.domain.ai.LlmModel
import app.m1k3.ai.domain.chat.FollowUp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Follow-ups (Kev, 2026-12-18): one next message, asked for after an answer lands, shown under it as a chip.
 * Big on LiteRT only, a second after the answer, and given up the moment the brain is wanted for anything else.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatScreenViewModelFollowUpTest {
    private val testDispatcher = StandardTestDispatcher()

    @BeforeTest
    fun setup() {
        Dispatchers.setMain(testDispatcher)
    }

    @AfterTest
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private val answer = "It's about 260 kilometres, roughly three hours by car on the M8."
    private val suggestion = "And how about by train?"

    private fun engine() =
        MockBaseLlmEngine().apply {
            setStreamingTokens(listOf(answer))
            setGenerateText(suggestion)
        }

    private fun viewModel(
        engine: MockBaseLlmEngine,
        model: LlmModel = LlmModel.Gemma4_E2B_LiteRt,
        offer: () -> Boolean = { true },
    ): ChatScreenViewModel {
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
            initialModel = model,
            offerFollowUps = offer,
        )
    }

    private fun TestScope.ask(
        vm: ChatScreenViewModel,
        question: String,
    ) {
        vm.updateInputText(question)
        vm.sendMessage()
        advanceTimeBy(500)
    }

    @Test
    fun `a second after the answer lands, Big's follow-up shows under it`() =
        runTest {
            val engine = engine()
            val vm = viewModel(engine)
            vm.initializeEngine()
            advanceUntilIdle()

            ask(vm, "How far is Cork from Dublin?")
            assertNull(vm.uiState.value.messages.last().followUp, "asked before the second was up")
            advanceUntilIdle()

            val st = vm.uiState.value
            assertEquals(suggestion, st.messages.last().followUp, "model=${st.currentModel.id} gen=${st.generationState} calls=${engine.generateCallCount} msgs=${st.messages.map { (if (it.isUser) "U:" else "A:") + it.text.take(40) + "|tools=" + it.toolResults.size }}")
            assertEquals(FollowUp.MAX_TOKENS, engine.lastConfig!!.maxTokens)
        }

    @Test
    fun `a brain on llama dot cpp is not asked - it would lose the prompt it keeps for the next turn`() =
        runTest {
            val engine = engine()
            val vm = viewModel(engine, model = LlmModel.default)
            vm.initializeEngine()
            advanceUntilIdle()

            ask(vm, "How far is Cork from Dublin?")
            advanceUntilIdle()

            assertNull(vm.uiState.value.messages.last().followUp)
            assertEquals(0, engine.generateCallCount)
        }

    @Test
    fun `small talk, a sleeping brain, or follow-ups turned off ask nothing`() =
        runTest {
            val chatty = engine()
            val vm = viewModel(chatty)
            vm.initializeEngine()
            advanceUntilIdle()
            ask(vm, "thanks")
            advanceUntilIdle()
            assertEquals(0, chatty.generateCallCount, "small talk")

            val asleep = engine()
            val vm2 = viewModel(asleep)
            vm2.initializeEngine()
            advanceUntilIdle()
            ask(vm2, "How far is Cork from Dublin?")
            asleep.loadedNow = false
            advanceUntilIdle()
            assertEquals(0, asleep.generateCallCount, "a brain asleep is not woken for a chip")

            val off = engine()
            val vm3 = viewModel(off, offer = { false })
            vm3.initializeEngine()
            advanceUntilIdle()
            ask(vm3, "How far is Cork from Dublin?")
            advanceUntilIdle()
            assertEquals(0, off.generateCallCount, "turned off")
        }

    @Test
    fun `a new message gives up the follow-up being written, at once`() =
        runTest {
            val engine = engine().apply { generateDelayMs = 5_000 }
            val vm = viewModel(engine, offer = { true })
            vm.initializeEngine()
            advanceUntilIdle()

            ask(vm, "How far is Cork from Dublin?")
            advanceTimeBy(1_500)
            assertEquals(1, engine.generatesRunning, "the follow-up should be being written")

            vm.updateInputText("What about Galway?")
            vm.sendMessage()
            advanceTimeBy(100)

            assertEquals(0, engine.generatesRunning, "the follow-up held the brain after a new message")
            assertNull(vm.uiState.value.messages[1].followUp)
        }

    @Test
    fun `a new chat, a brain switch or a share gives it up too`() =
        runTest {
            listOf<(ChatScreenViewModel) -> Unit>(
                { it.startNewChat() },
                { it.switchModel(LlmModel.default) },
                { it.sendSharedText("Some shared words about trains.") },
            ).forEachIndexed { i, claim ->
                val engine = engine().apply { generateDelayMs = 5_000 }
                val vm = viewModel(engine)
                vm.initializeEngine()
                advanceUntilIdle()
                ask(vm, "How far is Cork from Dublin?")
                advanceTimeBy(1_500)
                assertEquals(1, engine.generatesRunning, "case $i: the follow-up should be being written")

                claim(vm)
                advanceTimeBy(100)
                assertEquals(0, engine.generatesRunning, "case $i: the follow-up held the brain")
                advanceUntilIdle()
            }
        }

    @Test
    fun `sending a follow-up asks it as the next message`() =
        runTest {
            val engine = engine()
            val vm = viewModel(engine)
            vm.initializeEngine()
            advanceUntilIdle()
            ask(vm, "How far is Cork from Dublin?")
            advanceUntilIdle()

            vm.sendFollowUp(suggestion)
            advanceTimeBy(500)

            val sent = vm.uiState.value.messages.last { it.isUser }
            assertEquals(suggestion, sent.text)
        }
}
