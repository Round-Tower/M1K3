package app.m1k3.ai.domain.chat

import app.m1k3.ai.domain.home.DayBand

/**
 * What M1K3 says first: the line an empty chat opens with, and the few words it says when voice mode opens.
 *
 * Written by hand, in M1K3's voice (warm, dry, brief), and picked by the clock: no brain is asked. A brain
 * was asked once (`generateWelcomeMessage`, gone since the summer): it greeted itself ("Good morning, M1K3.
 * I'm here..."), took seconds, and needed the brain loaded before the screen could say hello. A resident
 * says hello when you walk in, not after it has thought about it.
 *
 * The first hello of a day knows the time and the person's name. After that M1K3 does not say good morning
 * again: it has seen you today ([Seen]). The line is never kept in the chat, never sent to a brain and never
 * said back: it is the empty chat's furniture, not a turn.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-16. Prior: none (new file).
 * Context: Kev, 2026-12-16: "a pass that makes M1K3 more alive - greeting on new chat, welcome on voice mode".
 * Confidence: 0.7. The rules are tested ([GreetingTest]); the lines themselves are a first draft for Kev's ear.
 * Open: whether a spoken welcome on every opening of voice mode wears thin. It is two or three words after
 * the first of the day, and none at all when the phone's assist trigger opened voice mode to listen at once.
 * Review: Kev + claude-fable-5.2, 2026-12-17 — a hello's day turns at five in the morning, not at midnight
 * ([dayOf]). A hello at 1am had used up the morning's "Morning, Kev." (found by #989's review; Kev: "happy
 * to go with your recommendations"). Confidence unchanged; tested. One-off: a record the older build
 * wrote between midnight and five holds that calendar day, so the morning after the update gets no
 * "Morning"; it rights itself the next day.
 */
object Greeting {
    /** The longest an opening line may be, in words: it is read at a glance. */
    const val CHAT_MAX_WORDS = 7

    /** The longest a spoken welcome may be, in words: the microphone opens only when it has been said. */
    const val VOICE_MAX_WORDS = 5

    /** The pref these are kept under ([Seen.stored]). */
    const val PREF_KEY = "greeting_seen"

    /**
     * The line an empty chat opens with. [turn] is how many hellos there have been ([Seen.count]): it only
     * picks among lines that fit, so the same chat reads the same each time it is drawn and the next one
     * reads differently.
     */
    fun forChat(
        hour: Int,
        name: String?,
        firstToday: Boolean,
        turn: Int,
    ): String =
        if (firstToday) {
            val band = DayBand.of(hour)
            hello(band, name) + " " + pick(FIRST_ASKS.getValue(band), turn)
        } else {
            pick(LATER, turn)
        }

    /** The few words said aloud when voice mode opens. */
    fun forVoice(
        hour: Int,
        name: String?,
        firstToday: Boolean,
        turn: Int,
    ): String = if (firstToday) hello(DayBand.of(hour), name) + " I'm listening." else pick(LATER_ALOUD, turn)

    /** The hour a hello's day starts: where the day's bands put the start of the morning. */
    const val DAY_STARTS_AT = 5

    /**
     * The day a hello belongs to, given the calendar's day number and the hour. The small hours belong to the
     * day that has not ended yet: a hello at 1am is last night's, and the morning still gets its own.
     */
    fun dayOf(
        calendarDay: Long,
        hour: Int,
    ): Long = if (hour < DAY_STARTS_AT) calendarDay - 1 else calendarDay

    /** Whether today's first hello is still to be said. [today] is a day number (days since any fixed day). */
    fun firstToday(
        seen: Seen?,
        today: Long,
    ): Boolean = seen?.day != today

    /** [seen] after one more hello, said on [today]. */
    fun seen(
        seen: Seen?,
        today: Long,
    ): Seen = Seen(day = today, count = (seen?.count ?: 0) + 1)

    /** The day of the last hello and how many there have been: all that is kept. No words, no time of day. */
    data class Seen(
        val day: Long,
        val count: Int,
    ) {
        fun stored(): String = "$day:$count"

        companion object {
            fun parse(stored: String?): Seen? {
                val parts = stored?.split(":") ?: return null
                if (parts.size != 2) return null
                val day = parts[0].toLongOrNull()?.takeIf { it >= 0 } ?: return null
                val count = parts[1].toIntOrNull()?.takeIf { it >= 0 } ?: return null
                return Seen(day, count)
            }
        }
    }

    /**
     * The hello is typed in, not shown all at once: how long to wait after [typed] before the next letter. A
     * letter is quick, a comma is a breath, the end of a sentence is a beat: the rhythm of somebody saying it.
     */
    fun pauseAfterMs(typed: Char): Long =
        when (typed) {
            '.', '?' -> SENTENCE_MS
            ',' -> COMMA_MS
            else -> LETTER_MS
        }

    /**
     * The wait after each letter of [line] but the last, in order. A long line (a long name) is typed faster,
     * so that every hello has arrived within [MAX_TYPING_MS].
     */
    fun pauses(line: String): List<Long> {
        val natural = line.dropLast(1).map { pauseAfterMs(it) }
        val room = MAX_TYPING_MS - LEAD_MS
        val total = natural.sum()
        return if (total <= room) natural else natural.map { it * room / total }
    }

    /** How long the whole of [line] takes to type in, the pause before the first letter included. */
    fun typingMs(line: String): Long = LEAD_MS + pauses(line).sum()

    /** A moment of nothing before the first letter: the screen has only just opened. */
    const val LEAD_MS = 350L
    private const val LETTER_MS = 32L
    private const val COMMA_MS = 160L
    private const val SENTENCE_MS = 300L

    /** No hello takes longer than this to arrive: it is a greeting, not a performance. */
    const val MAX_TYPING_MS = 2_500L

    private fun hello(
        band: DayBand,
        name: String?,
    ): String {
        val who = named(name)
        return when (band) {
            DayBand.MORNING -> if (who == null) "Morning." else "Morning, $who."
            DayBand.AFTERNOON -> if (who == null) "Afternoon." else "Afternoon, $who."
            DayBand.EVENING -> if (who == null) "Evening." else "Evening, $who."
            // Between ten at night and five in the morning nobody is wished a good night, or a good morning.
            DayBand.NIGHT -> if (who == null) "Still up?" else "Still up, $who?"
        }
    }

    /**
     * A name fit to say: the first word of what the person gave as their name ("Kevin Murphy" is greeted as
     * Kevin), in any script, with a hyphen or an apostrophe inside it, and no longer than a name is. Anything
     * else in that field (an email address, markup, a number) is not said back to them, and a value with a
     * line break or any other control character in it is not a name at all, whatever its first word is.
     */
    private fun named(name: String?): String? =
        name
            ?.trim()
            ?.takeUnless { value -> value.any { it.isISOControl() } }
            ?.split(WHITESPACE)
            ?.firstOrNull()
            ?.takeIf { it.length in 1..MAX_NAME && NAME.matches(it) }

    private fun pick(
        lines: List<String>,
        turn: Int,
    ): String = lines[((turn % lines.size) + lines.size) % lines.size]

    private const val MAX_NAME = 24
    // Every kind of space: \s alone misses the no-break and the ideographic one.
    private val WHITESPACE = Regex("""[\s\p{Z}]+""")

    // Letters and the marks that ride on them (a name in Devanagari or Thai is mostly marks), joined by a hyphen or an apostrophe.
    private val NAME = Regex("""[\p{L}\p{M}]+(?:['\u2019-][\p{L}\p{M}]+)*""")

    private val FIRST_ASKS: Map<DayBand, List<String>> =
        mapOf(
            DayBand.MORNING to listOf("What are we making?", "What's first?", "Where do we start?"),
            DayBand.AFTERNOON to listOf("What's on your mind?", "What are we up to?", "What needs sorting?"),
            DayBand.EVENING to listOf("How did the day go?", "What's on your mind?", "What's left to sort?"),
            DayBand.NIGHT to listOf("Me too.", "I'm here.", "Go on."),
        )

    private val LATER = listOf("Back again. Good.", "Go on, then.", "What's next?", "A fresh page.")

    private val LATER_ALOUD = listOf("I'm listening.", "Go ahead.", "I'm here.")
}

/**
 * Says hello and keeps count. One of these is shared by the chat and by voice mode (each makes its own, and
 * they agree, because it holds nothing: what it knows is what [read] gives back, the hour and the day), so
 * whichever is seen or heard first in a day has the day's hello and the other does not say it again.
 *
 * Asking for a line counts nothing. A hello is counted when it was really put in front of the person
 * ([said]): a line worked out for a chat nobody looked at (an eval's, a chat hidden behind a brain still
 * loading) or for a welcome that was never spoken (the microphone refused) does not use up the day's.
 */
class Greeter(
    private val read: () -> String?,
    private val write: (String) -> Unit,
    private val hour: () -> Int,
    /** Today as the calendar's day number in the person's own time zone (any fixed day is day zero). */
    private val today: () -> Long,
) {
    /** The line for a chat that has just opened empty. */
    fun chat(name: String?): String = line(name, Greeting::forChat)

    /** The words to say aloud as voice mode opens. */
    fun voice(name: String?): String = line(name, Greeting::forVoice)

    /** A hello was shown or spoken just now: the next one is a different line, and not the day's first. */
    fun said() {
        write(Greeting.seen(Greeting.Seen.parse(read()), day()).stored())
    }

    /**
     * The day a line asked for now belongs to ([Greeting.dayOf]: it turns at five, not at midnight). A chat
     * left open overnight is greeted afresh in the morning.
     */
    fun day(): Long = Greeting.dayOf(today(), hour())

    private fun line(
        name: String?,
        pick: (hour: Int, name: String?, firstToday: Boolean, turn: Int) -> String,
    ): String {
        val seen = Greeting.Seen.parse(read())
        return pick(hour(), name, Greeting.firstToday(seen, day()), seen?.count ?: 0)
    }
}
