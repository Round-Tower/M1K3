package app.m1k3.ai.assistant.stt

import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.test.core.app.ApplicationProvider
import app.m1k3.ai.assistant.utils.LogTap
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
 * Review: Kev + claude-opus-5.5, 2026-12-17 — every listen asks to stay on the phone, and the log says which
 * recogniser listened and why.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AndroidSttEngineTest {
    private class FakeRecognizer : Recognizer {
        val listeners = mutableListOf<RecognitionListener>()
        var starts = 0
        var cancels = 0
        var destroyed = false
        var lastIntent: Intent? = null

        val listener get() = listeners.last()

        override fun setListener(listener: RecognitionListener) {
            listeners += listener
        }

        override fun start(intent: Intent) {
            starts++
            lastIntent = intent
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

    /** For each recogniser built, whether the one asked for works on the phone alone. */
    private val askedOnDevice = mutableListOf<Boolean>()

    private var clock = 1_000_000L

    private fun engine(
        /** Whether the phone says it has a recogniser that works on the phone alone. */
        onDevice: Boolean = false,
        /** Whether building that recogniser throws, as it does on a phone that has none after all. */
        onDeviceThrows: Boolean = false,
        /** Whether listens ask to stay offline. Off for the tests that are not about it: their fakes never say "ready". */
        offline: Boolean = false,
    ) = AndroidSttEngine(
        context = ApplicationProvider.getApplicationContext(),
        newRecognizer = { here ->
            askedOnDevice += here
            if (here && onDeviceThrows) throw UnsupportedOperationException("no on-device recognition service")
            FakeRecognizer().also { made += it }
        },
        now = { clock },
        onDeviceAvailable = { onDevice },
        preferOffline = offline,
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

    // ---- Speech stays on the phone where the phone can do that (2026-12-09). Until now the
    // engine took whichever recogniser the phone had as its default, which may use the network.

    @Test
    fun `a phone with a recogniser of its own is asked for that one`() {
        engine(onDevice = true).startListening()
        assertEquals(listOf(true), askedOnDevice)
    }

    // Kev's Pixel, 2026-12-17: `onDevice=false`, and nothing asked the phone's default recogniser to keep
    // the sound on the phone, or said why the phone's own was not used.
    @Test
    fun `every listen asks to stay on the phone`() {
        engine(onDevice = false, offline = true).startListening()
        assertTrue(made.single().lastIntent!!.getBooleanExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false))
    }

    @Test
    fun `a default recogniser that cannot listen offline is asked again without, once`() {
        val stt = engine(onDevice = false, offline = true)
        stt.startListening()

        made.single().listener.onError(SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED)

        assertEquals(2, made.single().starts)
        assertEquals(false, made.single().lastIntent!!.getBooleanExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true))
        assertIs<SttState.Listening>(stt.state.value)
        made.single().listener.onError(SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED)
        assertIs<SttState.Error>(stt.state.value)
    }

    // Code review, 2026-12-17: a default recogniser with no offline pack might answer "no speech" (7) every time,
    // and voice mode would listen to silence for good. Never once ready offline, hearing nothing drops it.
    @Test
    fun `a default recogniser that never got ready offline and hears nothing is asked again without`() {
        val stt = engine(onDevice = false, offline = true)
        stt.startListening()

        made.single().listener.onError(SpeechRecognizer.ERROR_NO_MATCH)

        assertEquals(false, made.single().lastIntent!!.getBooleanExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true))
        assertIs<SttState.Listening>(stt.state.value)
    }

    // Kev, 2026-12-17: "M1K3 should warn on network voice".
    @Test
    fun `the engine says when speech may use the network`() {
        val stt = engine(onDevice = false, offline = true)
        stt.startListening()
        assertEquals(false, stt.mayUseNetwork.value, "asked to stay offline")

        made.single().listener.onError(SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED)

        assertEquals(true, stt.mayUseNetwork.value, "asked again without")
    }

    @Test
    fun `the phone's own recogniser never uses the network`() {
        val stt = engine(onDevice = true, offline = false)
        stt.startListening()
        assertEquals(false, stt.mayUseNetwork.value)
    }

    @Test
    fun `a busy service before ready keeps the offline ask`() {
        val stt = engine(onDevice = false, offline = true)
        stt.startListening()

        made.last().listener.onError(SpeechRecognizer.ERROR_RECOGNIZER_BUSY)

        assertEquals(true, made.last().lastIntent!!.getBooleanExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false))
    }

    @Test
    fun `one that has heard words offline keeps listening offline when it hears nothing`() {
        val stt = engine(onDevice = false, offline = true)
        stt.startListening()
        made.single().listener.onReadyForSpeech(Bundle())
        made.single().listener.onResults(bundle("hello"))
        stt.startListening()

        made.single().listener.onError(SpeechRecognizer.ERROR_NO_MATCH)
        stt.startListening()

        assertEquals(true, made.single().lastIntent!!.getBooleanExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false))
    }

    // Final review of #995: a recogniser with no offline pack may open the microphone ("ready") and hear nothing,
    // for good. Ready is not heard: only words are.
    @Test
    fun `one that got ready offline but never heard a word is asked again without`() {
        val stt = engine(onDevice = false, offline = true)
        stt.startListening()
        made.single().listener.onReadyForSpeech(Bundle())

        made.single().listener.onError(SpeechRecognizer.ERROR_NO_MATCH)

        assertEquals(false, made.single().lastIntent!!.getBooleanExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true))
    }

    @Test
    fun `an empty result from one that never heard a word offline is asked again without`() {
        val stt = engine(onDevice = false, offline = true)
        stt.startListening()
        made.single().listener.onReadyForSpeech(Bundle())

        made.single().listener.onResults(bundle(""))

        assertEquals(false, made.single().lastIntent!!.getBooleanExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true))
        assertIs<SttState.Listening>(stt.state.value)
    }

    @Test
    fun `a service that keeps dropping before it ever heard a word offline is asked without once its retry is spent`() {
        val stt = engine(onDevice = false, offline = true)
        stt.startListening()

        made.last().listener.onError(SpeechRecognizer.ERROR_SERVER_DISCONNECTED)
        made.last().listener.onError(SpeechRecognizer.ERROR_SERVER_DISCONNECTED)

        assertEquals(false, made.last().lastIntent!!.getBooleanExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true))
        assertIs<SttState.Listening>(stt.state.value)
    }

    @Test
    fun `a phone that moves from its own recogniser to the default never says it had none`() {
        val said = mutableListOf<String>()
        val before = LogTap.sink
        LogTap.sink = { _, tag, message, _ -> if (tag == "AndroidSttEngine") said += message }
        try {
            engine(onDevice = true).startListening()
            made.last().listener.onError(SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE)
        } finally {
            LogTap.sink = before
        }
        assertTrue(said.none { "no recogniser of its own" in it }, "$said")
    }

    @Test
    fun `the log says when the phone has no recogniser of its own`() {
        val said = mutableListOf<String>()
        val before = LogTap.sink
        LogTap.sink = { _, tag, message, _ -> if (tag == "AndroidSttEngine") said += message }
        try {
            engine(onDevice = false, offline = true).startListening()
        } finally {
            LogTap.sink = before
        }
        assertTrue(said.any { "default" in it && "no recogniser of its own" in it }, "$said")
    }

    @Test
    fun `a phone without one gets its default recogniser, as before`() {
        engine(onDevice = false).startListening()
        assertEquals(listOf(false), askedOnDevice)
    }

    @Test
    fun `when the phone's own recogniser lacks the language, the listen goes on with the default`() {
        val stt = engine(onDevice = true)
        stt.startListening()

        made.last().listener.onError(SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE)

        assertEquals(listOf(true, false), askedOnDevice)
        assertTrue(made.first().destroyed)
        assertEquals(1, made.last().starts)
        assertIs<SttState.Listening>(stt.state.value)
    }

    @Test
    fun `having fallen back, later listens do not try the phone's own recogniser again`() {
        val stt = engine(onDevice = true)
        stt.startListening()
        made.last().listener.onError(SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED)
        made.last().listener.onResults(bundle("hello"))

        stt.startListening()

        assertEquals(listOf(true, false), askedOnDevice)
        assertEquals(2, made.last().starts)
    }

    @Test
    fun `a language the default recogniser lacks too is said, not retried for ever`() {
        val stt = engine(onDevice = true, offline = true)
        stt.startListening()
        made.last().listener.onError(SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE)

        made.last().listener.onError(SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE)
        // The default is asked once more without staying offline (2026-12-17); lacking it then too, it is said.
        made.last().listener.onError(SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE)

        assertEquals(2, made.size)
        assertIs<SttState.Error>(stt.state.value)
    }

    @Test
    fun `a phone that says it has one and then cannot build it gets the default`() {
        val stt = engine(onDevice = true, onDeviceThrows = true)
        stt.startListening()

        assertEquals(listOf(true, false), askedOnDevice)
        assertIs<SttState.Listening>(stt.state.value)

        // And it is not asked again on the next listen.
        made.last().listener.onResults(bundle("hello"))
        stt.startListening()
        assertEquals(listOf(true, false), askedOnDevice)
    }

    // From the pre-push review: a phone whose own recogniser is broken in some way other than a
    // missing language must not lose voice input, when its default recogniser worked before.

    @Test
    fun `a recogniser of the phone's own that never once worked gives way after its one retry`() {
        val stt = engine(onDevice = true)
        stt.startListening()

        made.last().listener.onError(SpeechRecognizer.ERROR_SERVER_DISCONNECTED)
        assertEquals(listOf(true, true), askedOnDevice)
        made.last().listener.onError(SpeechRecognizer.ERROR_SERVER_DISCONNECTED)

        assertEquals(listOf(true, true, false), askedOnDevice)
        assertIs<SttState.Listening>(stt.state.value)
        assertEquals(1, made.last().starts)
    }

    @Test
    fun `one that has worked keeps its place when it later drops, and the drop is shown as before`() {
        val stt = engine(onDevice = true)
        stt.startListening()
        made.last().listener.onReadyForSpeech(null)
        made.last().listener.onResults(bundle("hello"))

        stt.startListening()
        made.last().listener.onError(SpeechRecognizer.ERROR_SERVER_DISCONNECTED)
        made.last().listener.onError(SpeechRecognizer.ERROR_SERVER_DISCONNECTED)

        assertEquals(listOf(true, true), askedOnDevice)
        assertIs<SttState.Error>(stt.state.value)
    }

    @Test
    fun `a missing microphone permission does not move the phone off its own recogniser`() {
        val stt = engine(onDevice = true)
        stt.startListening()

        made.last().listener.onError(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)

        assertIs<SttState.Error>(stt.state.value)
        stt.startListening()
        assertEquals(listOf(true), askedOnDevice)
    }

    @Test
    fun `words heard before a drop are kept, not thrown away by a move to the default`() {
        val stt = engine(onDevice = true)
        stt.startListening()
        made.last().listener.onPartialResults(bundle("turn the lights"))

        made.last().listener.onError(SpeechRecognizer.ERROR_SERVER_DISCONNECTED)

        assertEquals(SttState.Result("turn the lights"), stt.state.value)
        assertEquals(listOf(true), askedOnDevice)
    }
}
