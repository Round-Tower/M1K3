package app.m1k3.ai.assistant.work

import android.Manifest
import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.content.ContextCompat
import app.m1k3.ai.assistant.MainActivity
import app.m1k3.ai.assistant.R
import app.m1k3.ai.assistant.chat.BackgroundWork
import app.m1k3.ai.assistant.utils.Logger
import app.m1k3.ai.domain.chat.LongWork

private val logger = Logger.withTag("WorkService")

/**
 * Keeps long work going while M1K3 is out of sight: a short foreground service (Android 14's `shortService`, about
 * three minutes, no further permission) with a quiet card ("Writing your page…") and a partial wake lock, so the
 * phone neither freezes M1K3 nor sleeps its CPU mid-page. Started as the ask is sent, while M1K3 is in front: a
 * foreground service cannot be started from behind. When the work ends M1K3 says so with a notification ("Your page
 * is ready") if it is not in front and may post one; in front, the page simply opens.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-17. Prior: none (new file).
 * Context: Kev, build 19: "Background work notification". His log shows the phone freezing M1K3 the moment it left
 * the screen ("Idle timer woke late (the process was frozen)"); a page takes 45 to 80 seconds on Big. A challenger
 * pass added the wake lock (no foreground service keeps a screen-off CPU awake), the always-finish, and onTimeout.
 * Confidence: 0.6. Seen start and stop on the emulator; that it keeps a Pixel writing with the screen off is the
 * phone's to show.
 */
class WorkService : Service() {
    private var wake: PowerManager.WakeLock? = null

    // Works under way: a stop for one that ended must not take down the card a newer one just asked for (code review).
    private var working = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        if (intent?.action == ACTION_STOP) {
            working = (working - 1).coerceAtLeast(0)
            if (working == 0) stopSelf()
            return START_NOT_STICKY
        }
        working += 1
        val kind = intent?.getStringExtra(EXTRA_KIND)?.let { runCatching { LongWork.Kind.valueOf(it) }.getOrNull() } ?: LongWork.Kind.PAGE
        ensureChannels(this)
        val card =
            Notification
                .Builder(this, WORKING_CHANNEL)
                .setSmallIcon(R.drawable.ic_stat_m1k3)
                .setContentTitle(LongWork.working(kind))
                .setContentText("M1K3 keeps going if you look away.")
                .setOngoing(true)
                .setProgress(0, 0, true)
                .setContentIntent(openApp(this))
                .build()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(WORKING_ID, card, ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE)
            } else {
                startForeground(WORKING_ID, card)
            }
        } catch (e: Exception) {
            // Not allowed now (M1K3 already behind, as a rule): the work goes on as best it can, without a card.
            logger.w(e) { "The working card could not start" }
            stopSelf()
            return START_NOT_STICKY
        }
        // Each work gets the whole of its time: a second one renews the hold rather than inheriting what is left.
        wake?.takeIf { it.isHeld }?.release()
        wake =
            getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "m1k3:long-work")
                .apply { acquire(WAKE_MS) }
        return START_NOT_STICKY
    }

    /** The short service's three minutes are up: stop at once, or Android counts it as not answering. */
    override fun onTimeout(startId: Int) {
        logger.w { "Long work ran past the short service's time: the card goes" }
        stopSelf()
    }

    override fun onTimeout(
        startId: Int,
        fgsType: Int,
    ) {
        onTimeout(startId)
    }

    override fun onDestroy() {
        wake?.takeIf { it.isHeld }?.release()
        wake = null
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_KIND = "kind"
        private const val ACTION_STOP = "app.m1k3.work.STOP"
        private const val WORKING_CHANNEL = "m1k3_working"
        private const val READY_CHANNEL = "m1k3_ready"
        private const val WORKING_ID = 7_301
        private const val READY_ID = 7_302

        /** Longer than any page; the service's own limit is three minutes. */
        private const val WAKE_MS = 4 * 60_000L

        private fun openApp(context: Context): PendingIntent =
            PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )

        private fun ensureChannels(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(WORKING_CHANNEL) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(
                        WORKING_CHANNEL,
                        context.getString(R.string.work_channel_name),
                        NotificationManager.IMPORTANCE_LOW,
                    ).apply {
                        description = context.getString(R.string.work_channel_description)
                        setShowBadge(false)
                    },
                )
            }
            if (manager.getNotificationChannel(READY_CHANNEL) == null) {
                manager.createNotificationChannel(
                    NotificationChannel(
                        READY_CHANNEL,
                        context.getString(R.string.ready_channel_name),
                        NotificationManager.IMPORTANCE_DEFAULT,
                    ).apply {
                        description = context.getString(R.string.ready_channel_description)
                    },
                )
            }
        }

        private fun inFront(): Boolean {
            val me = ActivityManager.RunningAppProcessInfo()
            ActivityManager.getMyMemoryState(me)
            return me.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
        }

        /** The Android side of [BackgroundWork]: the card while it works, and a line when it is ready. */
        fun backgroundWork(context: Context): BackgroundWork =
            object : BackgroundWork {
                private val app = context.applicationContext

                override fun started(kind: LongWork.Kind) {
                    try {
                        ContextCompat.startForegroundService(app, Intent(app, WorkService::class.java).putExtra(EXTRA_KIND, kind.name))
                    } catch (e: Exception) {
                        logger.w(e) { "The working card could not start (M1K3 not in front?)" }
                    }
                }

                override fun finished(
                    kind: LongWork.Kind,
                    landed: Boolean,
                ) {
                    runCatching { app.startService(Intent(app, WorkService::class.java).setAction(ACTION_STOP)) }
                        .onFailure { app.stopService(Intent(app, WorkService::class.java)) }
                    if (!landed || inFront()) return
                    val allowed =
                        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                            ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS) ==
                            PackageManager.PERMISSION_GRANTED
                    if (!allowed) return
                    ensureChannels(app)
                    val ready =
                        Notification
                            .Builder(app, READY_CHANNEL)
                            .setSmallIcon(R.drawable.ic_stat_m1k3)
                            .setContentTitle(LongWork.ready(kind))
                            .setContentText("Tap to open it.")
                            .setContentIntent(openApp(app))
                            .setAutoCancel(true)
                            .build()
                    app.getSystemService(NotificationManager::class.java).notify(READY_ID, ready)
                }
            }
    }
}
