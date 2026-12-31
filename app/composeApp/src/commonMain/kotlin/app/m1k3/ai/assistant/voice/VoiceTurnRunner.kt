package app.m1k3.ai.assistant.voice

import app.m1k3.ai.assistant.chat.ChatUiState
import app.m1k3.ai.assistant.chat.GenerationState
import app.m1k3.ai.assistant.chat.isGenerating
import app.m1k3.ai.assistant.chat.toUserMessage
import app.m1k3.ai.domain.care.CrisisReply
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
 * finish first, for up to [VoiceTurnRunner.STOP_WAIT_MS]: a question sent into a running answer would be dropped.
 *
 * A message-count guard, not a bare "wait for Complete/Failed": [uiState]
 * may already be sitting in a Complete/Failed state left over from the
 * PREVIOUS turn at the moment this one starts (sendMessage() only ever
 * SCHEDULES its state updates, it doesn't block until they land) — waiting
 * on generation state alone would resolve this turn off that stale answer.
 *
 * Review: Kev + claude-opus-5.5, 2026-12-17 — the early sentence and the wait for a stopped answer (above).
 * Prior: Unknown. Confidence: 0.8, tested with a bare flow.
 *
 * Review: Kev + claude-sonnet-5-6, 2026-12-31: clear words for the fixed crisis reply are never given up on (#1045).
 * Prior: as above. Confidence 0.85, tested against the view model and a fake engine.
 */
suspend fun runVoiceTurn(
    question: String,
    uiState: StateFlow<ChatUiState>,
    updateInputText: (String) -> Unit,
    sendMessage: () -> Unit,
    early: (String) -> Unit = {},
): Result<String> {
    // A question sent into a running answer is dropped by the chat, and its wait would never end (code review).
    // Except clear words about dying or self-harm, which the chat takes at once and stops the answer for itself.
    if (uiState.value.generationState.isGenerating && CrisisReply.cue(question) == null) {
        withTimeoutOrNull(VoiceTurnRunner.STOP_WAIT_MS) { uiState.first { !it.generationState.isGenerating } }
            ?: return Result.failure(VoiceTurnFailure(VoiceTurnRunner.STILL_FINISHING))
    }
    val startCount = uiState.value.messages.size
    updateInputText(question)
    sendMessage()
    var offered = false
    val final =
        withTimeoutOrNull(VoiceTurnRunner.ANSWER_WAIT_MS) {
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
        } ?: return Result.failure(VoiceTurnFailure("No answer arrived."))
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

object VoiceTurnRunner {
    /** The longest a new question waits for a stopped answer to finish before it gives up. */
    const val STOP_WAIT_MS = 5_000L

    /** The longest a turn waits for its answer: a page on a slow phone takes minutes, never ten. */
    const val ANSWER_WAIT_MS = 10 * 60_000L

    /** Said when the last answer would not stop in time. */
    const val STILL_FINISHING = "I'm still finishing the last answer. Ask me again in a moment."
}
