package app.m1k3.ai.domain.sound

import app.m1k3.ai.domain.voice.VoiceLoopState

/**
 * When M1K3 makes one of its short sounds, and when it does not. The Mac app's
 * rules: the set is small, a sound never plays over M1K3's own voice, and one
 * setting ("Sound effects", on by default) silences them all.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.7. Kev asked for
 * "sound effects / ear cons". The events are the Mac's (answer landed, error,
 * a tool starting, voice mode on and off, the mic opening again, the user's
 * turn ending); onboarding's sounds are not wired on Android. Prior: none (new file).
 */
object EarconCues {
    /** The setting's key. On unless the user turns it off. */
    const val PREF_KEY = "sound_effects_enabled"

    /** Playback level, as on the Mac: present, never loud. */
    const val VOLUME = 0.3f

    fun shouldPlay(
        enabled: Boolean,
        speaking: Boolean,
    ): Boolean = enabled && !speaking

    /** A finished answer in chat. Silent when the answer is about to be read aloud: the voice is the cue. */
    fun answerLanded(willBeSpoken: Boolean): Earcon? = if (willBeSpoken) null else Earcon.ANSWER_LANDED

    /**
     * The sound for a voice-mode step from [from] to [to]; [from] is null when
     * voice mode has just opened. [listensSoFar] counts the times the mic has
     * opened before this step: the first listen is silent, because the chime
     * that opened voice mode has only just played.
     */
    fun forVoice(
        from: VoiceLoopState?,
        to: VoiceLoopState,
        listensSoFar: Int,
    ): Earcon? =
        when {
            from == null -> Earcon.WAKE_CHIME
            to is VoiceLoopState.Ended -> if (from is VoiceLoopState.Ended) null else Earcon.VOICE_EXIT
            // The first listen is silent only when it follows the chime: after M1K3's welcome the mark says
            // the microphone is open now.
            to is VoiceLoopState.Listening && from !is VoiceLoopState.Listening ->
                if (listensSoFar > 0 || from is VoiceLoopState.Speaking) Earcon.LISTEN_START else null
            to is VoiceLoopState.AwaitingAnswer && from is VoiceLoopState.Listening -> Earcon.ENDPOINT_HEARD
            else -> null
        }
}
