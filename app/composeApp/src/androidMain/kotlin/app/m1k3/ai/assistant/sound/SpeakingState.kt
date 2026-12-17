package app.m1k3.ai.assistant.sound

import app.m1k3.ai.assistant.voice.Speaker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicInteger

/**
 * Whether M1K3 is speaking right now, read by [EarconPlayer] so that a sound
 * never plays over its voice. Every spoken sentence in the app goes through one
 * [Speaker]; [tracking] wraps it and counts the utterances in flight.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.8. Prior: none (new file).
 *
 * Review: Kev + claude-opus-5.5, 2026-12-05 — [speaking] as a flow too, which the
 * phone's card (VoiceHudService) follows: a card while a reply is read aloud.
 *
 * Review: Kev + claude-opus-5.5, 2026-12-17 — [audible]: sound actually playing, which the face's mouth follows.
 * [isSpeaking] starts when an utterance is asked for, seconds before M1K3's voice has made its first sound, and the
 * face talked through that silence (Kev: "the speaking animation seems to click in too early"). Confidence: 0.8.
 */
class SpeakingState {
    private val inFlight = AtomicInteger(0)

    val isSpeaking: Boolean get() = inFlight.get() > 0

    private val lock = Any()
    private val _speaking = MutableStateFlow(false)

    /** [isSpeaking], as it changes. */
    val speaking: StateFlow<Boolean> = _speaking.asStateFlow()

    private val playing = AtomicInteger(0)
    private val _audible = MutableStateFlow(false)

    /** Whether M1K3's voice is making a sound right now: a voice still being made is not. */
    val audible: StateFlow<Boolean> = _audible.asStateFlow()

    /** Runs [play], a sound of M1K3's voice, as [audible]. */
    suspend fun <T> sounding(play: suspend () -> T): T {
        synchronized(lock) { _audible.value = playing.incrementAndGet() > 0 }
        try {
            return play()
        } finally {
            synchronized(lock) { _audible.value = playing.decrementAndGet() > 0 }
        }
    }

    /** The phone's own voice, which starts at once: [audible] for the length of each thing it says. */
    fun soundingSpeaker(inner: Speaker): Speaker =
        object : Speaker {
            override suspend fun speak(text: String) = sounding { inner.speak(text) }

            override suspend fun stop() = inner.stop()
        }

    fun tracking(inner: Speaker): Speaker =
        object : Speaker {
            override suspend fun speak(text: String) {
                // Count and flow change together: apart, a late "false" could land over a newer "true".
                synchronized(lock) { _speaking.value = inFlight.incrementAndGet() > 0 }
                try {
                    inner.speak(text)
                } finally {
                    synchronized(lock) { _speaking.value = inFlight.decrementAndGet() > 0 }
                }
            }

            override suspend fun stop() = inner.stop()
        }
}
