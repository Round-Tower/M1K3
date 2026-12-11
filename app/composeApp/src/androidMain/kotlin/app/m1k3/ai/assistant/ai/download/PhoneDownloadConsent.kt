package app.m1k3.ai.assistant.ai.download

import android.content.Context
import app.m1k3.ai.domain.download.DownloadConsent
import app.m1k3.ai.domain.download.StoredDownloadConsent

/**
 * The phone's record of the downloads its owner has accepted and that have not landed yet
 * ([DownloadConsent]). One small preferences file, so every download manager in the process, and a
 * WorkManager worker's own, reads the same answers. It is left out of backups (both rule files):
 * a yes is for a download on THIS phone, and a restored phone holds no model files.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-11. Prior: none (new file). Confidence 0.75.
 */
object PhoneDownloadConsent {
    const val FILE = "m1k3_download_consent"
    private const val KEY = "accepted"

    fun of(context: Context): DownloadConsent {
        val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        return StoredDownloadConsent(
            // A copy: the set SharedPreferences hands back must not be changed or kept.
            read = { prefs.getStringSet(KEY, emptySet())?.toSet() ?: emptySet() },
            // commit, not apply: a worker started a moment later must already see the yes.
            write = { accepted -> prefs.edit().putStringSet(KEY, accepted).commit() },
        )
    }
}
