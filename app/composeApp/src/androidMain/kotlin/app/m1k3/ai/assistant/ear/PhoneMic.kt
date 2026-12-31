package app.m1k3.ai.assistant.ear

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import app.m1k3.ai.domain.recorder.RecordingFiles

/**
 * The phone's microphone as a recogniser wants it (VOICE_RECOGNITION: no processing meant for calls). Nothing is kept.
 *
 * Signed: Kev + claude-opus-5-6, 2026-12-31. Prior: none (new file); MicCapture is the recorder's. Confidence 0.65: not
 * run on a phone.
 */
object PhoneMic {
    @SuppressLint("MissingPermission") // checked on the first line
    fun open(context: Context): OpenMic? {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return null
        val rate = RecordingFiles.SAMPLE_RATE
        val smallest = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (smallest <= 0) return null
        val source = MediaRecorder.AudioSource.VOICE_RECOGNITION
        val mic =
            try {
                AudioRecord(source, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(smallest, rate * 2))
            } catch (_: IllegalArgumentException) {
                return null
            }
        try {
            if (mic.state == AudioRecord.STATE_INITIALIZED) {
                mic.startRecording()
                if (mic.recordingState == AudioRecord.RECORDSTATE_RECORDING) return Open(mic)
            }
        } catch (_: IllegalStateException) {
            // Something else has it.
        }
        mic.release()
        return null
    }

    private class Open(
        private val mic: AudioRecord,
    ) : OpenMic {
        override fun read(into: ShortArray): Int = mic.read(into, 0, into.size)

        override fun close() {
            try {
                mic.stop()
            } catch (_: IllegalStateException) {
                // Already stopped.
            }
            mic.release()
        }
    }
}
