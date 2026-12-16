package app.m1k3.ai.domain.tools.services

import app.m1k3.ai.domain.tools.Tool
import app.m1k3.ai.domain.tools.ToolCategory
import app.m1k3.ai.domain.tools.web.WebGrounding

/**
 * Tool Filter - Filters tools by query relevance for small models
 *
 * Domain service - Pure Kotlin, no platform dependencies.
 *
 * **Problem:** Small models (Gemma 270M) drown in context bloat when all tools
 * are injected (~150 tokens). This prevents the model from focusing on the actual query.
 *
 * **Solution:** Filter tools to 0-3 most relevant based on keyword and category matching.
 * Saves 67-100% of tool injection tokens (150 → 0-50 tokens).
 *
 * **Algorithm:**
 * - Extract keywords from tool ID (snake_case) and description
 * - Score relevance (0.0-1.0):
 *   - Category trigger: +0.4 (e.g., "open" → APPS category)
 *   - Keyword match: +0.2 per match, max +0.6
 * - Return top N tools sorted by score (filter out score < 0.3)
 *
 * **Examples:**
 * - "What time is it?" → get_current_time (0.8 score)
 * - "Teach me about Ireland" → NO TOOLS (0.0 score)
 * - "Open camera" → open_camera (0.8 score)
 *
 * @see ToolRegistry.getRelevantTools
 *
 * Signed: Kev + claude-opus-5.5, 2026-12-05, for [isLookup], [isNamed] and their use in
 * [filterByRelevance] only. Prior: Unknown (the rest of this file is unsigned).
 * Context: Kev: "websearch is not working well". On his Pixel "what is Mariachi Rumble?"
 * got get_battery_level, get_current_time and get_volume (the word "what" alone lifts every
 * device tool to the threshold) and no web search, so Big answered that the term "isn't
 * immediately clear". Now a generic verb needs the tool's own words beside it, and a question
 * about a name is a web lookup unless a device tool was named.
 * Confidence: 0.65. A heuristic: tested on the cases here and the old suite, not on a blind
 * set; challenger and a blind set are owed before the PR (CLAUDE.md, #713).
 * Review: Kev + claude-opus-5.5, 2026-12-15 — the clock tool is offered on [ClockAsk], not on its
 * words: blind set (docs/evals/2026-12-15-clock-gate) in ClockGateBlindSetTest. Confidence 0.7 for that line.
 * Review: Kev + claude-opus-5.5, 2026-12-05 (security pass) — a question with "my", "me", "I"
 * and the like is never a lookup: it went to DuckDuckGo before the phone's own memories were
 * read (ADR 0006 allows no speculative searches). Whether a lookup needs a first-use consent
 * is Kev's call. Confidence 0.65.
 * Review: Kev + claude-opus-5.5, 2026-12-05 (review pass) — naming is whole words ("Apple"
 * had named the camera's "app"); a named tool must pass the bar to block a lookup; only
 * DEVICE_INFO tools need naming, so "turn on the torch" reaches the torch again. Confidence 0.65.
 * Review: Kev + claude-opus-5.5, 2026-12-05 (challenger pass + two blind sets) — a capitalised
 * name had read as a lookup anywhere in a question, so "What was Tom's diagnosis" and "Where is
 * Mum" went to DuckDuckGo (12 of 40 private questions in a blind set). Now a lookup is a message
 * that is nothing but "what/who is <a public name>"; a question about a person ("my", "her",
 * "Tom's", "Mum") opens the web only on an outright ask or the weather; "who", "find" and "look"
 * no longer count as asking; web search scores nothing from its own description. Blind sets:
 * 0/40 private sent (was 12), explicit asks 10/10; the cost is loose or lowercase lookups (11 of
 * 30 searched), which a bare "search that" recovers. Whether names search at all is Kev's call
 * (ADR 0006). Confidence 0.7.
 * Review: Kev + claude-opus-5.5, 2026-12-05 (review pass on that fold) — topic words still let
 * names out ("any news from Sarah about the biopsy", "WHATS THE LATEST ON TOM'S SURGERY", "Is Mum
 * nearby?"), and a lowercase name cannot be told from a topic. So the web now opens only on an
 * outright ask, a message that is only a public name (not in ALL CAPS or Title Case), or the
 * weather (not someone else's). "latest news" alone no longer searches; "search the news" does.
 * Possessives are read in any case and alphabet; web search no longer beats "open the web
 * browser". Confidence 0.75: fails closed; the cost is searches the user must ask for.
 * Review: Kev + claude-opus-5.5, 2026-12-05 (PR #944's two passes) — a bare "on the internet"
 * no longer counts as an ask anywhere in a message. Confidence 0.75.
 * Review: Kev + claude-opus-5.5, 2026-12-05 (Kev's Pixel: "web search?" searched nothing) — a
 * bare ask (WebGrounding.isBareAsk, now also "web search?") is an ask; it searches the message
 * before it. [webGate] names the gate's reason for the turn's log line. Only a bare ask that
 * names searching counts ("check that" sent the message before out; review pass). Confidence 0.8.
 * Review: Kev + claude-opus-5.5, 2026-12-05 (#945's review passes) — [isAboutSomeone] is public: the
 * chat runs it on the message a bare ask borrows, which this filter never sees. Confidence 0.8.
 * Review: Kev + claude-opus-5.5, 2026-12-05 (security read of the follow-ups) — that word list let "Dr
 * Patel said the biopsy…" through. [sendsOnItsOwn] replaces it for borrowed text: out unseen only when
 * plainly a public topic, else held. The gate's own words are unchanged. Confidence 0.8.
 * Review: Kev + claude-opus-5.5, 2026-12-15 (Kev's Pixel log: three real searches, each typed after a
 * confident answer from memory) — [asksAboutTheWorld] says when the search chip may be OFFERED under
 * a plain answer. It opens nothing: the gate, and what is sent, are unchanged. Scored on a blind set
 * of 90 (docs/evals/2026-12-15-search-chip). Confidence 0.7: a first name with no "my" still reads as
 * the world ("where is Tom"); the chip's draft is read and sent by the person, so nothing leaves unseen.
 */
class ToolFilter {
    companion object {
        /**
         * Common stopwords to filter from keyword extraction.
         * These add no semantic value for tool matching.
         */
        private val STOPWORDS =
            setOf(
                "the",
                "a",
                "an",
                "to",
                "for",
                "of",
                "in",
                "on",
                "at",
                "is",
                "are",
                "was",
                "were",
                "be",
                "been",
                "being",
                "have",
                "has",
                "had",
                "do",
                "does",
                "did",
                "will",
                "would",
                "should",
                "could",
                "may",
                "might",
                "and",
                "or",
                "but",
                "if",
                "as",
                "it",
                "this",
                "that",
            )

        /**
         * Minimum keyword length to consider (filters single/two-letter words)
         */
        private const val MIN_KEYWORD_LENGTH = 3

        /** Every word a sum is asked in, beside its numbers ("what is 15 percent of 80"). */
        private val SUM_WORDS =
            setOf(
                "what", "whats", "is", "how", "much", "calculate", "work", "out", "equals", "equal", "times", "plus", "minus", "divided", "multiplied",
                "by", "over", "of", "percent", "squared", "cubed", "the", "square", "root", "and", "add", "subtract", "from", "to", "power", "x",
            )

        private val SUM_DOINGS = setOf("times", "plus", "minus", "divided", "multiplied", "percent", "squared", "cubed", "root", "add", "subtract", "power", "x", "calculate")

        /** The clock tool, gated by [ClockAsk]. */
        private const val CLOCK = "get_current_time"

        /**
         * Minimum score threshold for including a tool in results.
         * Tools scoring below this are filtered out to prevent weak matches.
         */
        private const val MIN_SCORE_THRESHOLD = 0.3f

        /**
         * Pre-compiled regexes for performance (avoids recompiling on every query)
         */
        private val WORD_SPLIT_REGEX = Regex("\\W+")

        /** The longest message a bare ask may send unseen ([sendsOnItsOwn]). */
        const val BORROWED_MAX_WORDS = 8
        private val APOSTROPHE_REGEX = Regex("[''']")

        // Category trigger regexes (word boundaries)
        private val APPS_TRIGGER_REGEX = Regex("\\b(open|launch|start)\\b")
        private val DEVICE_INFO_TRIGGER_REGEX = Regex("\\b(what|current|get|show|tell)\\b")
        private val SYSTEM_TRIGGER_REGEX = Regex("\\b(set|change|turn|toggle|enable|disable|don|dont)\\b")

        /** A capitalised word of two or more characters, with no possessive: "Ozempic", "RSV", "R1". */
        private const val CAP = """[A-Z][A-Za-z0-9&.+\-]+"""

        /**
         * A message that is nothing but "what/who is <a public name>": optionally greeted, the
         * name capitalised (joined by "of", "the", "de" and the like) or quoted, then only
         * punctuation (or "about" after a title). "where" is not a lookup: "where is Mum" is a
         * person, and places belong to maps (challenger pass, 2026-12-05).
         */
        private val LOOKUP_REGEX =
            Regex(
                """^\s*(?i:(?:(?:hey|hi|hiya|ok|okay|so)[,!]?\s+)?(?:what|who)(?:['\u2019]s|\s+(?:is|are|was|were)))\s+""" +
                    """(?:(?i:the|an?)\s+)?""" +
                    """(?:"[^"]+"|\u201C[^\u201D]+\u201D|'[^']+'|\u2018[^\u2019]+\u2019|$CAP(?:\s+(?:(?:of|the|and|de|la|van|von|da|du)\s+)?$CAP){0,5})""" +
                    """(?:\s+(?i:about))?\s*[?.!]*\s*$""",
            )

        /** Words before an "'s" that are not a person: contractions and times ("what's", "today's"). */
        private val NOT_PEOPLE =
            setOf(
                "what",
                "who",
                "where",
                "when",
                "why",
                "how",
                "it",
                "that",
                "there",
                "here",
                "he",
                "she",
                "let",
                "today",
                "tonight",
                "tomorrow",
                "yesterday",
                "week",
                "month",
                "year",
            )

        /** People in one's own life, named by relation: never a public name. */
        private val RELATIONS =
            setOf(
                "mum",
                "mam",
                "mom",
                "mummy",
                "mammy",
                "mommy",
                "mother",
                "dad",
                "da",
                "daddy",
                "father",
                "gran",
                "granny",
                "grandma",
                "granda",
                "grandad",
                "grandpa",
                "nana",
                "nan",
                "aunt",
                "auntie",
                "aunty",
                "uncle",
                "sis",
                "sister",
                "bro",
                "brother",
                "wife",
                "husband",
                "partner",
                "boyfriend",
                "girlfriend",
                "son",
                "daughter",
                "cousin",
                "niece",
                "nephew",
            )

        /**
         * An outright ask for the web that is not at the start, or not in [WebGrounding.asksOutright]'s
         * words: "search my name on the internet" (by its leading verb), "do a quick search on ...",
         * "Google how to ...".
         * Only an ask opens the web for anything but a bare public name or the weather (ADR 0006;
         * review pass, 2026-12-05).
         */
        private val OUTRIGHT_REGEX =
            Regex(
                """^\s*(?:search|google)\b|\b(?:search|look)\s+(?:the\s+)?(?:web|internet|online)\b|""" +
                    // Not a bare "on the internet": "my sister posted the photos on the internet" is no ask (PR #944 review).
                    """\bdo\s+an?\s+(?:quick\s+)?(?:web\s+)?search\b|\bgoogle\s+(?:it|that|this)\b""",
                RegexOption.IGNORE_CASE,
            )

        /** The device, app and system triggers: verbs that say what kind of thing is asked, not which tool. */
        private val GENERIC_VERBS =
            setOf(
                "open",
                "launch",
                "start",
                "what",
                "whats",
                "current",
                "get",
                "show",
                "tell",
                "set",
                "change",
                "turn",
                "toggle",
                "enable",
                "disable",
                "dont",
            )

        /** Words that make a question about the person asking (security pass, 2026-12-05). */
        private val FIRST_PERSON = setOf("i", "im", "me", "my", "mine", "myself", "we", "us", "our", "ours")

        /** Words that make it about someone they mean (challenger pass, 2026-12-05). */
        private val THIRD_PERSON = setOf("he", "she", "him", "her", "his", "hers")

        /** Words that make it about M1K3 itself, or a request of it ("how are you", "can you write…"). */
        private val SECOND_PERSON = setOf("you", "your", "yours", "yourself", "u", "ur", "m1k3", "mike")

        /** How a question opens. "tell", "write", "make" and the like are requests, not questions. */
        private val QUESTION_OPENERS =
            setOf(
                "what",
                "whats",
                "who",
                "whos",
                "when",
                "whens",
                "where",
                "wheres",
                "why",
                "how",
                "hows",
                "which",
                "is",
                "are",
                "was",
                "were",
                "does",
                "do",
                "did",
                "has",
                "have",
                "will",
                "should",
            )

        /**
         * "how do you descale a kettle", "how do i reset a router": the "you" and "I" that mean
         * anyone, unless what follows is M1K3's own doing ("how do you work", "how do you feel").
         * Any other person word in the question still shuts it ("how do i tell my boss").
         */
        private val GENERIC_YOU = Regex("""^how (?:long |often )?(?:do|would|should|can|could) (?:you|i) (\w+)""")
        private val OWN_DOINGS = setOf("work", "feel", "think", "know", "like", "do", "learn", "remember", "sleep", "talk", "see", "hear")

        /** The helping verbs a question turns on: what follows one says whose question it is. */
        private val HELPING_VERBS = setOf("is", "are", "was", "were", "did", "does", "do", "has", "have", "will", "should", "can", "could")

        /**
         * What follows a helping verb in a question about the world: "is A tomato", "does THE Luas".
         * A name there is a person as often as not ("did ruth send the photos", "where is Tom", "how is
         * dara doing"), and a lowercase name cannot be told from a thing, so only these pass.
         */
        private val DETERMINERS = setOf("a", "an", "the", "there", "it", "this", "that", "these", "those", "any", "some")

        /** One's own affairs, with no "my" beside them ("what time is the appointment with the physio"). */
        private val OWN_AFFAIRS =
            setOf(
                "appointment",
                "appointments",
                "scan",
                "bloods",
                "surgery",
                "diagnosis",
                "prescription",
                "physio",
                "gp",
                "doctor",
                "dentist",
                "consultant",
                "therapist",
                "meeting",
                "invite",
                "payslip",
                "rent",
                "landlord",
                "boss",
                "plumber",
                "electrician",
                "builder",
                "kids",
                "school",
                "creche",
            )

        /** The phone's own answers: asked in a few words, they are not for the web ("whats the time"). */
        private val PHONE_WORDS = setOf("time", "day", "date", "battery", "volume", "alarm", "timer", "wifi", "bluetooth", "brightness", "torch")
        private const val PHONE_MAX_WORDS = 4

        /** Question words with "is" folded in ("who's", "where's"), apostrophe already gone. */
        private val CONTRACTED = setOf("whos", "wheres", "hows", "whens")

        /** How far into a question its helping verb is looked for. */
        private const val VERB_WITHIN = 3

        /** The fewest words a question about the world has ("why is the sky blue"; not "what?"). */
        private const val WORLD_MIN_WORDS = 3

        /** A web search asked for outright, or about the weather, passes the threshold on that alone. */
        private const val ASKED_SCORE = 0.4f

        private val WHITESPACE_REGEX = Regex("\\s+")

        /** What a lookup adds to web search's score: enough to pass the threshold on its own. */
        private const val LOOKUP_BOOST = 0.4f

        /**
         * The words that make web search a candidate. Not "who", "find" or "look": those are as
         * often about a person ("who is Ciara dating", "find Sarah's address"). An outright
         * "look up" is [WebGrounding.asksOutright] (challenger pass, 2026-12-05).
         */
        private val KNOWLEDGE_TRIGGERS =
            setOf(
                "search",
                "lookup",
                "google",
                "online",
                "internet",
                "web",
                "weather",
                "news",
                "latest",
                "forecast",
                "recipe",
                "directions",
                "nearby",
            )
    }

    /**
     * Filter tools by relevance to query.
     *
     * Uses keyword and category matching optimized for small models.
     * Similar pattern to IntentClassifier.
     *
     * @param query User's query (will be normalized to lowercase)
     * @param tools All available tools
     * @param maxTools Maximum tools to return (default: 3)
     * @return List of (Tool, score) pairs sorted by relevance, score >= MIN_SCORE_THRESHOLD only
     */
    fun filterByRelevance(
        query: String,
        tools: List<Tool>,
        maxTools: Int = 3,
    ): List<Pair<Tool, Float>> {
        if (tools.isEmpty() || query.isBlank()) return emptyList()

        val normalizedQuery = query.lowercase().trim()

        // Score all tools, and note which are named by their own words.
        val scored =
            tools.map { tool ->
                val keywords = extractToolKeywords(tool)
                Triple(tool, scoreTool(normalizedQuery, tool, keywords), isNamed(normalizedQuery, tool, keywords))
            }

        // A generic verb ("what", "open", "set") is not enough on its own: a device, app or
        // system tool must also be named by its own words. Search words are the signal for
        // web search, so it keeps its trigger.
        // A question about oneself ("who is my GP") is for the phone's own memories: "who" alone
        // does not send it to the web, though an explicit ask or a topic word still does.
        // "what is <a name>" is a lookup, unless a device tool was named ("what time is it in Tokyo").
        val deviceNamed =
            scored.any { (tool, score, named) -> named && score >= MIN_SCORE_THRESHOLD && tool.category != ToolCategory.KNOWLEDGE }
        val lookup = !deviceNamed && isLookup(query)

        // What leaves the phone is asked for (ADR 0006): an outright ask, a message that is only a
        // public name, or the weather. A topic word ("news", "recipe") is not an ask: it carried names
        // out ("any news from Sarah about the biopsy"), and a lowercase name cannot be told from a topic.
        val asked = asksForSearch(query) || isWeatherAsk(query)
        val eligible =
            scored.filter { (tool, _, named) ->
                when (tool.category) {
                    ToolCategory.KNOWLEDGE -> asked || lookup

                    // "what", "tell", "show" ask about anything: a device question must name its tool.
                    // The clock has a rule of its own: "day" and "time" are in half of what people
                    // say ("on a clear day"), so its words do not name it ([ClockAsk], 2026-12-15).
                    ToolCategory.DEVICE_INFO -> if (tool.id == CLOCK) ClockAsk.asks(query) else named

                    // Action verbs ("turn", "open", "set") are the signal for these, as before.
                    else -> true
                }
            }

        return eligible
            .map { (tool, score, _) ->
                tool to
                    when {
                        // An ask the scoring words miss ("how many days until Friday") still clears the bar.
                        tool.id == CLOCK -> score.coerceAtLeast(ASKED_SCORE)
                        tool.category != ToolCategory.KNOWLEDGE -> score
                        lookup -> (score + LOOKUP_BOOST).coerceAtMost(1f)
                        else -> score.coerceAtLeast(ASKED_SCORE)
                    }
            }.filter { it.second >= MIN_SCORE_THRESHOLD }
            .sortedByDescending { it.second }
            .take(maxTools)
    }

    /**
     * Whether [query] is nothing but "what/who is <a public name>": "What is Mariachi Rumble?",
     * "who was Ada Lovelace", "what's \"Severance\" about". The name is capitalised or quoted. A
     * name typed all in lower case is not seen ("what is love" and "what is mariachi rumble" look
     * the same without a dictionary), and neither is one in a message typed all in capitals or
     * Title Case, where every word looks like a name ("Who Is Ciara Dating").
     */
    fun isLookup(query: String): Boolean {
        // A question about a person is for the phone's own memories, never a search service.
        if (isAboutSomeone(query)) return false
        val letters = query.filter { it.isLetter() }
        if (letters.isNotEmpty() && letters.none { it.isLowerCase() }) return false
        val words = query.split(WHITESPACE_REGEX).map { w -> w.filter { it.isLetter() } }.filter { it.length >= 2 }
        if (words.size >= 3 && words.all { it[0].isUpperCase() }) return false
        return LOOKUP_REGEX.matches(query)
    }

    /**
     * Why the web is open or shut for [query], as one word for the turn's log line: `asked`,
     * `weather`, `lookup`, `about-someone` or `not-asked`. Never the query's words. A device tool
     * named in the same message can still shut a lookup ([filterByRelevance] decides).
     */
    fun webGate(query: String): String =
        when {
            asksForSearch(query) -> "asked"
            isWeatherAsk(query) -> "weather"
            isLookup(query) -> "lookup"
            isAboutSomeone(query) -> "about-someone"
            else -> "not-asked"
        }

    /**
     * Whether a message a bare ask borrows ("search it" after it) may go to the web without the
     * person seeing it first: a lookup ("what is Mariachi Rumble?"), or a short topic with no person
     * in it ("cork events"). Stricter than the gate, because the person never typed these words as a
     * search: no person word, at most [BORROWED_MAX_WORDS] words, no capitalised word after the first
     * (a name: "Dr Patel said…"), no address and no run of digits (a phone number). Anything else is
     * held as a draft, which costs one tap; a leak cannot be taken back.
     */
    fun sendsOnItsOwn(borrowed: String): Boolean {
        if (isLookup(borrowed)) return true
        if (isAboutSomeone(borrowed) || '@' in borrowed || borrowed.count { it.isDigit() } >= 5) return false
        val words = borrowed.split(WHITESPACE_REGEX).filter { w -> w.any { it.isLetterOrDigit() } }
        if (words.isEmpty() || words.size > BORROWED_MAX_WORDS) return false
        return words.drop(1).none { w -> w.firstOrNull { it.isLetter() }?.isUpperCase() == true }
    }

    /**
     * Whether [question] reads as a question about the public world, so a plain answer to it may be
     * OFFERED the search chip: it opens like a question or ends in "?", has at least
     * [WORLD_MIN_WORDS] words, is about no person ([isAboutSomeone]), not M1K3 itself, not the
     * phone and not one's own affairs, and its helping verb is followed by a thing, not a name.
     * This opens nothing. The chip puts a draft in the composer that the person reads and sends.
     */
    fun asksAboutTheWorld(question: String): Boolean {
        val words =
            question
                .lowercase()
                .replace(APOSTROPHE_REGEX, "")
                .split(WORD_SPLIT_REGEX)
                .filter { it.isNotEmpty() }
        if (words.size < WORLD_MIN_WORDS) return false
        // A sum is worked out, not looked up: "What is 17 times 23?" had the chip under 391 (2026-12-15).
        // It needs a word of working as well as numbers: "what is 1984" is a book.
        if (words.any { it in SUM_DOINGS } && words.any { w -> w.all { it.isDigit() } } && words.all { w -> w.all { it.isDigit() } || w in SUM_WORDS }) return false
        if (isAboutSomeoneElse(question)) return false
        // The generic "you"/"I" is forgiven once; a second person word is someone ("how do i tell my boss").
        val howTo = GENERIC_YOU.find(words.joinToString(" "))?.takeIf { it.groupValues[1] !in OWN_DOINGS }
        val anyone = howTo != null && words.count { it in SECOND_PERSON || it in FIRST_PERSON } == 1
        if (!anyone && words.any { it in SECOND_PERSON }) return false
        if (!anyone && words.any { it in FIRST_PERSON }) return false
        if (words.any { it in OWN_AFFAIRS }) return false
        if (words.size <= PHONE_MAX_WORDS && words.any { it in PHONE_WORDS }) return false
        if (words.first() !in QUESTION_OPENERS && !question.trimEnd().endsWith("?")) return false
        // "what is X" defines a thing, whatever X is. Any other helping verb must be
        // followed by a thing, not a name.
        // Not "who is": a lowercase "who is sarah" is a person, and a capitalised public name is
        // already a lookup (code review, 2026-12-15).
        val defines = words[0] == "whats" || (words[0] == "what" && words[1] in setOf("is", "are", "was", "were"))
        if (defines || anyone) return true
        // "what does serendipity mean": a word's meaning is the world's, whatever the word.
        if (words[0] == "what" && words[1] == "does" && words.last() == "mean") return true
        // The verb may be a word or two in: "what time is tom picking up…", "when does the Luas stop".
        // "who's niamh again", "where's dad": the verb is inside the first word.
        val verbAt = if (words[0] in CONTRACTED) 0 else words.take(VERB_WITHIN).indexOfFirst { it in HELPING_VERBS }
        return verbAt < 0 || words.getOrNull(verbAt + 1) in DETERMINERS
    }

    /** A search asked for outright, or a bare "web search?" that means the question before it. */
    private fun asksForSearch(query: String): Boolean =
        WebGrounding.asksOutright(query) || OUTRIGHT_REGEX.containsMatchIn(query) || WebGrounding.asksBareSearch(query)

    /** The weather opens the web, unless it is someone else's ("where my sister lives"). */
    private fun isWeatherAsk(query: String): Boolean {
        val words = query.lowercase().split(WORD_SPLIT_REGEX)
        if ("weather" in words) return !isAboutSomeoneElse(query)
        return "forecast" in words && !isAboutSomeone(query)
    }

    /**
     * Whether [query] is about a person: the one asking ("my", "I"), or [isAboutSomeoneElse].
     * Such a question opens the web only when asked outright, or about one's own weather.
     */
    fun isAboutSomeone(query: String): Boolean =
        query.lowercase().split(WORD_SPLIT_REGEX).any { it in FIRST_PERSON } || isAboutSomeoneElse(query)

    /** Someone the asker means: "her", "Tom's" (any case or alphabet), or family by relation ("Mum"). */
    private fun isAboutSomeoneElse(query: String): Boolean {
        val lower = query.lowercase()
        if (lower.split(WORD_SPLIT_REGEX).any { it in THIRD_PERSON || it in RELATIONS }) return true
        return lower.split(WHITESPACE_REGEX).any { raw ->
            val word = raw.trim { !it.isLetter() && it != '\'' && it != '\u2019' }
            val stem = word.removeSuffix("'s").removeSuffix("\u2019s")
            stem != word && stem.isNotEmpty() && stem.all { it.isLetter() } && stem !in NOT_PEOPLE
        }
    }

    /** Whether any of the tool's own words (from its id or description) appear in the query. */
    private fun isNamed(
        query: String,
        tool: Tool,
        keywords: List<String>,
    ): Boolean {
        // The trigger verbs themselves do not name a tool, even when one is in its id (set_volume).
        val words = query.split(WORD_SPLIT_REGEX).filter { it.length >= MIN_KEYWORD_LENGTH && it !in GENERIC_VERBS }
        val idKeywords =
            tool.id
                .split("_")
                .filter { it.length >= MIN_KEYWORD_LENGTH }
                .map { it.lowercase() }
                .toSet()
        // Whole words only: "Apple" does not name the camera's "app", nor "Offaly" the torch's "off".
        return idKeywords.any { it in words } || keywords.any { it in words }
    }

    /**
     * Extract keywords from tool for matching.
     *
     * Parses:
     * - Snake_case ID: "get_battery_level" → ["get", "battery", "level"]
     * - Description words: "Returns battery..." → ["returns", "battery", ...]
     * - Filters stopwords and short words (< 3 chars)
     *
     * @param tool The tool to extract keywords from
     * @return List of normalized keywords
     */
    fun extractToolKeywords(tool: Tool): List<String> {
        val keywords = mutableSetOf<String>()

        // Parse snake_case ID: "get_battery_level" → ["get", "battery", "level"]
        tool.id
            .split("_")
            .filter { it.length >= MIN_KEYWORD_LENGTH }
            .forEach { keywords.add(it.lowercase()) }

        // Extract description words (use pre-compiled regex)
        tool.description
            .lowercase()
            .split(WORD_SPLIT_REGEX)
            .filter { word ->
                word.length >= MIN_KEYWORD_LENGTH &&
                    word !in STOPWORDS
            }.forEach { keywords.add(it) }

        return keywords.toList()
    }

    /**
     * Score tool relevance to query.
     *
     * Scoring algorithm:
     * - Category trigger: +0.4 points
     *   - APPS: "open|launch|start"
     *   - DEVICE_INFO: "what|current|get|show|tell"
     *   - SYSTEM: "set|change|turn|toggle|enable|disable|don't"
     * - Keyword match: +0.2 per matching keyword, max +0.6
     * - Minimum threshold: 0.3 (filters weak matches)
     * - Total: Capped at 1.0
     *
     * @param query Normalized query (lowercase)
     * @param tool Tool to score
     * @param keywords Extracted keywords for the tool
     * @return Relevance score (0.0-1.0)
     */
    fun scoreTool(
        query: String,
        tool: Tool,
        keywords: List<String>,
    ): Float {
        val normalizedQuery = query.lowercase()

        var score = 0.0f

        // 1. Category trigger scoring (+0.4)
        // Strip apostrophes BEFORE splitting to handle contractions properly
        // "What's the time" → "Whats the time" → ["whats", "the", "time"]
        // "don't disturb" → "dont disturb" → ["dont", "disturb"]
        val queryWithoutApostrophes = normalizedQuery.replace(APOSTROPHE_REGEX, "")
        val queryWords =
            queryWithoutApostrophes
                .split(WORD_SPLIT_REGEX)
                .filter { it.isNotEmpty() }

        score +=
            when (tool.category) {
                ToolCategory.APPS -> {
                    if (queryWords.any { it in listOf("open", "launch", "start") }) 0.4f else 0.0f
                }

                ToolCategory.DEVICE_INFO -> {
                    if (queryWords.any { it in listOf("what", "whats", "current", "get", "show", "tell") }) 0.4f else 0.0f
                }

                ToolCategory.SYSTEM -> {
                    if (queryWords.any { it in listOf("set", "change", "turn", "toggle", "enable", "disable", "dont") }) 0.4f else 0.0f
                }

                ToolCategory.KNOWLEDGE -> {
                    if (queryWords.any { it in KNOWLEDGE_TRIGGERS } || WebGrounding.asksOutright(query)) 0.4f else 0.0f
                }

                else -> {
                    0.0f
                }
            }

        val queryWordsFiltered =
            normalizedQuery
                .split(WORD_SPLIT_REGEX)
                .filter { it.length >= MIN_KEYWORD_LENGTH }

        // 2a. ID keyword matching (+0.35 per match, capped at +0.7).
        // Words from the tool ID are an authoritative signal — a bare "battery"
        // query should surface get_battery_level even without a category trigger.
        val idKeywords =
            tool.id
                .split("_")
                .filter { it.length >= MIN_KEYWORD_LENGTH }
                .map { it.lowercase() }
                .toSet()

        // Exact-only match for ID keywords — prefix matching here regresses
        // false positives like "timer" → get_current_time (keyword "time").
        val idMatches =
            idKeywords.count { keyword ->
                queryWordsFiltered.any { word -> word == keyword }
            }
        score += (idMatches * 0.35f).coerceAtMost(0.7f)

        // 2b. Description keyword matching (+0.15 per match, capped at +0.45).
        // Description words are weaker — they describe what a tool does,
        // not what it's called.
        // Not for web search: its description ("using", "more", "information") reads like any sentence,
        // and what leaves the phone must be asked for (challenger pass, 2026-12-05).
        val descriptionKeywords = if (tool.category == ToolCategory.KNOWLEDGE) emptyList() else keywords.filter { it !in idKeywords }
        val descriptionMatches =
            descriptionKeywords.count { keyword ->
                queryWordsFiltered.any { word -> word == keyword || word.startsWith(keyword) }
            }
        score += (descriptionMatches * 0.15f).coerceAtMost(0.45f)

        // 3. Cap at 1.0
        return score.coerceAtMost(1.0f)
    }
}
