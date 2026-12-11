package app.m1k3.ai.assistant.ai.download

import android.content.Context
import app.m1k3.ai.domain.download.DownloadConsent
import app.m1k3.ai.domain.download.StoredDownloadConsent

/**
 * The phone's record of the downloads its owner has accepted and that have not landed yet
 * ([DownloadConsent]). One small preferences file and ONE object over it for the whole process, so
 * every download manager, and a WorkManager worker's own, reads the same answers, and a yes written
 * on the main thread cannot be lost to a withdrawal on another (each is a read and then a write).
 * It is left out of backups (both rule files): a yes is for a download on THIS phone, and a
 * restored phone holds no model files.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-11. Prior: none (new file). Confidence 0.75.
 * Review: Kev + claude-fable-5.2, 2026-12-11 (the pre-push review) — it handed out a new object per
 * call with no lock, so the brain's landing could undo the voice's yes written at the same moment.
 */
object PhoneDownloadConsent {
    const val FILE = "m1k3_download_consent"
    private const val KEY = "accepted"

    private var shared: Pair<Context, DownloadConsent>? = null

    @Synchronized
    fun of(context: Context): DownloadConsent {
        val app = context.applicationContext
        // Keyed by the application: one per process on a phone; a new one per test under Robolectric.
        shared?.let { (madeFor, consent) -> if (madeFor === app) return consent }
        return Locked(over(app)).also { shared = app to it }
    }

    private fun over(app: Context): DownloadConsent {
        val prefs = app.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        return StoredDownloadConsent(
            // A copy: the set SharedPreferences hands back must not be changed or kept.
            read = { prefs.getStringSet(KEY, emptySet())?.toSet() ?: emptySet() },
            // apply: readers in this process see it at once, and the disk write is off the caller's thread.
            write = { accepted -> prefs.edit().putStringSet(KEY, accepted).apply() },
        )
    }

    /** One reader-then-writer at a time. */
    private class Locked(
        private val inner: DownloadConsent,
    ) : DownloadConsent {
        @Synchronized override fun isAccepted(id: String): Boolean = inner.isAccepted(id)

        @Synchronized override fun accept(id: String) = inner.accept(id)

        @Synchronized override fun withdraw(id: String) = inner.withdraw(id)
    }
}
