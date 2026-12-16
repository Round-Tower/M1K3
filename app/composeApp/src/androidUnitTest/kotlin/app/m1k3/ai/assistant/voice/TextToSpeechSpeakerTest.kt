package app.m1k3.ai.assistant.voice

import android.app.Application
import android.speech.tts.TextToSpeech
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowTextToSpeech

/**
 * Android's system TextToSpeech as [Speaker] — voice mode's DEFAULT, so it
 * works even when Kokoro's ONNX synth doesn't (see [KokoroOrPlatformSpeaker]).
 *
 * Speaks through Robolectric's [ShadowTextToSpeech] directly — the shadow
 * queues its own completion callback on the main Looper's Handler, but this
 * driver only cares that whatever [android.speech.tts.UtteranceProgressListener]
 * gets registered eventually resumes [speak]; firing it directly keeps the
 * test deterministic without idling the Looper.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TextToSpeechSpeakerTest {
    private fun shadow(): ShadowTextToSpeech = shadowOf(ShadowTextToSpeech.getLastTextToSpeechInstance())

    private fun newSpeaker() = TextToSpeechSpeaker(ApplicationProvider.getApplicationContext<Application>())

    /** A speaker whose engine has connected, as it has a moment after it is made on a phone. */
    private fun boundSpeaker(): TextToSpeechSpeaker = newSpeaker().also { shadow().onInitListener.onInit(TextToSpeech.SUCCESS) }

    @Test
    fun `speak hands text to the platform engine`() =
        runTest {
            val speaker = boundSpeaker()

            val job = launch { speaker.speak("half nine") }
            runCurrent()

            assertEquals("half nine", shadow().lastSpokenText)
            assertFalse(job.isCompleted) // still awaiting the utterance's completion

            shadow().utteranceProgressListener?.onDone("m1k3-voice-1")
            runCurrent()

            assertTrue(job.isCompleted)
        }

    @Test
    fun `speak does not call the engine for blank text`() =
        runTest {
            val speaker = boundSpeaker()

            speaker.speak("   ")

            assertNotNull(shadow()) // engine exists...
            assertEquals(null, shadow().lastSpokenText) // ...but was never asked to speak
        }

    @Test
    fun `stop calls through to the platform engine`() =
        runTest {
            val speaker = boundSpeaker()
            val job = launch { speaker.speak("keep talking") }
            runCurrent()
            assertFalse(shadow().isStopped)

            speaker.stop()

            assertTrue(shadow().isStopped)

            shadow().utteranceProgressListener?.onDone("m1k3-voice-1")
            runCurrent()
            assertTrue(job.isCompleted)
        }

    @Test
    fun `an onError completion also resumes the caller instead of hanging forever`() =
        runTest {
            val speaker = boundSpeaker()
            val job = launch { speaker.speak("trouble ahead") }
            runCurrent()

            @Suppress("DEPRECATION")
            shadow().utteranceProgressListener?.onError("m1k3-voice-1")
            runCurrent()

            assertTrue(job.isCompleted)
        }

    @Test
    fun `a second speak releases the first and is not ended by news of it`() =
        runTest {
            // Found by a code review, 2026-12-04: the flushed utterance is reported with onStop,
            // which was not handled, so the first call never returned. Each utterance has its own id
            // (the first from a speaker is m1k3-voice-1, the next m1k3-voice-2).
            val speaker = boundSpeaker()
            val first = launch { speaker.speak("answer one") }
            runCurrent()

            val second = launch { speaker.speak("answer two") }
            runCurrent()

            assertTrue(first.isCompleted)
            assertFalse(second.isCompleted)

            shadow().utteranceProgressListener?.onStop("m1k3-voice-1", true)
            runCurrent()
            assertFalse(second.isCompleted)

            shadow().utteranceProgressListener?.onDone("m1k3-voice-2")
            runCurrent()
            assertTrue(second.isCompleted)
        }

    // Voice mode's welcome is the first thing said, the moment the engine is made. On the emulator it was
    // dropped: "speak failed: not bound to TTS engine" (2026-12-16).
    @Test
    fun `words said before the engine has connected are said when it has`() =
        runTest {
            val speaker = newSpeaker()

            val job = launch { speaker.speak("Morning, Kev. I'm listening.") }
            runCurrent()
            assertEquals(null, shadow().lastSpokenText) // not thrown at an engine that is not there yet

            shadow().onInitListener.onInit(TextToSpeech.SUCCESS)
            runCurrent()

            assertEquals("Morning, Kev. I'm listening.", shadow().lastSpokenText)
            shadow().utteranceProgressListener?.onDone("m1k3-voice-1")
            runCurrent()
            assertTrue(job.isCompleted)
        }

    @Test
    fun `words stopped while the engine was still connecting are not said when it has`() =
        runTest {
            // A welcome cut short by a tap in the engine's first moment: the stop must not be forgotten.
            val speaker = newSpeaker()
            val job = launch { speaker.speak("Morning, Kev. I'm listening.") }
            runCurrent()

            speaker.stop()
            shadow().onInitListener.onInit(TextToSpeech.SUCCESS)
            runCurrent()

            assertEquals(null, shadow().lastSpokenText)
            assertTrue(job.isCompleted)

            // The next words are said as usual.
            val next = launch { speaker.speak("half nine") }
            runCurrent()
            assertEquals("half nine", shadow().lastSpokenText)
            shadow().utteranceProgressListener?.onDone("m1k3-voice-1")
            runCurrent()
            assertTrue(next.isCompleted)
        }

    @Test
    fun `an engine that fails to start says nothing and does not hang the caller`() =
        runTest {
            val speaker = newSpeaker()
            val job = launch { speaker.speak("Go ahead.") }
            runCurrent()

            shadow().onInitListener.onInit(TextToSpeech.ERROR)
            runCurrent()

            assertTrue(job.isCompleted)
            assertEquals(null, shadow().lastSpokenText)
        }

    @Test
    fun `an engine that never connects is not waited on for ever`() =
        runTest {
            val speaker = newSpeaker()
            val job = launch { speaker.speak("Go ahead.") }
            runCurrent()
            assertFalse(job.isCompleted)

            testScheduler.advanceTimeBy(TextToSpeechSpeaker.CONNECT_WAIT_MS + 1)
            runCurrent()

            assertTrue(job.isCompleted)
            assertEquals(null, shadow().lastSpokenText)
        }
}
