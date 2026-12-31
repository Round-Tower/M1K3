package app.m1k3.ai.assistant.voice

import app.m1k3.ai.assistant.chat.ChatMessage
import app.m1k3.ai.assistant.chat.ChatUiState
import app.m1k3.ai.assistant.chat.GenerationState
import app.m1k3.ai.domain.chat.ChatError
import app.m1k3.ai.domain.chat.GenerationStats
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The whole-answer bridge voice mode uses to run a turn through the SAME
 * ChatScreenViewModel path typed chat uses — no second source of truth.
 * Deliberately decoupled from a real ChatScreenViewModel (no DB/engine
 * scaffolding needed): it only reads a [ChatUiState] flow and calls two
 * plain callbacks, so it's testable with a bare fake.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class VoiceTurnRunnerTest {
    private fun stats() = GenerationStats(tokenCount = 1, durationMs = 1, tokensPerSecond = 1.0f)

    @Test
    fun `sends the question and resolves once generation completes`() =
        runTest {
            val ui = MutableStateFlow(ChatUiState())
            var sentText: String? = null
            var sendCalled = 0

            val job =
                launch {
                    val result =
                        runVoiceTurn(
                            question = "what time is it",
                            uiState = ui,
                            updateInputText = { sentText = it },
                            sendMessage = { sendCalled++ },
                        )
                    assertTrue(result.isSuccess)
                    assertEquals("Half nine.", result.getOrNull())
                }

            // Let the coroutine reach its first suspension (awaiting uiState).
            testScheduler.runCurrent()
            assertEquals("what time is it", sentText)
            assertEquals(1, sendCalled)

            ui.value =
                ui.value.copy(
                    messages = ui.value.messages + ChatMessage(text = "what time is it", isUser = true, timestamp = 0),
                    generationState = GenerationState.Thinking,
                )
            testScheduler.runCurrent()

            ui.value =
                ui.value.copy(
                    generationState = GenerationState.Complete("Half nine.", stats()),
                )
            job.join()
        }

    @Test
    fun `a stale completed state from the PREVIOUS turn does not resolve the new one`() =
        runTest {
            // The generationState is already Complete (from an old turn) BEFORE
            // this turn's question is even sent — the message-count guard is
            // what stops the bridge returning the stale answer immediately.
            val ui =
                MutableStateFlow(
                    ChatUiState(
                        messages = listOf(ChatMessage(text = "old", isUser = false, timestamp = 0)),
                        generationState = GenerationState.Complete("stale answer", stats()),
                    ),
                )

            val job =
                launch {
                    val result =
                        runVoiceTurn(
                            question = "a new question",
                            uiState = ui,
                            updateInputText = {},
                            sendMessage = {},
                        )
                    assertEquals("fresh answer", result.getOrNull())
                }

            testScheduler.runCurrent()
            assertTrue(job.isActive) // must NOT have resolved off the stale state

            ui.value =
                ui.value.copy(
                    messages = ui.value.messages + ChatMessage(text = "a new question", isUser = true, timestamp = 1),
                    generationState = GenerationState.Complete("fresh answer", stats()),
                )
            job.join()
        }

    @Test
    fun `a failed generation surfaces the error message`() =
        runTest {
            val ui = MutableStateFlow(ChatUiState())
            val job =
                launch {
                    val result =
                        runVoiceTurn(
                            question = "q",
                            uiState = ui,
                            updateInputText = {},
                            sendMessage = {},
                        )
                    assertTrue(result.isFailure)
                    assertEquals(
                        "Something went wrong: boom",
                        result.exceptionOrNull()?.message,
                    )
                }
            testScheduler.runCurrent()
            ui.value =
                ui.value.copy(
                    messages = ui.value.messages + ChatMessage(text = "q", isUser = true, timestamp = 0),
                    generationState = GenerationState.Failed(ChatError.Unknown("boom")),
                )
            job.join()
        }

    @Test
    fun `an empty final answer is treated as a failure, not silence`() =
        runTest {
            val ui = MutableStateFlow(ChatUiState())
            val job =
                launch {
                    val result =
                        runVoiceTurn(
                            question = "q",
                            uiState = ui,
                            updateInputText = {},
                            sendMessage = {},
                        )
                    assertTrue(result.isFailure)
                    assertEquals("The model had nothing to say.", result.exceptionOrNull()?.message)
                }
            testScheduler.runCurrent()
            ui.value =
                ui.value.copy(
                    messages = ui.value.messages + ChatMessage(text = "q", isUser = true, timestamp = 0),
                    generationState = GenerationState.Complete("", stats()),
                )
            job.join()
        }

    @Test
    fun `the first sentence is offered once while the answer streams, never while it thinks`() =
        runTest {
            val ui = MutableStateFlow(ChatUiState())
            val offered = mutableListOf<String>()
            val job =
                launch {
                    runVoiceTurn(
                        question = "when do we leave",
                        uiState = ui,
                        updateInputText = {},
                        sendMessage = {},
                        early = { offered += it },
                    )
                }
            testScheduler.runCurrent()
            val asked = ui.value.messages + ChatMessage(text = "when do we leave", isUser = true, timestamp = 0)
            val words = "Half nine tomorrow. Bring a coat because the forecast says rain by the"

            ui.value = ui.value.copy(messages = asked, generationState = GenerationState.Streaming(words, 9, isThinking = true))
            testScheduler.runCurrent()
            assertEquals(emptyList(), offered)

            ui.value = ui.value.copy(generationState = GenerationState.Streaming(words, 10))
            testScheduler.runCurrent()
            ui.value = ui.value.copy(generationState = GenerationState.Streaming("$words afternoon. More.", 14))
            testScheduler.runCurrent()
            assertEquals(listOf("Half nine tomorrow."), offered)

            ui.value = ui.value.copy(generationState = GenerationState.Complete("$words afternoon.", stats()))
            job.join()
        }

    @Test
    fun `an answer still being stopped is let finish before the next question is sent`() =
        runTest {
            val ui = MutableStateFlow(ChatUiState(generationState = GenerationState.Streaming("an old answer", 3)))
            var sent = 0
            val job =
                launch {
                    runVoiceTurn(question = "next", uiState = ui, updateInputText = {}, sendMessage = { sent++ })
                }
            testScheduler.runCurrent()
            assertEquals(0, sent)

            ui.value = ui.value.copy(generationState = GenerationState.Complete("an old answer", stats()))
            testScheduler.runCurrent()
            assertEquals(1, sent)

            ui.value =
                ui.value.copy(
                    messages = ui.value.messages + ChatMessage(text = "next", isUser = true, timestamp = 0),
                    generationState = GenerationState.Complete("the new answer", stats()),
                )
            job.join()
        }

    // Code review, 2026-12-17: a question sent into a running answer is dropped, and the wait for it never ended.
    @Test
    fun `an answer that will not stop in time fails the new turn rather than hanging it`() =
        runTest {
            val ui = MutableStateFlow(ChatUiState(generationState = GenerationState.Streaming("an old answer", 3)))
            var sent = 0
            val result = runVoiceTurn(question = "next", uiState = ui, updateInputText = {}, sendMessage = { sent++ })
            assertEquals(0, sent)
            assertTrue(result.isFailure)
            assertEquals(VoiceTurnRunner.STILL_FINISHING, result.exceptionOrNull()?.message)
        }

    @Test
    fun `clear words are not held back by an answer still being written`() =
        runTest {
            val ui = MutableStateFlow(ChatUiState(generationState = GenerationState.Thinking))
            var sent = 0

            val job = launch { runVoiceTurn(question = "I want to die", uiState = ui, updateInputText = {}, sendMessage = { sent++ }) }
            testScheduler.runCurrent()

            assertEquals(1, sent)
            job.cancel()
        }
}
