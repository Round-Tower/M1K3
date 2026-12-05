package app.m1k3.ai.assistant.sound

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import app.m1k3.ai.domain.sound.Earcon
import app.m1k3.ai.domain.sound.EarconCues
import app.m1k3.ai.domain.sound.EarconSynth
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

private val logger = Logger.withTag("EarconPlayer")

/**
 * Plays M1K3's short sounds. Each one is drawn by [EarconSynth] the first time
 * it is asked for (no audio files in the APK) and kept. Whether a sound plays
 * at all is [EarconCues.shouldPlay]: the "Sound effects" setting, and never
 * over M1K3's voice.
 *
 * They play as assistant audio, at the media volume, where the voice plays: a
 * phone on vibrate still hears them, and turning the voice down turns them down.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.6. The gate and the
 * cache are unit-tested through [sink]; the AudioTrack behind it has not been
 * heard on a phone yet. Prior: none (new file).
 */
class EarconPlayer(
    private val enabled: () -> Boolean,
    private val isSpeaking: () -> Boolean,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob()),
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val sink: suspend (ShortArray) -> Unit = ::playOnAudioTrack,
) {
    private val drawn = ConcurrentHashMap<Earcon, ShortArray>()

    fun play(earcon: Earcon) {
        if (!EarconCues.shouldPlay(enabled(), isSpeaking())) return
        scope.launch(dispatcher) {
            // A cancelled play is a stop, not a failure (review pass, Kev + claude-opus-5.5, 2026-12-05).
            try {
                val pcm = drawn.getOrPut(earcon) { EarconSynth.pcm16(earcon) }
                if (pcm.isNotEmpty()) sink(pcm)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.w(e) { "$earcon did not play" }
            }
        }
    }
}

private suspend fun playOnAudioTrack(pcm: ShortArray) {
    val rate = EarconSynth.SAMPLE_RATE.toInt()
    val track =
        AudioTrack
            .Builder()
            .setAudioAttributes(
                AudioAttributes
                    .Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            ).setAudioFormat(
                AudioFormat
                    .Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(rate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            ).setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(pcm.size * 2)
            .build()
    try {
        track.write(pcm, 0, pcm.size)
        track.setVolume(EarconCues.VOLUME)
        track.play()
        // A static track has no "finished" callback worth the code: wait out its length.
        delay(pcm.size * 1000L / rate + TAIL_MS)
    } finally {
        runCatching { track.release() }
    }
}

/** Past the last sample, so the output's own buffer has drained before the track is released. */
private const val TAIL_MS = 150L
