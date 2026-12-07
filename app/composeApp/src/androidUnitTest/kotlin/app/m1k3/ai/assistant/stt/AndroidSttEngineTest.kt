package app.m1k3.ai.assistant.stt

import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.SpeechRecognizer
import androidx.test.core.app.ApplicationProvider
import app.m1k3.ai.domain.stt.SttState
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Signed: Kev + claude-opus-5.5, 2026-12-05
 * Prior: none (new file)
 * Context: error 11 a few seconds into every listen on Kev's Pixel. The engine rebuilt the
 * recogniser on each restart, and the old one's dying callbacks reached the new session.
 * Confidence: 0.8: the fake mirrors the callbacks' shape, not the real service's timing.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AndroidSttEngineTest {
    private class FakeRecognizer : Recognizer {
        val listeners = mutableListOf<RecognitionListener>()
        var starts = 0
        var cancels = 0
        var destroyed = false

        val listener get() = listeners.last()

        override fun setListener(listener: RecognitionListener) {
            listeners += listener
        }

        override fun start(intent: Intent) {
            starts++
        }

        override fun stop() {}

        override fun cancel() {
            cancels++
        }

        override fun destroy() {
            destroyed = true
        }
    }

    private val made = mutableListOf<FakeRecognizer>()

    private var clock = 1_000_000L

    private fun engine() =
        AndroidSttEngine(
            context = ApplicationProvider.getApplicationContext(),
            newRecognizer = { FakeRecognizer().also { made += it } },
            now = { clock },
        )

    private fun bundle(text: String) = Bundle().apply { putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION, arrayListOf(text)) }

    @Test
    fun `listening again reuses the one recogniser`() {
        val stt = engine()
        stt.startListening()
        made.last().listener.onResults(bundle("hello"))
        stt.startListening()

        assertEquals(1, made.size)
        assertEquals(2, made.single().starts)
    }

    @Test
    fun `a callback from a finished listen cannot end the new one`() {
        val stt = engine()
        stt.startListening()
        val old = made.last().listener
        old.onResults(bundle("hello"))
        stt.startListening()

        old.onError(SpeechRecognizer.ERROR_SERVER_DISCONNECTED)

        assertIs<SttState.Listening>(stt.state.value)
    }

    @Test
    fun `a dropped service is rebuilt and the listen goes on quietly`() {
        val stt = engine()
        stt.startListening()

        made.last().listener.onError(SpeechRecognizer.ERROR_SERVER_DISCONNECTED)

        assertEquals(2, made.size)
        assertTrue(made.first().destroyed)
        assertEquals(1, made.last().starts)
        assertIs<SttState.Listening>(stt.state.value)
    }

    @Test
    fun `a second drop in the same listen is shown`() {
        val stt = engine()
        stt.startListening()
        made.last().listener.onError(SpeechRecognizer.ERROR_SERVER_DISCONNECTED)
        made.last().listener.onError(SpeechRecognizer.ERROR_SERVER_DISCONNECTED)

        val state = stt.state.value
        assertIs<SttState.Error>(state)
        assertEquals("The speech service dropped out", state.message)
    }

    @Test
    fun `a drop after words were heard keeps the words`() {
        val stt = engine()
        stt.startListening()
        made.last().listener.onPartialResults(bundle("what is the"))

        made.last().listener.onError(SpeechRecognizer.ERROR_SERVER_DISCONNECTED)

        assertEquals(SttState.Result("what is the"), stt.state.value)
    }

    @Test
    fun `hearing nothing is a quiet end, not a failure`() {
        val stt = engine()
        stt.startListening()

        made.last().listener.onError(SpeechRecognizer.ERROR_NO_MATCH)

        val state = stt.state.value
        assertIs<SttState.Error>(state)
        assertTrue(state.benign)
    }

    @Test
    fun `a cancelled listen's late final cannot reach the next one`() {
        val stt = engine()
        stt.startListening()
        val old = made.last().listener
        old.onPartialResults(bundle("what time is it"))
        stt.cancel()
        stt.startListening()

        old.onResults(bundle("what time is it"))

        assertEquals(2, made.single().starts)
        assertIs<SttState.Listening>(stt.state.value)
    }

        @Test
    fun `a missing permission is not retried`() {
        val stt = engine()
        stt.startListening()

        made.last().listener.onError(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)

        assertEquals(1, made.size)
        assertEquals(SttState.Error("Microphone permission required"), stt.state.value)
    }

    // #945's follow-up: the cancel's ERROR_CLIENT reaches the NEW listener (the platform calls
    // whichever listener is set), so it must not end or rebuild the new listen.
    @Test
    fun `a cancel's client error echoing into the next listen is dropped`() {
        val stt = engine()
        stt.startListening()
        stt.cancel()
        stt.startListening()

        made.last().listener.onError(SpeechRecognizer.ERROR_CLIENT)

        assertEquals(1, made.size, "not rebuilt")
        assertIs<SttState.Listening>(stt.state.value)
    }

    @Test
    fun `a client error once the listen is ready is real`() {
        val stt = engine()
        stt.startListening()
        stt.cancel()
        stt.startListening()
        made.last().listener.onReadyForSpeech(null)

        made.last().listener.onError(SpeechRecognizer.ERROR_CLIENT)

        assertEquals(2, made.size, "rebuilt once, as any dropped service is")
    }

    // Pre-push review: the voice loop cancels at the start of a turn and listens again seconds
    // later. A real ERROR_CLIENT then must not be taken for the old cancel's echo, or the listen hangs.
    @Test
    fun `a client error long after a cancel is real`() {
        val stt = engine()
        stt.startListening()
        stt.cancel()
        clock += 6_000
        stt.startListening()

        made.last().listener.onError(SpeechRecognizer.ERROR_CLIENT)

        assertEquals(2, made.size, "rebuilt, not dropped")
    }

    // Review: Kev + claude-fable-5.2, 2026-12-07 — the level rests when a listen is over. It
    // rested only at the end of speech, so voice mode's bars stood at the last reading after an
    // error, a cancel or a result.
    private fun AndroidSttEngine.heardLoud(): AndroidSttEngine {
        startListening()
        made.last().listener.onRmsChanged(10f)
        assertTrue(level.value > 0f, "a loud reading should lift the level")
        return this
    }

    @Test
    fun `the level rests after an error`() {
        val stt = engine().heardLoud()
        made.last().listener.onReadyForSpeech(null)
        made.last().listener.onError(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)
        assertEquals(0f, stt.level.value)
    }

    @Test
    fun `the level rests after a cancel`() {
        val stt = engine().heardLoud()
        stt.cancel()
        assertEquals(0f, stt.level.value)
    }

    @Test
    fun `the level rests after a result, and a new listen starts from rest`() {
        val stt = engine().heardLoud()
        made.last().listener.onResults(bundle("hello"))
        assertEquals(0f, stt.level.value)

        stt.heardLoud()
        made.last().listener.onResults(bundle("again"))
        stt.startListening()
        assertEquals(0f, stt.level.value)
    }
}
