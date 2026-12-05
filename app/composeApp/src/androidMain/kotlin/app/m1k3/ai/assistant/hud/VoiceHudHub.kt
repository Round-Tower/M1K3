package app.m1k3.ai.assistant.hud

import app.m1k3.ai.domain.voice.VoiceLoopState
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Where the phone's card (the HUD, [VoiceHudService]) learns what voice mode is
 * doing, and who answers its buttons. Voice mode's screen publishes its loop's
 * state into [voice] and sets [controls] while it is up; both are cleared when
 * it closes. Outside voice mode the card only follows a reply read aloud.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-05
 * Prior: none (new file).
 * Context: Kev's goal: "Notifications / OS HUD and Audio Playing, Background support".
 * Confidence: 0.75.
 */
class VoiceHudHub {
    /** Voice mode's loop state; null when voice mode is not open. */
    val voice = MutableStateFlow<VoiceLoopState?>(null)

    /** Voice mode's buttons, while its screen is up. Called on the main thread. */
    @Volatile
    var controls: VoiceControls? = null

    interface VoiceControls {
        /** Stop talking (and listen again). */
        fun stop()

        /** Start listening from a pause. */
        fun talk()

        /** Stop listening. */
        fun mute()

        /** Close voice mode. */
        fun end()
    }
}
