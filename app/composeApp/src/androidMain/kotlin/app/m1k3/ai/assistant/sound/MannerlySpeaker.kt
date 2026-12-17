package app.m1k3.ai.assistant.sound

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import app.m1k3.ai.assistant.voice.Speaker
import app.m1k3.ai.domain.sound.AudioManners
import app.m1k3.ai.domain.sound.FocusChange
import app.m1k3.ai.domain.sound.FocusLease
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch

private val logger = Logger.withTag("MannerlySpeaker")

/**
 * M1K3's voice as a good citizen of the phone's audio: it asks for a short turn
 * before it talks (music and podcasts duck under it), hands the turn back a
 * moment after its last sentence, says nothing while a call holds the audio,
 * stops when a call or another app takes the audio, and stops when headphones
 * come out instead of carrying on out of the speaker. The rules are
 * [AudioManners] and [FocusLease]; this class is the Android wiring.
 *
 * A stop here ends the whole reply, not one piece of it: the speak call is
 * cancelled and returns normally, so voice mode's loop moves on as if the
 * reply had been heard. [stopAll] is the same stop, for the HUD's Stop button.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-05
 * Prior: none (new file).
 * Context: Kev's goal: "Notifications / OS HUD and Audio Playing, Background
 * support". M1K3 asked for no audio focus at all.
 * Confidence: 0.7. Tested in the domain; how it sounds against Spotify and a
 * call is a phone check.
 *
 * Review: Kev + claude-opus-5.5, 2026-12-05 (review pass) — a duck lowers M1K3
 * itself (Android leaves speech alone and tells the app); [interruptions] tells
 * voice mode to pause instead of reopening the mic; the headphone receiver is
 * registered not exported. Confidence 0.7.
 * Review: Kev + claude-opus-5.5, 2026-12-17 — only audio taken mid-sentence is an interruption
 * (AudioManners.interrupts). Taken in the beat after the last word, by voice mode's own microphone
 * opening, it parked the mic after every hello on Kev's Pixel. Now it is handed back. Confidence 0.75.
 */
class MannerlySpeaker(
    context: Context,
    private val inner: Speaker,
    /** Sets M1K3's own volume (the player's), for a duck under another app's short sound. */
    private val setVolume: (Float) -> Unit = {},
    private val now: () -> Long = SystemClock::elapsedRealtime,
) : Speaker {
    private val _interruptions = MutableSharedFlow<FocusChange?>(extraBufferCapacity = 4)

    /**
     * Each time the phone stopped M1K3 (a call or another app took the audio: the
     * change; headphones out: null). Voice mode pauses on it, so it does not reopen
     * the mic during a call as if the reply had been heard (review pass, 2026-12-05).
     */
    val interruptions: SharedFlow<FocusChange?> = _interruptions.asSharedFlow()

    private val appContext = context.applicationContext
    private val audio = appContext.getSystemService(AudioManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val stopper = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Any()
    private var lease = FocusLease()
    private val running = mutableSetOf<Job>()
    private var noisyRegistered = false

    private val request =
        AudioFocusRequest
            .Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(
                AudioAttributes
                    .Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            ).setOnAudioFocusChangeListener({ change -> onFocusChange(change) }, main)
            .build()

    private val noisy =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context,
                intent: Intent,
            ) {
                if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                    logger.i { "Headphones out: M1K3 stops" }
                    stopAll()
                    _interruptions.tryEmit(null)
                }
            }
        }

    override suspend fun speak(text: String) {
        coroutineScope {
            val job = launch(start = CoroutineStart.LAZY) { inner.speak(text) }
            val ask =
                synchronized(lock) {
                    running += job
                    val (next, ask) = lease.started()
                    lease = next
                    ask
                }
            if (ask && !acquire()) {
                logger.i { "The phone's audio is taken (a call?): M1K3 stays quiet" }
                job.cancel()
            }
            job.start()
            try {
                job.join()
            } finally {
                val releaseAt =
                    synchronized(lock) {
                        running -= job
                        lease = lease.ended(now())
                        lease.releaseAtMs
                    }
                if (releaseAt != null) main.postDelayed(::releaseIfDue, (releaseAt - now()).coerceAtLeast(0L))
            }
        }
    }

    override suspend fun stop() = inner.stop()

    /** Ends every reply being spoken, whole, and hands the audio back. */
    fun stopAll() {
        val jobs =
            synchronized(lock) {
                lease = lease.lost()
                running.toList()
            }
        jobs.forEach { it.cancel() }
        stopper.launch { runCatching { inner.stop() }.onFailure { logger.w(it) { "Stopping the voice failed" } } }
        giveBack()
    }

    /** Asks for a short turn on the phone's audio. False when it is refused (a call holds it). */
    private fun acquire(): Boolean {
        val granted = audio.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        if (granted) setVolume(1f)
        if (!granted) {
            synchronized(lock) { lease = lease.lost() }
            return false
        }
        main.post {
            if (!noisyRegistered) {
                ContextCompat.registerReceiver(appContext, noisy, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED)
                noisyRegistered = true
            }
        }
        return true
    }

    private fun releaseIfDue() {
        val release =
            synchronized(lock) {
                val (next, release) = lease.tick(now())
                lease = next
                release
            }
        if (release) giveBack()
    }

    private fun giveBack() {
        audio.abandonAudioFocusRequest(request)
        main.post {
            if (noisyRegistered) {
                runCatching { appContext.unregisterReceiver(noisy) }.onFailure { logger.w(it) { "Headphone watch was not registered" } }
                noisyRegistered = false
            }
        }
    }

    private fun onFocusChange(change: Int) {
        val focus =
            when (change) {
                AudioManager.AUDIOFOCUS_GAIN -> FocusChange.GAIN
                AudioManager.AUDIOFOCUS_LOSS -> FocusChange.LOSS
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> FocusChange.LOSS_TRANSIENT
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> FocusChange.LOSS_TRANSIENT_CAN_DUCK
                else -> return
            }
        AudioManners.volumeAfter(focus)?.let(setVolume)
        val held = synchronized(lock) { lease }
        if (AudioManners.interrupts(focus, held)) {
            logger.i { "Audio taken ($focus): M1K3 stops" }
            stopAll()
            _interruptions.tryEmit(focus)
        } else if (AudioManners.stopsSpeech(focus)) {
            // Taken after the last word (the microphone opening, as often as not): handed back, nothing stopped.
            logger.i { "Audio taken ($focus) while quiet: handed back" }
            synchronized(lock) { lease = lease.lost() }
            giveBack()
        }
    }
}
