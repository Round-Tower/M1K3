package app.m1k3.ai.domain.voice

/** The one line the phone's card shows: what M1K3 is doing, never what was said. */
enum class HudLine { SPEAKING, LISTENING, THINKING, PAUSED }

/** A button on the card (and on a headset or a lock screen's media controls). */
enum class HudAction { STOP, TALK, MUTE, END }

/**
 * The card the phone shows while M1K3 talks or listens: in the notification
 * shade, on the lock screen, and behind a headset's button. [voiceMode] keeps
 * the microphone allowed while M1K3 is out of sight.
 */
data class HudCard(
    val line: HudLine,
    val actions: List<HudAction>,
    val voiceMode: Boolean,
) {
    /** A headset's single button does the card's first action. */
    val headsetAction: HudAction get() = actions.first()
}

/**
 * Which card, if any, for what M1K3 is doing. It reads the voice loop's state
 * but takes no text from it: a lock screen is read by whoever holds the phone.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-05
 * Prior: none (new file).
 * Context: Kev's goal: "Notifications / OS HUD and Audio Playing, Background support".
 * Confidence: 0.8.
 * Review: Kev + claude-opus-5.5, 2026-12-17 — [asksForMicrophone]: on Kev's Pixel the card asked for the
 * microphone without leave, was refused, and asked again at once and at every change in voice mode. It now asks
 * from the front, or keeps what it holds (code review: a refusal remembered for good left voice mode deaf later).
 */
object VoiceHud {
    /** [voice] is the voice loop's state, null outside voice mode; [speaking] is whether a reply is being read aloud. */
    fun card(
        voice: VoiceLoopState?,
        speaking: Boolean,
    ): HudCard? =
        when (voice) {
            null, VoiceLoopState.Ended -> if (speaking) HudCard(HudLine.SPEAKING, listOf(HudAction.STOP), voiceMode = false) else null
            is VoiceLoopState.Listening -> HudCard(HudLine.LISTENING, listOf(HudAction.MUTE, HudAction.END), voiceMode = true)
            is VoiceLoopState.AwaitingAnswer -> HudCard(HudLine.THINKING, listOf(HudAction.END), voiceMode = true)
            is VoiceLoopState.Speaking -> HudCard(HudLine.SPEAKING, listOf(HudAction.STOP, HudAction.END), voiceMode = true)
            VoiceLoopState.Idle -> HudCard(HudLine.PAUSED, listOf(HudAction.TALK, HudAction.END), voiceMode = true)
        }

    /**
     * Whether a press of [action] is obeyed. On a locked phone the card (and a headset)
     * can quiet M1K3 but not start it listening: whoever holds the phone would hear
     * answers drawn from private memories (security pass, 2026-12-05).
     */
    fun allows(
        action: HudAction,
        locked: Boolean,
    ): Boolean = !(locked && action == HudAction.TALK)

    /**
     * Whether the card's service asks to keep the microphone ([HudCard.voiceMode]): only in voice mode, only with the
     * person's leave to record, and only where the phone can grant it: when M1K3 is in front ([mayAsk]; Android 14
     * refuses it to an app that is not), or to keep it once it is [holding] it. Not asked for, the card still shows,
     * for playback.
     */
    fun asksForMicrophone(
        voiceMode: Boolean,
        micAllowed: Boolean,
        mayAsk: Boolean,
        holding: Boolean,
    ): Boolean = voiceMode && micAllowed && (mayAsk || holding)

    /**
     * Whether a start of the card's service puts the card up again (startForeground). A start from M1K3 must: it
     * may be a startForegroundService, which must show its card at once. A button on the card ([fromButton]) is a
     * plain start: with the card already up it does nothing more, so a tap on the lock screen cannot cost the
     * microphone (final review of #995). With no card up, it shows one.
     */
    fun putsCardUp(
        fromButton: Boolean,
        cardUp: Boolean,
    ): Boolean = !(fromButton && cardUp)
}
