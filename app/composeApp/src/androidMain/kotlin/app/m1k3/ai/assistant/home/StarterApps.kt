package app.m1k3.ai.assistant.home

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.provider.Telephony
import android.telecom.TelecomManager

/**
 * Which packages this phone uses for the home's starter apps: phone, messages, email, settings.
 * Each role is a list, the phone's default first. Read once, off the main thread; nothing is kept
 * but the pins that come of it (StarterPins).
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-06
 * Prior: none (new file).
 * Context: Kev: "we need a few default apps set - like Phone, Messages, Email, and Settings".
 * Android answers only for packages the home may see, and it sees every app with a launcher
 * icon (the manifest's MAIN/LAUNCHER query), which is all a pin can be anyway.
 * Confidence: 0.7 (run on a Pixel emulator and a Pixel 9a; other makers' dialers are untried).
 */
object StarterApps {
    fun roles(context: Context): List<List<String>> {
        val pm = context.packageManager

        fun handlers(intent: Intent): List<String> =
            runCatching {
                val best = pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
                val all = pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY).map { it.activityInfo.packageName }
                // "android" is the system's chooser: no default is set, so the others are the answer.
                (listOfNotNull(best) + all).filter { it != "android" }.distinct()
            }.getOrDefault(emptyList())

        val dialer = runCatching { context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage }.getOrNull()
        val sms = runCatching { Telephony.Sms.getDefaultSmsPackage(context) }.getOrNull()
        return listOf(
            listOfNotNull(dialer) + handlers(Intent(Intent.ACTION_DIAL, Uri.parse("tel:"))),
            listOfNotNull(sms) + handlers(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:"))),
            handlers(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))),
            handlers(Intent(Settings.ACTION_SETTINGS)),
        )
    }
}
