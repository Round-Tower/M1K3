package app.m1k3.ai.domain.tts.g2p

// Signed: Kev + claude-sonnet-5.5, 2026-12-04, Confidence 0.8. A port of the Mac app's Swift
// (macos/Sources/M1K3Kokoro), written in a subagent of the session that reviewed it; the model
// is the one its commit trailer names. Prior: none (new file).
// Review: Kev + claude-fable-5.2, 2026-12-04. Run against the Swift sources compiled standalone:
// the same model tokens on 25 lines the port's author never saw. The audio is unheard.

/**
 * Digit strings to en-GB number words for the Kokoro G2P fallback chain. The bundled
 * pronunciation dictionary has no digit keys, so "15" would be silently unspoken; this
 * maps it onto words the dictionary is guaranteed to contain (a closed vocabulary).
 *
 * Year-shaped numbers (1100 to 2099) read as spoken pairs ("twenty twenty six") unless
 * [integerWords]' `yearReading` is off. More than twelve digits read in groups of three
 * with a "," pause between groups.
 *
 * Port of `macos/Sources/M1K3Kokoro/NumberSpeller.swift`.
 */
object NumberSpeller {
    private const val MAX_SPELLED_DIGITS = 12

    /**
     * English (en-GB, with "and") words for an unsigned digit-string integer. Years 1100 to
     * 2099 read as pairs unless [yearReading] is off; more than 12 digits read digit by digit
     * in groups of three, a "," (a pause token) between groups. Empty for a non-digit string.
     */
    fun integerWords(
        digits: String,
        yearReading: Boolean = true,
    ): List<String> {
        if (digits.isEmpty() || !digits.all { it in '0'..'9' }) return emptyList()
        if (digits.length > MAX_SPELLED_DIGITS) return groupedDigitWords(digits)
        val value = digits.toLong()
        if (yearReading) yearWords(value)?.let { return it }
        return spell(value)
    }

    /** "1234567" becomes one two three , four five six , seven. */
    private fun groupedDigitWords(digits: String): List<String> {
        val words = ArrayList<String>()
        for ((index, char) in digits.withIndex()) {
            if (index > 0 && index % 3 == 0) words.add(",")
            digitWord(char)?.let { words.add(it) }
        }
        return words
    }

    /**
     * "12.5" becomes twelve point five; "1,000" becomes one thousand; null if the literal is
     * not a plain number.
     */
    fun numberWords(
        literal: String,
        yearReading: Boolean = true,
    ): List<String>? {
        val cleaned = literal.replace(",", "")
        if (cleaned.isEmpty()) return null
        val parts = cleaned.split('.')
        if (!parts.all { it.isNotEmpty() && it.all { c -> c in '0'..'9' } }) return null
        return when (parts.size) {
            1 -> integerWords(parts[0], yearReading)

            // Fraction digits are spoken individually: 0.25 is point two five.
            2 -> integerWords(parts[0], yearReading = false) + "point" + parts[1].mapNotNull { digitWord(it) }

            else -> null // 1.2.3 is a version string, not a number
        }
    }

    /** The word for one ASCII digit character, else null. */
    fun digitWord(char: Char): String? = if (char in '0'..'9') units[char - '0'] else null

    /** The word for one grapheme cluster, which must be exactly one ASCII digit. */
    fun digitWord(grapheme: String): String? = if (grapheme.isGraphemeAsciiDigit) digitWord(grapheme[0]) else null

    private val units =
        listOf(
            "zero",
            "one",
            "two",
            "three",
            "four",
            "five",
            "six",
            "seven",
            "eight",
            "nine",
            "ten",
            "eleven",
            "twelve",
            "thirteen",
            "fourteen",
            "fifteen",
            "sixteen",
            "seventeen",
            "eighteen",
            "nineteen",
        )
    private val tens =
        listOf(
            "",
            "",
            "twenty",
            "thirty",
            "forty",
            "fifty",
            "sixty",
            "seventy",
            "eighty",
            "ninety",
        )

    /**
     * Years 1100 to 2099 read as two pairs ("nineteen eighty four"), except round hundreds
     * ("nineteen hundred") and round thousands ("two thousand").
     */
    private fun yearWords(value: Long): List<String>? {
        if (value !in 1100L..2099L) return null
        if (value % 1000 == 0L) return null // 2000 is "two thousand" via spell()
        if (value % 100 == 0L) return spell(value / 100) + "hundred"
        val high = value / 100
        val low = value % 100
        val lowWords = if (low < 10) listOf("oh", units[low.toInt()]) else spell(low)
        return spell(high) + lowWords
    }

    private val scales = listOf(1_000_000_000L to "billion", 1_000_000L to "million", 1000L to "thousand")

    private fun spell(value: Long): List<String> {
        if (value < 20) return listOf(units[value.toInt()])
        if (value < 100) {
            val ten = tens[(value / 10).toInt()]
            val unit = value % 10
            return if (unit == 0L) listOf(ten) else listOf(ten, units[unit.toInt()])
        }
        if (value < 1000) {
            val head = listOf(units[(value / 100).toInt()], "hundred")
            val rest = value % 100
            return if (rest == 0L) head else head + "and" + spell(rest)
        }
        for ((scale, word) in scales) {
            if (value >= scale) {
                val head = spell(value / scale) + word
                val rest = value % scale
                if (rest == 0L) return head
                // GB inserts "and" when what remains is small: "one million and one".
                return if (rest < 100) head + "and" + spell(rest) else head + spell(rest)
            }
        }
        return emptyList() // unreachable: all magnitudes covered above
    }
}
