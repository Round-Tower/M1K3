package app.m1k3.ai.assistant.recorder

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import app.m1k3.ai.domain.ai.Loudness
import app.m1k3.ai.domain.ai.Wav
import app.m1k3.ai.domain.recorder.RecordingFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.RandomAccessFile

/**
 * The phone's microphone, for the recorder: 16 kHz, one channel, straight into the recording's
 * own file as it is heard, so a recording is on disk up to its last moment whatever happens to
 * the app. The file has an unfinished name until it stops ([RecordingFiles.unfinished]); the
 * shelf mends one that never got that far.
 *
 * It records only while [record] is running, which the recorder ends when its screen is left:
 * nothing here outlives the screen, and there is no service.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-09
 * Prior: none (new file). `LookMedia.listen` is the nearest relative: the same microphone
 * settings, but a fixed eight seconds held in memory and thrown away if stopped.
 * Context: Kev, 2026-12-09: "would love a recorder with a beautiful visualizer, transcription, and
 * everything pushed into memory".
 * Confidence: 0.5. The file it leaves is the shape the shelf's tests read. The microphone itself
 * has run on no phone and no emulator yet.
 */
class MicCapture(
    private val context: Context,
    private val shelf: FileRecordingShelf,
    private val now: () -> Long = System::currentTimeMillis,
) : Microphone {
    @Volatile
    private var stopAsked = false

    override fun stop() {
        stopAsked = true
    }

    @SuppressLint("MissingPermission") // checked on the first line; the screen asks for it before it calls
    override suspend fun record(onLevel: (level: Float, elapsedMs: Long) -> Unit): Take =
        withContext(Dispatchers.IO) {
            stopAsked = false
            if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return@withContext Take.Refused
            val rate = RecordingFiles.SAMPLE_RATE
            val smallest = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (smallest <= 0) return@withContext Take.Refused
            val microphone =
                runCatching { AudioRecord(MediaRecorder.AudioSource.MIC, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(smallest, rate)) }
                    .getOrNull()
            if (microphone == null || microphone.state != AudioRecord.STATE_INITIALIZED) {
                microphone?.release()
                return@withContext Take.Refused
            }
            val startedAt = now()
            val part = shelf.unfinished(startedAt)
            part.parentFile?.mkdirs()
            val cap = RecordingFiles.MAX_SECONDS.toLong() * rate
            var heard = 0L
            shelf.writing = startedAt
            try {
                RandomAccessFile(part, "rw").use { out ->
                    out.setLength(0)
                    out.write(Wav.header(0, rate))
                    // About sixteen readings a second: the picture's pace.
                    val samples = ShortArray(rate / READINGS_A_SECOND)
                    val bytes = ByteArray(samples.size * 2)
                    try {
                        microphone.startRecording()
                        while (!stopAsked && currentCoroutineContext().isActive && heard < cap) {
                            val read = microphone.read(samples, 0, samples.size)
                            if (read <= 0) break
                            for (i in 0 until read) {
                                bytes[i * 2] = samples[i].toInt().toByte()
                                bytes[i * 2 + 1] = (samples[i].toInt() shr 8).toByte()
                            }
                            out.write(bytes, 0, read * 2)
                            heard += read
                            onLevel(Loudness.level(samples, 0, read), heard * 1000 / rate)
                        }
                    } finally {
                        try {
                            microphone.stop()
                        } catch (_: IllegalStateException) {
                            // It never started: there is nothing to stop.
                        }
                        microphone.release()
                        // The header last: until here it says no sound follows.
                        out.seek(0)
                        out.write(Wav.header((heard * 2).toInt(), rate))
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                // The disk or the microphone gave out: what was written is mended by the shelf if it is worth keeping.
            } finally {
                shelf.writing = null
            }
            if (!RecordingFiles.worthKeeping(heard * 1000 / rate)) {
                part.delete()
                return@withContext Take.TooShort
            }
            if (!part.renameTo(shelf.file(startedAt))) return@withContext Take.Refused
            Take.Kept(startedAt, full = heard >= cap)
        }

    private companion object {
        const val READINGS_A_SECOND = 16
    }
}
