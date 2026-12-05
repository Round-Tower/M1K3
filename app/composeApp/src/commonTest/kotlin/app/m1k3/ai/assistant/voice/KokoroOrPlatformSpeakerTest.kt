package app.m1k3.ai.assistant.voice

import app.m1k3.ai.domain.tts.AudioSample
import app.m1k3.ai.domain.tts.TtsEngine
import app.m1k3.ai.domain.tts.TtsErrorCode
import app.m1k3.ai.domain.tts.TtsResult
import app.m1k3.ai.domain.tts.Voice
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import kotlin.test.assertFalse
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Kokoro when it works, Android's platform TTS when it doesn't — voice mode
 * must work regardless of Kokoro's ONNX health (the "/encoder/bert/Expand
 * invalid shape" failure logged 2026-04). ANY Kokoro failure — a thrown
 * exception, a load failure, or a [TtsResult.Error] — falls through to the
 * platform [Speaker] rather than surfacing silence.
 */
class KokoroOrPlatformSpeakerTest {
    private class FakeTtsEngine(
        override var isLoaded: Boolean = true,
        private val loadResult: Result<Unit> = Result.success(Unit),
        private val synthesizeResult: (String) -> TtsResult = {
            TtsResult.Success(AudioSample(samples = floatArrayOf(0f, 0f)))
        },
        private val throwOnSynthesize: Throwable? = null,
        /** How many pieces a streamed answer comes in. */
        private val pieces: Int = 1,
        /** Fail the stream after this many pieces have been handed over. */
        private val failAfterPieces: Int? = null,
    ) : TtsEngine {
        override val sampleRate: Int = 24000
        var loadCalled = 0
        var synthesizeCalled = 0

        override suspend fun loadModel(): Result<Unit> {
            loadCalled++
            if (loadResult.isSuccess) isLoaded = true
            return loadResult
        }

        override suspend fun synthesize(
            text: String,
            voice: Voice,
            speed: Float,
        ): TtsResult {
            synthesizeCalled++
            throwOnSynthesize?.let { throw it }
            return synthesizeResult(text)
        }

        override suspend fun synthesizeStreaming(
            text: String,
            voice: Voice,
            speed: Float,
            onChunk: (AudioSample) -> Unit,
        ): Result<Unit> {
            synthesizeCalled++
            throwOnSynthesize?.let { throw it }
            repeat(pieces) { index ->
                if (failAfterPieces == index) return Result.failure(RuntimeException("stopped at piece $index"))
                when (val result = synthesizeResult(text)) {
                    is TtsResult.Success -> onChunk(AudioSample(samples = floatArrayOf(index.toFloat(), 0f)))
                    is TtsResult.Error -> return Result.failure(RuntimeException(result.message))
                }
            }
            return Result.success(Unit)
        }

        override fun release() {}
    }

    private class FakeSpeaker : Speaker {
        val spoken = mutableListOf<String>()
        var stopCount = 0

        override suspend fun speak(text: String) {
            spoken += text
        }

        override suspend fun stop() {
            stopCount++
        }
    }

    @Test
    fun `plays kokoro audio and never touches the platform voice when synthesis succeeds`() =
        runTest {
            val kokoro = FakeTtsEngine()
            val platform = FakeSpeaker()
            val played = mutableListOf<AudioSample>()
            val speaker =
                KokoroOrPlatformSpeaker(
                    kokoro = kokoro,
                    platform = platform,
                    playAudio = { played += it },
                    stopAudio = {},
                )

            speaker.speak("Half nine.")

            assertEquals(1, played.size)
            assertTrue(platform.spoken.isEmpty())
        }

    @Test
    fun `loads kokoro first when it is not yet loaded`() =
        runTest {
            val kokoro = FakeTtsEngine(isLoaded = false)
            val speaker =
                KokoroOrPlatformSpeaker(
                    kokoro = kokoro,
                    platform = FakeSpeaker(),
                    playAudio = {},
                    stopAudio = {},
                )

            speaker.speak("hello")

            assertEquals(1, kokoro.loadCalled)
            assertEquals(1, kokoro.synthesizeCalled)
        }

    @Test
    fun `falls back to the platform voice when kokoro returns an error result`() =
        runTest {
            val kokoro =
                FakeTtsEngine(
                    synthesizeResult = { TtsResult.Error(TtsErrorCode.SYNTHESIS_FAILED, "bad shape") },
                )
            val platform = FakeSpeaker()
            val played = mutableListOf<AudioSample>()
            val speaker =
                KokoroOrPlatformSpeaker(
                    kokoro = kokoro,
                    platform = platform,
                    playAudio = { played += it },
                    stopAudio = {},
                )

            speaker.speak("hello there")

            assertTrue(played.isEmpty())
            assertEquals(listOf("hello there"), platform.spoken)
        }

    @Test
    fun `falls back to the platform voice when kokoro throws`() =
        runTest {
            val kokoro = FakeTtsEngine(throwOnSynthesize = RuntimeException("onnx blew up"))
            val platform = FakeSpeaker()
            val speaker =
                KokoroOrPlatformSpeaker(
                    kokoro = kokoro,
                    platform = platform,
                    playAudio = {},
                    stopAudio = {},
                )

            speaker.speak("hello there")

            assertEquals(listOf("hello there"), platform.spoken)
        }

    @Test
    fun `falls back to the platform voice when loading kokoro fails`() =
        runTest {
            val kokoro = FakeTtsEngine(isLoaded = false, loadResult = Result.failure(RuntimeException("no model file")))
            val platform = FakeSpeaker()
            val speaker =
                KokoroOrPlatformSpeaker(
                    kokoro = kokoro,
                    platform = platform,
                    playAudio = {},
                    stopAudio = {},
                )

            speaker.speak("hello there")

            assertEquals(0, kokoro.synthesizeCalled) // never got as far as synthesis
            assertEquals(listOf("hello there"), platform.spoken)
        }

    @Test
    fun `blank text speaks nothing on either voice`() =
        runTest {
            val kokoro = FakeTtsEngine()
            val platform = FakeSpeaker()
            val speaker =
                KokoroOrPlatformSpeaker(kokoro = kokoro, platform = platform, playAudio = {}, stopAudio = {})

            speaker.speak("   ")

            assertEquals(0, kokoro.synthesizeCalled)
            assertTrue(platform.spoken.isEmpty())
        }

    @Test
    fun `stop tears down both the kokoro audio path and the platform voice`() =
        runTest {
            val platform = FakeSpeaker()
            var stopAudioCalled = 0
            val speaker =
                KokoroOrPlatformSpeaker(
                    kokoro = FakeTtsEngine(),
                    platform = platform,
                    playAudio = {},
                    stopAudio = { stopAudioCalled++ },
                )

            speaker.stop()

            assertEquals(1, stopAudioCalled)
            assertEquals(1, platform.stopCount)
        }

    @Test
    fun `a long answer is played piece by piece in order`() =
        runTest {
            val platform = FakeSpeaker()
            val played = mutableListOf<AudioSample>()
            val speaker =
                KokoroOrPlatformSpeaker(
                    kokoro = FakeTtsEngine(pieces = 3),
                    platform = platform,
                    playAudio = { played += it },
                    stopAudio = {},
                )

            speaker.speak("One. Two. Three.")

            assertEquals(listOf(0f, 1f, 2f), played.map { it.samples.first() })
            assertTrue(platform.spoken.isEmpty())
        }

    @Test
    fun `a voice that stops part way is not started again from the top by the phone's voice`() =
        runTest {
            val platform = FakeSpeaker()
            val played = mutableListOf<AudioSample>()
            val speaker =
                KokoroOrPlatformSpeaker(
                    kokoro = FakeTtsEngine(pieces = 3, failAfterPieces = 1),
                    platform = platform,
                    playAudio = { played += it },
                    stopAudio = {},
                )

            speaker.speak("One. Two. Three.")

            assertEquals(1, played.size)
            assertTrue(platform.spoken.isEmpty(), "the first piece was heard: saying it all again would repeat it")
        }

    @Test
    fun `text Kokoro has no sound for is spoken by the phone's voice`() =
        runTest {
            val platform = FakeSpeaker()
            val speaker =
                KokoroOrPlatformSpeaker(
                    kokoro = FakeTtsEngine(pieces = 0),
                    platform = platform,
                    playAudio = {},
                    stopAudio = {},
                )

            speaker.speak("1F600")

            assertEquals(listOf("1F600"), platform.spoken)
        }

    @Test
    fun `speak does not return until kokoro playback has finished`() =
        runTest {
            // The loop dispatches SpeechFinished the moment speak() returns — if
            // playback is merely QUEUED, the mic reopens onto M1K3's own voice.
            val speaker =
                KokoroOrPlatformSpeaker(
                    kokoro = FakeTtsEngine(),
                    platform = FakeSpeaker(),
                    playAudio = { delay(2_000) },
                    stopAudio = {},
                )
            var returned = false
            launch {
                speaker.speak("A long answer.")
                returned = true
            }
            runCurrent()
            assertFalse(returned)
            advanceTimeBy(1_999)
            assertFalse(returned)
            advanceTimeBy(2)
            runCurrent()
            assertTrue(returned)
        }
}
