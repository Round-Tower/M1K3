package app.m1k3.ai.assistant.sound

import app.m1k3.ai.assistant.voice.Speaker
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class SpeakingStateTest {
    private class GatedSpeaker : Speaker {
        val release = CompletableDeferred<Unit>()
        var stopped = 0

        override suspend fun speak(text: String) {
            release.await()
            if (text == "boom") error("synth failed")
        }

        override suspend fun stop() {
            stopped += 1
        }
    }

    @Test
    fun `speaking is true for the length of an utterance and false after`() =
        runTest {
            val inner = GatedSpeaker()
            val state = SpeakingState()
            val speaker = state.tracking(inner)

            assertFalse(state.isSpeaking)
            val job = launch { speaker.speak("hello") }
            runCurrent()
            assertTrue(state.isSpeaking)

            inner.release.complete(Unit)
            job.join()
            assertFalse(state.isSpeaking)
        }

    @Test
    fun `a failed utterance still ends`() =
        runTest {
            val inner = GatedSpeaker().apply { release.complete(Unit) }
            val state = SpeakingState()

            assertFailsWith<IllegalStateException> { state.tracking(inner).speak("boom") }

            assertFalse(state.isSpeaking)
        }

    @Test
    fun `stop is passed through`() =
        runTest {
            val inner = GatedSpeaker()
            SpeakingState().tracking(inner).stop()
            assertTrue(inner.stopped == 1)
        }
}
