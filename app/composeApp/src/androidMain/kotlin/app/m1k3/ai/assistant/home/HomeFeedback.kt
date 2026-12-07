package app.m1k3.ai.assistant.home

import android.content.Context
import android.util.Xml
import app.m1k3.ai.assistant.design.haptics.HapticFeedbackController
import app.m1k3.ai.assistant.design.haptics.HapticFeedbackType
import app.m1k3.ai.assistant.sound.EarconPlayer
import app.m1k3.ai.domain.ai.BrainConfig
import app.m1k3.ai.domain.avatar.FaceChoice
import app.m1k3.ai.domain.home.BrainPresence
import app.m1k3.ai.domain.sound.Earcon
import app.m1k3.ai.domain.sound.EarconCues
import app.m1k3.ai.domain.sound.Haptic
import app.m1k3.ai.domain.sound.Touch
import app.m1k3.ai.domain.sound.TouchFeedback
import app.m1k3.ai.domain.sound.TouchFeedbackRouter
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.InputStream

/*
 * What M1K3 Home takes from M1K3's own settings: the face Kev picked, and whether sounds and
 * haptics are on. The settings live in the main process's preferences file; this process only
 * ever reads that file, fresh each time, because Android's SharedPreferences is cached per
 * process and would never see a change made in the other one.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: none (new file).
 * Context: Kev, 2026-12-06, on the launcher's second pass: "we need 3D avatars too - so the
 * user's pick is reflected, earcons". The home has no Koin, so the player is built here.
 * Confidence: 0.7 (reading another process's prefs file by hand is the unusual part; a missing
 * or half-written file reads as the defaults).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-06 — the pre-push review: a failed read is now "no
 * answer" (null), not the defaults, because the default face is the 3D fox; and the `.bak` file
 * is read first, as SharedPreferences itself does. Confidence 0.8.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-07 — the same peek reads the brain the chat last saved
 * and the marker its process leaves while the brain is in memory ([MainSettingsPeek.brainLine],
 * BrainPresence), for the Day sheet's "Brain" row. Kev: "Go for the Context Intelligence".
 * Confidence 0.7: the parse and the rule are tested; the row is seen on the emulator.
 */

/** M1K3's settings as the home sees them. */
data class MainSettings(
    val face: FaceChoice = FaceChoice.default,
    val sounds: Boolean = true,
    val haptics: Boolean = TouchFeedback.HAPTICS_DEFAULT,
    /** The brain the chat last saved (BrainConfig's tier key); null before one is chosen. */
    val brainTierKey: String? = null,
    /** The process that said the brain is in memory (BrainPresence); null when it is not. */
    val brainAwakePid: Int? = null,
)

object MainSettingsPeek {
    /** The main process's preferences file (PreferencesStore's default name). */
    const val FILE = "ma_ai_prefs"

    /**
     * M1K3's settings, or null when the file could not be read this time (the caller keeps what
     * it had). SharedPreferences writes by moving the file to `.bak` and rewriting it, so a read
     * can land mid-write: the backup is the last whole file, and is read first, as Android does.
     * No file at all means nothing was ever set: the defaults.
     */
    fun read(context: Context): MainSettings? =
        runCatching {
            val file = File(context.applicationInfo.dataDir, "shared_prefs/$FILE.xml")
            val backup = File(file.path + ".bak")
            when {
                backup.exists() -> backup.inputStream().use(::parse)
                file.exists() -> file.inputStream().use(::parse)
                else -> MainSettings()
            }
        }.getOrNull()

    /**
     * The home's "Brain" row: which brain the chat last saved and whether it is in memory now
     * (BrainPresence). The marker counts only while the app's main process, the one that wrote
     * it, is alive. Null when no brain has been chosen or the settings could not be read.
     */
    fun brainLine(context: Context): String? {
        val settings = read(context) ?: return null
        val mainPids =
            runCatching {
                (context.getSystemService(Context.ACTIVITY_SERVICE) as android.app.ActivityManager)
                    .runningAppProcesses
                    .orEmpty()
                    .filter { it.processName == context.packageName }
                    .map { it.pid }
                    .toSet()
            }.getOrDefault(emptySet())
        return BrainPresence.line(settings.brainTierKey, BrainPresence.state(settings.brainAwakePid, mainPids))
    }

    /** Reads the home's settings out of a SharedPreferences XML file. Anything else is skipped. */
    fun parse(xml: InputStream): MainSettings {
        var settings = MainSettings()
        val parser = Xml.newPullParser().apply { setInput(xml, null) }
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) {
                val name = parser.getAttributeValue(null, "name")
                when (parser.name to name) {
                    "string" to FaceChoice.PREF_KEY -> settings = settings.copy(face = FaceChoice.fromKey(parser.nextText()))
                    "string" to BrainConfig.TIER_KEY -> settings = settings.copy(brainTierKey = parser.nextText())
                    "string" to BrainPresence.AWAKE_PID_KEY -> settings = settings.copy(brainAwakePid = BrainPresence.pidFrom(parser.nextText()))
                    "boolean" to EarconCues.PREF_KEY -> settings = settings.copy(sounds = parser.getAttributeValue(null, "value") != "false")
                    "boolean" to TouchFeedback.HAPTICS_PREF_KEY ->
                        settings = settings.copy(haptics = parser.getAttributeValue(null, "value") != "false")
                }
            }
            event = parser.next()
        }
        return settings
    }
}

/** Taps felt and heard on the home, by M1K3's own rules (TouchFeedback), with no Koin. */
class HomeFeedback(
    private val haptics: HapticFeedbackController,
    private val settings: () -> MainSettings,
) {
    private val earcons = EarconPlayer(enabled = { settings().sounds }, isSpeaking = { false })
    private val router =
        TouchFeedbackRouter(
            hapticsOn = { settings().haptics },
            haptic = { haptics.performHapticFeedback(it.toType()) },
            earcon = earcons::play,
        )

    fun touch(touch: Touch) = router.play(touch)

    /** A sound of the home's own (a pin kept, the face woken). */
    fun play(earcon: Earcon) = earcons.play(earcon)
}

private fun Haptic.toType(): HapticFeedbackType =
    when (this) {
        Haptic.LIGHT -> HapticFeedbackType.LIGHT
        Haptic.MEDIUM -> HapticFeedbackType.MEDIUM
        Haptic.STRONG -> HapticFeedbackType.STRONG
        Haptic.SUCCESS -> HapticFeedbackType.SUCCESS
        Haptic.ERROR -> HapticFeedbackType.ERROR
    }
