package app.m1k3.ai.assistant.recorder

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.m1k3.ai.assistant.MainActivity
import app.m1k3.ai.assistant.R
import app.m1k3.ai.domain.launch.LaunchShortcut
import app.m1k3.ai.domain.recorder.RecordingFiles
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

private val logger = Logger.withTag("RecorderCard")

/**
 * The recorder's card: the foreground service that keeps a recording going when the recorder
 * goes out of sight (Home, another app, the screen off). Android gives a microphone to an app
 * that is not in front only while a service like this shows its card, so the card is the rule
 * as well as the notice: no card, no recording out of sight.
 *
 * - It is started by the recorder's screen once a recording has begun there, or one is being written down there by
 *   M1K3's ears, and by nothing else. It never starts a recording.
 * - It is up only while a recording is under way or being written down out of sight: then it takes itself down.
 * - The card says that M1K3 is recording and for how long, never what was said. A touch goes
 *   back to the recorder; Stop ends the recording and keeps it.
 * - If M1K3's notifications are switched off, or this card's own kind is, the card could not be
 *   seen: it is not started, and a recording stops when the recorder goes out of sight, as it
 *   did before there was a card ([allowed]). The recorder's screen asks for notifications when
 *   Record is first pressed, and says so under the time when it has none.
 * - Swiping the card away is Stop: the microphone never runs on with its card gone.
 * - Swiping M1K3 out of the recent apps is Stop too: a recording is not left running behind
 *   whatever M1K3 opens on next.
 * - If the card goes for any reason with nobody at the recorder's screen, the recording stops
 *   and is kept ([Recorder.letGo]).
 * - It is started as an ordinary service and then put in the foreground, never with
 *   startForegroundService: Android ends an app that asks for a foreground service and then
 *   stops it before its card is up, which is exactly what a refused card would do here.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-09
 * Prior: none (new file).
 * Context: Kev, 2026-12-09, with the recorder on his Pixel: "It does cancel when recording and
 * M1K3 moved to the background"; asked whether carrying on was what he meant: "Yes pal, background recording is what I meant".
 * The last four rules above came from the pre-push read of the first cut.
 * Confidence: 0.5. The rules it leans on are the recorder's and are tested; the service itself
 * has run on the emulator's Android 16 only, with a silent microphone.
 *
 * Review: Kev + claude-opus-5-6, 2026-12-31 — it stays up, awake and saying so, while M1K3's ears write the recording down
 * (ADR 0016). Confidence 0.6: the order of states is the recorder's and tested; the screen-off half is the phone's to show.
 * Review: Kev + claude-opus-5-6, 2026-12-31 (pre-push review) — awake from the start, not from the end of the recording; and up
 * for an older recording being written down, as a short service. Both seen on an emulator (Android 16). Confidence 0.65.
 * Review: Kev + claude-opus-5-6, 2026-12-31 (the PR's review) — a second start is watched even if the first has just ended.
 */
class RecorderService : Service() {
    private val recorder: Recorder by inject()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watching: Job? = null
    private var wake: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        if (intent?.action == ACTION_STOP) {
            recorder.stop()
            // A Stop that somehow arrives with no card up has nothing to wait for.
            if (!hold.holds) stopSelf()
            return START_NOT_STICKY
        }
        ensureChannel(this)
        try {
            val recording = recorder.state.value.recording
            // Writing down an older recording has no microphone in it: Android's short service, three minutes at most.
            val type =
                when {
                    !recording && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                    else -> 0
                }
            ServiceCompat.startForeground(this, NOTIFICATION_ID, if (recording) card() else writingCard(), type)
            // From the start, so there is no moment between the microphone shutting and this in which the phone can sleep.
            stayAwake(if (recording) RecordingFiles.MAX_SECONDS * 1_000L + WRITING_MS else WRITING_MS)
            hold.up(this)
        } catch (e: Exception) {
            // Refused (not in front, or the microphone is not allowed): no card, so no recording out of sight.
            logger.w(e) { "The recorder's card was refused" }
            hold.refused()
            recorder.letGo()
            stopSelf()
            return START_NOT_STICKY
        }
        // A second start can reach a service whose first work has ended and which has not gone yet: it is watched too.
        if (watching?.isActive != true) {
            watching =
                scope.launch {
                    // The recording ends, is put away, and then may be written down: the card stays for all of it, so the
                    // phone neither freezes M1K3 nor sleeps half-way (ADR 0016). A brain's writing ends as the person
                    // leaves, and so does this.
                    recorder.state.first { !it.recording }
                    launch {
                        recorder.state.first { it.transcribing != null }
                        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, writingCard())
                    }
                    recorder.state.first { !it.recording && !it.settling && it.transcribing == null }
                    stopSelf()
                }
        }
        // Not restarted after the process dies: there is no recording to keep going then.
        return START_NOT_STICKY
    }

    /** The short service's three minutes are up. What is written so far is on the shelf. */
    override fun onTimeout(startId: Int) = stopSelf()

    override fun onTimeout(
        startId: Int,
        fgsType: Int,
    ) = stopSelf()

    /** M1K3 swiped out of the recent apps: the recording stops and is kept. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        recorder.stop()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        scope.cancel()
        wake?.takeIf { it.isHeld }?.release()
        wake = null
        if (hold.gone(this)) recorder.letGo()
        super.onDestroy()
    }

    /** No foreground service keeps the processor awake with the screen off. The microphone did; the writing needs this. */
    private fun stayAwake(ms: Long) {
        wake?.takeIf { it.isHeld }?.release()
        wake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "m1k3:recorder").apply { acquire(ms) }
    }

    /** Once the microphone is shut: nothing to stop, no clock, and what it says is what is happening. */
    private fun writingCard(): Notification =
        Notification
            .Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_m1k3)
            .setContentTitle(getString(R.string.recorder_card_writing_title))
            .setContentText(getString(R.string.recorder_card_text))
            .setContentIntent(open())
            .setOngoing(true)
            .setProgress(0, 0, true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .apply { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE) }
            .build()

    private fun open(): PendingIntent =
        PendingIntent.getActivity(
            this,
            REQUEST_OPEN,
            Intent(this, MainActivity::class.java).setAction(LaunchShortcut.RECORD.action).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun card(): Notification {
        val stop =
            PendingIntent.getService(
                this,
                REQUEST_STOP,
                Intent(this, RecorderService::class.java).setAction(ACTION_STOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        val builder =
            Notification
                .Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_m1k3)
                .setContentTitle(getString(R.string.recorder_card_title))
                .setContentText(getString(R.string.recorder_card_text))
                .setContentIntent(open())
                // Swiped away (Android 14 lets a person do that to any card): that is Stop.
                .setDeleteIntent(stop)
                .setOngoing(true)
                // The card counts up from when the recording began.
                .setWhen(System.currentTimeMillis() - recorder.state.value.elapsedMs)
                .setShowWhen(true)
                .setUsesChronometer(true)
                .setCategory(Notification.CATEGORY_SERVICE)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .addAction(
                    Notification.Action
                        .Builder(
                            Icon.createWithResource(this, android.R.drawable.ic_media_pause),
                            getString(R.string.recorder_card_stop),
                            stop,
                        ).build(),
                )
        // Shown at once (Android 12 would otherwise hold a service's card back for ten seconds).
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        return builder.build()
    }

    companion object {
        private const val CHANNEL_ID = "m1k3_recorder"
        private const val NOTIFICATION_ID = 4243
        private const val REQUEST_OPEN = 300
        private const val REQUEST_STOP = 301
        /** Far longer than ten minutes of sound takes: a lock that is never let go is worse than one that ends early. */
        private const val WRITING_MS = 3 * 60_000L
        private const val ACTION_STOP = "app.m1k3.recorder.STOP"

        /** Whether the card is up or on its way, and so whether a recording may carry on out of sight. */
        val hold = CardHold()

        /**
         * Whether the card could be shown and seen: the microphone is allowed, M1K3's
         * notifications are on, and this card's own kind has not been switched off. A card
         * nobody can see is no notice, so without it nothing records out of sight.
         */
        fun allowed(context: Context): Boolean {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return false
            if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
            ensureChannel(context)
            val channel = context.getSystemService(NotificationManager::class.java).getNotificationChannel(CHANNEL_ID)
            return channel?.importance != NotificationManager.IMPORTANCE_NONE
        }

        /**
         * Puts the card up for the recording under way. Called by the recorder's screen, which is
         * in front: Android refuses a microphone service started from anywhere else.
         */
        fun start(context: Context) {
            if (!allowed(context)) return
            hold.asked()
            try {
                // An ordinary start, on purpose (see the class's last rule).
                context.startService(Intent(context, RecorderService::class.java))
            } catch (e: Exception) {
                hold.refused()
                logger.w(e) { "The recorder's card could not start" }
            }
        }

        private fun ensureChannel(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(CHANNEL_ID) != null) return
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, context.getString(R.string.recorder_channel_name), NotificationManager.IMPORTANCE_LOW).apply {
                    description = context.getString(R.string.recorder_channel_description)
                    setShowBadge(false)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                },
            )
        }
    }
}
