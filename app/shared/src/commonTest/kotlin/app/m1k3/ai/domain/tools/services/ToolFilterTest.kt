package app.m1k3.ai.domain.tools.services

import app.m1k3.ai.domain.tools.ParameterType
import app.m1k3.ai.domain.tools.Tool
import app.m1k3.ai.domain.tools.ToolCategory
import app.m1k3.ai.domain.tools.ToolParameter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Tests for ToolFilter - Relevance-based tool filtering for small models
 *
 * TDD: These tests define the contract for filtering tools by query relevance.
 * Goal: Reduce prompt bloat from 150 tokens (11 tools) to 0-50 tokens (0-3 tools).
 */
class ToolFilterTest {
    private val filter = ToolFilter()

    // ===== Test Fixtures =====

    private fun createTestTools(): List<Tool> =
        listOf(
            Tool(
                id = "get_battery_level",
                name = "Get Battery",
                description = "Returns the current battery level as a percentage",
                parameters = emptyList(),
                category = ToolCategory.DEVICE_INFO,
            ),
            Tool(
                id = "get_current_time",
                name = "Get Time",
                description = "Returns the current date, day and time in the specified format",
                parameters =
                    listOf(
                        ToolParameter(
                            name = "format",
                            description = "Time format",
                            type = ParameterType.STRING,
                            required = false,
                        ),
                    ),
                category = ToolCategory.DEVICE_INFO,
            ),
            Tool(
                id = "toggle_flashlight",
                name = "Toggle Flashlight",
                description = "Turns the device flashlight on or off",
                parameters =
                    listOf(
                        ToolParameter(
                            name = "enable",
                            description = "Turn on (true) or off (false)",
                            type = ParameterType.BOOLEAN,
                            required = true,
                        ),
                    ),
                category = ToolCategory.SYSTEM,
            ),
            Tool(
                id = "open_camera",
                name = "Open Camera",
                description = "Opens the device camera app",
                parameters = emptyList(),
                category = ToolCategory.APPS,
            ),
            Tool(
                id = "open_browser",
                name = "Open Browser",
                description = "Opens a URL in the default web browser",
                parameters =
                    listOf(
                        ToolParameter(
                            name = "url",
                            description = "URL to open",
                            type = ParameterType.STRING,
                            required = true,
                        ),
                    ),
                category = ToolCategory.APPS,
            ),
            Tool(
                id = "set_volume",
                name = "Set Volume",
                description = "Sets the volume level for a stream",
                parameters =
                    listOf(
                        ToolParameter(
                            name = "level",
                            description = "Volume level 0-100",
                            type = ParameterType.NUMBER,
                            required = true,
                        ),
                    ),
                category = ToolCategory.SYSTEM,
            ),
        )

    // ===== Keyword Extraction Tests =====

    @Test
    fun `extractToolKeywords parses snake_case ID`() {
        val tool =
            Tool(
                id = "get_battery_level",
                name = "Test",
                description = "Test tool",
                parameters = emptyList(),
                category = ToolCategory.DEVICE_INFO,
            )

        val keywords = filter.extractToolKeywords(tool)

        assertTrue(keywords.contains("get"))
        assertTrue(keywords.contains("battery"))
        assertTrue(keywords.contains("level"))
    }

    @Test
    fun `extractToolKeywords extracts description words`() {
        val tool =
            Tool(
                id = "test_tool",
                name = "Test",
                description = "Returns the current battery percentage",
                parameters = emptyList(),
                category = ToolCategory.DEVICE_INFO,
            )

        val keywords = filter.extractToolKeywords(tool)

        assertTrue(keywords.contains("returns"))
        assertTrue(keywords.contains("current"))
        assertTrue(keywords.contains("battery"))
        assertTrue(keywords.contains("percentage"))
    }

    @Test
    fun `extractToolKeywords filters stopwords`() {
        val tool =
            Tool(
                id = "test_tool",
                name = "Test",
                description = "the tool is for a test of the system",
                parameters = emptyList(),
                category = ToolCategory.SYSTEM,
            )

        val keywords = filter.extractToolKeywords(tool)

        // Stopwords should be filtered
        assertTrue(!keywords.contains("the"))
        assertTrue(!keywords.contains("for"))
        assertTrue(!keywords.contains("of"))

        // Real keywords should be kept
        assertTrue(keywords.contains("tool"))
        assertTrue(keywords.contains("test"))
        assertTrue(keywords.contains("system"))
    }

    @Test
    fun `extractToolKeywords handles short words`() {
        val tool =
            Tool(
                id = "a_b_c", // Very short words
                name = "Test",
                description = "a to in on", // All short/stopwords
                parameters = emptyList(),
                category = ToolCategory.SYSTEM,
            )

        val keywords = filter.extractToolKeywords(tool)

        // Single-letter and 2-letter words should be filtered
        assertTrue(keywords.isEmpty() || keywords.all { it.length > 2 })
    }

    // ===== Scoring Tests =====

    @Test
    fun `scoreTool returns 0 for no match`() {
        val tool = createTestTools()[2] // toggle_flashlight
        val query = "teach me about ireland"
        val keywords = filter.extractToolKeywords(tool)

        val score = filter.scoreTool(query, tool, keywords)

        assertEquals(0.0f, score)
    }

    @Test
    fun `scoreTool scores DEVICE_INFO category trigger correctly`() {
        val tool = createTestTools()[0] // get_battery_level
        val keywords = filter.extractToolKeywords(tool)

        // DEVICE_INFO category should match "what/get/current/show/tell"
        val queries = listOf("what is", "get the", "current status", "show me", "tell me")

        queries.forEach { query ->
            val score = filter.scoreTool(query, tool, keywords)
            assertTrue(score >= 0.4f, "Query '$query' should trigger DEVICE_INFO category (+0.4)")
        }
    }

    @Test
    fun `scoreTool scores APPS category trigger correctly`() {
        val tool = createTestTools()[3] // open_camera
        val keywords = filter.extractToolKeywords(tool)

        // APPS category should match "open/launch/start"
        val queries = listOf("open the", "launch app", "start camera")

        queries.forEach { query ->
            val score = filter.scoreTool(query, tool, keywords)
            assertTrue(score >= 0.4f, "Query '$query' should trigger APPS category (+0.4)")
        }
    }

    @Test
    fun `scoreTool scores SYSTEM category trigger correctly`() {
        val tool = createTestTools()[2] // toggle_flashlight
        val keywords = filter.extractToolKeywords(tool)

        // SYSTEM category should match "set/change/turn/toggle/enable/disable"
        val queries = listOf("set the", "change it", "turn on", "toggle this", "enable feature", "disable mode")

        queries.forEach { query ->
            val score = filter.scoreTool(query, tool, keywords)
            assertTrue(score >= 0.4f, "Query '$query' should trigger SYSTEM category (+0.4)")
        }
    }

    @Test
    fun `scoreTool scores keyword match correctly`() {
        val tool = createTestTools()[0] // get_battery_level
        val keywords = filter.extractToolKeywords(tool)

        // Query with "battery" keyword should add +0.2
        val score = filter.scoreTool("check battery", tool, keywords)

        assertTrue(score >= 0.2f, "Keyword 'battery' should add +0.2")
    }

    @Test
    fun `scoreTool combines category and keyword scores`() {
        val tool = createTestTools()[1] // get_current_time
        val keywords = filter.extractToolKeywords(tool)

        // "what time is it" should trigger:
        // - DEVICE_INFO category (+0.4)
        // - "time" keyword (+0.2)
        // Total: 0.6+
        val score = filter.scoreTool("what time is it", tool, keywords)

        assertTrue(score >= 0.6f, "Should combine category (0.4) + keyword (0.2) = 0.6+")
    }

    @Test
    fun `scoreTool caps score at 1_0`() {
        val tool =
            Tool(
                id = "get_current_battery_time_level_status", // Many keywords
                name = "Test",
                description = "returns shows displays current battery percentage",
                parameters = emptyList(),
                category = ToolCategory.DEVICE_INFO,
            )
        val keywords = filter.extractToolKeywords(tool)

        // Query with category match + many keyword matches
        // Keywords: get, current, battery, time, level, status, returns, shows, displays, percentage
        // Query matches: get, current, battery, level (4+ matches = 0.6+ keyword score)
        val score = filter.scoreTool("what current battery level status", tool, keywords)

        // Score: 0.4 (category) + 0.6 (keywords maxed) = 1.0
        assertEquals(1.0f, score, "Score should be capped at 1.0")
    }

    @Test
    fun `scoreTool handles case insensitivity`() {
        val tool = createTestTools()[0] // get_battery_level
        val keywords = filter.extractToolKeywords(tool)

        val score1 = filter.scoreTool("BATTERY", tool, keywords)
        val score2 = filter.scoreTool("battery", tool, keywords)
        val score3 = filter.scoreTool("Battery", tool, keywords)

        assertEquals(score1, score2)
        assertEquals(score2, score3)
    }

    // ===== Filtering Tests =====

    @Test
    fun `filterByRelevance returns empty for no matches`() {
        val tools = createTestTools()
        val query = "teach me about ireland"

        val results = filter.filterByRelevance(query, tools, maxTools = 3)

        assertTrue(results.isEmpty(), "Educational query should match no tools")
    }

    @Test
    fun `filterByRelevance returns tools sorted by score`() {
        val tools = createTestTools()
        val query = "what time is it"

        val results = filter.filterByRelevance(query, tools, maxTools = 3)

        // get_current_time should be first (highest score)
        assertTrue(results.isNotEmpty())
        assertEquals("get_current_time", results[0].first.id)

        // Scores should be descending
        for (i in 0 until results.size - 1) {
            assertTrue(
                results[i].second >= results[i + 1].second,
                "Scores should be sorted descending",
            )
        }
    }

    @Test
    fun `filterByRelevance respects maxTools limit`() {
        val tools = createTestTools()
        val query = "open" // Should match multiple APPS tools

        val results = filter.filterByRelevance(query, tools, maxTools = 2)

        assertTrue(results.size <= 2, "Should respect maxTools limit of 2")
    }

    @Test
    fun `filterByRelevance handles empty tools list`() {
        val results = filter.filterByRelevance("query", emptyList(), maxTools = 3)

        assertTrue(results.isEmpty())
    }

    @Test
    fun `filterByRelevance handles empty query`() {
        val tools = createTestTools()

        val results = filter.filterByRelevance("", tools, maxTools = 3)

        assertTrue(results.isEmpty(), "Empty query should match no tools")
    }

    @Test
    fun `filterByRelevance only returns tools with score greater than 0`() {
        val tools = createTestTools()
        val query = "flashlight" // Should only match toggle_flashlight

        val results = filter.filterByRelevance(query, tools, maxTools = 5)

        // Should filter out 0-score tools
        results.forEach { (tool, score) ->
            assertTrue(score > 0.0f, "Tool ${tool.id} has zero score, should be filtered")
        }
    }

    // ===== Real-World Query Tests =====

    @Test
    fun `What time is it - returns get_current_time only`() {
        val tools = createTestTools()
        val query = "What time is it?"

        val results = filter.filterByRelevance(query, tools, maxTools = 3)

        assertTrue(results.isNotEmpty(), "Should find relevant tool")
        assertEquals("get_current_time", results[0].first.id)
        // Should have high score (category + keyword)
        assertTrue(results[0].second >= 0.6f)
    }

    @Test
    fun `Open camera - returns open_camera only`() {
        val tools = createTestTools()
        val query = "Open camera"

        val results = filter.filterByRelevance(query, tools, maxTools = 3)

        assertTrue(results.isNotEmpty(), "Should find relevant tool")
        assertEquals("open_camera", results[0].first.id)
        assertTrue(results[0].second >= 0.6f)
    }

    @Test
    fun `Teach me about Ireland - returns no tools`() {
        val tools = createTestTools()
        val query = "Teach me about Ireland"

        val results = filter.filterByRelevance(query, tools, maxTools = 3)

        assertTrue(results.isEmpty(), "Educational query should return no tools")
    }

    @Test
    fun `Turn on flashlight - returns toggle_flashlight only`() {
        val tools = createTestTools()
        val query = "Turn on flashlight"

        val results = filter.filterByRelevance(query, tools, maxTools = 3)

        assertTrue(results.isNotEmpty(), "Should find relevant tool")
        assertEquals("toggle_flashlight", results[0].first.id)
        assertTrue(results[0].second >= 0.6f)
    }

    @Test
    fun `What's my battery - returns get_battery_level only`() {
        val tools = createTestTools()
        val query = "What's my battery"

        val results = filter.filterByRelevance(query, tools, maxTools = 3)

        assertTrue(results.isNotEmpty(), "Should find relevant tool")
        assertEquals("get_battery_level", results[0].first.id)
        assertTrue(results[0].second >= 0.6f)
    }

    @Test
    fun `Single bare ID keyword passes threshold - battery alone`() {
        // Regression: "battery percent and time of day?" used to score 0.2 (below 0.3)
        // because a single description-keyword match gave only +0.2. ID keywords are
        // the authoritative signal — they should push a query above threshold.
        val tools = createTestTools()

        val results = filter.filterByRelevance("battery", tools, maxTools = 3)

        assertTrue(results.isNotEmpty(), "Bare ID keyword 'battery' should match get_battery_level")
        assertEquals("get_battery_level", results[0].first.id)
    }

    @Test
    fun `Multi-tool query with only bare ID keywords surfaces both tools`() {
        val tools = createTestTools()
        val query = "battery percent and time of day"

        val results = filter.filterByRelevance(query, tools, maxTools = 5)

        val ids = results.map { it.first.id }.toSet()
        assertTrue("get_battery_level" in ids, "battery → get_battery_level")
        assertTrue("get_current_time" in ids, "time → get_current_time")
    }

    @Test
    fun `Help me - ambiguous query returns limited tools`() {
        val tools = createTestTools()
        val query = "Help me"

        val results = filter.filterByRelevance(query, tools, maxTools = 3)

        // May match some tools or none, but should respect maxTools
        assertTrue(results.size <= 3)
    }

    @Test
    fun `Open browser with URL - returns open_browser`() {
        val tools = createTestTools()
        val query = "Open browser to google.com"

        val results = filter.filterByRelevance(query, tools, maxTools = 3)

        assertTrue(results.isNotEmpty(), "Should find relevant tool")
        assertEquals("open_browser", results[0].first.id)
    }

    @Test
    fun `Set volume - returns set_volume only`() {
        val tools = createTestTools()
        val query = "Set volume to 50"

        val results = filter.filterByRelevance(query, tools, maxTools = 3)

        assertTrue(results.isNotEmpty(), "Should find relevant tool")
        assertEquals("set_volume", results[0].first.id)
        assertTrue(results[0].second >= 0.6f)
    }

    // ===== Edge Case Tests (Apostrophes & Contractions) =====

    @Test
    fun `Apostrophe in query - What's matches DEVICE_INFO category`() {
        val tools = createTestTools()
        val query = "What's the time"

        val results = filter.filterByRelevance(query, tools, maxTools = 3)

        assertTrue(results.isNotEmpty(), "Should find tool despite apostrophe")
        assertEquals("get_current_time", results[0].first.id)
        // Should get category trigger (0.4) + keyword (0.2+) = 0.6+
        assertTrue(results[0].second >= 0.6f, "Expected 0.6+, got ${results[0].second}")
    }

    @Test
    fun `Contraction - Don't matches category trigger`() {
        val tool =
            Tool(
                id = "disable_notifications",
                name = "Disable",
                description = "Disables notifications",
                parameters = emptyList(),
                category = ToolCategory.SYSTEM,
            )
        val keywords = filter.extractToolKeywords(tool)

        // "don't" should match "disable" category (SYSTEM)
        val score = filter.scoreTool("don't disturb me", tool, keywords)

        // Should get SYSTEM category trigger (0.4+)
        assertTrue(score >= 0.4f, "Contraction should trigger category, got $score")
    }

    @Test
    fun `Multiple apostrophes handled correctly`() {
        val tools = createTestTools()
        val query = "What's today's time" // Two apostrophes

        val results = filter.filterByRelevance(query, tools, maxTools = 3)

        assertTrue(results.isNotEmpty())
        assertEquals("get_current_time", results[0].first.id)
        assertTrue(results[0].second >= 0.6f)
    }

    // ===== Edge Case Tests (Overlapping Keywords) =====

    @Test
    fun `Timer query does not match time tool`() {
        val tools =
            listOf(
                Tool(
                    id = "get_current_time",
                    name = "Get Time",
                    description = "Returns the current time",
                    parameters = emptyList(),
                    category = ToolCategory.DEVICE_INFO,
                ),
                Tool(
                    id = "set_timer",
                    name = "Set Timer",
                    description = "Creates a countdown timer",
                    parameters = emptyList(),
                    category = ToolCategory.SYSTEM,
                ),
            )

        val results = filter.filterByRelevance("Set a timer for 5 minutes", tools, maxTools = 3)

        // set_timer should be first
        assertTrue(results.isNotEmpty())
        assertEquals("set_timer", results[0].first.id)

        // get_current_time should NOT be in results (or have much lower score)
        val timeToolInResults = results.find { it.first.id == "get_current_time" }
        if (timeToolInResults != null) {
            // If it made it in, score should be < 0.3 (below threshold)
            assertTrue(
                timeToolInResults.second < 0.3f,
                "get_current_time shouldn't match 'timer' query, score: ${timeToolInResults.second}",
            )
        }
    }

    @Test
    fun `Time query does not match timer tool`() {
        val tools =
            listOf(
                Tool(
                    id = "get_current_time",
                    name = "Get Time",
                    description = "Returns the current time",
                    parameters = emptyList(),
                    category = ToolCategory.DEVICE_INFO,
                ),
                Tool(
                    id = "set_timer",
                    name = "Set Timer",
                    description = "Creates a countdown timer",
                    parameters = emptyList(),
                    category = ToolCategory.SYSTEM,
                ),
            )

        val results = filter.filterByRelevance("What time is it", tools, maxTools = 3)

        // get_current_time should be first
        assertTrue(results.isNotEmpty())
        assertEquals("get_current_time", results[0].first.id)

        // set_timer should NOT be in results (or have much lower score)
        val timerToolInResults = results.find { it.first.id == "set_timer" }
        if (timerToolInResults != null) {
            assertTrue(
                timerToolInResults.second < 0.3f,
                "set_timer shouldn't match 'time' query, score: ${timerToolInResults.second}",
            )
        }
    }

    // ===== Web Search / KNOWLEDGE Category Tests =====

    private fun createToolsWithWebSearch(): List<Tool> =
        createTestTools() +
            Tool(
                id = "web_search",
                name = "Web Search",
                description = "Search the web for weather, news, facts, answers, information, directions, and more using DuckDuckGo. No API key, no tracking.",
                parameters =
                    listOf(
                        ToolParameter(
                            name = "query",
                            type = ParameterType.STRING,
                            description = "Search query",
                            required = true,
                        ),
                    ),
                category = ToolCategory.KNOWLEDGE,
            )

    @Test
    fun `Weather query matches web_search`() {
        val tools = createToolsWithWebSearch()
        val results = filter.filterByRelevance("What's the weather like?", tools, maxTools = 3)

        assertTrue(results.isNotEmpty(), "Weather query should match web_search")
        assertEquals("web_search", results[0].first.id)
        assertTrue(results[0].second >= 0.4f)
    }

    @Test
    fun `Search query matches web_search`() {
        val tools = createToolsWithWebSearch()
        val results = filter.filterByRelevance("Search for pizza near me", tools, maxTools = 3)

        assertTrue(results.isNotEmpty(), "Search query should match web_search")
        assertEquals("web_search", results[0].first.id)
        assertTrue(results[0].second >= 0.4f)
    }

    @Test
    fun `Look up query matches web_search`() {
        val tools = createToolsWithWebSearch()
        val results = filter.filterByRelevance("Look up the latest news", tools, maxTools = 3)

        assertTrue(results.isNotEmpty(), "Look up query should match web_search")
        assertEquals("web_search", results[0].first.id)
    }

    @Test
    fun `who alone does not search, a name does`() {
        // Challenger pass, 2026-12-05: "who" was a search word by itself, so "Who is Ciara dating" went out.
        val tools = createToolsWithWebSearch()

        assertTrue(filter.filterByRelevance("Who is the president of France?", tools, maxTools = 3).none { it.first.id == "web_search" })
        assertEquals("web_search", filter.filterByRelevance("Who is Emmanuel Macron?", tools, maxTools = 3).firstOrNull()?.first?.id)
    }

    @Test
    fun `a topic word alone does not search, asking does`() {
        // Review pass, 2026-12-05: "news", "latest" and "recipe" carried names out ("any news from Sarah
        // about the biopsy"), and a lowercase name cannot be told from a topic. ADR 0006: the user asks.
        val tools = createToolsWithWebSearch()
        for (q in listOf("a recipe for pasta carbonara", "what's the latest news")) {
            assertTrue(filter.filterByRelevance(q, tools, maxTools = 3).none { it.first.id == "web_search" }, q)
        }
        for (q in listOf("search the web for the latest news", "do a quick search on bin collection days", "what's the weather in Dublin")) {
            assertEquals("web_search", filter.filterByRelevance(q, tools, maxTools = 3).firstOrNull()?.first?.id, q)
        }
    }

    @Test
    fun `Google query matches web_search`() {
        val tools = createToolsWithWebSearch()
        val results = filter.filterByRelevance("Google how to fix a flat tire", tools, maxTools = 3)

        assertTrue(results.isNotEmpty(), "Google query should match web_search")
        assertEquals("web_search", results[0].first.id)
    }

    @Test
    fun `KNOWLEDGE category scores on search and weather triggers`() {
        val tool =
            Tool(
                id = "web_search",
                name = "Web Search",
                description = "Search the web",
                parameters = emptyList(),
                category = ToolCategory.KNOWLEDGE,
            )
        val keywords = filter.extractToolKeywords(tool)

        val searchQueries = listOf("search for", "look up the tides", "weather today", "google it", "latest news")
        searchQueries.forEach { query ->
            val score = filter.scoreTool(query, tool, keywords)
            assertTrue(score >= 0.4f, "Query '$query' should trigger KNOWLEDGE category (+0.4), got $score")
        }
        // As often about a person as a search (challenger pass, 2026-12-05).
        for (query in listOf("find me", "who is")) {
            assertTrue(filter.scoreTool(query, tool, keywords) < 0.3f, query)
        }
    }

    @Test
    fun `web_search does not match pure device queries`() {
        val tools = createToolsWithWebSearch()
        val results = filter.filterByRelevance("What's my battery level?", tools, maxTools = 3)

        assertTrue(results.isNotEmpty())
        // Battery should still be first, not web_search
        assertEquals("get_battery_level", results[0].first.id)
    }

    @Test
    fun `web_search does not match educational queries with no search intent`() {
        val tools = createToolsWithWebSearch()
        val results = filter.filterByRelevance("Teach me about Ireland", tools, maxTools = 3)

        // Should NOT include web_search for pure conversational queries
        val webSearch = results.find { it.first.id == "web_search" }
        assertTrue(
            webSearch == null || webSearch.second < 0.3f,
            "Educational query without search intent should not match web_search",
        )
    }

    @Test
    fun `Minimum score threshold filters weak matches`() {
        val tool =
            Tool(
                id = "unrelated_tool",
                name = "Unrelated",
                description = "Does something else entirely",
                parameters = emptyList(),
                category = ToolCategory.FILES,
            )

        val results = filter.filterByRelevance("random query text", listOf(tool), maxTools = 3)

        // Tool with very low score should be filtered out
        assertTrue(
            results.isEmpty() || results[0].second >= 0.3f,
            "Tools with score < 0.3 should be filtered",
        )
    }

    // ===== Lookups (Kev's Pixel, 2026-12-05) =====
    // Signed: Kev + claude-opus-5.5, 2026-12-05, for these tests only. Prior: Unknown (the rest of
    // this file is unsigned). Kev: "websearch is not working well". On his Pixel "what is Mariachi
    // Rumble?" got battery, time and volume (each lifted by the word "what" alone) and no search.

    @Test
    fun `a bare what does not bring in device tools`() {
        val results = filter.filterByRelevance("what is the meaning of life", createToolsWithWebSearch(), maxTools = 3)

        assertTrue(results.isEmpty(), "got ${results.map { it.first.id }}")
    }

    @Test
    fun `what is a named thing is a web lookup, not a device question`() {
        val results = filter.filterByRelevance("what is Mariachi Rumble?", createToolsWithWebSearch(), maxTools = 3)

        assertEquals(listOf("web_search"), results.map { it.first.id })
    }

    @Test
    fun `who questions about a name are lookups too`() {
        for (q in listOf("who was Ada Lovelace", "What's \"Severance\" about")) {
            val results = filter.filterByRelevance(q, createToolsWithWebSearch(), maxTools = 3)
            assertEquals("web_search", results.firstOrNull()?.first?.id, q)
        }
    }

    @Test
    fun `a device question with a name in it stays with the device`() {
        val results = filter.filterByRelevance("What time is it in Tokyo", createToolsWithWebSearch(), maxTools = 3)

        assertEquals("get_current_time", results.first().first.id)
        assertTrue(results.none { it.first.id == "web_search" }, "got ${results.map { it.first.id }}")
    }

    @Test
    fun `a name that starts like a tool's word is still a name`() {
        // Review pass, 2026-12-05: "Apple" began with the camera's word "app" and "Offaly" with the
        // torch's "off", which counted as naming those tools and switched the lookup off.
        for (q in listOf("What is Apple Vision Pro?", "what is Offaly", "what are The Times")) {
            val results = filter.filterByRelevance(q, createToolsWithWebSearch(), maxTools = 3)
            assertEquals("web_search", results.firstOrNull()?.first?.id, "$q got ${results.map { it.first.id }}")
        }
    }

    @Test
    fun `action verbs still reach their tools`() {
        val results = filter.filterByRelevance("turn on the torch", createTestTools(), maxTools = 3)

        assertTrue(results.any { it.first.id == "toggle_flashlight" }, "got ${results.map { it.first.id }}")
    }

    @Test
    fun `the date is the clock's question`() {
        for (q in listOf("what's the date", "what day is it today")) {
            val results = filter.filterByRelevance(q, createToolsWithWebSearch(), maxTools = 3)
            assertEquals("get_current_time", results.firstOrNull()?.first?.id, "$q got ${results.map { it.first.id }}")
        }
    }

    @Test
    fun `a lookup is a question about a name, not any sentence with a capital`() {
        assertTrue(filter.isLookup("what is Mariachi Rumble?"))
        assertFalse(filter.isLookup("what is love"))
        assertFalse(filter.isLookup("I think Mariachi Rumble is fun"))
        assertFalse(filter.isLookup("what is I"))
    }

    @Test
    fun `a question about oneself is never a web lookup`() {
        // Security pass, 2026-12-05: these would have gone to DuckDuckGo before the phone's own
        // memories were read (ADR 0006: no speculative searches).
        for (q in listOf("what is my Mother's maiden name", "who is my GP Dr Murphy", "Where is my Passport", "what was I doing at Bray")) {
            assertFalse(filter.isLookup(q), q)
            val results = filter.filterByRelevance(q, createToolsWithWebSearch(), maxTools = 3)
            assertTrue(results.none { it.first.id == "web_search" }, "$q got ${results.map { it.first.id }}")
        }
    }

    @Test
    fun `asking outright, or about the weather near me, still searches`() {
        for (q in listOf("search the web for my flight BA123", "what's the weather near me", "look up my bus times")) {
            val results = filter.filterByRelevance(q, createToolsWithWebSearch(), maxTools = 3)
            assertTrue(results.any { it.first.id == "web_search" }, "$q got ${results.map { it.first.id }}")
        }
    }

    @Test
    fun `a private question about someone else never goes to the web`() {
        // Challenger pass, 2026-12-05: a capitalised name read as a lookup, so these went to DuckDuckGo.
        // A lookup is now a message that is nothing but a public name; a possessive, a relation, a
        // trailing clause or "where" is a question for the phone's own memories.
        val private =
            listOf(
                "What was Tom's diagnosis", "What is Dad's blood pressure supposed to be", "What's Siobhan's PIN",
                "What is Anna's surname", "Where is Mum", "Where is Sarah tonight", "What is the Wi-Fi password",
                "Who is Ciara dating", "Find Sarah's address", "what's the latest on Tom's surgery", "Who is Mum",
                "Is the app using more data than yesterday", "tell him more about the keys", "what's the news about her operation",
            )
        for (q in private) {
            assertFalse(filter.isLookup(q), q)
            val results = filter.filterByRelevance(q, createToolsWithWebSearch(), maxTools = 3)
            assertTrue(results.none { it.first.id == "web_search" }, "$q got ${results.map { it.first.id }}")
        }
    }

    @Test
    fun `a question about oneself opens the web only when asked outright or about the weather`() {
        // Challenger pass, 2026-12-05: "find", "look", "news" and "latest" had counted as asking.
        for (q in listOf("find my GP's number", "Find my sister's address", "what's the news on my mortgage application",
            "What is the latest on my visa", "look at my calendar", "find my phone")) {
            val results = filter.filterByRelevance(q, createToolsWithWebSearch(), maxTools = 3)
            assertTrue(results.none { it.first.id == "web_search" }, "$q got ${results.map { it.first.id }}")
        }
        for (q in listOf("can you look up my flight BA123", "what's the weather for me tomorrow", "search my name on the internet", "can u look up my bus")) {
            val results = filter.filterByRelevance(q, createToolsWithWebSearch(), maxTools = 3)
            assertTrue(results.any { it.first.id == "web_search" }, "$q got ${results.map { it.first.id }}")
        }
    }

    @Test
    fun `a message that is only a public name is a lookup, greeted or not`() {
        for (q in listOf("What is Mariachi Rumble?", "What's Ozempic", "what is RSV", "Hey, what is Ozempic?",
            "Who is Cillian Murphy?", "what's \"Past Lives\" about", "What is the Steam Deck")) {
            val results = filter.filterByRelevance(q, createToolsWithWebSearch(), maxTools = 3)
            assertEquals("web_search", results.firstOrNull()?.first?.id, "$q got ${results.map { it.first.id }}")
        }
    }

    @Test
    fun `private text gets no way out through a topic word, casing or a relation`() {
        // Review pass, 2026-12-05: each of these still reached DuckDuckGo after the challenger fold.
        val private =
            listOf(
                "what's my online banking password", "What's my Google password", "Is Mum nearby?", "what's my sales forecast",
                "what's the latest on tom's surgery", "WHATS THE LATEST ON TOM'S SURGERY", "What's the latest on Se\u00e1n's surgery",
                "any news on McKenna's biopsy", "Any news from Sarah about the biopsy", "the recipe Siobhan sent",
                "Who Is Ciara Dating", "WHO IS CIARA DATING", "What Is The Wi-Fi Password", "Who is Aunt Mary?",
                "what's the weather like where my sister lives",
                // PR #944's review passes: "on the internet" read as an ask anywhere in a message.
                "my sister posted the photos on the internet", "Did Tom find his ex on the web",
            )
        for (q in private) {
            val results = filter.filterByRelevance(q, createToolsWithWebSearch(), maxTools = 3)
            assertTrue(results.none { it.first.id == "web_search" }, "$q got ${results.map { it.first.id }}")
        }
    }

    // Kev's Pixel, 2026-12-05 (Kev + claude-opus-5.5): "web search?" was no ask, so nothing searched.
    @Test
    fun `a bare search named as a noun opens the web`() {
        for (q in listOf("web search?", "do a web search", "search it", "google that")) {
            val results = filter.filterByRelevance(q, createToolsWithWebSearch(), maxTools = 3)
            assertTrue(results.any { it.first.id == "web_search" }, "$q got ${results.map { it.first.id }}")
        }
        // "check that" after a private question means "check your answer", not "search the web".
        for (q in listOf("check that", "look")) {
            val results = filter.filterByRelevance(q, createToolsWithWebSearch(), maxTools = 3)
            assertTrue(results.none { it.first.id == "web_search" }, "$q got ${results.map { it.first.id }}")
        }
    }

    @Test
    fun `the web gate names its reason without the words`() {
        assertEquals("asked", filter.webGate("search the web for tides"))
        assertEquals("asked", filter.webGate("web search?"))
        assertEquals("weather", filter.webGate("weather in Cork"))
        assertEquals("lookup", filter.webGate("what is Mariachi Rumble?"))
        assertEquals("about-someone", filter.webGate("what is Tom's diagnosis"))
        assertEquals("not-asked", filter.webGate("cork events"))
    }

    @Test
    fun `a web search never takes over a device command`() {
        for (q in listOf("open the web browser", "Open browser to google.com")) {
            val results = filter.filterByRelevance(q, createToolsWithWebSearch(), maxTools = 3)
            assertEquals("open_browser", results.firstOrNull()?.first?.id, "$q got ${results.map { it.first.id }}")
            assertTrue(results.none { it.first.id == "web_search" }, "$q got ${results.map { it.first.id }}")
        }
    }

    // polish-2 security read: isAboutSomeone is a word list, so "Dr Patel said the biopsy…" passed it
    // and a bare "search it" sent it. A borrowed message goes out unseen only when it is plainly a
    // public topic; anything else is held as a draft (Kev + claude-opus-5.5, 2026-12-05).
    @Test
    fun `a short public topic a bare ask borrows goes out on its own`() {
        listOf("cork events", "what is Mariachi Rumble?", "Weather in cork tomorrow", "symptoms of a cold").forEach {
            assertTrue(filter.sendsOnItsOwn(it), it)
        }
    }

    @Test
    fun `a borrowed message that may be private is held`() {
        listOf(
            "Dr Patel said the biopsy came back, what does stage 2 mean",
            "is Dr Jones any good",
            "my ferritin was 12, is that low?",
            "what do Mum's results mean",
            "email it to jane@example.com",
            "ring 087 123 4567 about it",
            "their kids keep getting sick and the school says nothing at all",
        ).forEach { assertFalse(filter.sendsOnItsOwn(it), it) }
    }

    // ----- the search chip's question (2026-12-15): what the chip may offer, never what is sent

    @Test
    fun `a sum is not offered a search`() {
        val filter = ToolFilter()
        for (q in listOf("What is 17 times 23?", "whats 15 percent of 80", "how much is 144 divided by 12?", "what is the square root of 81")) {
            assertFalse(filter.asksAboutTheWorld(q), q)
        }
        // A number in a question about the world is still a question about the world.
        assertTrue(filter.asksAboutTheWorld("who won the all ireland in 2024"))
        assertTrue(filter.asksAboutTheWorld("what happened in 1916?"))
        assertTrue(filter.asksAboutTheWorld("what is 1984 about?"))
    }

    @Test
    fun `a question about the public world may be offered a search`() {
        val filter = ToolFilter()
        for (q in listOf(
            "what is the capital of Australia?",
            "how do you descale a kettle",
            "who won the all ireland in 2024",
            "is a tomato a fruit?",
            "what did the romans eat",
            "what does serendipity mean",
            "how do i reset a windows 11 password",
            "how long do you boil an egg for a soft yolk",
            "who is the president of France",
            "how many calories in a banana",
            "what time is it in Tokyo right now",
            "why is the sky blue",
            "When does the Luas stop running?",
            "cheapest way to get from Cork to Dublin?",
        )) {
            assertTrue(filter.asksAboutTheWorld(q), q)
        }
    }

    @Test
    fun `a question about a person, the phone or M1K3 itself is never offered a search`() {
        val filter = ToolFilter()
        for (q in listOf(
            "what did my doctor say?",
            "where is Mum",
            "What was Tom's diagnosis?",
            "is she coming on friday?",
            "how are you?",
            "how do you work?",
            "where is Tom",
            "who is sarah",
            "who's niamh again",
            "what time is tom picking up the kids",
            "has the plumber rang back",
            "is the wifi working",
            "how do i tell my boss about it",
            "how do i know if she likes me",
            "did ruth send the photos from the wedding",
            "how is dara doing after the op",
            "is Conor still coming friday",
            "what did Sarah say about it",
            "what time is the appointment with the physio",
            "whats the time",
            "what day is it",
            "how do you feel about mondays",
            "what can you do",
            "who made you?",
            "can you write a haiku about rain?",
            "hello",
            "thanks a million",
            "turn on the torch",
            "write a packing list for Kerry",
            "tell me a joke",
            "ok",
            "",
        )) {
            assertFalse(filter.asksAboutTheWorld(q), q)
        }
    }

    // A phone's keyboard often types a curly apostrophe. The pattern that takes apostrophes out had been
    // flattened to three straight ones, so "what\u2019s" split into "what" and "s" and was read differently.
    @Test
    fun `a curly apostrophe is read as a straight one`() {
        val questions =
            listOf(
                "what's the capital of Peru?",
                "who's the president of France?",
                "where's the tallest building in the world?",
                "what's 17 times 23?",
                "what's my bus time?",
            )
        for (q in questions) {
            val curly = q.replace('\'', '\u2019')
            assertEquals(filter.asksAboutTheWorld(q), filter.asksAboutTheWorld(curly), curly)
            assertEquals(filter.webGate(q), filter.webGate(curly), curly)
        }
        assertTrue(filter.asksAboutTheWorld("what\u2019s the capital of Peru?"))
    }
}
