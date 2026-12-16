package app.m1k3.ai.assistant.chat

import app.m1k3.ai.domain.chat.Greeter
import app.m1k3.ai.domain.chat.Greeting
import app.m1k3.ai.domain.platform.PreferencesStoreInterface
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock

/**
 * M1K3's hello on this phone: the hour and the day from the phone's own clock and time zone, the count kept
 * in [prefs]. The chat and voice mode each make one; they agree, because a [Greeter] holds nothing itself.
 */
fun greeterOnThisPhone(prefs: PreferencesStoreInterface): Greeter {
    fun now() = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault())
    return Greeter(
        read = { prefs.getString(Greeting.PREF_KEY, null) },
        write = { prefs.setString(Greeting.PREF_KEY, it) },
        hour = { now().hour },
        today = { now().date.toEpochDays() },
    )
}
