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
import java.io.IOException
import java.io.RandomAccessFile

/**
 * The phone's microphone, for the recorder: 16 kHz, one channel, straight into the recording's
 * own file as it is heard, so a recording is on disk up to its last moment whatever happens to
 * the app. The file has an unfinished name until it stops ([RecordingFiles.unfinished]); the
 * shelf mends one that never got that far.
 *
 * It records only while [record] is running and its caller has not asked it to stop. Whether a
 * recording outlives the recorder's screen is the recorder's to say, not this file's: out of
 * sight it carries on only under the phone's card ([RecorderService]).
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-09
 * Prior: none (new file). `LookMedia.listen` is the nearest relative: the same microphone
 * settings, but a fixed eight seconds held in memory and thrown away if stopped.
 * Context: Kev, 2026-12-09: "would love a recorder with a beautiful visualizer, transcription, and
 * everything pushed into memory".
 * Confidence: 0.5. The file it leaves is the shape the shelf's tests read. Run once on an
 * emulator with a silent microphone (a 15 s recording was kept); on no phone.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-09 (the pre-push quality and security reads) — the stop
 * is now the caller's and is asked for each time round (a flag held here was reset as the
 * recording began, losing a stop that came first); the microphone is released whatever fails,
 * and a failure to write is reported as that, not as "too short"; the shelf is told the file is
 * no longer being written only once it has its finished name; and a phone short of room is
 * refused before the microphone opens. Confidence 0.5: none of those paths has been run.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-09 (night) — the comment above said "there is no
 * service"; there is one now ([RecorderService]). No code here changed. Confidence unchanged.
 */
class MicCapture(
    private val context: Context,
    private val shelf: FileRecordingShelf,
    private val now: () -> Long = System::currentTimeMillis,
) : Microphone {
    @SuppressLint("MissingPermission") // checked on the first line; the screen asks for it before it calls
    override suspend fun record(
        stopped: () -> Boolean,
        onLevel: (level: Float, elapsedMs: Long) -> Unit,
    ): Take =
        withContext(Dispatchers.IO) {
            if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return@withContext Take.Refused
            val rate = RecordingFiles.SAMPLE_RATE
            val startedAt = now()
            val part = shelf.unfinished(startedAt)
            part.parentFile?.mkdirs()
            // A full recording is 19 MB: refuse before the microphone opens, not half-way through one.
            if ((part.parentFile?.usableSpace ?: 0) < RecordingFiles.ROOM_NEEDED_BYTES) return@withContext Take.Unsaved
            val smallest = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (smallest <= 0) return@withContext Take.Refused
            val microphone =
                try {
                    AudioRecord(MediaRecorder.AudioSource.MIC, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(smallest, rate))
                } catch (_: IllegalArgumentException) {
                    return@withContext Take.Refused
                }
            val cap = RecordingFiles.MAX_SECONDS.toLong() * rate
            var heard = 0L
            var unsaved = false
            shelf.writing = startedAt
            try {
                if (microphone.state != AudioRecord.STATE_INITIALIZED) return@withContext Take.Refused
                try {
                    microphone.startRecording()
                } catch (_: IllegalStateException) {
                    return@withContext Take.Refused
                }
                try {
                    RandomAccessFile(part, "rw").use { out ->
                        out.setLength(0)
                        out.write(Wav.header(0, rate))
                        // About sixteen readings a second: the picture's pace.
                        val samples = ShortArray(rate / READINGS_A_SECOND)
                        val bytes = ByteArray(samples.size * 2)
                        try {
                            while (!stopped() && currentCoroutineContext().isActive && heard < cap) {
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
                            // The header last: until here it says no sound follows.
                            out.seek(0)
                            out.write(Wav.header((heard * 2).toInt(), rate))
                        }
                    }
                } catch (_: IOException) {
                    // The disk gave out. What reached it is mended by the shelf if it is worth keeping.
                    unsaved = true
                }
                if (unsaved) return@withContext Take.Unsaved
                if (!RecordingFiles.worthKeeping(heard * 1000 / rate)) {
                    part.delete()
                    return@withContext Take.TooShort
                }
                if (!part.renameTo(shelf.file(startedAt))) return@withContext Take.Unsaved
                Take.Kept(startedAt, full = heard >= cap)
            } finally {
                try {
                    microphone.stop()
                } catch (_: IllegalStateException) {
                    // It never started: there is nothing to stop.
                }
                microphone.release()
                // Last of all: until the file has its finished name the shelf must leave it alone.
                shelf.writing = null
            }
        }

    private companion object {
        const val READINGS_A_SECOND = 16
    }
}
