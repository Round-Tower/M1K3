package app.m1k3.ai.assistant.chat

import app.m1k3.ai.assistant.ai.BaseLlmEngine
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
import kotlin.test.assertFalse
import kotlin.test.assertNull

/**
 * Follow-ups (Kev, 2026-12-18): one next message, asked for after an answer lands, shown under it as a chip.
 * A second after the answer, and given up the moment the brain is wanted for anything else.
 *
 * Review: Kev + Claude Code, 2026-12-24: the view model is built as the app builds it, on the TIER's model
 * (`Gemma4_E2B`, whichever engine reads it). These tests used to hand it `Gemma4_E2B_LiteRt`, which the app never
 * does, and passed while no chip could show on a phone. What decides is the loaded engine's own word.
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
            keepsPromptPrefix = false
            setStreamingTokens(listOf(answer))
            setGenerateText(suggestion)
        }

    private fun viewModel(
        engine: MockBaseLlmEngine,
        model: LlmModel = LlmModel.Gemma4_E2B,
        factory: ((LlmModel) -> BaseLlmEngine)? = null,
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
            engineFactory = factory,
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
    fun `an engine that keeps its prompt is not asked - it would lose it for the next turn`() =
        runTest {
            val engine = engine().apply { keepsPromptPrefix = true }
            val vm = viewModel(engine)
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
                val vm = viewModel(engine, factory = { engine() })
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

    @Test
    fun `after a swap the engine now loaded decides, both ways`() =
        runTest {
            val keeps = engine().apply { keepsPromptPrefix = true }
            val vm = viewModel(engine(), factory = { if (it == LlmModel.default) keeps else engine() })
            vm.initializeEngine()
            advanceUntilIdle()

            vm.switchModel(LlmModel.default)
            advanceUntilIdle()
            ask(vm, "How far is Cork from Dublin?")
            advanceUntilIdle()
            assertNull(vm.uiState.value.messages.last().followUp, "the engine swapped in keeps its prompt")

            vm.switchModel(LlmModel.Gemma4_E2B)
            advanceUntilIdle()
            ask(vm, "How far is Cork from Dublin?")
            advanceUntilIdle()
            assertEquals(suggestion, vm.uiState.value.messages.last().followUp, "the engine swapped back in does not")
        }

    @Test
    fun `a swap never frees an engine under a follow-up`() =
        runTest {
            val first =
                engine().apply {
                    generateDelayMs = 5_000
                    unwindMs = 500
                }
            val vm = viewModel(first, factory = { engine() })
            vm.initializeEngine()
            advanceUntilIdle()
            ask(vm, "How far is Cork from Dublin?")
            advanceTimeBy(1_500)
            assertEquals(1, first.generatesRunning)

            vm.switchModel(LlmModel.default)
            advanceUntilIdle()

            assertEquals(1, first.releaseCallCount)
            assertFalse(first.releasedWhileGenerating)
        }

    @Test
    fun `words another app shared are offered no follow-up - a tap would make them the person's own`() =
        runTest {
            val engine = engine()
            val vm = viewModel(engine)
            vm.initializeEngine()
            advanceUntilIdle()

            vm.sendSharedText("How far is Cork from Dublin?")
            advanceUntilIdle()

            assertEquals(answer, vm.uiState.value.messages.last().text)
            assertNull(vm.uiState.value.messages.last().followUp)
            assertEquals(0, engine.generateCallCount)
        }

    @Test
    fun `sending a follow-up leaves what is typed in the composer`() =
        runTest {
            val vm = viewModel(engine())
            vm.initializeEngine()
            advanceUntilIdle()
            ask(vm, "How far is Cork from Dublin?")
            advanceUntilIdle()

            vm.updateInputText("and what about")
            vm.sendFollowUp(suggestion)
            advanceTimeBy(500)

            assertEquals(suggestion, vm.uiState.value.messages.last { it.isUser }.text)
            assertEquals("and what about", vm.uiState.value.inputText)
        }

    @Test
    fun `a follow-up that throws shows no chip and breaks nothing`() =
        runTest {
            val engine = engine().apply { generateThrows = IllegalStateException("native") }
            val vm = viewModel(engine)
            vm.initializeEngine()
            advanceUntilIdle()
            ask(vm, "How far is Cork from Dublin?")
            advanceUntilIdle()

            assertNull(vm.uiState.value.messages.last().followUp)
            assertNull(vm.uiState.value.error)
        }

    @Test
    fun `a follow-up that ran out of room is dropped, not shown cut short`() =
        runTest {
            val engine = engine().apply { generateTokens = FollowUp.MAX_TOKENS }
            val vm = viewModel(engine)
            vm.initializeEngine()
            advanceUntilIdle()
            ask(vm, "How far is Cork from Dublin?")
            advanceUntilIdle()

            assertEquals(1, engine.generateCallCount)
            assertNull(vm.uiState.value.messages.last().followUp)
        }

    @Test
    fun `a call that does nothing leaves the follow-up being written alone`() =
        runTest {
            listOf<Pair<String, (ChatScreenViewModel) -> Unit>>(
                "the chat screen shown again" to { it.initializeEngine() },
                "send on an empty composer" to { it.sendMessage() },
                "the brain already loaded, picked again" to { it.switchModel(LlmModel.Gemma4_E2B) },
            ).forEach { (what, call) ->
                val vm = viewModel(engine().apply { generateDelayMs = 2_000 }, factory = { engine() })
                vm.initializeEngine()
                advanceUntilIdle()
                ask(vm, "How far is Cork from Dublin?")
                advanceTimeBy(1_500)

                call(vm)
                advanceUntilIdle()

                assertEquals(suggestion, vm.uiState.value.messages.last().followUp, what)
            }
        }
}
