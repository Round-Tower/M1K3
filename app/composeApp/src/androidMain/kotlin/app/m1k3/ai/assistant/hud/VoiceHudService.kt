package app.m1k3.ai.assistant.hud

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.m1k3.ai.assistant.MainActivity
import app.m1k3.ai.assistant.R
import app.m1k3.ai.assistant.sound.MannerlySpeaker
import app.m1k3.ai.assistant.sound.SpeakingState
import app.m1k3.ai.domain.voice.HudAction
import app.m1k3.ai.domain.voice.HudCard
import app.m1k3.ai.domain.voice.HudLine
import app.m1k3.ai.domain.voice.VoiceHud
import co.touchlab.kermit.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject

private val logger = Logger.withTag("VoiceHud")

/**
 * The phone's card for M1K3: a media-style notification (shade, lock screen,
 * the media controls in Quick Settings) and a media session (a headset's
 * button), while M1K3 reads a reply aloud or voice mode is open. It is a
 * foreground service, so M1K3 keeps talking, and voice mode keeps listening
 * (microphone type), when the app is out of sight.
 *
 * The card says what M1K3 is doing and never what was said ([VoiceHud]).
 * Media-session notifications show without the notification permission
 * (Android 13), so no new prompt is asked for.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-05
 * Prior: none (new file).
 * Context: Kev's goal: "Notifications / OS HUD and Audio Playing, Background
 * support". M1K3 had no card, no headset control, and stopped listening when
 * the screen went off.
 * Confidence: 0.6. Built and tested in the domain; the card, the headset button
 * and listening with the screen off are phone checks.
 *
 * Review: Kev + claude-opus-5.5, 2026-12-05 (security pass) — on a locked phone the
 * card and a headset can quiet M1K3 but not start it listening (VoiceHud.allows).
 * On the emulator the card, its microphone type, the headset key and End all worked.
 * Confidence 0.7.
 * Review: Kev + claude-opus-5.5, 2026-12-05 (review pass) — a start while the service is
 * on its way down no longer loses the card: every start shows it, and the service stops
 * with its latest start id. Confidence 0.7.
 * Review: Kev + claude-opus-5.5, 2026-12-17 — the microphone type is asked for only with leave to record, and
 * not again once refused (VoiceHud.asksForMicrophone): on Kev's Pixel it was refused twice in 20 ms and again at
 * every change in voice mode, each with a stack trace. It asks from the front (EXTRA_FRONT) or keeps what it holds;
 * a refusal stops the asking only until M1K3 is in front again. Confidence 0.7: not yet seen on the phone.
 */
class VoiceHudService : Service() {
    private val hub: VoiceHudHub by inject()
    private val speaking: SpeakingState by inject()
    private val speaker: MannerlySpeaker by inject()

    private var scope: CoroutineScope? = null
    private var session: MediaSession? = null
    private var shown: HudCard? = null
    private var shownAsVoice: Boolean? = null

    /**
     * Whether the microphone type may be asked for: set by a start from M1K3 in front ([EXTRA_FRONT]), cleared by a
     * refusal (the phone says the app is not in front), so it is not asked again until M1K3 is in front again.
     */
    private var mayAskForMic = false
    private var lastStartId = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel(this)
        session =
            MediaSession(this, "M1K3").apply {
                setCallback(
                    object : MediaSession.Callback() {
                        override fun onPlay() = headset()

                        override fun onPause() = headset()

                        override fun onStop() = act(if (shown?.voiceMode == true) HudAction.END else HudAction.STOP)

                        override fun onCustomAction(
                            action: String,
                            extras: android.os.Bundle?,
                        ) {
                            runCatching { HudAction.valueOf(action) }.getOrNull()?.let(::act)
                        }
                    },
                )
            }
        scope =
            MainScope().also { s ->
                s.launch { cards(hub, speaking).collect(::show) }
            }
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        intent?.getStringExtra(EXTRA_ACTION)?.let { name -> runCatching { HudAction.valueOf(name) }.getOrNull()?.let(::act) }
        lastStartId = startId
        if (intent?.getBooleanExtra(EXTRA_FRONT, false) == true) mayAskForMic = true
        // A tap on the card while it is up: the card follows M1K3 by itself (cards, collected in onCreate). Putting it
        // up again from the lock screen could cost the microphone (final review of #995).
        if (!VoiceHud.putsCardUp(fromButton = intent?.hasExtra(EXTRA_ACTION) == true, cardUp = shown != null)) return START_NOT_STICKY
        // Every start may be a startForegroundService, which must show its card at once, even if
        // M1K3 has already stopped (then it comes straight down again).
        val card = currentCard() ?: HudCard(HudLine.SPEAKING, listOf(HudAction.STOP), voiceMode = false)
        shown = null
        show(card)
        if (currentCard() == null) show(null)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope?.cancel()
        session?.release()
        session = null
        super.onDestroy()
    }

    private fun currentCard(): HudCard? = VoiceHud.card(hub.voice.value, speaking.speaking.value)

    private fun headset() {
        shown?.let { act(it.headsetAction) }
    }

    private fun act(action: HudAction) {
        val controls = hub.controls
        val locked = getSystemService(android.app.KeyguardManager::class.java)?.isKeyguardLocked == true
        if (!VoiceHud.allows(action, locked)) {
            logger.i { "Card button: $action refused while the phone is locked" }
            return
        }
        logger.i { "Card button: $action" }
        when (action) {
            HudAction.STOP -> controls?.stop() ?: speaker.stopAll()
            HudAction.TALK -> controls?.talk()
            HudAction.MUTE -> controls?.mute()
            HudAction.END -> controls?.end() ?: speaker.stopAll()
        }
    }

    private fun show(card: HudCard?) {
        if (card == null) {
            if (shown != null) logger.i { "Card off" }
            session?.isActive = false
            stopForeground(STOP_FOREGROUND_REMOVE)
            shown = null
            shownAsVoice = null
            // Only if no newer start came in meanwhile: that one wants the card up.
            stopSelf(lastStartId)
            return
        }
        val s = session ?: return
        s.setMetadata(
            MediaMetadata
                .Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, getString(R.string.app_name))
                .putString(MediaMetadata.METADATA_KEY_ARTIST, getString(lineText(card.line)))
                .build(),
        )
        s.setPlaybackState(playbackFor(card))
        s.isActive = true
        val notification = notificationFor(card, s)
        val withMic = VoiceHud.asksForMicrophone(card.voiceMode, micAllowed(), mayAskForMic, holding = shownAsVoice == true)
        if (shownAsVoice != withMic || shown == null) {
            startOnTop(notification, withMic)
        } else {
            getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification)
        }
        shown = card
    }

    /** startForeground with the right type: the microphone too while voice mode is open. */
    private fun startOnTop(
        notification: Notification,
        voiceMode: Boolean,
    ) {
        val media = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        val types =
            if (voiceMode &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
            ) {
                media or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            } else {
                media
            }
        try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, types)
            shownAsVoice = voiceMode
        } catch (e: Exception) {
            // The microphone type is refused when the app is not in front (Android 14); keep the card at least,
            // and do not ask again until M1K3 is in front (it asked twice in 20 ms on Kev's Pixel, 2026-12-16).
            if (voiceMode) mayAskForMic = false
            logger.w { "Card with the microphone refused (${e::class.simpleName}); showing it for playback only" }
            runCatching { ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, media) }
                .onSuccess { shownAsVoice = false }
                .onFailure {
                    logger.w(it) { "Card refused" }
                    stopSelf()
                }
        }
    }

    private fun micAllowed(): Boolean =
        ContextCompat.checkSelfPermission(this, android.Manifest.permission.RECORD_AUDIO) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED

    private fun playbackFor(card: HudCard): PlaybackState {
        val state = if (card.line == HudLine.PAUSED) PlaybackState.STATE_PAUSED else PlaybackState.STATE_PLAYING
        val builder =
            PlaybackState
                .Builder()
                .setState(state, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP,
                )
        // The media controls (Android 13 and later) draw play/pause from the state, and the rest from these.
        card.actions.drop(1).forEach { action ->
            builder.addCustomAction(
                PlaybackState.CustomAction.Builder(action.name, getString(actionText(action)), actionIcon(action)).build(),
            )
        }
        return builder.build()
    }

    private fun notificationFor(
        card: HudCard,
        s: MediaSession,
    ): Notification {
        val open =
            PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        val builder =
            Notification
                .Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_m1k3)
                .setContentTitle(getString(R.string.app_name))
                .setContentText(getString(lineText(card.line)))
                .setContentIntent(open)
                .setOngoing(true)
                .setShowWhen(false)
                .setCategory(Notification.CATEGORY_TRANSPORT)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
        card.actions.forEachIndexed { index, action ->
            builder.addAction(
                Notification.Action
                    .Builder(Icon.createWithResource(this, actionIcon(action)), getString(actionText(action)), pendingFor(action, index))
                    .build(),
            )
        }
        val compact = IntArray(card.actions.size.coerceAtMost(3)) { it }
        builder.setStyle(Notification.MediaStyle().setMediaSession(s.sessionToken).setShowActionsInCompactView(*compact))
        return builder.build()
    }

    private fun pendingFor(
        action: HudAction,
        index: Int,
    ): PendingIntent =
        PendingIntent.getService(
            this,
            REQUEST_BASE + index + action.ordinal * 10,
            Intent(this, VoiceHudService::class.java).putExtra(EXTRA_ACTION, action.name),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    companion object {
        private const val CHANNEL_ID = "m1k3_voice"
        private const val NOTIFICATION_ID = 4242
        private const val REQUEST_BASE = 100
        private const val EXTRA_ACTION = "app.m1k3.hud.ACTION"

        /** Set on a start from M1K3 in front: the microphone may be asked for. */
        private const val EXTRA_FRONT = "app.m1k3.hud.FRONT"

        /** The card's inputs, as one flow of cards. */
        fun cards(
            hub: VoiceHudHub,
            speaking: SpeakingState,
        ): Flow<HudCard?> = combine(hub.voice, speaking.speaking) { voice, talking -> VoiceHud.card(voice, talking) }.distinctUntilChanged()

        /**
         * Starts the card when one is wanted and none is up. Android refuses a start
         * from the background (12 and later); then there is no card, and M1K3 says so in its log.
         */
        fun startIfWanted(
            context: Context,
            /** M1K3 is in front: the card may ask for the microphone ([VoiceHud.asksForMicrophone]). */
            front: Boolean = false,
        ) {
            // Always asked, even while one is up: it may be on its way down (review pass, 2026-12-05).
            try {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, VoiceHudService::class.java).putExtra(EXTRA_FRONT, front),
                )
            } catch (e: Exception) {
                logger.w(e) { "The card could not start (app not in front?)" }
            }
        }

        private fun ensureChannel(context: Context) {
            val manager = context.getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(CHANNEL_ID) != null) return
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, context.getString(R.string.hud_channel_name), NotificationManager.IMPORTANCE_LOW).apply {
                    description = context.getString(R.string.hud_channel_description)
                    setShowBadge(false)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                },
            )
        }

        private fun lineText(line: HudLine): Int =
            when (line) {
                HudLine.SPEAKING -> R.string.hud_speaking
                HudLine.LISTENING -> R.string.hud_listening
                HudLine.THINKING -> R.string.hud_thinking
                HudLine.PAUSED -> R.string.hud_paused
            }

        private fun actionText(action: HudAction): Int =
            when (action) {
                HudAction.STOP -> R.string.hud_stop
                HudAction.TALK -> R.string.hud_talk
                HudAction.MUTE -> R.string.hud_mute
                HudAction.END -> R.string.hud_end
            }

        private fun actionIcon(action: HudAction): Int =
            when (action) {
                HudAction.STOP -> android.R.drawable.ic_media_pause
                HudAction.TALK -> android.R.drawable.ic_btn_speak_now
                HudAction.MUTE -> android.R.drawable.ic_lock_silent_mode
                HudAction.END -> android.R.drawable.ic_menu_close_clear_cancel
            }
    }
}
