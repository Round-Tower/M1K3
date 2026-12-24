package app.m1k3.ai.domain.voice

/** What a press on the voice screen's mic button (or a tap on the face) asks the loop to do. */
enum class VoiceMicAction {
    START_LISTENING,
    MUTE,
    INTERRUPT,
    NONE,
}

/**
 * The mic button as the voice screen draws it for one loop state.
 *
 * [label] is the word under the button and says what a press does. [micIsLive]
 * is what the icon shows: an open mic or a closed one.
 */
data class VoiceMicControl(
    val action: VoiceMicAction,
    val label: String,
    val accessibilityLabel: String,
    val micIsLive: Boolean,
) {
    val enabled: Boolean get() = action != VoiceMicAction.NONE
}

/**
 * The switch for thinking in voice mode, as the voice screen draws it: one word that stays put, and a
 * state that says what it costs. On, Big thinks before a spoken answer and the first word is slow; off,
 * the answer comes quickly ([app.m1k3.ai.domain.ai.ThinkingPolicy.thinksThisTurn]).
 */
data class VoiceThinkControl(
    val on: Boolean,
) {
    val label: String get() = VoiceControls.THINK_LABEL
    val accessibilityLabel: String get() = "Think before answering"
    val stateDescription: String get() = if (on) "On, slower answers" else "Off, quick answers"
}

/**
 * The voice screen's controls as rules, so the screen only draws them.
 *
 * The button sits in the same place in every state and never disappears: while
 * M1K3 thinks it is shown switched off instead of leaving a hole. Mute parks
 * the mic without leaving voice mode (the iPhone app's mic button, and
 * [VoiceLoopEvent.Mute], which the Android screen never offered).
 *
 * A tap on the face wakes a parked mic or interrupts speech. It never mutes:
 * the face is most of the screen, and a stray touch must not close the mic.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-05
 * Prior: none (new file). The behaviour is the iPhone's (macos/M1K3iOSApp/VoiceScreen.swift,
 * `controls` and the face tap); the words on the buttons are mine.
 * Context: Kev, of the voice screen on his Pixel: "it's hard to dismiss, mute and it's unbalanced
 * in layout".
 * Confidence: 0.8. Kev has not seen the labels.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-05 (later, from the code review) — a
 * button's spoken name now contains the word printed under it, so "tap Talk"
 * works in Voice Access (it was "Start listening" under a button marked Talk).
 * The face gets its own tap label, and none when a tap does nothing.
 */
object VoiceControls {
    /** The word under the switch for thinking in voice mode. */
    const val THINK_LABEL = "Think"

    /**
     * The switch for thinking in voice mode, or null where it would change nothing: a brain that does not
     * think answers quickly either way. The iPhone took its in-mode button away for the same reason.
     *
     * Signed: Kev + claude-opus-5.5, 2026-12-17. Prior: none (new function).
     * Context: Kev, testing build 18 on his Pixel: "perhaps the voice screen should have this toggle - it
     * is slow". It moves here from Settings, where it sat under "Think first". Confidence 0.75: the word
     * and the place are mine, unseen by Kev.
     */
    fun think(
        brainThinks: Boolean,
        voiceThinks: Boolean,
    ): VoiceThinkControl? = if (brainThinks) VoiceThinkControl(voiceThinks) else null

    /** The word under the button that leaves voice mode. */
    const val LEAVE_LABEL = "Leave"
    const val LEAVE_ACCESSIBILITY_LABEL = "Leave voice mode"

    fun mic(state: VoiceLoopState): VoiceMicControl =
        when (state) {
            VoiceLoopState.Idle -> {
                VoiceMicControl(VoiceMicAction.START_LISTENING, "Talk", "Talk to M1K3", micIsLive = false)
            }

            is VoiceLoopState.Listening -> {
                VoiceMicControl(VoiceMicAction.MUTE, "Mute", "Mute microphone", micIsLive = true)
            }

            is VoiceLoopState.AwaitingAnswer -> {
                VoiceMicControl(VoiceMicAction.NONE, "Thinking", "Microphone off while M1K3 thinks", micIsLive = false)
            }

            is VoiceLoopState.Speaking -> {
                VoiceMicControl(VoiceMicAction.INTERRUPT, "Interrupt", "Interrupt", micIsLive = false)
            }

            VoiceLoopState.Ended -> {
                VoiceMicControl(VoiceMicAction.NONE, "Ended", "Voice mode ended", micIsLive = false)
            }
        }

    /** What a screen reader says a tap on the face does ("double tap to ..."), or null when it does nothing. */
    fun faceTapLabel(state: VoiceLoopState): String? =
        when (faceTap(state)) {
            VoiceMicAction.START_LISTENING -> "talk"
            VoiceMicAction.INTERRUPT -> "interrupt"
            VoiceMicAction.MUTE, VoiceMicAction.NONE -> null
        }

    /**
     * The follow-up chip's words on the voice screen, or null to draw none. It shows where
     * [VoiceLoopMachine] takes a tap on it ([VoiceLoopEvent.Chosen]: parked, listening, or saying a whole
     * answer), and goes once the person has started saying something else: they are no longer choosing.
     *
     * Signed: Kev + claude-opus-5.5, 2026-12-24. Prior: none (new function; the rule sat in VoiceScreen).
     * Context: the follow-ups stream (Kev, 2026-12-18: "in chat and voice mode"). Confidence 0.75: hiding it
     * under a partial is mine, unseen by Kev.
     */
    fun followUp(
        state: VoiceLoopState,
        followUp: String?,
    ): String? {
        val words = followUp?.takeIf { it.isNotBlank() } ?: return null
        return when (state) {
            VoiceLoopState.Idle, is VoiceLoopState.Speaking -> words
            is VoiceLoopState.Listening -> words.takeIf { state.partial.isBlank() }
            else -> null
        }
    }

    fun faceTap(state: VoiceLoopState): VoiceMicAction =
        when (state) {
            VoiceLoopState.Idle -> VoiceMicAction.START_LISTENING
            is VoiceLoopState.Speaking -> VoiceMicAction.INTERRUPT
            else -> VoiceMicAction.NONE
        }
}
