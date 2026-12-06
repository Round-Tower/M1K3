package app.m1k3.ai.assistant.home

import android.content.Context
import android.content.SharedPreferences

/**
 * What M1K3 Home keeps: the pinned apps (in order, four at most) and how often
 * each app was opened from home (the matcher's tie-break). Its own file: the
 * `:home` process must never share a SharedPreferences file with the app, which
 * caches it per process and would overwrite the other's writes.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-06
 * Prior: none (new file).
 * Context: M1K3 Home, the launcher jam. Confidence: 0.85.
 */
class HomePrefs(
    context: Context,
) {
    private val prefs: SharedPreferences = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun pins(): List<String> = prefs.getString(PINS, null)?.split(SEP)?.filter { it.isNotBlank() } ?: emptyList()

    /** Pins [key] at the end, or unpins it if pinned. A fifth pin is refused. Returns the new pins. */
    fun togglePin(key: String): List<String> {
        val now = pins()
        val next =
            when {
                key in now -> now - key
                now.size >= MAX_PINS -> now
                else -> now + key
            }
        prefs.edit().putString(PINS, next.joinToString(SEP)).apply()
        return next
    }

    fun launches(key: String): Long = prefs.getLong(LAUNCH_PREFIX + key, 0L)

    fun recordLaunch(key: String) {
        prefs.edit().putLong(LAUNCH_PREFIX + key, launches(key) + 1).apply()
    }

    /** Whether [sense] is switched on in M1K3 (off until Kev switches it on; SenseConsent). */
    fun senseOn(sense: app.m1k3.ai.domain.home.Sense): Boolean = prefs.getBoolean(SENSE_PREFIX + sense.name, false)

    fun setSense(
        sense: app.m1k3.ai.domain.home.Sense,
        on: Boolean,
    ) {
        prefs.edit().putBoolean(SENSE_PREFIX + sense.name, on).apply()
    }

    companion object {
        private const val SENSE_PREFIX = "sense:"
        const val FILE = "m1k3_home"
        const val MAX_PINS = 4
        private const val PINS = "pins"
        private const val LAUNCH_PREFIX = "launches:"
        private const val SEP = "\n"
    }
}
