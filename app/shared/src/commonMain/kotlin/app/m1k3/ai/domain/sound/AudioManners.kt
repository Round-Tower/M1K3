package app.m1k3.ai.domain.sound

/**
 * A change in who has the phone's audio, as Android reports it
 * (`AudioManager.AUDIOFOCUS_*`).
 */
enum class FocusChange { GAIN, LOSS, LOSS_TRANSIENT, LOSS_TRANSIENT_CAN_DUCK }

/**
 * How M1K3's voice shares the phone's audio. It asks for a short turn
 * (music ducks under it), stops when a call or another app takes the audio, and
 * stops when headphones come out (Android's "becoming noisy"; always a stop).
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-05
 * Prior: none (new file).
 * Context: Kev's goal: "Notifications / OS HUD and Audio Playing, Background
 * support". M1K3 asked for no audio focus, so it talked over music, a podcast or
 * a call, and kept talking out of the speaker when headphones came out.
 * Confidence: 0.8 on the rules; [FocusLease.RELEASE_DELAY_MS] is a first guess.
 */
object AudioManners {
    /** Whether [change] stops M1K3 mid-sentence. A duck lowers it instead ([volumeAfter]). */
    fun stopsSpeech(change: FocusChange): Boolean = change == FocusChange.LOSS || change == FocusChange.LOSS_TRANSIENT

    /**
     * Whether [change] interrupts M1K3: it stops speech, and something was being said ([lease] has a sentence in
     * flight). The audio still held for a beat after the last word is only handed back: voice mode's own microphone
     * takes it as it opens, and read as a call it parked the microphone after every hello (Kev's Pixel log,
     * 2026-12-17). Review: Kev + claude-opus-5.5, 2026-12-17. Confidence 0.8.
     */
    fun interrupts(
        change: FocusChange,
        lease: FocusLease,
    ): Boolean = stopsSpeech(change) && lease.inFlight > 0

    /**
     * M1K3's own volume after [change], or null to leave it. Android does not duck
     * speech for another app's short sound (a navigation prompt): it tells the
     * speaking app, which lowers itself. Review: Kev + claude-opus-5.5, 2026-12-05.
     */
    fun volumeAfter(change: FocusChange): Float? =
        when (change) {
            FocusChange.LOSS_TRANSIENT_CAN_DUCK -> DUCKED_VOLUME
            FocusChange.GAIN -> 1f
            else -> null
        }

    /** How loud M1K3 talks while ducked under another sound. */
    const val DUCKED_VOLUME = 0.3f
}

/**
 * M1K3's hold on the phone's audio across a run of sentences. Each sentence is
 * played on its own, so asking and handing back per sentence would make music
 * swell up in every gap. The first sentence asks; the audio is handed back
 * [RELEASE_DELAY_MS] after the last one ends. Immutable; time is passed in.
 */
data class FocusLease(
    val held: Boolean = false,
    val inFlight: Int = 0,
    val releaseAtMs: Long? = null,
) {
    /** A sentence starts. The Boolean is whether to ask Android for the audio now. */
    fun started(): Pair<FocusLease, Boolean> = copy(held = true, inFlight = inFlight + 1, releaseAtMs = null) to !held

    /** A sentence ends at [nowMs]. The last one in flight sets the time to hand the audio back. */
    fun ended(nowMs: Long): FocusLease {
        if (inFlight == 0) return this
        val left = inFlight - 1
        return copy(inFlight = left, releaseAtMs = if (left == 0 && held) nowMs + RELEASE_DELAY_MS else null)
    }

    /** At [nowMs]: the Boolean is whether to hand the audio back now. */
    fun tick(nowMs: Long): Pair<FocusLease, Boolean> {
        val due = held && inFlight == 0 && releaseAtMs != null && nowMs >= releaseAtMs
        return if (due) copy(held = false, releaseAtMs = null) to true else this to false
    }

    /** Android took the audio away: nothing is held, and the next sentence asks again. */
    fun lost(): FocusLease = copy(held = false, releaseAtMs = null)

    companion object {
        /** How long after the last sentence the audio is handed back: longer than a gap between two sentences. */
        const val RELEASE_DELAY_MS = 750L
    }
}
