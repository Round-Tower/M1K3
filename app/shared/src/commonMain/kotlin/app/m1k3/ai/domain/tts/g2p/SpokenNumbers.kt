package app.m1k3.ai.domain.tts.g2p

// Signed: Kev + claude-sonnet-5.5, 2026-12-04, Confidence 0.8. A port of the Mac app's Swift
// (macos/Sources/M1K3Kokoro), written in a subagent of the session that reviewed it; the model
// is the one its commit trailer names. Prior: none (new file).
// Review: Kev + claude-fable-5.2, 2026-12-04. Run against the Swift sources compiled standalone:
// the same model tokens on 25 lines the port's author never saw. The audio is unheard.

/**
 * Written forms to the words people say: ordinals ("3rd" is third), currency ("£5" is five
 * pounds), colons ("10:30" is ten thirty, "John 3:16" is three sixteen), fractions ("3/4" is
 * three quarters), versions ("v1.2.3" is version one point two point three), Roman numerals
 * after a cue ("Henry VIII" is the eighth), Euclid references ("Elements I.47"), and the
 * year-or-count call that needs the neighbouring words. Pure and dictionary-free:
 * [KokoroG2P]'s run walker decides WHERE a rule applies, this decides WHAT is said.
 * "sevenths" is not in the dictionary, so a plural seventh says "over seven".
 *
 * Port of `macos/Sources/M1K3Kokoro/SpokenNumbers.swift`.
 */
object SpokenNumbers {
    // MARK: Ordinals

    private val ordinalSuffixes = setOf("st", "nd", "rd", "th")

    /**
     * "3rd" becomes third, "21st" becomes twenty first. Digits plus st/nd/rd/th in any case;
     * never a year ("1500th" is a count).
     */
    fun ordinal(text: String): List<String>? {
        val lowered = text.lowercase()
        if (lowered.length <= 2 || lowered.takeLast(2) !in ordinalSuffixes) return null
        val digits = lowered.dropLast(2)
        if (!digits.all { it in '0'..'9' } || digits.length > 12) return null
        return ordinalized(NumberSpeller.integerWords(digits, yearReading = false))
    }

    private val irregularOrdinals =
        mapOf(
            "one" to "first",
            "two" to "second",
            "three" to "third",
            "five" to "fifth",
            "eight" to "eighth",
            "nine" to "ninth",
            "twelve" to "twelfth",
        )

    /** The last cardinal word made ordinal: one becomes first, twenty becomes twentieth. */
    internal fun ordinalized(cardinal: List<String>): List<String>? {
        val last = cardinal.lastOrNull() ?: return null
        val ordinalWord =
            irregularOrdinals[last]
                ?: if (last.endsWith("y")) last.dropLast(1) + "ieth" else last + "th"
        return cardinal.dropLast(1) + ordinalWord
    }

    // MARK: Currency

    /**
     * Money as words. [amount] is the number words without the unit; [unit] goes after the
     * amount or after a following scale word; [tail] is the minor part spoken after the unit
     * ("three euros FIFTY").
     */
    data class Money(
        val amount: List<String>,
        val unit: List<String>,
        val tail: List<String>,
    ) {
        val all: List<String> get() = amount + unit + tail
    }

    private class CurrencyNames(
        val one: String,
        val many: String,
        val minorOne: String,
        val minorMany: String,
    )

    private val currencyUnits =
        mapOf(
            '£' to CurrencyNames("pound", "pounds", "penny", "pence"),
            '$' to CurrencyNames("dollar", "dollars", "cent", "cents"),
            '€' to CurrencyNames("euro", "euros", "cent", "cents"),
        )

    fun isCurrencySymbol(symbol: Char): Boolean = symbol in currencyUnits

    /**
     * "£5" is five pounds; "€3.50" is three euros fifty; "$0.99" is ninety nine cents. Exactly
     * two decimals are a minor unit; any other decimal reads as a number. [scaled]: a scale
     * word follows ("£1 million"), so the amount reads as a plain number and the unit is
     * always plural: "one million pounds".
     */
    fun currency(
        symbol: Char,
        literal: String,
        scaled: Boolean = false,
    ): Money? {
        val unit = currencyUnits[symbol] ?: return null
        val cleaned = literal.replace(",", "")
        val parts = cleaned.split('.')
        if (parts.size !in 1..2 || !parts.all { it.isNotEmpty() && it.all { c -> c in '0'..'9' } }) return null
        if (scaled) {
            val words = NumberSpeller.numberWords(cleaned, yearReading = false) ?: return null
            return Money(words, listOf(unit.many), emptyList())
        }
        if (parts.size == 2 && parts[1].length == 2) {
            val major = parts[0].toULongOrNull()
            val minor = parts[1].toULongOrNull()
            if (major != null && minor != null) {
                val minorWords = NumberSpeller.integerWords(minor.toString(), yearReading = false)
                if (major == 0uL) {
                    return Money(minorWords, listOf(if (minor == 1uL) unit.minorOne else unit.minorMany), emptyList())
                }
                val majorWords = NumberSpeller.integerWords(parts[0], yearReading = false)
                return Money(
                    majorWords,
                    listOf(if (major == 1uL) unit.one else unit.many),
                    if (minor == 0uL) emptyList() else minorWords,
                )
            }
        }
        val words = NumberSpeller.numberWords(cleaned, yearReading = false) ?: return null
        val one = parts.size == 1 && parts[0].toULongOrNull() == 1uL
        return Money(words, listOf(if (one) unit.one else unit.many), emptyList())
    }

    private val scaleWords = setOf("thousand", "million", "billion", "trillion")

    /** "£5 million": the unit waits for the scale word ("five million pounds"). */
    fun isScaleWord(word: String): Boolean = word.lowercase() in scaleWords

    // MARK: Colons, fractions, ranges

    /**
     * "10:30" is ten thirty; "10:05" is ten oh five; "10:00" is ten o'clock (a clock-sized hour
     * only); "3:16" is three sixteen. One colon, digits both sides; an am/pm suffix is spelled.
     */
    fun colon(text: String): List<String>? {
        var body = text
        var meridiem = emptyList<String>()
        when (body.takeLast(2).lowercase()) {
            "am" -> meridiem = listOf("aye", "em")
            "pm" -> meridiem = listOf("pee", "em")
        }
        if (meridiem.isNotEmpty()) body = body.dropLast(2)
        val words = clock(body) ?: return null
        if (meridiem.isEmpty()) return words
        // "10:00am" is "ten a m", not "ten o'clock a m".
        return (if (words.last() == "o'clock") words.dropLast(1) else words) + meridiem
    }

    private fun clock(text: String): List<String>? {
        val parts = text.split(':')
        if (parts.size != 2 || !parts.all { it.isNotEmpty() && it.all { c -> c in '0'..'9' } }) return null
        val left = parts[0].toULongOrNull() ?: return null
        val right = parts[1].toULongOrNull() ?: return null
        val hour = NumberSpeller.integerWords(parts[0], yearReading = false)
        val clockHour = parts[0].length <= 2 && left <= 24uL
        if (parts[1].length == 2 && clockHour) {
            if (right == 0uL) return hour + "o'clock"
            if (right < 10uL) return hour + "oh" + NumberSpeller.digitWord(parts[1].last())!!
        }
        return hour + NumberSpeller.integerWords(right.toString(), yearReading = false)
    }

    private class Denominator(
        val one: String,
        val many: String?,
    )

    private val denominators =
        mapOf(
            2uL to Denominator("half", "halves"),
            3uL to Denominator("third", "thirds"),
            4uL to Denominator("quarter", "quarters"),
            5uL to Denominator("fifth", "fifths"),
            6uL to Denominator("sixth", "sixths"),
            7uL to Denominator("seventh", null),
            8uL to Denominator("eighth", "eighths"),
            9uL to Denominator("ninth", "ninths"),
            10uL to Denominator("tenth", "tenths"),
        )

    /**
     * "1/2" is a half; "1/8" is an eighth; "3/4" is three quarters; "5/16" is five over sixteen;
     * "24/7" is twenty four seven. A score or rating reads "out of": the top is at least the
     * bottom ("10/10"), the bottom is 5, 10 or 100 ("7/10", "4/5"), or the top is a decimal
     * ("4.5/5"). One slash, digits on the right.
     */
    fun fraction(text: String): List<String>? {
        val parts = text.split('/')
        if (parts.size != 2 || parts[1].isEmpty() || !parts[1].all { it in '0'..'9' }) return null
        val bottom = parts[1].toULongOrNull() ?: return null
        val topWords = NumberSpeller.numberWords(parts[0], yearReading = false) ?: return null
        val bottomWords = NumberSpeller.integerWords(parts[1], yearReading = false)
        val top = parts[0].toULongOrNull() ?: return topWords + listOf("out", "of") + bottomWords // "4.5/5"
        if (top == 24uL && bottom == 7uL) return topWords + bottomWords
        val name = denominators[bottom]
        if (top == 1uL && name != null) {
            return listOf(if (name.one.first() in "aeiou") "an" else "a", name.one)
        }
        if (bottom > 0uL && (top >= bottom || bottom == 5uL || bottom == 10uL || bottom == 100uL)) {
            return topWords + listOf("out", "of") + bottomWords
        }
        if (name != null && top < 100uL && name.many != null) return topWords + name.many
        return topWords + "over" + bottomWords
    }

    /** The word between two numbers joined by a dash: "4-7", "1990 to 2000". */
    const val rangeWord = "to"

    // MARK: Versions

    /**
     * "v1.2.3" is version one point two point three; "1.2.3" (two or more dots) is one point two
     * point three. A lowercase v only; "2.5" stays a decimal.
     */
    fun version(text: String): List<String>? {
        var body = text
        var prefix = emptyList<String>()
        if (body.startsWith("v")) {
            body = body.drop(1)
            prefix = listOf("version")
        }
        val parts = body.split('.')
        if (!parts.all { it.isNotEmpty() && it.all { c -> c in '0'..'9' } }) return null
        // A bare triple needs short parts: "15.11.2026" is a date, "192.168.1.1" an address.
        if (prefix.isEmpty() && !(parts.size >= 3 && parts.all { it.length <= 2 })) return null
        val words = ArrayList<String>(prefix)
        for ((index, part) in parts.withIndex()) {
            if (index > 0) words.add("point")
            words += NumberSpeller.integerWords(part, yearReading = false)
        }
        return words
    }

    // MARK: Roman numerals

    private val romanDigits = mapOf('I' to 1, 'V' to 5, 'X' to 10, 'L' to 50, 'C' to 100, 'D' to 500, 'M' to 1000)

    /** The value of a canonical uppercase Roman numeral (1 to 3999), else null. */
    fun romanValue(text: String): Int? {
        if (text.isEmpty() || !text.all { it in romanDigits }) return null
        val digits = text.map { romanDigits.getValue(it) }
        var total = 0
        for ((index, value) in digits.withIndex()) {
            if (index + 1 < digits.size && value < digits[index + 1]) total -= value else total += value
        }
        if (total !in 1..3999 || romanString(total) != text) return null
        return total
    }

    private val romanTable =
        listOf(
            1000 to "M",
            900 to "CM",
            500 to "D",
            400 to "CD",
            100 to "C",
            90 to "XC",
            50 to "L",
            40 to "XL",
            10 to "X",
            9 to "IX",
            5 to "V",
            4 to "IV",
            1 to "I",
        )

    private fun romanString(value: Int): String {
        var rest = value
        val out = StringBuilder()
        for ((amount, glyphs) in romanTable) {
            while (rest >= amount) {
                out.append(glyphs)
                rest -= amount
            }
        }
        return out.toString()
    }

    /** Words that put a cardinal numeral after them: "Psalm XXIII", "Book IV", "World War II". */
    private val cardinalCues =
        setOf(
            "psalm",
            "psalms",
            "book",
            "chapter",
            "part",
            "volume",
            "vol",
            "act",
            "scene",
            "section",
            "article",
            "appendix",
            "phase",
            "war",
            "canto",
            "stage",
            "bowl",
            "episode",
            "season",
            "table",
            "plate",
            "tome",
            "class",
            "level",
            "tier",
            "grade",
        )

    /** Names that take a regnal ordinal: "Henry VIII" is Henry the eighth. */
    private val regnalNames =
        setOf(
            "henry",
            "edward",
            "george",
            "william",
            "elizabeth",
            "charles",
            "james",
            "richard",
            "louis",
            "mary",
            "anne",
            "victoria",
            "peter",
            "catherine",
            "philip",
            "frederick",
            "alexander",
            "nicholas",
            "pius",
            "leo",
            "gregory",
            "benedict",
            "paul",
            "innocent",
            "clement",
            "john",
            "urban",
            "boniface",
            "ramesses",
            "ramses",
            "napoleon",
            "constantine",
            "ivan",
            "gustav",
            "gustavus",
            "christian",
            "olaf",
            "harald",
            "haakon",
            "carl",
            "ludwig",
            "wilhelm",
            "otto",
            "francis",
            "ferdinand",
            "isabella",
            "juan",
            "alfonso",
            "pedro",
            "joseph",
            "leopold",
            "rudolf",
            "david",
            "robert",
            "kenneth",
            "duncan",
            "harold",
            "stephen",
            "matilda",
        )

    /**
     * A Roman numeral read only after a cue: a regnal name gives "the eighth", a cardinal cue
     * gives "twenty three", "Elements" gives "book one". No cue, no reading: the pronoun "I",
     * "CD", "Vitamin D" stay as written. A lone C, D, L or M is a label ("Appendix C"). A lone
     * "I" is the pronoun far more often, so it needs a capitalised cue AND no lowercase word
     * after it but "of" ("Henry I.", "Part I of"). A lone X after a cardinal cue is a
     * placeholder ("Section X"); a lone V or X before "." and a capitalised word is a middle
     * initial ("Charles V. Smith"); a regnal number stays under 40.
     */
    fun roman(
        text: String,
        previous: String?,
        next: String? = null,
        followedByInitialStop: Boolean = false,
    ): List<String>? {
        if (previous == null || text.isEmpty() || text[0] !in "IVXLCDM") return null
        val value = romanValue(text) ?: return null
        if (text.length == 1 && text !in setOf("I", "V", "X")) return null
        if (text.length == 1 && followedByInitialStop) return null
        if (text == "I") {
            if (Graphemes.split(previous).firstOrNull()?.isGraphemeUppercase != true) return null
            if (next != null && Graphemes.split(next).firstOrNull()?.isGraphemeLowercase == true &&
                next.lowercase() != "of"
            ) {
                return null
            }
        }
        val cue = previous.lowercase()
        val cardinal = NumberSpeller.integerWords(value.toString(), yearReading = false)
        if (cue == "elements") return listOf("book") + cardinal
        if (cue in regnalNames) {
            if (value >= 40) return null
            return listOf("the") + (ordinalized(cardinal) ?: cardinal)
        }
        if (cue in cardinalCues && text != "X") return cardinal
        return null
    }

    /** Euclid's "Elements I.47": book one, proposition forty seven (the comma is a pause). */
    fun euclid(
        book: String,
        proposition: String,
    ): List<String>? {
        val value = romanValue(book)
        if (value == null || proposition.isEmpty() || !proposition.all { it in '0'..'9' }) return null
        val bookWords = NumberSpeller.integerWords(value.toString(), yearReading = false)
        return listOf("book") + bookWords + listOf(",", "proposition") +
            NumberSpeller.integerWords(proposition, yearReading = false)
    }

    // MARK: Year or count

    private val months =
        setOf(
            "january",
            "february",
            "march",
            "april",
            "may",
            "june",
            "july",
            "august",
            "september",
            "october",
            "november",
            "december",
            "jan",
            "feb",
            "mar",
            "apr",
            "jun",
            "jul",
            "aug",
            "sep",
            "sept",
            "oct",
            "nov",
            "dec",
        )
    private val yearCues = setOf("year", "circa", "c", "ca")
    private val eras = setOf("bc", "ad", "bce", "ce")

    /** Words that follow a year more often than a count ("in 1984 the", "1984 was"). */
    private val functionWords =
        setOf(
            "and",
            "or",
            "but",
            "to",
            "was",
            "is",
            "were",
            "are",
            "when",
            "the",
            "a",
            "an",
            "in",
            "on",
            "at",
            "for",
            "with",
            "that",
            "which",
            "as",
            "so",
            "it",
            "he",
            "she",
            "they",
            "we",
            "i",
            "you",
            "had",
            "has",
            "have",
            "saw",
            "until",
            "till",
            "by",
            "from",
            "of",
            "after",
            "before",
            "during",
            "while",
            "where",
            "who",
            "then",
            "onwards",
            "onward",
            "if",
            "be",
            "been",
            "will",
            "would",
            "could",
            "this",
            "these",
            "those",
            "his",
            "her",
            "its",
            "their",
            "our",
            "my",
        )

    /** Words before a number that make it a year ("in 1984", "since 2019"). */
    private val yearPrepositions =
        setOf(
            "in",
            "since",
            "by",
            "until",
            "till",
            "from",
            "during",
            "before",
            "after",
            "around",
            "circa",
        )

    /**
     * Whether a year-shaped number (1100 to 2099) reads as a year. A year when an era follows or
     * a month, year cue or year preposition leads. Otherwise only a plausible year (up to 2030)
     * standing alone, before a function word or before a capitalised name reads as one
     * ("It was 1984.", "1066 William"); "2048." and "1500 people" are counts, and so is a number
     * before an all-caps unit ("1500 MB", "1600 MHz").
     */
    fun readsAsYear(
        value: Long,
        previous: String?,
        next: String?,
    ): Boolean {
        if (next != null && next.lowercase() in eras) return true
        if (previous != null) {
            val cue = previous.lowercase()
            if (cue in months || cue in yearCues || cue in yearPrepositions) return true
        }
        if (value > 2030) return false
        if (next == null) return true
        val letters = Graphemes.split(next)
        val first = letters.firstOrNull() ?: return true
        if (first.isGraphemeUppercase) {
            // A title-case name follows a year; an all-caps or mixed unit follows a count.
            return letters.drop(1).all { it.isGraphemeLowercase }
        }
        return next.lowercase() in functionWords
    }
}
