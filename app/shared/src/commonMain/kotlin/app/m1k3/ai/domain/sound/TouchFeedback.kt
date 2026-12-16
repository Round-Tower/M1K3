package app.m1k3.ai.domain.sound

import app.m1k3.ai.domain.platform.PreferenceKeys

/** What kind of touch a button is. The screen names the kind; [TouchFeedback] says what it feels and sounds like. */
enum class Touch {
    /** A button, a row, an icon. */
    TAP,

    /** One of several chosen: a face, a reading mode, a brain. */
    PICK,

    /** A switch thrown. */
    TOGGLE,

    /** A message sent. Silent: the turn it starts has its own sounds. */
    SEND,

    /** An answer cut short. */
    STOP,

    /** Setup finished. */
    DONE,

    /** An action that makes its own sound (voice mode opening and closing, the mic): felt, not heard twice. */
    QUIET,

    /** Something deleted. Felt firmly, and silent. */
    REMOVE,

    /** In a page M1K3 wrote ([app.m1k3.ai.domain.chat.artifact.PageFeel]): the right answer picked. */
    PAGE_RIGHT,

    /** In a page: an answer that was not the right one. Gentle: a quiz teaches, it does not punish. */
    PAGE_NOT_QUITE,

    /** In a page: a card turned to its back. */
    PAGE_TURN,

    /** In a page: a line ticked off. */
    PAGE_TICK,

    /** In a page: the last question answered. */
    PAGE_FINISHED,

    /** In a page: every question answered right. */
    PAGE_PERFECT,

    /**
     * M1K3's hello landing in an empty chat ([app.m1k3.ai.domain.chat.Greeting]). Felt, lightly, and silent:
     * a chat is opened many times a day, and nobody wants a chime for each.
     */
    HELLO,
}

/** How strong a touch feels. The phone maps these onto its own haptic constants. */
enum class Haptic { LIGHT, MEDIUM, STRONG, SUCCESS, ERROR }

data class TouchCue(
    val haptic: Haptic,
    /** The short sound, or null when the action already makes one or should make none. */
    val earcon: Earcon?,
)

/**
 * What every button in M1K3 feels and sounds like.
 *
 * The iPhone app ticks on a pick and plays a chord when setup is done, and has
 * almost no haptics. Android goes further, at Kev's asking: every touch is
 * felt, and most tick. Two switches silence them: "Sound effects"
 * ([EarconCues.PREF_KEY]) and "Haptics" ([HAPTICS_PREF_KEY]). A sound never
 * plays over M1K3's voice ([EarconCues.shouldPlay], applied by the player).
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-05
 * Prior: none (new file).
 * Context: Kev, 2026-12-05: "we need haptics / earcons on every button to make
 * M1K3 feel alive".
 * Confidence: 0.6. The table is mine. Whether a tick on every tap delights or
 * grates is a thing to hear on a phone; nobody has yet.
 * Review: Kev + claude-fable-5.2, 2026-12-16 — six touches inside a page M1K3 wrote
 * (Kev: "please don't forget ear cons, and haptics for these also - they should feel
 * alive"). A wrong answer is a soft tick down, never the error buzz.
 * Review: Kev + claude-fable-5.2, 2026-12-16 (later) — the hello in an empty chat is felt as it lands, and
 * is silent. Whether it wants a sound is for Kev's ear.
 */
object TouchFeedback {
    const val HAPTICS_PREF_KEY = PreferenceKeys.HAPTICS_ENABLED
    const val HAPTICS_DEFAULT = true

    fun cue(touch: Touch): TouchCue =
        when (touch) {
            Touch.TAP -> TouchCue(Haptic.LIGHT, Earcon.SELECTION_TICK)
            Touch.PICK -> TouchCue(Haptic.MEDIUM, Earcon.SELECTION_TICK)
            Touch.TOGGLE -> TouchCue(Haptic.LIGHT, Earcon.SELECTION_TICK)
            Touch.SEND -> TouchCue(Haptic.MEDIUM, null)
            Touch.STOP -> TouchCue(Haptic.MEDIUM, Earcon.STOP)
            Touch.DONE -> TouchCue(Haptic.SUCCESS, Earcon.DONE_CHORD)
            Touch.QUIET -> TouchCue(Haptic.LIGHT, null)
            Touch.REMOVE -> TouchCue(Haptic.STRONG, null)
            Touch.PAGE_RIGHT -> TouchCue(Haptic.SUCCESS, Earcon.SAVE)
            Touch.PAGE_NOT_QUITE -> TouchCue(Haptic.MEDIUM, Earcon.ENDPOINT_HEARD)
            Touch.PAGE_TURN -> TouchCue(Haptic.LIGHT, Earcon.CARD_TURN)
            Touch.PAGE_TICK -> TouchCue(Haptic.LIGHT, Earcon.SELECTION_TICK)
            Touch.PAGE_FINISHED -> TouchCue(Haptic.MEDIUM, Earcon.ANSWER_LANDED)
            Touch.PAGE_PERFECT -> TouchCue(Haptic.SUCCESS, Earcon.DONE_CHORD)
            Touch.HELLO -> TouchCue(Haptic.LIGHT, null)
        }
}

/** Plays a touch: its haptic if haptics are on, and its sound (the sound's own switch is the player's). */
class TouchFeedbackRouter(
    private val hapticsOn: () -> Boolean,
    private val haptic: (Haptic) -> Unit,
    private val earcon: (Earcon) -> Unit,
) {
    fun play(touch: Touch) {
        val cue = TouchFeedback.cue(touch)
        if (hapticsOn()) haptic(cue.haptic)
        cue.earcon?.let(earcon)
    }
}
