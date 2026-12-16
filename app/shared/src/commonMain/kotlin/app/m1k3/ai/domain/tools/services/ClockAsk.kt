package app.m1k3.ai.domain.tools.services

/**
 * Whether a message asks for the phone's own clock or calendar: "what time is it", "date?",
 * "how many days until Friday", "is it the weekend yet". A time-ish word is not an ask: "what
 * colour is the sky on a clear day" was given the clock, and its answer ended "Current time:
 * 6:03 PM" (docs/evals/2026-12-15-multi-turn).
 *
 * The rule is a question about now: a clock word asked with "what" and a word for the present
 * ("is it", "today", "now"), a count to or from a day ("how many days until"), or "is it" with
 * a day or a part of one. A message about the word itself ("translate ...", a quoted phrase) is not.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-15. Prior: none (new file).
 * Context: found reading the first multi-turn eval. Scored on a blind set of 120 messages
 * written without sight of this file (docs/evals/2026-12-15-clock-gate; ClockGateBlindSetTest).
 * Confidence: 0.7. English only, and the set is invented messages, not what people typed.
 */
object ClockAsk {
    fun asks(message: String): Boolean {
        val said = normalise(message)
        if (said.isEmpty() || ABOUT_THE_WORDS.containsMatchIn(message.lowercase())) return false
        return said in BARE || ASKS.any { it.containsMatchIn(said) }
    }

    /** Lowercase, no apostrophes or punctuation, the commonest slips put right ("wat tiem is it"). */
    private fun normalise(message: String): String =
        message
            .lowercase()
            .replace(APOSTROPHES, "")
            .replace(NOT_WORDS, " ")
            .split(SPACES)
            .filter { it.isNotEmpty() }
            .joinToString(" ") { SLIPS[it] ?: it }

    private val APOSTROPHES = Regex("['’‘]")
    private val NOT_WORDS = Regex("[^a-z0-9 ]")
    private val SPACES = Regex("\\s+")

    private val SLIPS =
        mapOf(
            "wat" to "what", "waht" to "what", "wht" to "what", "whats" to "what is", "wats" to "what is", "wahts" to "what is",
            "tiem" to "time", "tme" to "time", "todays" to "today", "2day" to "today", "til" to "until", "till" to "until",
            "pls" to "please", "plz" to "please", "rn" to "now",
        )

    /** The whole message, after [normalise]. */
    private val BARE =
        setOf(
            "time", "the time", "date", "the date", "day", "time please", "date please", "the time please", "the date please",
            "time now", "current time", "current date", "today date", "date today", "time and date", "date and time",
        )

    private const val UNIT = "(time|date|day|year|month|week)"
    private const val NOW = "(is it|it is|is today|is it today|are we|we are in)"
    private const val DAY =
        "(monday|tuesday|wednesday|thursday|friday|saturday|sunday|the weekend|a weekday|morning|afternoon|evening|night|" +
            "midnight|noon|midday|lunchtime)"

    private val ASKS =
        listOf(
            // "what time is it", "what is the date today", "what day of the week is it", "what month are we in"
            Regex("\\bwhat (is )?(the )?$UNIT( of the (week|month|year))? $NOW\\b"),
            // "what is the time", "what is the date": nothing after the word
            Regex("\\bwhat (is )?the (time|date|day)( please)?$"),
            Regex("\\b(know|have|got|tell me|give me|show me) (what )?the (current )?(time|date)\\b"),
            Regex("\\b(current|today|right now the) (time|date|day)\\b"),
            Regex("\\b(time|date|day) (is it|right now|today)\\b"),
            // "how many days until Christmas", "how long until new years", "how many days since the start of the year"
            Regex("\\bhow (many|long)\\b.*\\b(until|left in (this|the) (week|month|year)|to go until|since the start of)\\b"),
            Regex("\\bhow many (days|weeks|months|sleeps|hours)\\b.*\\b(until|before|since|to)\\b.*\\b(christmas|easter|halloween|new year|birthday|friday|monday|tuesday|wednesday|thursday|saturday|sunday|weekend|summer|year|month)"),
            // Asked in a breath with another of the phone's readings: "battery percent and time of day"
            Regex("\\b(battery|volume|wifi|brightness)\\b.*\\b(and|plus) (the )?(time|date)\\b"),
            // "is it the weekend yet", "is it still morning", "is it Tuesday or Wednesday today"
            Regex("^is it (still |already |past |nearly |almost |gone )?$DAY\\b"),
        )

    /** Asked about the words, not the hour: "translate \"what time is it\" into German", "how do you say ...". */
    private val ABOUT_THE_WORDS = Regex("\\b(translate|how do (i|you|we) (say|tell|ask|write)|what does|meaning of|mean in)\\b|[\"“”«»]")
}
