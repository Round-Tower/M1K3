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

        /**
         * Minimum score threshold for including a tool in results.
         * Tools scoring below this are filtered out to prevent weak matches.
         */
        private const val MIN_SCORE_THRESHOLD = 0.3f

        /**
         * Pre-compiled regexes for performance (avoids recompiling on every query)
         */
        private val WORD_SPLIT_REGEX = Regex("\\W+")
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

        /** A capitalised word with a possessive: "Tom's", "Siobhan's". Contractions are not people. */
        private val POSSESSIVE_REGEX = Regex("""\b([A-Z][a-z]+)['\u2019]s\b""")
        private val CONTRACTIONS =
            setOf("what", "who", "where", "when", "why", "how", "it", "that", "there", "here", "he", "she", "let")

        /** People in one's own life, named by relation: never a public name. */
        private val RELATIONS =
            setOf(
                "mum", "mam", "mom", "mummy", "mammy", "mommy", "dad", "da", "daddy", "gran", "granny", "grandma",
                "grandad", "grandpa", "nana", "nan", "auntie", "aunty", "uncle", "sis", "bro",
            )

        /**
         * What may still open the web for a question about a person: an ask for the web itself,
         * anywhere in the message ("search my name on the internet": the asking is the consent),
         * or the weather where they are.
         */
        private val PERSONAL_TOPICS = setOf("search", "google", "googled", "online", "internet", "web", "lookup", "weather", "forecast", "nearby")

        /** The device, app and system triggers: verbs that say what kind of thing is asked, not which tool. */
        private val GENERIC_VERBS =
            setOf(
                "open", "launch", "start", "what", "whats", "current", "get", "show", "tell",
                "set", "change", "turn", "toggle", "enable", "disable", "dont",
            )

        /** Words that make a question about a person: the one asking, or someone they mean (security and challenger passes, 2026-12-05). */
        private val PERSONAL =
            setOf(
                "i", "im", "me", "my", "mine", "myself", "we", "us", "our", "ours",
                "he", "she", "him", "her", "his", "hers",
            )

        /** What a lookup adds to web search's score: enough to pass the threshold on its own. */
        private const val LOOKUP_BOOST = 0.4f

        /**
         * The words that make web search a candidate. Not "who", "find" or "look": those are as
         * often about a person ("who is Ciara dating", "find Sarah's address"). An outright
         * "look up" is [WebGrounding.asksOutright] (challenger pass, 2026-12-05).
         */
        private val KNOWLEDGE_TRIGGERS =
            setOf(
                "search", "lookup", "google", "online", "internet", "web", "weather", "news", "latest", "forecast", "recipe",
                "directions", "nearby",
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
        val webAllowed =
            !isAboutSomeone(query) ||
                WebGrounding.asksOutright(query) ||
                normalizedQuery.split(WORD_SPLIT_REGEX).any { it in PERSONAL_TOPICS }
        val eligible =
            scored.filter { (tool, _, named) ->
                when (tool.category) {
                    ToolCategory.KNOWLEDGE -> webAllowed
                    // "what", "tell", "show" ask about anything: a device question must name its tool.
                    ToolCategory.DEVICE_INFO -> named
                    // Action verbs ("turn", "open", "set") are the signal for these, as before.
                    else -> true
                }
            }

        // "what is <a name>" is a lookup, unless a device tool was named ("what time is it in Tokyo").
        val deviceNamed =
            eligible.any { (tool, score, named) -> named && score >= MIN_SCORE_THRESHOLD && tool.category != ToolCategory.KNOWLEDGE }
        val lookup = !deviceNamed && isLookup(query)

        // Filter by minimum threshold, sort by score descending, take maxTools
        return eligible
            .map { (tool, score, _) ->
                tool to if (lookup && tool.category == ToolCategory.KNOWLEDGE) (score + LOOKUP_BOOST).coerceAtMost(1f) else score
            }.filter { it.second >= MIN_SCORE_THRESHOLD }
            .sortedByDescending { it.second }
            .take(maxTools)
    }

    /**
     * Whether [query] asks what, who or where a named thing is: "what is Mariachi
     * Rumble?", "who was Ada Lovelace", "what's \"Severance\" about". The name is a
     * capitalised word after the question (not "I") or anything in quotes. A name
     * typed all in lower case is not seen: "what is love" and "what is mariachi
     * rumble" look the same without a dictionary.
     */
    fun isLookup(query: String): Boolean {
        // A question about a person is for the phone's own memories, never a search service.
        if (isAboutSomeone(query)) return false
        return LOOKUP_REGEX.matches(query)
    }

    /**
     * Whether [query] is about a person: the one asking ("my", "I"), someone they mean ("her",
     * "Tom's"), or family by relation ("Mum"). Such a question opens the web only when asked
     * outright or about the weather.
     */
    private fun isAboutSomeone(query: String): Boolean {
        val words = query.lowercase().split(WORD_SPLIT_REGEX)
        if (words.any { it in PERSONAL || it in RELATIONS }) return true
        return POSSESSIVE_REGEX.findAll(query).any { it.groupValues[1].lowercase() !in CONTRACTIONS }
    }

    /** Whether any of the tool's own words (from its id or description) appear in the query. */
    private fun isNamed(
        query: String,
        tool: Tool,
        keywords: List<String>,
    ): Boolean {
        // The trigger verbs themselves do not name a tool, even when one is in its id (set_volume).
        val words = query.split(WORD_SPLIT_REGEX).filter { it.length >= MIN_KEYWORD_LENGTH && it !in GENERIC_VERBS }
        val idKeywords = tool.id.split("_").filter { it.length >= MIN_KEYWORD_LENGTH }.map { it.lowercase() }.toSet()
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
