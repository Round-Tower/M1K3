package app.m1k3.ai.assistant.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.ExifInterface
import android.media.MediaRecorder
import android.net.Uri
import app.m1k3.ai.domain.ai.Loudness
import app.m1k3.ai.domain.ai.PictureFit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.coroutines.coroutineContext

/*
 * Turns what the person picked into the bytes the brain takes: a photo shrunk and turned upright
 * as a JPEG, a few seconds from the microphone as samples. Nothing here is written to disk; the
 * bytes go to the brain and are dropped.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: none (new file).
 * Context: Kev, 2026-12-06: "using Gemma's audio, and visual capabilities" and "I think we do
 * need Vision on device".
 * Confidence: 0.55 (the sizes are tested in the domain; the decode, the turn upright and the
 * recording are run on an emulator only).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — listen reports how loud each reading is, for the panel's level bar
 * (Kev: "an audio visualizer line bar for volume changes").
 */
object LookMedia {
    /**
     * Throws away a camera photo a previous run left behind (the app died between the shutter and
     * the read). Called on a fresh start only: a restored one may still be owed that photo.
     */
    fun clearLent(context: Context) {
        File(context.cacheDir, "look").listFiles()?.forEach { it.delete() }
    }

    const val SAMPLE_RATE = 16_000
    const val LISTEN_SECONDS = 8
    private const val JPEG_QUALITY = 88

    /** The picture at [uri] as a JPEG no longer than [PictureFit.LONG_SIDE] on its long side, upright; null if it can't be read. */
    suspend fun jpegFor(
        context: Context,
        uri: Uri,
    ): ByteArray? =
        withContext(Dispatchers.IO) {
            runCatching {
                val resolver = context.contentResolver
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
                val decode = BitmapFactory.Options().apply { inSampleSize = PictureFit.sampleSize(bounds.outWidth, bounds.outHeight) }
                val decoded = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, decode) } ?: return@runCatching null
                val turn =
                    resolver.openInputStream(uri)?.use { stream ->
                        when (ExifInterface(stream).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                            else -> 0f
                        }
                    } ?: 0f
                val (width, height) = PictureFit.target(decoded.width, decoded.height)
                val matrix =
                    Matrix().apply {
                        postScale(width.toFloat() / decoded.width, height.toFloat() / decoded.height)
                        if (turn != 0f) postRotate(turn)
                    }
                val fitted = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
                ByteArrayOutputStream().use { out ->
                    fitted.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
                    if (fitted !== decoded) fitted.recycle()
                    decoded.recycle()
                    out.toByteArray()
                }
            }.getOrNull()
        }

    /**
     * Records [seconds] from the microphone and returns the samples (16 kHz, mono), or null if
     * the microphone could not be opened. Cancelling stops the recording and returns nothing.
     * The caller holds RECORD_AUDIO.
     */
    @SuppressLint("MissingPermission")
    suspend fun listen(
        seconds: Int = LISTEN_SECONDS,
        onSecond: (left: Int) -> Unit = {},
        onLevel: (level: Float) -> Unit = {},
    ): ShortArray? =
        withContext(Dispatchers.IO) {
            val minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (minBuffer <= 0) return@withContext null
            val recorder =
                runCatching {
                    AudioRecord(MediaRecorder.AudioSource.MIC, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuffer, SAMPLE_RATE))
                }.getOrNull()?.takeIf { it.state == AudioRecord.STATE_INITIALIZED } ?: return@withContext null
            try {
                val samples = ShortArray(seconds * SAMPLE_RATE)
                var filled = 0
                recorder.startRecording()
                while (filled < samples.size && coroutineContext.isActive) {
                    // About sixteen readings a second, so the level bar moves with the voice.
                    val read = recorder.read(samples, filled, minOf(SAMPLE_RATE / 16, samples.size - filled))
                    if (read <= 0) break
                    onLevel(Loudness.level(samples, from = filled, count = read))
                    filled += read
                    onSecond(seconds - filled / SAMPLE_RATE)
                }
                if (!coroutineContext.isActive || filled < SAMPLE_RATE) null else samples.copyOf(filled)
            } finally {
                runCatching { recorder.stop() }
                recorder.release()
            }
        }
}
