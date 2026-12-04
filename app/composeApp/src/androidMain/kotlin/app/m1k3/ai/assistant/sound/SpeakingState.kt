package app.m1k3.ai.assistant.sound

import app.m1k3.ai.assistant.voice.Speaker
import java.util.concurrent.atomic.AtomicInteger

/**
 * Whether M1K3 is speaking right now, read by [EarconPlayer] so that a sound
 * never plays over its voice. Every spoken sentence in the app goes through one
 * [Speaker]; [tracking] wraps it and counts the utterances in flight.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.8. Prior: none (new file).
 */
class SpeakingState {
    private val inFlight = AtomicInteger(0)

    val isSpeaking: Boolean get() = inFlight.get() > 0

    fun tracking(inner: Speaker): Speaker =
        object : Speaker {
            override suspend fun speak(text: String) {
                inFlight.incrementAndGet()
                try {
                    inner.speak(text)
                } finally {
                    inFlight.decrementAndGet()
                }
            }

            override suspend fun stop() = inner.stop()
        }
}
