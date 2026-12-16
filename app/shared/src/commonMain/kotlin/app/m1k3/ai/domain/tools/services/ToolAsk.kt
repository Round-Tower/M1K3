package app.m1k3.ai.domain.tools.services

import app.m1k3.ai.domain.tools.Tool

/**
 * Reads a plain ask of the phone from the person's own words: which tool, and what it was asked
 * to do. "Set a timer for 5 minutes" is `set_timer` with `minutes=5`; "what's my battery at" is
 * `get_battery_level`. Nothing here runs a tool.
 *
 * Why it exists: on Big (LiteRT) the brain wrote the tool call itself, in free text, before the
 * tool had run. On the first 90 messages of a blind set it handled 29 of 45 asks, answered four
 * with nothing at all, told the person it "can't control physical hardware", switched the torch
 * on for "how many lumens is a phone flashlight" and opened the browser for "do pharmacies open
 * on sundays" (docs/evals/2026-12-15-tool-asks).
 *
 * The rule is narrow on purpose, because a read here ACTS with no brain as a second gate:
 * - one clause of the message must be accounted for word by word as a command; a word left over
 *   means no read ("how long should I set a timer for rice" is not one);
 * - a refusal ("don't", "cancel"), a quotation or a second command anywhere means no read;
 * - a question is read only as a polite command ("can you open the camera?") or a reading;
 * - an alarm with no morning or evening to it ("half seven") is not read: it would be a guess.
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-15. Prior: none (new file).
 * Context: Kev: "Next up then pal - tool calling". Challenger first: act only on an imperative
 * with nothing left over, and score false actions on near-misses written without sight of this.
 * Confidence: 0.6. English only, and the phrasings are the ones a blind set and I thought of;
 * scores are in ToolAskBlindSetTest. Not yet heard on a phone, where speech-to-text has its own slips.
 * Review: Kev + claude-fable-5.2, 2026-12-16 — [leftToThePhone], [leftThings], [onlyWhenAsked].
 * The torch is no longer a tool on the phone (Kev: not a real use for an app like this). What
 * reads an ask for it is unchanged, so the blind set scores as before; the turn answers a read
 * one with a line of its own.
 */
object ToolAsk {
    data class Read(
        val toolId: String,
        val arguments: Map<String, String> = emptyMap(),
        /** True for a tool that only reads the phone (battery, volume); false for one that changes it. */
        val reads: Boolean = false,
    )

    /**
     * Under a message that names something the phone can do but was not read as a command: the
     * brain is told nothing was done. Without it Big answered a command it had not been given
     * the tool for with "Hey, I can set that timer for you. Six minutes on it now." and
     * "I can't actually control your device's physical flashlight"; neither was true.
     */
    const val UNREAD =
        "(Note for you: nothing on the phone was changed by this message, and you can't change it yourself in this reply. " +
            "If I'm asking for something to be done on the phone, tell me it wasn't done and to say it plainly, like \"set a timer for 5 minutes\". " +
            "If I'm not, ignore this note and just answer.)"

    fun unread(question: String): String = "$question\n\n$UNREAD"

    /** Said when a tool was wanted and nothing was done, in place of an empty answer. */
    const val NOT_DONE = "I didn't catch that as something to do on the phone, so nothing was changed. Say it plainly, like \"set a timer for 5 minutes\"."

    /**
     * What M1K3 says to an ask for something it leaves to the phone, or null for a tool it has.
     * The torch is one (Kev, 2026-12-16: "the light on/off ... isn't a real use case for an app
     * like this"): the ask is still read, so it gets this line and no brain is asked to do it and
     * says it did.
     */
    fun leftToThePhone(toolId: String): String? = LEFT_TO_THE_PHONE[toolId]

    /**
     * Under a message that names something left to the phone and was not read as an ask for it
     * ("ok I'm back inside you can turn the flashlight off"): the brain is told it cannot do it,
     * so it neither says it did nor is left guessing. A question about torches ignores the note.
     */
    fun leftNote(
        question: String,
        toolId: String,
    ): String = LEFT_NOTES[toolId]?.let { "$question\n\n$it" } ?: question

    /**
     * The tools left to the phone that [message] names, by the thing's own word ("torch", "flashlight").
     * With [alone], none when the message also names something M1K3 does do: "set a timer for 10 minutes
     * and turn the torch on" is not answered with the torch's line and no word of the timer.
     */
    fun leftThings(
        message: String,
        alone: Boolean = false,
    ): List<String> {
        val tokens = tidy(message.lowercase().replace(APOSTROPHES, "")).split(" ")
        val left = LEFT_THINGS.filter { (_, words) -> tokens.any { it in words } }
        if (alone && tokens.any { token -> token in THINGS && left.none { (_, words) -> token in words } }) return emptyList()
        return left.map { it.first }
    }

    /**
     * Whether [toolId] is a reading taken only when it is plainly asked for ([read]) and never
     * offered to the brain to call. The volume is: "volume" is too many things ("why is the ad
     * volume always louder than the show" came back "Couldn't check the volume.").
     */
    fun onlyWhenAsked(toolId: String): Boolean = toolId in ONLY_WHEN_ASKED

    /**
     * Whether a brain may be offered [tool] to call itself: not one that changes the phone (unless it asks the
     * person first), and not a reading taken only when plainly asked for. ADR 0014.
     */
    fun offeredToABrain(tool: Tool): Boolean =
        !(tool.category.changesThePhone && !tool.requiresConfirmation) && !onlyWhenAsked(tool.id)

    fun read(message: String): Read? {
        if (message.isBlank() || message.length > MAX_CHARS || QUOTES.containsMatchIn(message)) return null
        val lower = message.lowercase().replace(APOSTROPHES, "").replace(THANKS, " ")
        if (REFUSALS.containsMatchIn(lower)) return null
        val question = message.trimEnd().endsWith("?")
        // One clause is the ask. Every other must be nothing but manners, or a reason ("I can't
        // see a thing, put the torch on"): "set a timer for 5 minutes, no wait 10" set 5, and
        // "when it's dark, turn on the torch" acted now (review, 2026-12-15).
        val reads = mutableListOf<Read>()
        for (said in lower.split(CLAUSES)) {
            val (words, _) = plain(said)
            if (words.isEmpty()) continue
            val read = clause(said, question)
            if (read != null) {
                reads += read
                continue
            }
            if (!aside(tidy(said).split(" "))) return null
        }
        val read = reads.singleOrNull() ?: return null
        // The address is given back as typed: its path may be in capitals.
        return read.arguments["url"]?.let { url ->
            val at = message.indexOf(url, ignoreCase = true)
            if (at < 0) read else read.copy(arguments = read.arguments + ("url" to message.substring(at, at + url.length)))
        } ?: read
    }

    /**
     * Whether [message] reads as an order about something the phone can do that [read] could not
     * make out: it opens with a doing word ("set", "turn", "open") and names a timer, the torch,
     * the volume and the like. Such a message is answered with [NOT_DONE], not put to the brain,
     * which answered one with "I set a timer for six minutes." when no timer was set. A wrong
     * yes here costs a stock line, never an action.
     */
    fun unreadOrder(message: String): Boolean {
        if (message.isBlank() || message.length > MAX_CHARS || QUOTES.containsMatchIn(message)) return false
        val lower = message.lowercase().replace(APOSTROPHES, "")
        if (REFUSALS.containsMatchIn(lower) || read(message) != null) return false
        val question = message.trimEnd().endsWith("?")
        val clauses = lower.split(CLAUSES).map { plain(it) }
        // Anything that asks ("how is that done", "or is that only electric ones") is a question about it.
        if (clauses.any { (words, _) -> words.split(" ").any { it in ASKING } }) return false
        return clauses.any { (words, polite) ->
            val tokens = words.split(" ")
            // The thing sits right behind the doing word: "create a countdown timer component for
            // my app" is about code, not this phone.
            (!question || polite) && tokens.first() in ORDER_VERBS && tokens.drop(1).take(ORDER_REACH).any { it in THINGS }
        }
    }

    /**
     * Whether a clause beside the ask is only a reason or a thank-you ("the baby's asleep", "I
     * can't see a thing", "thanks ever so much"). Not one that asks, takes the ask back or changes
     * it ("no wait 10", "actually make that 10"), sets a condition ("when it's dark"), speaks to
     * someone else ("Dad"), or holds a number, a doing word or a tool's name of its own.
     */
    private fun aside(tokens: List<String>): Boolean =
        tokens.first() in ASIDE_STARTS &&
            tokens.none { it in ASKING || it in TAKING_BACK || it in ORDER_VERBS || it in THINGS || it in TORCH } &&
            tokens.none { Numbers.value(it) != null }

    private fun clause(
        said: String,
        question: Boolean,
    ): Read? {
        val (words, polite) = plain(said)
        if (words.isEmpty()) return null
        val read = whole(words) ?: tailed(words) ?: return null
        // A question is a command only when it was asked as a favour. A reading is a question
        // anyway, and so is "where's the nearest chemist".
        return read.takeIf { !question || polite || it.reads || (it.toolId == "open_maps" && words.startsWith("where")) }
    }

    private fun whole(words: String): Read? = action(words) ?: reading(words)

    /**
     * A command with its reason run on behind it, as speech is typed: "open the camera I want to
     * take a photo", "set a timer for 6 minutes the eggs are on". The longest command that
     * accounts for every word before the reason is taken; a reason that asks something is not one.
     */
    private fun tailed(words: String): Read? {
        val tokens = words.split(" ")
        for (at in tokens.size - 1 downTo 1) {
            if (tokens[at] !in REASON_STARTS) continue
            if (tokens.drop(at).any { it in ASKING }) continue
            whole(tokens.take(at).joinToString(" ").replace(TRAILING_MANNERS, "").trim())?.let { return it }
        }
        return null
    }

    // ---- the clause, tidied

    /** [clause] as plain words, with the manners and the fillers of speech taken off; and whether it was asked as a favour. */
    private fun plain(clause: String): Pair<String, Boolean> {
        var words = tidy(clause)
        var polite = false
        var before: String
        do {
            before = words
            MANNERS.find(words)?.let {
                polite = polite || it.value.trim() in FAVOURS
                words = words.removeRange(it.range).trim()
            }
            words = words.replace(TRAILING_MANNERS, "").trim()
        } while (words != before)
        return words to polite
    }

    /** [clause] with its slips put right and the noises of speech taken out; the manners are still on it. */
    private fun tidy(clause: String): String {
        val tokens =
            clause
                .replace(NOT_WORDS, " ")
                .split(SPACES)
                .map { it.trim('.', ':', '/', '-') }
                .filter { it.isNotEmpty() }
                .map { SLIPS[it] ?: it }
        return tokens
            .filterIndexed { i, t -> t !in FILLERS && !(t == "like" && tokens.getOrNull(i - 1) !in LIKE_KEEPERS) }
            .joinToString(" ")
            .replace("wi fi", "wifi")
            .replace("flash light", "flashlight")
            .replace("o clock", "oclock")
            .replace(SPOKEN_DOT, "$1.$2")
            .replace(SPOKEN_DOT, "$1.$2")
            .replace(ASIDES, " ")
            .replace(SPACES, " ")
            .trim()
    }

    // ---- tools that change the phone

    private fun action(words: String): Read? = flashlight(words) ?: timer(words) ?: alarm(words) ?: volume(words) ?: camera(words) ?: settings(words) ?: browser(words) ?: maps(words)

    private fun flashlight(words: String): Read? {
        val tokens = words.split(" ")
        if (tokens.none { it in TORCH }) return null
        // "turn of the torch": a slip for "off", after a switching verb only.
        val said = tokens.mapIndexed { i, t -> if (t == "of" && i > 0 && tokens[i - 1] in SWITCH_VERBS) "off" else t }
        val on = said.count { it == "on" } + if (said.none { it == "on" || it == "off" }) said.count { it in ON_VERBS } else 0
        val off = said.count { it == "off" } + if (said.none { it == "on" || it == "off" }) said.count { it in OFF_VERBS } else 0
        if (on + off != 1) return null
        if (said.any { it !in TORCH && it !in SWITCH_VERBS && it !in ON_VERBS && it !in OFF_VERBS && it !in FILLER && it != "on" && it != "off" }) return null
        return Read("toggle_flashlight", mapOf("enable" to (on == 1).toString()))
    }

    private fun timer(words: String): Read? {
        if (!TIMER.containsMatchIn(words)) return null
        val (rest, label) = labelled(words)
        val length = Lengths.take(rest) ?: return null
        if (length.left.split(" ").any { it.isNotEmpty() && it !in TIMER_WORDS }) return null
        return Read("set_timer", length.parts + label)
    }

    private fun alarm(words: String): Read? {
        if (!ALARM.containsMatchIn(words)) return null
        val (rest, label) = labelled(words)
        val time = ClockTimes.take(rest) ?: return null
        if (time.left.split(" ").any { it.isNotEmpty() && it !in ALARM_WORDS }) return null
        return Read("set_alarm", mapOf("hour" to time.hour.toString(), "minute" to time.minute.toString()) + label)
    }

    private fun volume(words: String): Read? {
        val tokens = words.split(" ")
        val muted = tokens.any { it in MUTE_WORDS }
        val stream = tokens.firstNotNullOfOrNull { STREAMS[it] }
        val named = "volume" in tokens || "sound" in tokens
        // "set the ringer to 70", "crank the music all the way up": no "volume", so the stream must
        // be one that is only ever a loudness. "set the alarm to 7" is a time, not a level.
        val byStream = stream != null && stream != "alarm" && tokens.any { it in VOLUME_VERBS }
        // "mute the alarm" means stop it ringing, not make the next one silent: not read.
        if (!named && !byStream && !(muted && ((stream != null && stream != "alarm") || "phone" in tokens))) return null
        var level: Int? = if (muted) 0 else null
        var text = tokens.joinToString(" ")
        for ((phrase, value) in LEVEL_PHRASES) {
            val said = Regex("\\b$phrase\\b")
            if (level == null && said.containsMatchIn(text)) {
                level = value
                text = text.replace(said, " ")
            }
        }
        if (level == null) {
            // "turn the volume down 10" is by ten, not to ten, and how far it is now is not known here.
            if (Regex("\\b(?:up|down|by) (?:${Numbers.NUMBER})\\b").containsMatchIn(text)) return null
            val number = Regex("\\b(${Numbers.NUMBER})\\b ?(?:percent|%)?").find(text) ?: return null
            level = Numbers.whole(number.groupValues[1])?.takeIf { it in 0..100 } ?: return null
            text = text.removeRange(number.range)
        }
        val left = text.split(" ").filter { it.isNotEmpty() && it !in MUTE_WORDS && STREAMS[it] == null }
        if (left.any { it !in VOLUME_WORDS && it !in VOLUME_VERBS }) return null
        return Read("set_volume", buildMap { put("level", level.toString()); stream?.let { put("stream", it) } })
    }

    private fun camera(words: String): Read? = if (CAMERA.matches(words)) Read("open_camera") else null

    private fun settings(words: String): Read? {
        val match = SETTINGS.matchEntire(words) ?: return null
        val named = match.groupValues[1].trim()
        val section = if (named.isEmpty()) "main" else SECTIONS[named] ?: return null
        return Read("open_settings", mapOf("section" to section))
    }

    private fun browser(words: String): Read? {
        if (BROWSER_ALONE.matches(words)) return Read("open_browser")
        val match = BROWSER.matchEntire(words) ?: return null
        return Read("open_browser", mapOf("url" to match.groupValues[1]))
    }

    private fun maps(words: String): Read? {
        if (MAPS_ALONE.matches(words)) return Read("open_maps")
        DIRECTIONS.firstNotNullOfOrNull { it.matchEntire(words) }?.let { return place(it.groupValues[1])?.let { to -> Read("open_maps", mapOf("destination" to to)) } }
        NEARBY.firstNotNullOfOrNull { it.matchEntire(words) }?.let { return place(it.groupValues[1])?.let { what -> Read("open_maps", mapOf("query" to what)) } }
        return null
    }

    /** A place as said, without "the" or "a" in front; null when it is not a place at all ("there", "it"). */
    private fun place(said: String): String? {
        val whole = said.trim().replace(PLACE_TAIL, "").trim()
        val named = whole.replace(Regex("^(?:the|a|an|some) "), "").trim()
        val words = named.split(" ")
        return named.takeIf { it.length >= 3 && whole !in NOT_PLACES && it !in NOT_PLACES && words.size <= PLACE_MAX_WORDS && words.none { w -> w in NOT_PLACE_WORDS } }
    }

    /** A label said after "called", "labelled" or "named" comes off the end: the words before it, and the label. */
    private fun labelled(words: String): Pair<String, Map<String, String>> {
        val match = LABEL.find(words) ?: return words to emptyMap()
        val label = match.groupValues[1].trim()
        return if (label.isEmpty()) words to emptyMap() else words.substring(0, match.range.first).trim() to mapOf("message" to label)
    }

    // ---- tools that only read the phone

    private fun reading(words: String): Read? =
        when {
            BATTERY.any { it.matches(words) } -> Read("get_battery_level", reads = true)
            ClockAsk.asks(words) -> Read("get_current_time", reads = true)
            else ->
                VOLUME_READ.firstNotNullOfOrNull { it.matchEntire(words) }?.let { match ->
                    val stream = match.groupValues.drop(1).firstNotNullOfOrNull { STREAMS[it.trim()] }
                    Read("get_volume", stream?.let { mapOf("stream" to it) }.orEmpty(), reads = true)
                }
        }

    // ---- the words

    private const val MAX_CHARS = 160
    private const val PLACE_MAX_WORDS = 6
    private const val ORDER_REACH = 3

    private val QUOTES = Regex("[\"“”«»]")
    private val NOT_WORDS = Regex("[^a-z0-9:./%-]")
    private val SPACES = Regex("\\s+")
    private val SPOKEN_DOT = Regex("([a-z0-9]) dot ([a-z])")

    /** Thanks said at length, taken out whole: "so" would otherwise start a clause of its own. */
    private val THANKS = Regex("\\b(?:thanks|thank you|cheers)(?: ever)? (?:so|very) much\\b|\\bthanks a (?:lot|million|mil)\\b")

    /** Where one clause ends and the next begins: a stop or comma before a space, or a reason given. */
    private val CLAUSES = Regex("[,;!?]+\\s*|\\.\\s+|\\.$|\\s+(?:so|because|cos|cause|since)\\s+")

    /** Said anywhere, these take the ask back, make it about another time, or make it someone's words. */
    private val REFUSALS =
        Regex(
            "\\b(dont|do not|never|cancel|stop|not|no need|didnt|wasnt|isnt|wont|yesterday|earlier|last night|this morning i|if|when i|should i|" +
                "how do|how to|how can|why|what happens|what would|said|says|told|asked|tell (?:him|her|them)|write|meaning|lyrics)\\b",
        )

    private val SLIPS =
        mapOf(
            "tiemr" to "timer", "timr" to "timer", "tmer" to "timer", "timre" to "timer", "alram" to "alarm", "alarn" to "alarm", "alrm" to "alarm",
            "camrea" to "camera", "camra" to "camera", "cemera" to "camera", "flashligth" to "flashlight", "flaslight" to "flashlight", "flashlite" to "flashlight",
            "tourch" to "torch", "wi-fi" to "wifi", "blutooth" to "bluetooth", "bluetoth" to "bluetooth", "volum" to "volume", "voluem" to "volume",
            "batery" to "battery", "battry" to "battery", "baterry" to "battery", "pls" to "please", "plz" to "please", "thx" to "thanks",
            "mins" to "minutes", "min" to "minutes", "minuts" to "minutes", "minits" to "minutes", "secs" to "seconds", "sec" to "seconds", "hrs" to "hours", "hr" to "hours",
            "labeled" to "labelled", "a.m" to "am", "p.m" to "pm", "teh" to "the", "fr" to "for", "u" to "you", "wats" to "whats", "wat" to "what",
        )

    /** The noises of speech, taken out wherever they fall. */
    private val FILLERS = setOf("um", "uh", "eh", "erm", "er", "hmm", "yo", "oi", "mate", "pal", "buddy", "kindly", "bro", "love")

    /** "like" is a filler unless it follows one of these ("I'd like", "would like"). */
    private val LIKE_KEEPERS = setOf("id", "would", "i", "you", "looks")

    /** Manners said as a phrase, anywhere. */
    private val ASIDES = Regex("\\b(?:would ya|will ya|please and thank you|and thank you|do the needful and|if you dont mind|if thats ok|when you get a chance)\\b")

    /** Asked as a favour: these make a question a command. */
    private val FAVOURS =
        setOf(
            "can you", "could you", "would you", "will you", "can i get", "could i get", "would you mind", "would you be so kind as to", "could you tell me",
            "can you tell me", "could you let me know", "can you let me know", "would you kindly", "could you please", "can you please",
        )

    /** Manners at the front of a clause. */
    private val MANNERS =
        Regex(
            "^(?:hey|hi|ok|okay|right|m1k3|mike|please|just|quick|quickly|now|also|and|then|" +
                "would you be so kind as to|would you mind|would you kindly|could you please|can you please|" +
                "could you tell me|can you tell me|could you let me know|can you let me know|let me know|tell me|" +
                "can you|could you|would you|will you|can i get|could i get|you can|" +
                "i need you to|i want you to|id like you to|im gonna need|im going to need|gonna need|going to need|" +
                "i need|i want|id like|need|go ahead and|go and)\\b ?",
        )

    /** Manners at the end of a clause. */
    private val TRAILING_MANNERS =
        Regex(" ?\\b(?:please|thanks|thank you|cheers|for me|there|now|right now|at the moment|currently|quick|quickly|real quick|a sec|if you can|when you can|will you|would you|go|only|yet)$")

    /**
     * A reason run on behind a command starts with one of these: the person, or "it". Wider starts
     * ("the", "my", "for", "to") read more commands and acted once on a message that was not one,
     * on the half of the blind set kept unread, so they are not here.
     */
    private val REASON_STARTS = setOf("i", "im", "ive", "ill", "its", "we", "were")

    /** What a reason or a thank-you beside the ask may open with ([aside]). */
    private val ASIDE_STARTS =
        setOf("i", "im", "ive", "ill", "its", "we", "were", "the", "my", "having", "thanks", "thank", "cheers", "please", "ok", "okay", "right", "thats", "theres", "sorry")

    /** In a clause beside the ask, these take it back, change it or hang it on something. */
    private val TAKING_BACK = setOf("instead", "rather", "make", "change", "forget", "nevermind", "scratch", "unless", "until", "maybe")

    /** A run-on that holds one of these is asking something, not giving a reason. */
    private val ASKING = setOf("is", "does", "do", "should", "would", "could", "why", "how", "what", "which", "or", "who", "when", "where", "did", "was")

    private val FILLER = setOf("the", "my", "a", "that", "this", "up", "back", "phones", "phone", "there", "light")

    /** What an order opens with, and what it is about ([unreadOrder]). */
    private val ORDER_VERBS =
        setOf(
            "set", "start", "turn", "switch", "put", "stick", "open", "launch", "mute", "unmute", "crank", "drop", "bring", "make", "kill", "shine", "enable",
            "disable", "navigate", "pull", "raise", "lower", "increase", "reduce", "chuck", "flick", "pop", "silence", "max",
        )
    private val THINGS =
        setOf(
            "timer", "countdown", "alarm", "volume", "ringer", "ringtone", "flashlight", "torch", "camera", "settings", "maps", "directions", "browser", "wifi", "bluetooth",
        )

    private val TORCH = setOf("flashlight", "torch")
    private val LEFT_TO_THE_PHONE =
        mapOf("toggle_flashlight" to "I leave the torch to the phone. Swipe down from the top of the screen and it's in the quick settings.")
    private val LEFT_THINGS = listOf("toggle_flashlight" to TORCH)
    private val LEFT_NOTES =
        mapOf(
            "toggle_flashlight" to
                "(Note for you: you can't switch this phone's torch on or off; its own quick settings do that. " +
                "If I'm asking you to switch it, tell me that. If I'm not, ignore this note and just answer.)",
        )
    private val ONLY_WHEN_ASKED = setOf("get_volume")
    private val SWITCH_VERBS = setOf("turn", "switch", "put", "stick", "flick", "pop", "get", "have", "throw", "whack", "set", "chuck", "shut", "knock", "flip")
    private val ON_VERBS = setOf("shine", "enable", "light")
    private val OFF_VERBS = setOf("kill", "disable")

    private val TIMER = Regex("\\btimer\\b|\\bcountdown\\b")
    private val TIMER_WORDS =
        setOf(
            "set", "start", "put", "on", "make", "create", "begin", "run", "do", "give", "me", "us", "get", "a", "an", "the", "my", "another", "timer", "countdown",
            "for", "of", "to", "at", "going", "up", "there", "chuck", "stick", "pop", "whack", "throw", "setting", "starting", "quick",
        )

    private val ALARM = Regex("\\balarm\\b|^wake me\\b")
    private val ALARM_WORDS =
        setOf(
            "set", "make", "create", "put", "on", "add", "an", "a", "the", "my", "another", "alarm", "for", "at", "wake", "me", "up", "to", "go", "off", "tomorrow",
            "new", "there", "stick", "chuck", "pop", "setting", "us", "give",
        )

    private val STREAMS =
        mapOf(
            "media" to "media", "music" to "media", "ring" to "ring", "ringer" to "ring", "ringtone" to "ring", "ringing" to "ring",
            "alarm" to "alarm", "alarms" to "alarm", "notification" to "notification", "notifications" to "notification",
        )
    private val MUTE_WORDS = setOf("mute", "silence", "silent")
    private val LEVEL_PHRASES =
        listOf(
            "all the way up" to 100, "all the way down" to 0, "as loud as it goes" to 100, "maximum" to 100, "max" to 100, "full blast" to 100, "full" to 100,
            "halfway" to 50, "half way" to 50, "half" to 50, "minimum" to 0, "zero" to 0,
        )
    private val VOLUME_VERBS =
        setOf("set", "turn", "put", "make", "change", "bring", "crank", "knock", "drop", "reduce", "lower", "raise", "increase", "decrease", "take", "bump", "get", "have")
    private val VOLUME_WORDS = setOf("the", "my", "volume", "to", "at", "up", "down", "level", "phone", "phones", "sound", "it", "out", "on", "there")

    private val CAMERA = Regex("^(?:(?:open|launch|start|fire|bring|pull|get|load) (?:up )?)?(?:the |my )?camera(?: app)?(?: up| open)?$")

    private val SECTIONS =
        mapOf(
            "wifi" to "wifi", "wireless" to "wifi", "internet" to "wifi", "network" to "wifi", "bluetooth" to "bluetooth", "display" to "display", "screen" to "display",
            "brightness" to "display", "sound" to "sound", "audio" to "sound", "volume" to "sound", "battery" to "battery", "power" to "battery", "apps" to "apps",
            "app" to "apps", "applications" to "apps", "main" to "main", "phone" to "main", "system" to "main", "device" to "main",
        )
    private val SETTINGS =
        Regex("^(?:(?:open|launch|show|show me|bring|pull|take me to|go to|get me to|get me into|open up) (?:up )?)?(?:the |my )?([a-z]+ )?settings(?: app| page| screen)?$")

    /** Endings a web address has. "open readme.md" and "open build.gradle" are files, not sites. */
    private val ENDINGS = "com|org|net|ie|uk|io|dev|app|ai|edu|gov|eu|de|fr|es|it|nl|us|ca|au|nz|in|me|tv|info|co|news|blog|xyz|ch|se|no|dk|be|at|pl|pt|jp"
    private val URL = "((?:https?://)?(?:[a-z0-9-]+\\.)+(?:$ENDINGS)(?:/[^ ]*)?)"
    private val BROWSER =
        Regex(
            "^(?:open|go to|pull up|bring up|load|visit|launch|browse to|take me to|open up|get me) (?:the )?(?:website |site |page )?$URL" +
                "(?: (?:in|on) (?:the |my |a )?(?:browser|chrome|web))?$",
        )
    private val BROWSER_ALONE = Regex("^(?:open|launch|start|open up) (?:the |my |a )?(?:web )?browser$")

    private val MAPS_ALONE = Regex("^(?:open|launch|start|open up|bring up|pull up) (?:the |my |google )?maps?(?: app)?$")
    private val DIRECTIONS =
        listOf(
            Regex("^(?:(?:get|give|show|find) me |get |show |find )?(?:directions|the way|a route|the route) (?:to|for) (.+)$"),
            Regex("^(?:navigate|nav|route me|guide me|drive me|drive|walk|cycle|head) to (.+)$"),
            Regex("^(?:take|bring|get) me to (.+)$"),
        )
    private val NEARBY =
        listOf(
            Regex(
                "^(?:find|show|look for|search for|search|get)(?: me)? (?:a |an |the |some |any )?(?:nearest |closest |nearby )?(.+?) " +
                    "(?:near me|nearby|near here|around here|close by|close to me|on the map|on maps|in maps)$",
            ),
            Regex("^(?:wheres|where is|where are|find|show me|find me) (?:the |my )?(?:nearest|closest) (.+)$"),
            Regex("^(?:search|check|open|look on|look in) (?:google )?maps (?:for|and (?:look|search) for|and find) (.+)$"),
        )
    private val NOT_PLACES = setOf("there", "here", "that", "this", "them", "him", "her", "the top", "the point", "point", "your leader", "church", "it")

    /** "take me to the next song", "to the home screen": somewhere in the phone, not on a map. */
    private val NOT_PLACE_WORDS = setOf("screen", "song", "track", "page", "settings", "menu", "app", "chat", "start", "beginning", "end", "video", "next", "previous", "last", "top", "bottom")

    /** Said after a place and not part of it. */
    private val PLACE_TAIL = Regex(" (?:tomorrow|today|tonight|later|avoiding .+|without .+|by (?:car|bus|bike|train|foot)|on foot)$")

    private val STREAM_WORD = "(media|music|ring|ringer|ringtone|alarm|notification|notifications)"
    private val BATTERY =
        listOf(
            Regex(
                "^(?:(?:whats|what is|hows|how is|check|show me|show|give me|what about) )?(?:the |my |this phones |phone |phones )?battery" +
                    "(?: level| percentage| percent| status| life| charge)?(?: at| like| looking| doing| on)?$",
            ),
            Regex(
                "^how much (?:battery|charge|juice|power)(?: do i have| have i got| ive got| have i| is there| is| am i on)?(?: left| remaining)?" +
                    "(?: on (?:the |my |this )?phone)?$",
            ),
            Regex("^(?:is (?:my|the|this) phone|am i|is it) charging$"),
            Regex("^is (?:my|the|this) phone (?:fully )?charged$"),
            Regex("^am i (?:nearly |almost |about )?(?:out of|low on|running low on|running out of) (?:battery|charge|juice|power)$"),
            Regex("^(?:what|whats|what is) (?:percent|percentage) (?:is my battery|am i on|is the battery|battery)$"),
        )
    private val VOLUME_READ =
        listOf(
            Regex("^(?:(?:whats|what is|hows|check|show me|what about) )?(?:the |my )?(?:current )?(?:$STREAM_WORD )?volume(?: level)?(?: set to| set at| at| on| like)?$"),
            Regex("^what (?:the |my )?(?:$STREAM_WORD )?volume is(?: set to| set at| at)?$"),
            Regex("^how loud is (?:the |my )?(?:$STREAM_WORD|phone|volume)(?: volume)?(?: turned up| set)?$"),
            Regex("^is (?:the |my )?(?:$STREAM_WORD|phone|volume|sound) (?:muted|on silent|silent|on mute|off)$"),
        )
    private val LABEL = Regex(" (?:labelled|called|named|with the label|with the name|saying|and (?:label|call|name) it|label it|call it) (.+)$")
}

/**
 * A reading the phone took (battery, volume, the clock), and the brain's words for it. The tool
 * runs first and the brain is given what it said, so the answer cannot be written before the
 * reading is known ("The battery is full, just like I always say.", then "Battery is at 100%").
 */
object Readings {
    /** What sits above the question for the brain to answer from. */
    const val HEAD = "The phone's own reading, taken just now:"

    fun ask(
        reading: String,
        question: String,
    ): String = "$HEAD ${reading.trim()}\n\n$question"

    /**
     * Whether [answer] says the reading and nothing against it: it holds at least one of the
     * reading's numbers, and no number the reading does not have. An answer that fails is not
     * shown; the reading's own line is.
     */
    fun agrees(
        answer: String,
        reading: String,
    ): Boolean {
        val read = NUMBER.findAll(reading).map { it.value.trimStart('0').ifEmpty { "0" } }.toSet()
        val said = NUMBER.findAll(answer).map { it.value.trimStart('0').ifEmpty { "0" } }.toSet()
        if (read.isEmpty()) return answer.isNotBlank()
        return said.isNotEmpty() && read.containsAll(said)
    }

    /** The brain's answer when it agrees with the reading, else the reading itself. */
    fun settle(
        answer: String,
        reading: String,
    ): String = answer.trim().takeIf { it.isNotEmpty() && agrees(it, reading) } ?: reading.trim()

    private val NUMBER = Regex("\\d+")
}

/** Numbers as people say them: "15", "ten", "twenty five", "a". */
internal object Numbers {
    private val UNITS =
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
    private val TENS =
        mapOf(
            "twenty" to 20,
            "thirty" to 30,
            "forty" to 40,
            "fifty" to 50,
            "sixty" to 60,
            "seventy" to 70,
            "eighty" to 80,
            "ninety" to 90,
        )

    /** A regex for one number, longest forms first. No capturing groups. */
    val NUMBER: String =
        "\\d+(?:\\.\\d+)?|(?:${TENS.keys.joinToString(
            "|",
        )})(?:[ -](?:${UNITS.subList(1, 10).joinToString("|")}))?|${UNITS.reversed().joinToString("|")}"

    fun value(said: String): Double? {
        val word = said.trim()
        word.toDoubleOrNull()?.let { return it }
        UNITS.indexOf(word).takeIf { it >= 0 }?.let { return it.toDouble() }
        val parts = word.split(' ', '-')
        val tens = TENS[parts[0]] ?: return null
        val unit = if (parts.size > 1) UNITS.indexOf(parts[1]).takeIf { it in 1..9 } ?: return null else 0
        return (tens + unit).toDouble()
    }

    fun whole(said: String): Int? = value(said)?.takeIf { it == kotlin.math.floor(it) }?.toInt()
}

/** A length of time as said: "90 seconds", "an hour and a half", "2 hours and 15 minutes", "10min". */
internal object Lengths {
    data class Taken(
        /** The tool's arguments, in the units they were said in. */
        val parts: Map<String, String>,
        /** The clause with the length taken out. */
        val left: String,
    )

    private val UNIT = "(hours?|h|minutes?|m|seconds?|s)"
    private val SEGMENT = Regex("\\b(?:(${Numbers.NUMBER}|an|a)(?: and a half)? ?$UNIT\\b(?: and a half)?|half (?:an? )?(hour|minute)|((?:three )?quarters?) of an hour)")
    private val JOINS = Regex("^(?: and |, | )$")

    fun take(words: String): Taken? {
        val found = SEGMENT.findAll(words).toList()
        if (found.isEmpty()) return null
        // The segments must sit together ("2 hours and 15 minutes"), not be scattered about the clause.
        for (i in 1 until found.size) {
            if (!JOINS.matches(words.substring(found[i - 1].range.last + 1, found[i].range.first))) return null
        }
        var seconds = mutableMapOf("hours" to 0.0, "minutes" to 0.0, "seconds" to 0.0)
        for (m in found) {
            val quarters = m.groupValues[4]
            if (quarters.isNotEmpty()) {
                seconds["minutes"] = seconds.getValue("minutes") + if (quarters.startsWith("three")) 45 else 15
                continue
            }
            val halfOf = m.groupValues[3]
            if (halfOf.isNotEmpty()) {
                seconds[if (halfOf == "hour") "minutes" else "seconds"] =
                    seconds.getValue(if (halfOf == "hour") "minutes" else "seconds") + 30
                continue
            }
            val number = m.groupValues[1].let { if (it == "a" || it == "an") 1.0 else Numbers.value(it) } ?: return null
            val unit =
                when (m.groupValues[2].first()) {
                    'h' -> "hours"
                    'm' -> "minutes"
                    else -> "seconds"
                }
            val withHalf = number + if (m.value.contains("and a half")) 0.5 else 0.0
            seconds[unit] = seconds.getValue(unit) + withHalf
        }
        // A half is said in the unit below: "an hour and a half" is 1 hour 30 minutes.
        val hours = seconds.getValue("hours")
        val minutes = seconds.getValue("minutes") + (hours - kotlin.math.floor(hours)) * 60
        val secs = seconds.getValue("seconds") + (minutes - kotlin.math.floor(minutes)) * 60
        val parts =
            buildMap {
                if (kotlin.math.floor(hours) > 0) {
                    put(
                        "hours",
                        kotlin.math
                            .floor(hours)
                            .toInt()
                            .toString(),
                    )
                }
                if (kotlin.math.floor(minutes) > 0) {
                    put(
                        "minutes",
                        kotlin.math
                            .floor(minutes)
                            .toInt()
                            .toString(),
                    )
                }
                if (kotlin.math.round(secs) > 0) {
                    put(
                        "seconds",
                        kotlin.math
                            .round(secs)
                            .toInt()
                            .toString(),
                    )
                }
            }
        if (parts.isEmpty()) return null
        val left =
            (
                words.substring(
                    0,
                    found.first().range.first,
                ) + " " + words.substring(found.last().range.last + 1)
            ).replace(Regex("\\s+"), " ").trim()
        return Taken(parts, left)
    }
}

/** A time of day as said, when it can only mean one: "7am", "8:05 am", "quarter past 6 in the morning", "ten to nine tonight", "19:30". */
internal object ClockTimes {
    data class Taken(
        val hour: Int,
        val minute: Int,
        /** The clause with the time taken out. */
        val left: String,
    )

    private val HOUR = "(${Numbers.NUMBER})"
    private const val MORNING = "(?:in the morning|this morning|tomorrow morning|am)"
    private const val EVENING = "(?:tonight|this evening|in the evening|this afternoon|in the afternoon|tomorrow evening|tomorrow night|tomorrow afternoon|at night|pm)"
    private val PART = "(?: ?($MORNING|$EVENING))?"

    private val NIGHT = setOf("tonight", "at night", "tomorrow night")
    private val NAMED = Regex("\\b(noon|midday|midnight)\\b")
    private val PAST_NAMED = Regex("\\b(half|quarter|a quarter|${Numbers.NUMBER})(?: minutes?)? (past|after|to|before) (noon|midday|midnight)\\b")
    private val SPOKEN = Regex("\\b$HOUR (?:oh )?(${Numbers.NUMBER}) ?($MORNING|$EVENING)")
    private val PAST =
        Regex("\\b(half|quarter|a quarter|${Numbers.NUMBER})(?: minutes?)? (past|after|to|before|till|til) $HOUR(?: oclock)?$PART")
    private val HALF = Regex("\\bhalf $HOUR$PART")
    private val DIGITS = Regex("\\b(\\d{1,2})[:.](\\d{2})$PART")
    private val PLAIN = Regex("\\b$HOUR(?: oclock)?$PART(?= |$)")

    fun take(words: String): Taken? {
        PAST_NAMED.find(words)?.let { m ->
            val by = when (m.groupValues[1]) { "half" -> 30; "quarter", "a quarter" -> 15; else -> Numbers.whole(m.groupValues[1]) ?: return null }
            if (by !in 1..59) return null
            val stated = if (m.groupValues[3] == "midnight") 0 else 12
            val before = m.groupValues[2] in setOf("to", "before")
            return if (before) Taken((stated + 23) % 24, 60 - by, without(words, m.range)) else Taken(stated, by, without(words, m.range))
        }
        NAMED.find(words)?.let { return Taken(if (it.value == "midnight") 0 else 12, 0, without(words, it.range)) }
        SPOKEN.find(words)?.let { m ->
            val minute = Numbers.whole(m.groupValues[2])?.takeIf { it in 1..59 }
            val stated = hour(m.groupValues[1], m.groupValues[3], digits = false)
            if (minute != null && stated != null) return Taken(stated, minute, without(words, m.range))
        }
        PAST.find(words)?.let { m ->
            val by =
                when (m.groupValues[1]) {
                    "half" -> {
                        30
                    }

                    "quarter", "a quarter" -> {
                        15
                    }

                    else -> {
                        Numbers.whole(m.groupValues[1])
                            ?: return null
                    }
                }
            val stated = hour(m.groupValues[3], m.groupValues[4], digits = false) ?: return null
            if (by !in 1..59) return null
            val before = m.groupValues[2] in setOf("to", "before", "till", "til")
            if (before && m.groupValues[1] == "half") return null
            return if (before) Taken((stated + 23) % 24, 60 - by, without(words, m.range)) else Taken(stated, by, without(words, m.range))
        }
        HALF.find(words)?.let { m ->
            val stated = hour(m.groupValues[1], m.groupValues[2], digits = false) ?: return null
            return Taken(stated, 30, without(words, m.range))
        }
        DIGITS.find(words)?.let { m ->
            val minute = m.groupValues[2].toInt().takeIf { it in 0..59 } ?: return null
            val stated = hour(m.groupValues[1], m.groupValues[3], digits = true) ?: return null
            return Taken(stated, minute, without(words, m.range))
        }
        // A bare hour: the first number in the clause that has a morning or evening to it.
        for (m in PLAIN.findAll(words)) {
            val stated = hour(m.groupValues[1], m.groupValues[2], digits = false) ?: continue
            return Taken(stated, 0, without(words, m.range))
        }
        return null
    }

    /** The hour on a 24-hour clock, or null when [said] could be morning or evening and nothing says which. */
    private fun hour(
        said: String,
        part: String,
        digits: Boolean,
    ): Int? {
        val hour = Numbers.whole(said) ?: return null
        return when {
            part.isEmpty() -> hour.takeIf { digits && (it in 13..23 || (it in 0..9 && said.length == 2)) }
            hour !in 1..12 -> hour.takeIf { it in 13..23 && Regex(EVENING).matches(part) }
            Regex(MORNING).matches(part) -> hour % 12
            // "12 tonight" is midnight and "3 at night" is three in the morning, not noon and 15:00.
            part in NIGHT && hour == 12 -> 0
            part in NIGHT && hour in 1..5 -> hour
            else -> hour % 12 + 12
        }
    }

    private fun without(
        words: String,
        range: IntRange,
    ): String = (words.substring(0, range.first) + " " + words.substring(range.last + 1)).replace(Regex("\\s+"), " ").trim()
}
