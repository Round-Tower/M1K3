package app.m1k3.ai.domain.voice

sealed interface VoiceLoopState {
    data object Idle : VoiceLoopState
    data class Listening(val partial: String) : VoiceLoopState
    data class AwaitingAnswer(val question: String) : VoiceLoopState
    data class Speaking(val answer: String) : VoiceLoopState
    data object Ended : VoiceLoopState
}

sealed interface VoiceLoopEvent {
    data object Begin : VoiceLoopEvent

    /**
     * Voice mode opened by the person's own tap: [text] is said, then listening starts, as after an answer.
     * Not sent when the phone's assist trigger opened voice mode to listen at once ([Begin] then).
     * Android's own: the Mac's machine, which this file ports, has no welcome.
     */
    data class Welcome(val text: String) : VoiceLoopEvent
    data class Partial(val text: String) : VoiceLoopEvent
    data class Endpointed(val text: String) : VoiceLoopEvent

    /** A follow-up chip tapped on the voice screen: asked as if it were said (Android only, 2026-12-18). */
    data class Chosen(val text: String) : VoiceLoopEvent
    /** Whole-answer path ≡ one chunk + completion. */
    data class AnswerReady(val answer: String) : VoiceLoopEvent
    data class AnswerChunk(val chunk: String) : VoiceLoopEvent
    data object AnswerCompleted : VoiceLoopEvent
    data class AnswerFailed(val message: String) : VoiceLoopEvent
    data object SpeechFinished : VoiceLoopEvent
    data object Interrupt : VoiceLoopEvent
    data object Mute : VoiceLoopEvent

    /**
     * Something else took the phone's audio (a call) while M1K3 spoke or listened: voice mode parks, as [Mute] does
     * for a listen, and stops what it was saying. Android's own, like [Welcome].
     */
    data object Pause : VoiceLoopEvent
    data object Exit : VoiceLoopEvent
}

sealed interface VoiceLoopCommand {
    data class StartListening(val afterEchoGrace: Boolean) : VoiceLoopCommand
    data object StopListening : VoiceLoopCommand
    data class RunTurn(val question: String) : VoiceLoopCommand
    data class Speak(val text: String) : VoiceLoopCommand
    data object StopSpeaking : VoiceLoopCommand
}

/**
 * The voice-first loop as a pure transition table (port of the Mac's
 * `VoiceLoopMachine.swift`): listen → endpoint → run turn → speak (chunked or
 * whole) → re-listen, with barge-in, empty-listen parking and exit. The platform
 * driver (Android `VoiceLoopController`) owns the recogniser, TTS and the brain;
 * it feeds events in and executes the commands out. Nothing here touches a clock
 * or a device, so every branch is unit-testable.
 *
 * Signed: Kev + claude-fable-5, 2026-08-20, Confidence 0.9 (byte-for-byte the
 * Mac's transition semantics, test-pinned). Prior: Unknown.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-16. One event the Mac's machine does not have: [VoiceLoopEvent.Welcome]
 * (Kev: "welcome on voice mode"). It is spoken like a one-chunk answer, so its end, a tap and an exit all take
 * the branches an answer takes. Everything else is still the Mac's, transition for transition.
 * Review: Kev + claude-opus-5.5, 2026-12-17 — a second Android event, [VoiceLoopEvent.Pause]: a call mid-sentence
 * parks voice mode. [VoiceLoopEvent.Mute] works only from a listen, and an interruption now comes only mid-sentence.
 * Review: Kev + claude-opus-5.5, 2026-12-18 — a third, [VoiceLoopEvent.Chosen]: a follow-up chip tapped on the voice
 *   screen runs as a turn from listening, a finished answer being said, or a paused loop; never over an answer
 *   still being written. Confidence 0.8, tested.
 */
class VoiceLoopMachine {
    var state: VoiceLoopState = VoiceLoopState.Idle
        private set
    private var consecutiveEmptyListens = 0
    private var unspokenChunks = 0
    private var generationDone = false

    fun handle(event: VoiceLoopEvent): List<VoiceLoopCommand> {
        val s = state
        if (s is VoiceLoopState.Ended) return emptyList()
        return when (event) {
            VoiceLoopEvent.Begin -> {
                if (s !is VoiceLoopState.Idle) return emptyList()
                state = VoiceLoopState.Listening("")
                listOf(VoiceLoopCommand.StartListening(afterEchoGrace = false))
            }
            is VoiceLoopEvent.Welcome -> {
                if (s !is VoiceLoopState.Idle) return emptyList()
                val words = event.text.trim()
                if (words.isEmpty()) {
                    state = VoiceLoopState.Listening("")
                    return listOf(VoiceLoopCommand.StartListening(afterEchoGrace = false))
                }
                // One chunk, with nothing more to come: its end drains the queue and opens the microphone.
                unspokenChunks = 1
                generationDone = true
                state = VoiceLoopState.Speaking(words)
                listOf(VoiceLoopCommand.Speak(words))
            }
            is VoiceLoopEvent.Partial -> {
                if (s !is VoiceLoopState.Listening) return emptyList()
                state = VoiceLoopState.Listening(event.text)
                emptyList()
            }
            is VoiceLoopEvent.Endpointed -> {
                if (s !is VoiceLoopState.Listening) return emptyList()
                val trimmed = event.text.trim()
                if (trimmed.isEmpty()) return emptyListenEnded()
                consecutiveEmptyListens = 0
                unspokenChunks = 0
                generationDone = false
                state = VoiceLoopState.AwaitingAnswer(trimmed)
                listOf(VoiceLoopCommand.StopListening, VoiceLoopCommand.RunTurn(trimmed))
            }
            is VoiceLoopEvent.Chosen -> {
                val trimmed = event.text.trim()
                if (trimmed.isEmpty()) return emptyList()
                // Never over an answer still being written: the chip only shows once it is whole.
                val stop =
                    when (s) {
                        // Not over someone who has started speaking: the chip has gone (VoiceControls.followUp), a late tap may not have.
                        is VoiceLoopState.Listening -> if (s.partial.isBlank()) VoiceLoopCommand.StopListening else return emptyList()
                        is VoiceLoopState.Speaking -> if (generationDone) VoiceLoopCommand.StopSpeaking else return emptyList()
                        is VoiceLoopState.Idle -> null
                        else -> return emptyList()
                    }
                consecutiveEmptyListens = 0
                unspokenChunks = 0
                generationDone = false
                state = VoiceLoopState.AwaitingAnswer(trimmed)
                listOfNotNull(stop, VoiceLoopCommand.RunTurn(trimmed))
            }
            is VoiceLoopEvent.AnswerReady -> {
                if (s !is VoiceLoopState.AwaitingAnswer) return emptyList()
                unspokenChunks = 1
                generationDone = true
                state = VoiceLoopState.Speaking(event.answer)
                listOf(VoiceLoopCommand.Speak(event.answer))
            }
            is VoiceLoopEvent.AnswerChunk -> when (s) {
                is VoiceLoopState.AwaitingAnswer -> {
                    unspokenChunks = 1
                    generationDone = false
                    state = VoiceLoopState.Speaking(event.chunk)
                    listOf(VoiceLoopCommand.Speak(event.chunk))
                }
                is VoiceLoopState.Speaking -> {
                    unspokenChunks += 1
                    state = VoiceLoopState.Speaking(if (s.answer.isEmpty()) event.chunk else s.answer + " " + event.chunk)
                    listOf(VoiceLoopCommand.Speak(event.chunk))
                }
                else -> emptyList() // stale: barge-in/exit already moved on
            }
            VoiceLoopEvent.AnswerCompleted, is VoiceLoopEvent.AnswerFailed -> when (s) {
                is VoiceLoopState.AwaitingAnswer -> { state = VoiceLoopState.Idle; emptyList() }
                is VoiceLoopState.Speaking -> { generationDone = true; relistenIfDrained() }
                else -> emptyList()
            }
            VoiceLoopEvent.SpeechFinished -> {
                if (s !is VoiceLoopState.Speaking) return emptyList()
                unspokenChunks = maxOf(0, unspokenChunks - 1)
                relistenIfDrained()
            }
            VoiceLoopEvent.Interrupt -> {
                if (s !is VoiceLoopState.Speaking) return emptyList()
                state = VoiceLoopState.Listening("")
                listOf(VoiceLoopCommand.StopSpeaking, VoiceLoopCommand.StartListening(afterEchoGrace = true))
            }
            VoiceLoopEvent.Mute -> {
                if (s !is VoiceLoopState.Listening) return emptyList()
                state = VoiceLoopState.Idle
                listOf(VoiceLoopCommand.StopListening)
            }
            VoiceLoopEvent.Pause -> {
                if (s !is VoiceLoopState.Speaking && s !is VoiceLoopState.Listening) return emptyList()
                state = VoiceLoopState.Idle
                listOf(VoiceLoopCommand.StopSpeaking, VoiceLoopCommand.StopListening)
            }
            VoiceLoopEvent.Exit -> {
                state = VoiceLoopState.Ended
                listOf(VoiceLoopCommand.StopSpeaking, VoiceLoopCommand.StopListening)
            }
        }
    }

    /** Speaking → listening only when the last queued utterance ended AND generation stopped. */
    private fun relistenIfDrained(): List<VoiceLoopCommand> {
        if (unspokenChunks != 0 || !generationDone) return emptyList()
        state = VoiceLoopState.Listening("")
        return listOf(VoiceLoopCommand.StartListening(afterEchoGrace = true))
    }

    private fun emptyListenEnded(): List<VoiceLoopCommand> {
        consecutiveEmptyListens += 1
        if (consecutiveEmptyListens >= MAX_EMPTY_LISTENS) {
            state = VoiceLoopState.Idle
            return listOf(VoiceLoopCommand.StopListening)
        }
        state = VoiceLoopState.Listening("")
        return listOf(VoiceLoopCommand.StopListening, VoiceLoopCommand.StartListening(afterEchoGrace = false))
    }

    companion object {
        const val MAX_EMPTY_LISTENS = 2
    }
}
