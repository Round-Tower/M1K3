package app.m1k3.ai.assistant.voice

import app.m1k3.ai.assistant.chat.ChatUiState
import app.m1k3.ai.assistant.chat.GenerationState
import app.m1k3.ai.assistant.chat.isGenerating
import app.m1k3.ai.assistant.chat.toUserMessage
import app.m1k3.ai.domain.voice.SpokenAnswer
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Runs one voice-mode turn through the SAME `ChatScreenViewModel` path typed
 * chat uses — [updateInputText] + [sendMessage] are its two real actions,
 * `chat.updateInputText`/`chat.sendMessage`, so there is no second turn
 * mechanism to drift from the one already covered by the chat test suite.
 *
 * The answer is returned whole when it lands; while it streams, its first sentence is offered to [early] as soon as
 * it can be said ([SpokenAnswer.early]), once. An answer still being stopped (the person talked over it) is let
 * finish first, for up to [STOP_WAIT_MS]: a question sent into a running answer would be dropped.
 *
 * A message-count guard, not a bare "wait for Complete/Failed": [uiState]
 * may already be sitting in a Complete/Failed state left over from the
 * PREVIOUS turn at the moment this one starts (sendMessage() only ever
 * SCHEDULES its state updates, it doesn't block until they land) — waiting
 * on generation state alone would resolve this turn off that stale answer.
 *
 * Review: Kev + claude-opus-5.5, 2026-12-17 — the early sentence and the wait for a stopped answer (above).
 * Prior: Unknown. Confidence: 0.8, tested with a bare flow.
 */
suspend fun runVoiceTurn(
    question: String,
    uiState: StateFlow<ChatUiState>,
    updateInputText: (String) -> Unit,
    sendMessage: () -> Unit,
    early: (String) -> Unit = {},
): Result<String> {
    withTimeoutOrNull(STOP_WAIT_MS) { uiState.first { !it.generationState.isGenerating } }
    val startCount = uiState.value.messages.size
    updateInputText(question)
    sendMessage()
    var offered = false
    val final =
        uiState.first { state ->
            val gs = state.generationState
            val ours = state.messages.size > startCount
            // Read as it streams: the first sentence that can be said now is offered once.
            if (!offered && ours && gs is GenerationState.Streaming && !gs.isThinking) {
                SpokenAnswer.early(gs.partialText)?.let { sentence ->
                    offered = true
                    early(sentence)
                }
            }
            ours && (gs is GenerationState.Complete || gs is GenerationState.Failed)
        }
    return when (val gs = final.generationState) {
        is GenerationState.Complete -> {
            if (gs.finalText.isBlank()) {
                Result.failure(VoiceTurnFailure("The model had nothing to say."))
            } else {
                Result.success(gs.finalText)
            }
        }

        is GenerationState.Failed -> {
            Result.failure(VoiceTurnFailure(gs.error.toUserMessage()))
        }

        else -> {
            Result.failure(VoiceTurnFailure("No answer arrived."))
        }
    }
}

/** The longest a new question waits for a stopped answer to finish before it is sent anyway. */
const val STOP_WAIT_MS = 5_000L
