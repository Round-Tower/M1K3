package app.m1k3.ai.domain.tts.g2p

// Signed: Kev + claude-sonnet-5.5, 2026-12-04, Confidence 0.8. A port of the Mac app's Swift
// (macos/Sources/M1K3Kokoro), written in a subagent of the session that reviewed it; the model
// is the one its commit trailer names. Prior: none (new file).
// Review: Kev + claude-fable-5.2, 2026-12-04. Run against the Swift sources compiled standalone:
// the same model tokens on 25 lines the port's author never saw. The audio is unheard.

/**
 * Pure grapheme to phoneme to token mapping for the Kokoro model (backend-agnostic: the same
 * vocab ids feed the Mac's MLX path and the Android ONNX path). Splits text into words
 * (looked up in a pronunciation dictionary) and punctuation (mapped to the model's vocab
 * tokens), assembling the token sequence Kokoro expects: per-word phonemes joined by the
 * space token, punctuation attached directly, wrapped in `[0 ... 0]` pad tokens by
 * [modelTokens].
 *
 * The DICTIONARY is data (misaki-gb, Apache 2.0; see [KokoroDictionary]); the assembly logic
 * here is the tested part. The fallback chain for a word the dictionary lacks is: house
 * lexicon, case rescue, inflection, compound split, acronym spell-out, letter-to-sound, then
 * silence. Digit runs, signs, currency, times, fractions, versions, ranges and Roman numerals
 * are read the way people say them ([SpokenNumbers]).
 *
 * Port of `macos/Sources/M1K3Kokoro/KokoroG2P.swift`. Swift walks `Character`s (grapheme
 * clusters); this walks cluster strings from [Graphemes], so run boundaries, `count` and
 * `dropLast` agree with the Mac. Text ranges are UTF-16 offsets either way. Swift compares
 * strings by canonical equivalence (a decomposed "e" + U+0301 equals a precomposed "e-acute"
 * in a dictionary lookup); Kotlin does not, so callers who may hold decomposed text should
 * NFC-normalise first (`java.text.Normalizer` on Android). The shipped dictionary has only
 * ASCII keys, so this only affects words that would be out of vocabulary anyway.
 *
 * ```kotlin
 * val g2p = KokoroG2P.fromInflated(inflatedDictionaryBytes)
 * val tokens = g2p.phonemeTokens("Hello world.")   // style row = tokens.size
 * val modelInput = g2p.modelTokens("Hello world.") // [0] + tokens + [0]
 * ```
 *
 * @param dictionary word to phoneme token ids, keyed as misaki-gb writes it (case kept).
 * @param punctuation text-facing punctuation (one grapheme each) to vocab token. Prosody marks
 *   are intentionally excluded: they come from the phonemiser, not raw text.
 */
class KokoroG2P(
    private val dictionary: Map<String, IntArray>,
    private val punctuation: Map<String, Int> = DEFAULT_PUNCTUATION,
) {
    /**
     * Phoneme tokens WITHOUT the pad wrap. Its `size` is the index into the voice style array, so
     * it is capped at [MAX_TOKENS] on a word boundary.
     */
    fun phonemeTokens(text: String): List<Int> = assemble(text, MAX_TOKENS).tokens

    /**
     * Word-boundary-annotated assembly for a karaoke word-timing estimator. UNCAPPED: chunking
     * ([SpeechChunker]) owns the 510 limit; capping here would silently truncate long answers.
     */
    fun annotatedTokens(text: String): G2PResult = assemble(text, null)

    /** Model input tokens: `[pad] + phonemes + [pad]`. */
    fun modelTokens(text: String): List<Int> = listOf(PAD) + phonemeTokens(text) + listOf(PAD)

    /** What a [Resolution] carries out of the fallback chain. */
    private class Resolution(
        val tokens: List<Int>?,
        val source: G2PSource,
        val pendingUnit: List<String> = emptyList(),
    )

    /** A sign or currency symbol that belongs to the number after it. */
    private sealed interface NumericPrefix {
        data object Minus : NumericPrefix

        data class Currency(
            val symbol: Char,
        ) : NumericPrefix
    }

    /** One maximal word run plus any unit suffix it absorbed. */
    private class WordRun(
        val text: String, // original case, units excluded
        val unitWords: List<String>, // "%" / "°C" / "°F" / "°" as speakable words
        val containsDigit: Boolean,
        val end: Int, // exclusive cluster index after run + unit
        val utf16Count: Int, // run + unit, for the text range
    )

    /**
     * The one walker behind both APIs. Walks the ORIGINAL string (case preserved, lowercasing
     * only each extracted word for dictionary lookup) so word text ranges are exact by
     * construction, tracking a running UTF-16 offset. It carries one word of context each way
     * (the previous word run, reset by punctuation, and a peek at the next) for the rules that
     * need it ("1500 people" is a count, "Henry VIII" a king), reads a leading sign or currency
     * symbol into the number it qualifies, and speaks a dash between two numbers as "to".
     */
    private fun assemble(
        text: String,
        cap: Int?,
    ): G2PResult {
        val tokens = ArrayList<Int>()
        val words = ArrayList<G2PWord>()
        val sources = ArrayList<G2PSource>()
        var prevWasToken = false
        var offset = 0 // running UTF-16 offset into the original text
        val chars = Graphemes.split(text)
        val charCount = chars.size
        var index = 0
        var previousWord: String? = null
        var pendingUnit: List<String> = emptyList() // "£5 million": "pounds" waits for "million"

        /** Appends one caption word; false when the cap stops the walk. */
        fun emit(
            toks: List<Int>?,
            textRange: IntSpan,
            source: G2PSource,
        ): Boolean {
            if (toks.isNullOrEmpty()) {
                // OOV: no phonemes, no space. An empty token range at the current position
                // keeps the word addressable for timing.
                words.add(G2PWord(textRange, IntSpan(tokens.size, tokens.size)))
                sources.add(G2PSource.SILENT)
                return true
            }
            val needed = (if (prevWasToken) 1 else 0) + toks.size
            if (cap != null && tokens.size + needed > cap) return false
            if (prevWasToken) tokens.add(SPACE)
            val tokenStart = tokens.size
            tokens.addAll(toks)
            words.add(G2PWord(textRange, IntSpan(tokenStart, tokens.size)))
            sources.add(source)
            prevWasToken = true
            return true
        }

        while (index < charCount) {
            val char = chars[index]
            val prefix = numericPrefix(chars, index)
            if (prefix != null || char.isGraphemeLetter || char.isGraphemeAsciiDigit) {
                val runStart = if (prefix == null) index else index + 1
                val run = scanRun(chars, runStart, previousWord)
                val width = (if (prefix == null) 0 else char.length) + run.utf16Count
                val textRange = IntSpan(offset, offset + width)
                index = run.end
                offset += width
                val next = peekWord(chars, run.end)
                val waiting = pendingUnit // set by the previous run only when THIS run is its scale word
                // "Charles V. Smith": a letter, a stop, a space and a capital is an initial.
                val initialStop =
                    run.end + 2 < chars.size && chars[run.end] == "." &&
                        chars[run.end + 1] == " " && chars[run.end + 2].isGraphemeUppercase
                val resolved = resolveTokens(run, prefix, previousWord, next, initialStop)
                pendingUnit = resolved.pendingUnit
                val base = resolved.tokens
                val unit = if (waiting.isNotEmpty() && base != null) joinedTokens(waiting) else null
                val toks = if (base != null && unit != null) base + SPACE + unit else base
                if (!emit(toks, textRange, resolved.source)) break
                previousWord = run.text
            } else {
                val dashWord = dashWord(chars, index)
                if (dashWord != null) {
                    val width = char.length
                    if (!emit(joinedTokens(listOf(dashWord)), IntSpan(offset, offset + width), G2PSource.NUMBER)) break
                    offset += width
                    index++
                    previousWord = dashWord
                } else if (char == " " || char == "\n" || char == "\t" || char == "\r") {
                    offset += 1 // whitespace: implicit space, emitted only before the next word
                    index++
                } else if (punctuation[char] != null) {
                    if (cap != null && tokens.size + 1 > cap) break
                    tokens.add(punctuation.getValue(char))
                    prevWasToken = true
                    offset += char.length
                    index++
                    previousWord = null
                    pendingUnit = emptyList()
                } else {
                    offset += char.length // unknown character: skip
                    index++
                }
            }
        }
        return G2PResult(tokens, words, sources)
    }

    // MARK: Signs, ranges and runs

    /**
     * "-5" / U+2212 + "5" at the start of a number (not between two: that's a range or a
     * subtraction), and "£5" / "$20" / "€3.50".
     */
    private fun numericPrefix(
        chars: List<String>,
        index: Int,
    ): NumericPrefix? {
        val char = chars[index]
        if (index + 1 >= chars.size || !chars[index + 1].isGraphemeAsciiDigit) return null
        if (char.length == 1 && SpokenNumbers.isCurrencySymbol(char[0])) return NumericPrefix.Currency(char[0])
        if (char != "-" && char != MINUS) return null
        if (index == 0) return NumericPrefix.Minus
        val before = chars[index - 1]
        return if (before.isGraphemeWhitespace || before in MINUS_LEADERS) NumericPrefix.Minus else null
    }

    /**
     * The word a dash speaks between two numbers: "to" for a range ("4-7", "1990-2000",
     * "1990 - 2000"), "minus" for U+2212 ("10-3"). A chain of separators (an ISO date,
     * "10:30-11:00") is left as it was.
     */
    private fun dashWord(
        chars: List<String>,
        index: Int,
    ): String? {
        val char = chars[index]
        if (char != "-" && char != EN_DASH && char != MINUS) return null
        if (index > 0 && index + 1 < chars.size &&
            chars[index - 1].isGraphemeAsciiDigit && chars[index + 1].isGraphemeAsciiDigit
        ) {
            if (separatorCount(chars, index) != 1) return null
            if (char == MINUS) return "minus"
            return if (isPlainRange(chars, index)) SpokenNumbers.rangeWord else null
        }
        // A spaced en dash between two numbers: "1990 - 2000".
        if (char != EN_DASH || index < 2 || chars[index - 1] != " " || !chars[index - 2].isGraphemeAsciiDigit ||
            index + 2 >= chars.size || chars[index + 1] != " " || !chars[index + 2].isGraphemeAsciiDigit
        ) {
            return null
        }
        return SpokenNumbers.rangeWord
    }

    /**
     * "4-7" and "1990-2000" are ranges; "x86-64", "COVID-19", "1-800-FLOWERS" and a phone's
     * "123-4567" are not: both sides are bare digit runs (no letter or dash touching them), and a
     * hyphen never joins three digits to four.
     */
    private fun isPlainRange(
        chars: List<String>,
        dash: Int,
    ): Boolean {
        var lower = dash
        while (lower > 0 && chars[lower - 1].isGraphemeAsciiDigit) lower--
        var upper = dash + 1
        while (upper < chars.size && chars[upper].isGraphemeAsciiDigit) upper++
        if (lower > 0 && (chars[lower - 1].isGraphemeLetter || chars[lower - 1] == "-")) return false
        if (upper < chars.size && (chars[upper].isGraphemeLetter || chars[upper] == "-")) return false
        if (chars[dash] == "-" && dash - lower == 3 && upper - dash - 1 == 4) return false
        return true
    }

    /**
     * How many separators sit between digits in the numeric chain around [index] (digits, '.',
     * ',' and separators): 1 for "4-7" or "10:30", 2 for "2026-11-15".
     */
    private fun separatorCount(
        chars: List<String>,
        index: Int,
    ): Int {
        fun inChain(char: String) = char.isGraphemeAsciiDigit || char == "." || char == "," || char in SEPARATORS
        var lower = index
        while (lower > 0 && inChain(chars[lower - 1])) lower--
        var upper = index
        while (upper + 1 < chars.size && inChain(chars[upper + 1])) upper++
        var count = 0
        for (position in lower..upper) {
            if (chars[position] in SEPARATORS && position > lower && position < upper &&
                chars[position - 1].isGraphemeAsciiDigit && chars[position + 1].isGraphemeAsciiDigit
            ) {
                count++
            }
        }
        return count
    }

    /**
     * Whether a ':' or '/' at [separator] may join its run: the left side is digits (a '/' also
     * takes one decimal point: "4.5/5"), and the right side's digits end the run or run into
     * letters (am/pm), never into another '.' or ',' and digit ("3:16,17", "1.5:1" and "4.5/5.5"
     * stop at the separator).
     */
    private fun joinsCleanly(
        chars: List<String>,
        runStart: Int,
        separator: Int,
    ): Boolean {
        val left = chars.subList(runStart, separator)
        val dots = left.count { it == "." }
        if (left.contains(",") || !(dots == 0 || (chars[separator] == "/" && dots == 1))) return false
        var end = separator + 1
        while (end < chars.size && chars[end].isGraphemeAsciiDigit) end++
        if (end + 1 < chars.size && (chars[end] == "." || chars[end] == ",") &&
            chars[end + 1].isGraphemeAsciiDigit
        ) {
            return false
        }
        return true
    }

    /** The next word after [end], past spaces only (any punctuation in between gives null). */
    private fun peekWord(
        chars: List<String>,
        end: Int,
    ): String? {
        var index = end
        while (index < chars.size && (chars[index] == " " || chars[index] == "\t")) index++
        val word = StringBuilder()
        while (index < chars.size && (chars[index].isGraphemeLetter || chars[index] == "'")) {
            word.append(chars[index])
            index++
        }
        return if (word.isEmpty()) null else word.toString()
    }

    /**
     * Maximal run: letters, ASCII digits, internal apostrophes, and '.'/',' flanked by digits
     * (decimals, grouping commas). A digit-containing run absorbs a trailing %, degree-C,
     * degree-F or degree sign into the SAME run so "15°C" is one word for timing. One ':' or
     * '/' between digits joins the run ("10:30", "3/4") when it is the chain's only separator,
     * and after "Elements" a Roman numeral takes its proposition ("I.47").
     */
    private fun scanRun(
        chars: List<String>,
        start: Int,
        previous: String?,
    ): WordRun {
        var end = start
        var utf16Count = 0
        var containsDigit = false
        var containsLetter = false
        while (end < chars.size) {
            val runChar = chars[end]
            val digitBefore = end > start && chars[end - 1].isGraphemeAsciiDigit
            val digitAfter = end + 1 < chars.size && chars[end + 1].isGraphemeAsciiDigit
            if (runChar.isGraphemeLetter || runChar == "'") {
                containsLetter = true
            } else if (runChar.isGraphemeAsciiDigit) {
                containsDigit = true
            } else if (runChar == "." || runChar == ",") {
                val euclid =
                    runChar == "." && digitAfter && previous?.lowercase() == "elements" &&
                        SpokenNumbers.romanValue(chars.subList(start, end).joinToString("")) != null
                if (!((digitBefore && digitAfter) || euclid)) break
            } else if (runChar == ":" || runChar == "/") {
                if (!(
                        digitBefore && digitAfter && !containsLetter &&
                            separatorCount(chars, end) == 1 && joinsCleanly(chars, start, end)
                    )
                ) {
                    break
                }
            } else {
                break
            }
            utf16Count += runChar.length
            end++
        }
        val text = chars.subList(start, end).joinToString("")
        var unitWords = emptyList<String>()
        if (containsDigit && end < chars.size) {
            if (chars[end] == "%") {
                unitWords = listOf("percent")
                utf16Count += 1
                end++
            } else if (chars[end] == "°") {
                utf16Count += 1
                end++
                if (end < chars.size && (chars[end] == "C" || chars[end] == "c")) {
                    unitWords = listOf("celsius")
                    utf16Count += 1
                    end++
                } else if (end < chars.size && (chars[end] == "F" || chars[end] == "f")) {
                    unitWords = listOf("fahrenheit")
                    utf16Count += 1
                    end++
                } else {
                    unitWords = listOf("degree") // "degrees" is absent from the dict
                }
            }
        }
        return WordRun(text, unitWords, containsDigit, end, utf16Count)
    }

    // MARK: Fallback chain

    /**
     * Fallback chain: dictionary, house lexicon, case rescue, inflection, compound, acronym
     * spell-out, letter-to-sound, then null (silent skip). Expansions join their words with the
     * space token so one run yields one contiguous token span. Letter-to-sound is deliberately
     * LAST: it can only ever replace what used to be silence.
     */
    private fun resolveTokens(
        run: WordRun,
        prefix: NumericPrefix?,
        previous: String?,
        next: String?,
        initialStop: Boolean,
    ): Resolution {
        if (run.containsDigit) return resolveDigitRun(run, prefix, previous, next)
        SpokenNumbers.roman(run.text, previous, next, initialStop)?.let {
            return Resolution(joinedTokens(it), G2PSource.ROMAN)
        }
        val raw = run.text.lowercase()
        lookup(raw)?.let { return Resolution(it, G2PSource.DICTIONARY) }
        houseTokens(raw)?.let { return Resolution(it, G2PSource.HOUSE) }
        casedLookup(run.text, raw)?.let { return Resolution(it, G2PSource.CASED) }
        inflectedTokens(raw)?.let { return Resolution(it, G2PSource.INFLECTION) }
        compoundTokens(raw)?.let { return Resolution(it, G2PSource.COMPOUND) }
        // A run that should be spelled out STOPS here, spoken or not: letter-to-sound never
        // guesses at "zzzqx" (an empty hit is a silent word).
        if (shouldSpellOut(run.text)) {
            return Resolution(spellOutTokens(run.text, emptyList()) ?: emptyList(), G2PSource.SPELL_OUT)
        }
        LetterToSound.tokens(raw)?.let { return Resolution(it, G2PSource.LETTER_TO_SOUND) }
        return Resolution(null, G2PSource.SILENT)
    }

    private fun resolveDigitRun(
        run: WordRun,
        prefix: NumericPrefix?,
        previous: String?,
        next: String?,
    ): Resolution {
        // House names first: "M1K3" is pronounced "Mike", not spelled out. Only when no unit or
        // sign rode the run; "15°C" never reaches the lexicon.
        if (run.unitWords.isEmpty() && prefix == null) {
            houseTokens(run.text.lowercase())?.let { return Resolution(it, G2PSource.HOUSE) }
        }
        if (prefix is NumericPrefix.Currency && run.unitWords.isEmpty()) {
            val scaled = next?.let { SpokenNumbers.isScaleWord(it) } ?: false
            val money = SpokenNumbers.currency(prefix.symbol, run.text, scaled)
            if (money != null) {
                if (scaled) return Resolution(joinedTokens(money.amount), G2PSource.NUMBER, pendingUnit = money.unit)
                return Resolution(joinedTokens(money.all), G2PSource.NUMBER)
            }
        }
        val sign = if (prefix == NumericPrefix.Minus) listOf("minus") else emptyList()
        val words = numericWords(run, signed = sign.isNotEmpty(), previous, next)
        if (words != null) return Resolution(joinedTokens(sign + words + run.unitWords), G2PSource.NUMBER)
        // Mixed alphanumeric ("V2X7"): spell out per character.
        return Resolution(spellOutTokens(run.text, run.unitWords, sign), G2PSource.SPELL_OUT)
    }

    /** The readings of a digit run, most specific first; null means spell it out. */
    private fun numericWords(
        run: WordRun,
        signed: Boolean,
        previous: String?,
        next: String?,
    ): List<String>? {
        val text = run.text
        SpokenNumbers.ordinal(text)?.let { return it }
        if (text.contains(":")) return SpokenNumbers.colon(text)
        if (text.contains("/")) return SpokenNumbers.fraction(text)
        SpokenNumbers.version(text)?.let { return it }
        val dot = text.indexOf('.')
        if (previous?.lowercase() == "elements" && dot >= 0) {
            SpokenNumbers.euclid(book = text.substring(0, dot), proposition = text.substring(dot + 1))?.let { return it }
        }
        // A year needs a year's context: "1500 people" is a count; an amount with a sign or a
        // unit ("-1500", "2000%") is never a year.
        val year =
            !signed && run.unitWords.isEmpty() &&
                SpokenNumbers.readsAsYear(parseClamped(text), previous, next)
        return NumberSpeller.numberWords(text, yearReading = year)
    }

    /** Swift's `UInt64(text) ?? 0`, clamped into a Long (only the year band matters). */
    private fun parseClamped(text: String): Long {
        val value = text.toULongOrNull() ?: return 0
        return if (value > Long.MAX_VALUE.toULong()) Long.MAX_VALUE else value.toLong()
    }

    /** House-lexicon lookup with the same apostrophe trim as [lookup], so "Kev's" resolves its base via inflection. */
    private fun houseTokens(word: String): List<Int>? {
        HouseLexicon.tokens(word)?.let { return it }
        val trimmed = word.trim('\'')
        return if (trimmed != word) HouseLexicon.tokens(trimmed) else null
    }

    // MARK: Inflection fallback

    /**
     * Speak an OOV inflected form by resolving its base and appending the suffix phoneme the
     * dictionary lacked (it carries bases and many "-ing" forms but not "-s"/"-es" or "-ed").
     * One contiguous span (one karaoke word).
     */
    private fun inflectedTokens(word: String): List<Int>? {
        val chars = Graphemes.split(word)
        if (chars.size <= 2) return null

        fun head(drop: Int) = chars.subList(0, chars.size - drop).joinToString("")

        // "-ies" plural of a -y word: tries is try, babies is baby.
        if (word.endsWith("ies") && chars.size > 3) {
            resolveBase(head(3) + "y")?.let { return it + pluralSuffix(it.lastOrNull()) }
        }
        // Sibilant "-es": kisses is kiss, washes is wash, boxes is box (syllabic /ɪz/).
        if (word.endsWith("es") && chars.size > 3) {
            val base = resolveBase(head(2))
            if (base != null && (base.lastOrNull() ?: -1) in SIBILANT_FINALS) return base + PHONEME_IZ
        }
        // General "-s": plays is play, cats is cat, makes is make.
        if (word.endsWith("s")) {
            resolveBase(head(1))?.let { return it + pluralSuffix(it.lastOrNull()) }
        }
        // "-ed": play+ed is play, bake+d is bake (silent e). Prefer the longer base.
        if (word.endsWith("ed") && chars.size > 3) {
            val candidate =
                listOf(head(2), head(1))
                    .mapNotNull { stem -> resolveBase(stem)?.let { stem.graphemeCount() to it } }
                    .maxByOrNull { it.first }
            if (candidate != null) return candidate.second + pastSuffix(candidate.second.lastOrNull())
        }
        return null
    }

    /**
     * Base tokens via the dictionary or house lexicon, falling back to a compound split (so
     * "keyboards" is key + board, then /z/). Deliberately NO letter-to-sound here: an OOV name
     * ending in s is better guessed WHOLE than split into a guessed base plus a plural. null for
     * stems too short to be real.
     */
    private fun resolveBase(stem: String): List<Int>? {
        if (stem.graphemeCount() < 2) return null
        return lookup(stem) ?: houseTokens(stem) ?: lookup(titleCased(stem)) ?: compoundTokens(stem)
    }

    /**
     * The case rescue: misaki-gb keys 4,306 words only with capitals ("I'm", "Abuja",
     * "Alzheimer's", "iOS"), which a lowercased lookup can never reach. Tried AFTER the lowercase
     * hit and the house lexicon, so every dictionary or house hit keeps its tokens. The word as
     * written first ("iOS", "ASEAN"), then title case ("i'm" becomes "I'm").
     */
    private fun casedLookup(
        original: String,
        lowered: String,
    ): List<Int>? {
        if (original != lowered) lookup(original)?.let { return it }
        val title = titleCased(lowered)
        if (title != original && title != lowered) lookup(title)?.let { return it }
        return null
    }

    /** First grapheme upper, the rest as given (lowercase in every caller). */
    private fun titleCased(word: String): String {
        val chars = Graphemes.split(word)
        if (chars.isEmpty()) return word
        return chars[0].uppercase() + chars.subList(1, chars.size).joinToString("")
    }

    private fun pluralSuffix(last: Int?): List<Int> =
        when {
            last == null -> listOf(PHONEME_Z)

            last in SIBILANT_FINALS -> PHONEME_IZ

            // /ɪz/
            last in VOICELESS_FOR_PLURAL -> listOf(PHONEME_S)

            // /s/
            else -> listOf(PHONEME_Z) // /z/
        }

    private fun pastSuffix(last: Int?): List<Int> =
        when {
            last == null -> listOf(PHONEME_D)

            last in TD_FINALS -> PHONEME_ID

            // /ɪd/
            last in VOICELESS_FOR_PAST -> listOf(PHONEME_T)

            // /t/
            else -> listOf(PHONEME_D) // /d/
        }

    // MARK: Compound fallback

    /**
     * An OOV word that fully decomposes into KNOWN dictionary words is spoken as those
     * sub-words ("grandmaster" is grand + master). The segmentation must be COMPLETE and each
     * piece at least [minSegment] clusters, so single-letter dictionary keys can't turn a word
     * into letter-soup and a word that doesn't cleanly decompose stays unresolved.
     */
    private fun compoundTokens(
        word: String,
        minSegment: Int = 3,
        maxSegments: Int = 3,
    ): List<Int>? {
        val segments = segment(Graphemes.split(word), minSegment, maxSegments)
        if (segments == null || segments.size < 2) return null
        return joinedTokens(segments)
    }

    /**
     * Full segmentation of [chars] into dictionary words, longest prefix first (so it prefers the
     * fewest, longest pieces). null if no complete cover exists within [maxSegments] using pieces
     * of at least [minSegment] clusters.
     */
    private fun segment(
        chars: List<String>,
        minSegment: Int,
        maxSegments: Int,
    ): List<String>? {
        if (chars.isEmpty()) return emptyList()
        if (maxSegments <= 0) return null
        var end = chars.size
        while (end >= minSegment) {
            val prefix = chars.subList(0, end).joinToString("")
            if (dictionary.containsKey(prefix)) {
                val rest = chars.subList(end, chars.size)
                if (rest.isEmpty()) return listOf(prefix)
                segment(rest, minSegment, maxSegments - 1)?.let { return listOf(prefix) + it }
            }
            end--
        }
        return null
    }

    // MARK: Spell-out

    /**
     * Spell-out is deliberately conservative: only runs that cannot plausibly be pronounced (no
     * vowels) or look like acronyms (short all-caps) are spelled; long pronounceable proper nouns
     * go to letter-to-sound rather than becoming letter soup.
     */
    private fun shouldSpellOut(original: String): Boolean {
        val letters = Graphemes.split(original)
        val hasVowel = Graphemes.split(original.lowercase()).any { it.length == 1 && it[0] in "aeiouy" }
        if (!hasVowel) return true
        return letters.size <= 5 && letters.all { it.isGraphemeUppercase }
    }

    /**
     * The words that speak one character: its letter NAME when the dictionary can say it,
     * otherwise the bare character. All-or-nothing per letter, so "w" never speaks as a bare
     * "double". The shipped dictionary has only 8 single-letter keys (a e i j k n r s), so names
     * are spelled as words it does contain.
     */
    private fun spelledWords(char: String): List<String> {
        val lowered = char.lowercase()
        val name = LETTER_NAMES[lowered]
        if (name != null && name.all { dictionary.containsKey(it) }) return name
        return listOf(lowered)
    }

    /** Per-character expansion: letters via their spoken names, digits via [NumberSpeller]. */
    private fun spellOutTokens(
        text: String,
        extraWords: List<String>,
        signWords: List<String> = emptyList(),
    ): List<Int>? {
        val words = ArrayList<String>(signWords)
        for (char in Graphemes.split(text)) {
            if (char.isGraphemeLetter) {
                words.addAll(spelledWords(char))
            } else {
                NumberSpeller.digitWord(char)?.let { words.add(it) }
            }
        }
        return joinedTokens(words + extraWords)
    }

    /**
     * Dictionary tokens for each word, joined by the space token. Words the dictionary lacks are
     * dropped; null when nothing resolved. A "," word is the comma's pause token, attached like
     * written punctuation (no space before it): the digit groups and the Euclid reference.
     */
    private fun joinedTokens(expansionWords: List<String>): List<Int>? {
        val out = ArrayList<Int>()
        var spoke = false
        for (word in expansionWords) {
            if (word == ",") {
                val comma = punctuation[","]
                if (comma != null) {
                    if (spoke) out.add(comma)
                    continue
                }
            }
            val toks = dictionary[word]
            if (toks == null || toks.isEmpty()) continue
            if (out.isNotEmpty()) out.add(SPACE)
            for (token in toks) out.add(token)
            spoke = true
        }
        return if (spoke) out else null
    }

    /**
     * Try the word as-is (keeps contractions like `don't`), then with surrounding apostrophes
     * trimmed (handles quote-wrapped words like `'hello'`).
     */
    private fun lookup(word: String): List<Int>? {
        dictionary[word]?.let { return it.asList() }
        val trimmed = word.trim('\'')
        if (trimmed != word) dictionary[trimmed]?.let { return it.asList() }
        return null
    }

    companion object {
        /** BOS/EOS pad token the model expects wrapping every input. */
        const val PAD = 0

        /** The vocab's space token, emitted between adjacent words. */
        const val SPACE = 16

        /** Model context limit on phoneme tokens (before the pad wrap). */
        const val MAX_TOKENS = 510

        /** Builds a G2P from the INFLATED dictionary bytes (see [KokoroDictionary] for the file format). */
        fun fromInflated(inflated: ByteArray): KokoroG2P = KokoroG2P(KokoroDictionary.parse(inflated))

        /** Text-facing punctuation to vocab token. */
        val DEFAULT_PUNCTUATION: Map<String, Int> =
            mapOf(
                ";" to 1,
                ":" to 2,
                "," to 3,
                "." to 4,
                "!" to 5,
                "?" to 6,
                "—" to 9,
                "…" to 10,
                "\"" to 11,
                "(" to 12,
                ")" to 13,
                "“" to 14,
                "”" to 15,
            )

        private const val MINUS = "−"
        private const val EN_DASH = "–"
        private val MINUS_LEADERS = setOf("(", "[", "{", "\"", "“", "'", "/")
        private val SEPARATORS = setOf(":", "/", "-", EN_DASH, MINUS)

        // Token ids are the Kokoro en-GB vocab: the allomorphy is real, not a guess.
        private const val PHONEME_Z = 68 // /z/
        private const val PHONEME_S = 61 // /s/
        private val PHONEME_IZ = listOf(102, 68) // /ɪz/
        private const val PHONEME_D = 46 // /d/
        private const val PHONEME_T = 62 // /t/
        private val PHONEME_ID = listOf(102, 46) // /ɪd/

        /** Stem-final phonemes that take the syllabic plural /ɪz/: s z ʃ ʒ ʧ ʤ. */
        private val SIBILANT_FINALS = setOf(61, 68, 131, 147, 133, 82)

        /** Voiceless non-sibilant stem finals (take /s/ for plural): p t k f θ. */
        private val VOICELESS_FOR_PLURAL = setOf(58, 62, 53, 48, 119)

        /** Voiceless stem finals (take /t/ for past, excluding t itself): p k f θ s ʃ ʧ. */
        private val VOICELESS_FOR_PAST = setOf(58, 53, 48, 119, 61, 131, 133)

        /** Stem finals that take the syllabic past /ɪd/: t d. */
        private val TD_FINALS = setOf(62, 46)

        /**
         * How each letter is NAMED aloud, en-GB ("zed", not "zee"; "aitch"). Every spelling was
         * probed against the shipped dictionary so none is silently dropped; "w" is two words
         * because `doubleyou` is not a key.
         */
        private val LETTER_NAMES: Map<String, List<String>> =
            mapOf(
                "a" to listOf("aye"),
                "b" to listOf("bee"),
                "c" to listOf("cee"),
                "d" to listOf("dee"),
                "e" to listOf("ee"),
                "f" to listOf("eff"),
                "g" to listOf("gee"),
                "h" to listOf("aitch"),
                "i" to listOf("eye"),
                "j" to listOf("jay"),
                "k" to listOf("kay"),
                "l" to listOf("el"),
                "m" to listOf("em"),
                "n" to listOf("en"),
                "o" to listOf("oh"),
                "p" to listOf("pee"),
                "q" to listOf("queue"),
                "r" to listOf("are"),
                "s" to listOf("ess"),
                "t" to listOf("tee"),
                "u" to listOf("you"),
                "v" to listOf("vee"),
                "w" to listOf("double", "you"),
                "x" to listOf("ex"),
                "y" to listOf("why"),
                "z" to listOf("zed"),
            )
    }
}
