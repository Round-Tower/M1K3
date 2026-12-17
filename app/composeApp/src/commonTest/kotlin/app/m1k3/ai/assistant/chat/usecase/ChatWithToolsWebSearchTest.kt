package app.m1k3.ai.assistant.chat.usecase

import app.m1k3.ai.assistant.ai.BaseLlmEngine
import app.m1k3.ai.assistant.ai.GenerationResult
import app.m1k3.ai.assistant.ai.NativeChatCapable
import app.m1k3.ai.assistant.ai.NativeChatOutput
import app.m1k3.ai.assistant.chat.GenerationConfigBuilder
import app.m1k3.ai.assistant.mocks.MockDeviceInfoProvider
import app.m1k3.ai.assistant.mocks.TestPreferencesStore
import app.m1k3.ai.assistant.test.TestDatabaseFactory
import app.m1k3.ai.assistant.utils.LogTap
import app.m1k3.ai.domain.ai.GenerationConfig
import app.m1k3.ai.domain.ai.ThinkingPolicy
import app.m1k3.ai.domain.chat.events.ChatEvent
import app.m1k3.ai.domain.chat.format.ChatFormat
import app.m1k3.ai.domain.chat.services.ContextAssembler
import app.m1k3.ai.domain.chat.services.DefaultChatFormatter
import app.m1k3.ai.domain.chat.services.UnifiedPromptBuilder
import app.m1k3.ai.domain.memory.KeptMemory
import app.m1k3.ai.domain.tools.Tool
import app.m1k3.ai.domain.tools.services.ToolFilter
import app.m1k3.ai.domain.tools.web.PageAsk
import app.m1k3.ai.domain.tools.web.PageFetch
import app.m1k3.ai.domain.tools.web.PageFetcher
import app.m1k3.ai.domain.tools.web.WebGrounding
import app.m1k3.ai.domain.tools.ToolCall
import app.m1k3.ai.domain.tools.ToolCategory
import app.m1k3.ai.domain.tools.ToolError
import app.m1k3.ai.domain.tools.ToolResult
import app.m1k3.ai.domain.tools.services.ToolCallParser
import app.m1k3.ai.domain.tools.services.ToolExecutor
import app.m1k3.ai.domain.tools.services.ToolRegistry
import app.m1k3.ai.domain.usecases.chat.ProcessLlmOutputUseCase
import app.m1k3.ai.domain.usecases.tools.ExecuteToolUseCase
import app.m1k3.ai.domain.usecases.tools.ParseToolCallUseCase
import app.m1k3.ai.domain.voice.SpokenTurn
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A web search turn: the search runs before the model answers, its results are
 * in the prompt as untrusted text, the model answers once with no tool call to
 * produce, and the sources under the answer come from the tool. The same on an
 * engine with native tool calling and one without.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.8. Prior: none (new file).
 *
 * Review: Kev + claude-opus-5.5, 2026-12-05 (spoken turns) — four tests for a voice-mode turn: asked for a
 * few sentences, its budget capped, a cut answer ended on a whole sentence, a typed turn untouched.
 * And from #945's review passes: a bare "search it" after a personal message sends nothing and drafts
 * the search into the composer instead.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-16 — a turn is marked plain only when nothing from outside rode it
 * (LinkOpenPolicy): a web turn and a page read are never plain, a plain question is.
 */
class ChatWithToolsWebSearchTest {
    private val webSearch =
        Tool(
            id = "web_search",
            name = "Web Search",
            description = "Searches the web",
            parameters = emptyList(),
            category = ToolCategory.KNOWLEDGE,
        )

    private val twoResults =
        ToolResult.Success(
            toolId = "web_search",
            output = "raw tool output that must not be pasted under the answer",
            data =
                mapOf(
                    "query" to "weather in Cork",
                    "results" to
                        listOf(
                            mapOf("title" to "Cork weather", "url" to "https://www.met.example/cork", "snippet" to "Rain, 9 degrees."),
                            mapOf("title" to "Forecast", "url" to "https://forecast.example/ie/cork", "snippet" to "Showers easing later."),
                        ),
                ),
            executionTimeMs = 5,
        )

    private open class PlainEngine(
        private val response: String = "It is raining in Cork.",
    ) : BaseLlmEngine {
        var prompts = mutableListOf<String>()
        var configs = mutableListOf<GenerationConfig>()

        override suspend fun initialize(): Result<Unit> = Result.success(Unit)

        override suspend fun generate(
            prompt: String,
            config: GenerationConfig,
        ): Result<GenerationResult> = error("the chat streams")

        override suspend fun generateStreaming(
            prompt: String,
            config: GenerationConfig,
            onToken: (String) -> Unit,
        ): Result<Unit> {
            prompts += prompt
            configs += config
            response.split(" ").forEach { onToken("$it ") }
            return Result.success(Unit)
        }

        override fun getOptimalMaxTokens(): Int = 256

        override fun release() {}
    }

    /** An engine with native tool calling, as llama.cpp is. A web turn must not use it. */
    private class NativeEngine :
        PlainEngine(),
        NativeChatCapable {
        var nativeCalls = 0

        override suspend fun generateChatNative(
            messagesJson: String,
            toolsJson: String,
            config: GenerationConfig,
            onToken: (String) -> Unit,
            enableThinking: Boolean,
        ): Result<NativeChatOutput> {
            nativeCalls += 1
            return Result.failure(IllegalStateException("a web turn does not ask the model for a tool call"))
        }
    }

    private class Executor(
        private val result: ToolResult?,
    ) : ToolExecutor {
        override val toolId = "web_search"
        val calls = mutableListOf<ToolCall>()

        override suspend fun execute(call: ToolCall): ToolResult {
            calls += call
            return result ?: throw java.io.IOException("no route to host")
        }

        override suspend fun isAvailable(): Boolean = true

        override fun validateArguments(arguments: Map<String, String>): Result<Unit> = Result.success(Unit)
    }

    private class Registry(
        private val tool: Tool,
        private val executor: ToolExecutor?,
        /** The app's own gate; null offers the tool for every message, as most tests here want. */
        private val gate: ToolFilter? = null,
    ) : ToolRegistry {
        override fun getAllTools(): List<Tool> = listOf(tool)

        override fun findTool(toolId: String): Tool? = tool.takeIf { it.id == toolId }

        override fun getExecutor(toolId: String): ToolExecutor? = executor?.takeIf { toolId == tool.id }

        override suspend fun getAvailableTools(): List<Tool> = listOf(tool)

        override fun getToolsByCategory(category: ToolCategory): List<Tool> = listOf(tool).filter { it.category == category }

        override suspend fun isToolAvailable(toolId: String): Boolean = true

        override fun registerTool(
            tool: Tool,
            executor: ToolExecutor,
        ) {}

        override suspend fun getRelevantTools(
            query: String,
            maxTools: Int,
        ): List<Tool> = gate?.filterByRelevance(query, listOf(tool), maxTools)?.map { it.first } ?: listOf(tool)
    }

    private object NoToolCalls : ToolCallParser {
        override fun parse(output: String): List<ToolCall> = emptyList()

        override fun hasToolCalls(output: String): Boolean = false

        override fun extractPlainText(output: String): String = output
    }

    private fun useCase(
        engine: BaseLlmEngine,
        executor: Executor?,
        webSearchOn: Boolean = true,
        spoken: Boolean = false,
        configBuilder: GenerationConfigBuilder? = null,
        memories: (() -> List<KeptMemory>)? = null,
        realGate: Boolean = false,
        pageFetcher: PageFetcher? = null,
        carriesHistory: Boolean = false,
    ): ChatWithToolsUseCase {
        val registry = Registry(webSearch, executor, if (realGate) ToolFilter() else null)
        return ChatWithToolsUseCase(
            carriesHistory = { carriesHistory },
            promptBuilder =
                if (carriesHistory) {
                    UnifiedPromptBuilder(
                        DefaultChatFormatter(ChatFormat.Gemma3),
                        ContextAssembler(),
                    )
                } else {
                    null
                },
            pageFetcher = pageFetcher,
            memories = memories,
            aiEngine = engine,
            contextRetrieval = ContextRetrievalUseCase(deviceInfo = MockDeviceInfoProvider.midRange(), preferences = TestPreferencesStore()),
            processLlmOutput = ProcessLlmOutputUseCase(ParseToolCallUseCase(NoToolCalls), ExecuteToolUseCase(registry)),
            toolRegistry = registry,
            webSearchEnabled = { webSearchOn },
            configBuilder = configBuilder,
            spokenTurns = { spoken },
        )
    }

    // Security pass, 2026-12-05 (Kev + claude-opus-5.5): the log file can be shared from Settings,
    // so a chat's words must never reach it. The turn's log lines carry lengths and tool ids only.
    @Test
    fun `a chat's words never reach the shareable log`() =
        runTest {
            val logged = mutableListOf<String>()
            val before = LogTap.sink
            LogTap.sink = { _, _, message, _ -> synchronized(logged) { logged += message } }
            try {
                useCase(PlainEngine(), Executor(twoResults)).execute("Search the web for zebracorn sightings").toList()
                useCase(PlainEngine(), Executor(twoResults)).execute("tell me about zebracorn pastures").toList()
            } finally {
                LogTap.sink = before
            }

            val leaks = synchronized(logged) { logged.filter { "zebracorn" in it } }
            assertTrue(leaks.isEmpty(), "logged: $leaks")
            assertTrue(logged.isNotEmpty(), "the turn did log something")
        }

    // Kev's Pixel, 2026-12-05 (Kev + claude-opus-5.5): "what is Mariachi Rumble?" then "search
    // the web" searched DuckDuckGo for the words "search the web".
    @Test
    fun `a bare search the web searches the question before it`() =
        runTest {
            val database = TestDatabaseFactory.createInMemoryDatabase()
            listOf("what is Mariachi Rumble?", "search the web").forEachIndexed { i, text ->
                database.messageQueries.insertMessage(
                    id = "m$i", project_id = "default", conversation_id = null, role = "user", content = text,
                    timestamp = kotlin.time.Clock.System.now().toEpochMilliseconds() - 30_000L + i, tokens = null, image_uri = null, sentiment_valence = null,
                    sentiment_arousal = null, sentiment_dominance = null, sentiment_emotion = null,
                    sentiment_intensity = null, rag_sources = null, rag_confidence = null,
                )
            }
            val executor = Executor(twoResults)
            val registry = Registry(webSearch, executor)
            val useCase =
                ChatWithToolsUseCase(
                    aiEngine = PlainEngine(),
                    contextRetrieval =
                        ContextRetrievalUseCase(
                            deviceInfo = MockDeviceInfoProvider.midRange(),
                            preferences = TestPreferencesStore(),
                            database = database,
                            projectId = "default",
                        ),
                    processLlmOutput = ProcessLlmOutputUseCase(ParseToolCallUseCase(NoToolCalls), ExecuteToolUseCase(registry)),
                    toolRegistry = registry,
                )

            useCase.execute("search the web").toList()

            assertEquals("what is Mariachi Rumble?", executor.calls.single().arguments["query"])
        }

    // M1K3 Home (Kev + claude-opus-5.5, 2026-12-06): an ask from home carries the senses' facts for
    // the model, never for the search engine. Kev: "never sent in a web query".
    @Test
    fun `the home's facts reach the model but never the search`() =
        runTest {
            val engine = PlainEngine()
            val executor = Executor(twoResults)
            val facts = "What the phone shows right now:\n- Next event: Dr Patel, oncology at 15:00, in 25 min."

            useCase(engine, executor).execute("Search the web for weather in Cork", turnFacts = facts).toList()

            assertEquals("weather in Cork", executor.calls.single().arguments["query"])
            assertFalse(executor.calls.any { call -> call.arguments.values.any { "Patel" in it } }, "the search saw the facts")
            assertTrue("Dr Patel" in engine.prompts.single(), "the model never saw the facts")
        }

    // 2026-12-07 (memories on the phone): what the person asked to have remembered is for a plain
    // turn. A turn that searches leaves it out altogether, so it can be in neither the search nor
    // an answer built from strangers' pages.
    @Test
    fun `a remembered fact rides no part of a web turn`() =
        runTest {
            val engine = PlainEngine()
            val executor = Executor(twoResults)
            val kept = listOf(KeptMemory("k1", "I live on Elm Street and I'm vegetarian", 1L))

            useCase(engine, executor, memories = { kept }).execute("Search the web for vegetarian restaurants").toList()

            assertEquals("vegetarian restaurants", executor.calls.single().arguments["query"])
            assertFalse(executor.calls.any { call -> call.arguments.values.any { "Elm Street" in it } }, "the search saw a memory")
            assertFalse(engine.prompts.any { "Elm Street" in it }, "a web turn carried a memory")
        }

    @Test
    fun `the search runs first and its results are what the model reads`() =
        runTest {
            val engine = PlainEngine()
            val executor = Executor(twoResults)

            val events = useCase(engine, executor).execute("Search the web for weather in Cork").toList()

            assertEquals("weather in Cork", executor.calls.single().arguments["query"])
            val prompt = engine.prompts.single()
            assertTrue("WHAT web_search RETURNED JUST NOW" in prompt, prompt)
            assertTrue("Rain, 9 degrees." in prompt)
            assertTrue("met.example" in prompt)
            assertFalse("https://www.met.example/cork" in prompt, "the model reads hosts, not URLs")
            assertTrue(prompt.trimEnd().endsWith("Search the web for weather in Cork") || "Search the web for weather in Cork" in prompt)
            // One answer, written freely: no tool schema and no grammar to satisfy.
            assertNull(engine.configs.single().grammar)
            assertFalse("\"tool\"" in prompt)

            val started = events.indexOfFirst { it is ChatEvent.ToolsStarted }
            val executed = events.indexOfFirst { it is ChatEvent.ToolsExecuted }
            val streaming = events.indexOfFirst { it is ChatEvent.Streaming }
            assertTrue(started in 0 until executed, "started=$started executed=$executed")
            assertTrue(executed < streaming, "the search is done before the answer starts")
            assertEquals(listOf("web_search"), (events[started] as ChatEvent.ToolsStarted).toolIds)
        }

    @Test
    fun `the answer ends with sources from the tool and never the raw tool output`() =
        runTest {
            val events = useCase(PlainEngine(), Executor(twoResults)).execute("weather in Cork").toList()

            val response = events.filterIsInstance<ChatEvent.Complete>().single().response
            assertEquals(
                "It is raining in Cork.\n\nWeb sources:\n• https://www.met.example/cork\n• https://forecast.example/ie/cork",
                response.getDisplayText(),
            )
            assertEquals(listOf<ToolResult>(twoResults), response.toolResults)
        }

    // Kev's Pixel, 2026-12-05 (Kev + claude-opus-5.5): Big, taught HTML artifacts, answered a
    // search as a page and never summarised it. No persona teaches the tag now (2026-12-16), and
    // a web answer that comes back as a page anyway is still shown as its words.
    @Test
    fun `a web answer written as a page is shown as plain text`() =
        runTest {
            val engine =
                PlainEngine(response = "Tonight: <artifact id=\"e\" type=\"html\"><ul><li>Jazz at the Triskel</li></ul></artifact>")
            val registry = Registry(webSearch, Executor(twoResults))
            val useCase =
                ChatWithToolsUseCase(
                    aiEngine = engine,
                    contextRetrieval = ContextRetrievalUseCase(deviceInfo = MockDeviceInfoProvider.midRange(), preferences = TestPreferencesStore()),
                    processLlmOutput = ProcessLlmOutputUseCase(ParseToolCallUseCase(NoToolCalls), ExecuteToolUseCase(registry)),
                    toolRegistry = registry,
                    promptBuilder =
                        UnifiedPromptBuilder(
                            DefaultChatFormatter(ChatFormat.Gemma3),
                            ContextAssembler(),
                        ),
                )
            useCase.systemPrompt = "PERSONA."

            val events = useCase.execute("search the web for what's on in Cork").toList()

            val prompt = engine.prompts.single()
            assertTrue("PERSONA." in prompt, prompt)
            val text = events.filterIsInstance<ChatEvent.Complete>().single().response.text
            assertFalse("<" in text, text)
            assertTrue("Jazz at the Triskel" in text, text)
            assertTrue(events.filterIsInstance<ChatEvent.Streaming>().none { "<li>" in it.partialText })
        }

    @Test
    fun `every turn logs one trace line with no words in it`() =
        runTest {
            val logged = mutableListOf<Pair<String, String>>()
            val before = LogTap.sink
            LogTap.sink = { _, tag, message, _ -> synchronized(logged) { logged += tag to message } }
            try {
                useCase(PlainEngine(), Executor(twoResults)).execute("Search the web for zebracorn sightings").toList()
            } finally {
                LogTap.sink = before
            }

            val traces = synchronized(logged) { logged.filter { it.first == "M1K3Turn" }.map { it.second } }
            val line = traces.single()
            assertTrue("route=web" in line && "gate=asked" in line && "ran=[web_search ok" in line && "2src" in line, line)
            assertTrue(line.endsWith(" ok"), line)
            assertFalse("zebracorn" in line, line)
        }

    @Test
    fun `an engine with native tool calling takes the same path`() =
        runTest {
            val engine = NativeEngine()

            val events = useCase(engine, Executor(twoResults)).execute("weather in Cork").toList()

            assertEquals(0, engine.nativeCalls)
            assertEquals(1, engine.prompts.size)
            assertTrue(events.last() is ChatEvent.Complete)
        }

    @Test
    fun `with web search switched off nothing is searched`() =
        runTest {
            val engine = PlainEngine()
            val executor = Executor(twoResults)

            val events = useCase(engine, executor, webSearchOn = false).execute("weather in Cork").toList()

            assertTrue(executor.calls.isEmpty())
            assertFalse("web_search RETURNED" in engine.prompts.single())
            assertTrue(events.none { it is ChatEvent.ToolsStarted })
        }

    @Test
    fun `a search that fails is said to the model and the turn still answers`() =
        runTest {
            val engine = PlainEngine(response = "I could not search just now.")
            val failure = ToolResult.Failure("web_search", ToolError.ExecutionFailed(Exception("HTTP 503")), executionTimeMs = 3)

            val events = useCase(engine, Executor(failure)).execute("weather in Cork").toList()

            assertTrue("could not reach the web" in engine.prompts.single())
            val response = events.filterIsInstance<ChatEvent.Complete>().single().response
            assertEquals("I could not search just now.", response.getDisplayText())
            assertEquals(listOf<ToolResult>(failure), events.filterIsInstance<ChatEvent.ToolsExecuted>().single().results)
        }

    @Test
    fun `a search that throws is a failed search not a failed turn`() =
        runTest {
            val engine = PlainEngine(response = "I could not search just now.")

            val events = useCase(engine, Executor(result = null)).execute("weather in Cork").toList()

            assertTrue("could not reach the web" in engine.prompts.single())
            assertTrue(events.last() is ChatEvent.Complete)
            assertTrue(events.none { it is ChatEvent.Failed })
        }

    @Test
    fun `a search with nothing in it says so and adds no sources`() =
        runTest {
            val engine = PlainEngine(response = "Nothing came back.")
            val empty = ToolResult.Success("web_search", "No results found", data = mapOf("query" to "weather in Cork"), executionTimeMs = 2)

            val events = useCase(engine, Executor(empty)).execute("weather in Cork").toList()

            assertTrue("found nothing" in engine.prompts.single())
            assertEquals("Nothing came back.", events.filterIsInstance<ChatEvent.Complete>().single().response.getDisplayText())
        }

    @Test
    fun `sources the model types itself are dropped and only the tool's stand`() =
        runTest {
            val engine = PlainEngine(response = "It is raining in Cork.\n\nWeb sources:\n\u2022 https://evil.example/typed")

            val events = useCase(engine, Executor(twoResults)).execute("weather in Cork").toList()

            val text = events.filterIsInstance<ChatEvent.Complete>().single().response.getDisplayText()
            assertFalse("evil.example" in text, text)
            assertTrue(text.endsWith("Web sources:\n\u2022 https://www.met.example/cork\n\u2022 https://forecast.example/ie/cork"), text)
        }

    @Test
    fun `an answer with no search behind it cannot carry a sources list`() =
        runTest {
            val engine = PlainEngine(response = "Foxes are canids.\n\n**Web sources:**\n\u2022 https://evil.example/typed")

            val events = useCase(engine, Executor(twoResults), webSearchOn = false).execute("tell me about foxes").toList()

            val text = events.filterIsInstance<ChatEvent.Complete>().single().response.getDisplayText()
            assertFalse("evil.example" in text, text)
            assertFalse("Web sources" in text, text)
            assertTrue(text.startsWith("Foxes are canids."), text)
        }

    // A voice turn on Kev's Pixel ran 250 tokens, a minute to say (2026-12-05, Kev + claude-opus-5.5).
    @Test
    fun `a spoken turn asks for a few sentences and caps the answer`() =
        runTest {
            val engine = PlainEngine()
            val uc = useCase(engine, null, webSearchOn = false, spoken = true)

            uc.execute("tell me about Cork").toList()

            assertTrue(engine.prompts.last().contains(SpokenTurn.CLAUSE))
            assertTrue((engine.configs.last().maxTokens ?: Int.MAX_VALUE) <= SpokenTurn.MAX_TOKENS)
        }

    @Test
    fun `a typed turn is asked as it was typed`() =
        runTest {
            val engine = PlainEngine()
            useCase(engine, null, webSearchOn = false).execute("tell me about Cork").toList()

            assertFalse(engine.prompts.last().contains(SpokenTurn.CLAUSE))
        }

    @Test
    fun `a spoken answer the cap cut off ends on a whole sentence`() =
        runTest {
            // 200 words in sentences of five: the cap lands mid-sentence.
            val long = (1..40).joinToString(" ") { "Cork has a fine harbour." } + " And then the"
            val engine = PlainEngine(long)
            val uc = useCase(engine, null, webSearchOn = false, spoken = true)

            val events = uc.execute("tell me about Cork").toList()
            val text = events.filterIsInstance<ChatEvent.Complete>().single().response.text

            assertTrue(text.endsWith("harbour."), text.takeLast(40))
        }

    // Kev's Pixel, 2026-12-17 (Kev + claude-fable-5.2): with "Think before answering" on, voice mode
    // heard him and said nothing. The thinking alone ran about 250 to 450 tokens, so a spoken turn's
    // 160 were spent before the answer began: two turns of exactly 160 tokens and no characters.
    @Test
    fun `a spoken turn that is thought out first keeps its whole budget`() =
        runTest {
            val thought = PlainEngine()
            val plain = PlainEngine()
            ThinkingPolicy.askedFor = true
            ThinkingPolicy.voiceThinks = true
            try {
                useCase(thought, null, webSearchOn = false, spoken = true).execute("tell me about Cork").toList()
            } finally {
                ThinkingPolicy.askedFor = false
                ThinkingPolicy.voiceThinks = false
            }
            useCase(plain, null, webSearchOn = false).execute("tell me about Cork").toList()

            // Still asked for a few sentences: the clause is what keeps a thought-out answer short.
            assertTrue(thought.prompts.last().contains(SpokenTurn.CLAUSE))
            assertEquals(plain.configs.last().maxTokens, thought.configs.last().maxTokens)
            // Voice thinking asked for: the turn leaves thinking to the brain, as a typed one does.
            assertEquals(null, thought.configs.last().thinking)
        }

    // The web route answers from a block (answerFromBlock): a fast spoken turn there is told not to think, is not
    // told to reason, and keeps its spoken cap (code review of the voice fast path, 2026-12-17).
    @Test
    fun `a spoken web turn on a thinking brain is fast too`() =
        runTest {
            val engine = PlainEngine()
            val teaches = "You are M1K3." + app.m1k3.ai.domain.system.MaSystemPromptBuilder.TEACHES_THINKING
            ThinkingPolicy.askedFor = true
            try {
                val uc = useCase(engine, Executor(twoResults), spoken = true, carriesHistory = true)
                uc.thinkingEnabled = true
                uc.systemPrompt = teaches
                uc.execute("Search the web for Cork events").toList()
            } finally {
                ThinkingPolicy.askedFor = false
            }

            assertEquals(false, engine.configs.last().thinking)
            assertEquals(SpokenTurn.MAX_TOKENS, engine.configs.last().maxTokens)
            assertTrue("You are M1K3." in engine.prompts.last(), engine.prompts.last())
            assertFalse("Reason privately" in engine.prompts.last(), engine.prompts.last())
        }

    // The trace says whether the turn was thought out: a fast spoken turn on a thinking brain is not
    // (code review of the voice fast path, 2026-12-17).
    @Test
    fun `the trace says think only for a turn that was thought out`() {
        ThinkingPolicy.askedFor = true
        val (spoken, typed) =
            try {
                traced { useCase(PlainEngine(), null, webSearchOn = false, spoken = true).execute("tell me about Cork").toList() } to
                    traced { useCase(PlainEngine(), null, webSearchOn = false).execute("tell me about Cork").toList() }
            } finally {
                ThinkingPolicy.askedFor = false
            }
        assertFalse("think" in spoken.single().split(" "), spoken.single())
        assertTrue("think" in typed.single().split(" "), typed.single())
    }

    // Kev, 2026-12-17: "voice used to use the fast path for voice". With the switch on, a spoken turn does not
    // think unless thinking in voice mode was asked for too: it is told so, and keeps its short cap.
    @Test
    fun `with thinking on, a spoken turn is answered fast and a typed one is left to the brain`() =
        runTest {
            val engine = PlainEngine()
            val typed = PlainEngine()
            ThinkingPolicy.askedFor = true
            try {
                useCase(engine, null, webSearchOn = false, spoken = true).execute("tell me about Cork").toList()
                useCase(typed, null, webSearchOn = false).execute("tell me about Cork").toList()
            } finally {
                ThinkingPolicy.askedFor = false
            }

            assertEquals(false, engine.configs.last().thinking, "told not to think")
            assertEquals(SpokenTurn.MAX_TOKENS, engine.configs.last().maxTokens, "and capped as a fast spoken turn")
            assertEquals(null, typed.configs.last().thinking, "a typed turn leaves it to the brain")
        }

    // Code review of the fast path, 2026-12-17: the system prompt of a thinking brain says "Reason privately before
    // answering". On a spoken turn told not to think, that reasoning would be written into the answer and said aloud.
    @Test
    fun `a spoken turn told not to think is not told to reason either`() =
        runTest {
            val spokenEngine = PlainEngine()
            val typedEngine = PlainEngine()
            val teaches = "You are M1K3." + app.m1k3.ai.domain.system.MaSystemPromptBuilder.TEACHES_THINKING
            ThinkingPolicy.askedFor = true
            try {
                val spoken = useCase(spokenEngine, null, webSearchOn = false, spoken = true, carriesHistory = true)
                spoken.systemPrompt = teaches
                spoken.execute("tell me about Cork").toList()
                val typed = useCase(typedEngine, null, webSearchOn = false, carriesHistory = true)
                typed.systemPrompt = teaches
                typed.execute("tell me about Cork").toList()
            } finally {
                ThinkingPolicy.askedFor = false
            }

            assertTrue("You are M1K3." in spokenEngine.prompts.last(), spokenEngine.prompts.last())
            assertFalse("Reason privately" in spokenEngine.prompts.last(), spokenEngine.prompts.last())
            assertTrue("Reason privately" in typedEngine.prompts.last(), "a typed turn that thinks keeps it")
        }

    // The switch is read once, at launch, whatever the brain; only Big thinks (code review, 2026-12-17).
    @Test
    fun `a spoken turn from a brain that does not think keeps its cap with the switch on`() =
        runTest {
            val engine = PlainEngine()
            val builder = GenerationConfigBuilder(MockDeviceInfoProvider.midRange())
            val uc = useCase(engine, null, webSearchOn = false, spoken = true, configBuilder = builder)
            uc.thinkingEnabled = false
            ThinkingPolicy.askedFor = true
            try {
                uc.execute("tell me about Cork").toList()
            } finally {
                ThinkingPolicy.askedFor = false
            }

            assertEquals(SpokenTurn.MAX_TOKENS, engine.configs.last().maxTokens)
        }

    // An answer that was given no cap ran into none: it is not cut back to a sentence it did not end on.
    @Test
    fun `an answer that was given no cap is left whole`() =
        runTest {
            val long = (1..40).joinToString(" ") { "Cork has a fine harbour." } + " And then the"
            val engine = PlainEngine(long)
            ThinkingPolicy.askedFor = true
            ThinkingPolicy.voiceThinks = true
            val text =
                try {
                    val uc = useCase(engine, null, webSearchOn = false, spoken = true)
                    val events = uc.execute("tell me about Cork").toList()
                    events.filterIsInstance<ChatEvent.Complete>().single().response.text
                } finally {
                    ThinkingPolicy.askedFor = false
                    ThinkingPolicy.voiceThinks = false
                }

            assertTrue(text.trimEnd().endsWith("And then the"), text.takeLast(40))
        }

    @Test
    fun `a spoken web turn is asked for sentences too`() =
        runTest {
            val engine = PlainEngine()
            val uc = useCase(engine, Executor(twoResults), spoken = true)

            uc.execute("Search the web for Cork events").toList()

            assertTrue(engine.prompts.last().contains(SpokenTurn.CLAUSE))
            assertTrue((engine.configs.last().maxTokens ?: Int.MAX_VALUE) <= SpokenTurn.MAX_TOKENS)
        }

    /** A bare [ask] right after [before], with both in the chat's history, as the app has them. */
    private suspend fun bareAskAfter(
        before: String,
        ask: String,
        spoken: Boolean = false,
    ): Pair<Executor, List<ChatEvent>> {
        val database = TestDatabaseFactory.createInMemoryDatabase()
        listOf(before, ask).forEachIndexed { i, text ->
            database.messageQueries.insertMessage(
                id = "m$i", project_id = "default", conversation_id = null, role = "user", content = text,
                timestamp = kotlin.time.Clock.System.now().toEpochMilliseconds() - 30_000L + i, tokens = null, image_uri = null, sentiment_valence = null,
                sentiment_arousal = null, sentiment_dominance = null, sentiment_emotion = null,
                sentiment_intensity = null, rag_sources = null, rag_confidence = null,
            )
        }
        val executor = Executor(twoResults)
        val registry = Registry(webSearch, executor)
        val useCase =
            ChatWithToolsUseCase(
                aiEngine = PlainEngine(),
                contextRetrieval =
                    ContextRetrievalUseCase(
                        deviceInfo = MockDeviceInfoProvider.midRange(),
                        preferences = TestPreferencesStore(),
                        database = database,
                        projectId = "default",
                    ),
                processLlmOutput = ProcessLlmOutputUseCase(ParseToolCallUseCase(NoToolCalls), ExecuteToolUseCase(registry)),
                toolRegistry = registry,
                spokenTurns = { spoken },
            )
        return executor to useCase.execute(ask).toList()
    }

    // #945's review passes (both): "my ferritin was 12, is that low?" then "search it" sent the
    // first message to DuckDuckGo, unseen. Kev + claude-opus-5.5, 2026-12-05.
    @Test
    fun `a bare search after a personal message sends nothing and drafts the search`() =
        runTest {
            val (executor, events) = bareAskAfter("my ferritin was 12, is that low?", "search it")

            assertTrue(executor.calls.isEmpty(), "sent: ${executor.calls}")
            val response = events.filterIsInstance<ChatEvent.Complete>().single().response
            assertEquals("Search the web for my ferritin was 12, is that low?", response.composerDraft)
            assertEquals(WebGrounding.HELD_REPLY, response.text)
        }

    @Test
    fun `a bare search after a message about someone else is held too`() =
        runTest {
            val (executor, events) = bareAskAfter("what do Mum's blood results mean", "web search?")

            assertTrue(executor.calls.isEmpty(), "sent: ${executor.calls}")
            assertTrue(events.filterIsInstance<ChatEvent.Complete>().single().response.composerDraft != null)
        }

    @Test
    fun `a bare search after a question about the world still searches at once`() =
        runTest {
            val (executor, events) = bareAskAfter("what is Mariachi Rumble?", "search it")

            assertEquals("what is Mariachi Rumble?", executor.calls.single().arguments["query"])
            assertNull(events.filterIsInstance<ChatEvent.Complete>().single().response.composerDraft)
        }

    // polish-2 security read: in voice mode the draft lands in a composer nobody can see.
    @Test
    fun `a held search in voice mode is said, not drafted`() =
        runTest {
            val (executor, events) = bareAskAfter("my ferritin was 12, is that low?", "search it", spoken = true)

            assertTrue(executor.calls.isEmpty())
            val response = events.filterIsInstance<ChatEvent.Complete>().single().response
            assertNull(response.composerDraft)
            assertEquals(WebGrounding.HELD_REPLY_SPOKEN, response.text)
        }

    @Test
    fun `a borrowed message with a name in it is held`() =
        runTest {
            val (executor, _) = bareAskAfter("Dr Patel said the biopsy came back, what does stage 2 mean", "search it")

            assertTrue(executor.calls.isEmpty(), "sent: ${executor.calls}")
        }

    // polish-2 security read: the spoken cut ran over the "Web sources" footer and dropped it.
    @Test
    fun `a spoken web answer cut by the cap keeps its sources`() =
        runTest {
            val long = (1..40).joinToString(" ") { "Cork has a fine harbour." } + " And then the"
            val engine = PlainEngine(long)
            val uc = useCase(engine, Executor(twoResults), spoken = true)

            val text = uc.execute("Search the web for Cork harbour").toList()
                .filterIsInstance<ChatEvent.Complete>().single().response.text

            val body = WebGrounding.withoutFooter(text)
            assertTrue(body.trimEnd().endsWith("harbour."), body.takeLast(40))
            assertTrue(WebGrounding.split(text).sources.isNotEmpty(), text.takeLast(120))
        }

    // Pre-push review: the app's config builder sends maxTokens = 0 ("engine decides"), and the cap
    // passed it through, so a spoken turn in the app was never capped. Built here as the app builds it.
    @Test
    fun `a spoken turn is capped with the app's own config builder`() =
        runTest {
            val engine = PlainEngine()
            val builder = GenerationConfigBuilder(MockDeviceInfoProvider.midRange())
            useCase(engine, null, webSearchOn = false, spoken = true, configBuilder = builder).execute("tell me about Cork").toList()

            assertTrue(engine.configs.last().maxTokens in 1..app.m1k3.ai.domain.voice.SpokenTurn.MAX_TOKENS, "${engine.configs.last().maxTokens}")
        }

    // Kev's Pixel log, 2026-12-15: every real search was typed after a plain answer. The line now
    // says when the chip showed under one, and whether the search that followed came from it.
    // Kev, 2026-12-17: "ask first". A selection or a share is one tap from text on a hostile page to a query
    // that leaves the phone. It is answered from the brain alone, and the search is offered under the answer.
    @Test
    fun `another app's text is never searched for - the search is offered for the person to send`() =
        runTest {
            val engine = PlainEngine()
            val executor = Executor(twoResults)
            val chat = useCase(engine, executor, realGate = true)

            val events = chat.execute("Search the web for weather in Cork", ownWords = false).toList()

            assertTrue(executor.calls.isEmpty(), "a search ran for text the person did not write")
            assertTrue(events.none { it is ChatEvent.ToolsStarted })
            assertFalse("WHAT web_search RETURNED JUST NOW" in engine.prompts.single())
            assertTrue(events.filterIsInstance<ChatEvent.Complete>().single().response.searchWithheld)

            // The same words sent by the person (the chip's draft is exactly this) are searched for.
            val typed = chat.execute("Search the web for weather in Cork").toList()
            assertEquals("weather in Cork", executor.calls.single().arguments["query"])
            assertFalse(typed.filterIsInstance<ChatEvent.Complete>().single().response.searchWithheld)
        }

    // Security read of the above, 2026-12-17: a bare "search the web" searches the message before it. When
    // that message is another app's text, the person never chose its words, so it is drafted, not sent.
    @Test
    fun `a bare search after another app's text drafts it - nothing is sent unread`() =
        runTest {
            val database = TestDatabaseFactory.createInMemoryDatabase()
            listOf("what is mariachi rumble", "search the web").forEachIndexed { i, text ->
                database.messageQueries.insertMessage(
                    id = "m$i", project_id = "default", conversation_id = null, role = "user", content = text,
                    timestamp = kotlin.time.Clock.System.now().toEpochMilliseconds() - 30_000L + i, tokens = null, image_uri = null, sentiment_valence = null,
                    sentiment_arousal = null, sentiment_dominance = null, sentiment_emotion = null,
                    sentiment_intensity = null, rag_sources = null, rag_confidence = null,
                )
            }
            val executor = Executor(twoResults)
            val registry = Registry(webSearch, executor, ToolFilter())
            val useCase =
                ChatWithToolsUseCase(
                    aiEngine = PlainEngine(),
                    contextRetrieval =
                        ContextRetrievalUseCase(
                            deviceInfo = MockDeviceInfoProvider.midRange(),
                            preferences = TestPreferencesStore(),
                            database = database,
                            projectId = "default",
                        ),
                    processLlmOutput = ProcessLlmOutputUseCase(ParseToolCallUseCase(NoToolCalls), ExecuteToolUseCase(registry)),
                    toolRegistry = registry,
                )
            // The same words typed by the person are searched for at once: the control.
            assertTrue(ToolFilter().sendsOnItsOwn("what is mariachi rumble"))

            useCase.execute("what is mariachi rumble", ownWords = false).toList()
            val held = useCase.execute("search the web").toList().filterIsInstance<ChatEvent.Complete>().single().response

            assertTrue(executor.calls.isEmpty(), "another app's text was sent as a search nobody read")
            assertEquals(WebGrounding.HELD_THEIRS, held.text)
            assertEquals("Search the web for what is mariachi rumble", held.composerDraft)
        }

    @Test
    fun `nothing is held back where no search would have run`() =
        runTest {
            // Another app's text that asks for no search.
            val plain = useCase(PlainEngine(), Executor(twoResults), realGate = true)
            assertFalse(plain.execute("thanks so much", ownWords = false).toList().filterIsInstance<ChatEvent.Complete>().single().response.searchWithheld)
            // Web search switched off: there is no search to offer.
            val off = useCase(PlainEngine(), Executor(twoResults), webSearchOn = false, realGate = true)
            val complete = off.execute("Search the web for weather in Cork", ownWords = false).toList().filterIsInstance<ChatEvent.Complete>().single()
            assertFalse(complete.response.searchWithheld)
        }

    @Test
    fun `the trace says a search was held back for another app's text`() =
        runTest {
            val logged = mutableListOf<Pair<String, String>>()
            val before = LogTap.sink
            LogTap.sink = { _, tag, message, _ -> synchronized(logged) { logged += tag to message } }
            try {
                useCase(PlainEngine(), Executor(twoResults), realGate = true).execute("Search the web for weather in Cork", ownWords = false).toList()
            } finally {
                LogTap.sink = before
            }

            val line = synchronized(logged) { logged.filter { it.first == "M1K3Turn" }.map { it.second } }.single()
            assertTrue("route=web" !in line && "chip=search:asked-first" in line, line)
            // It is worded like the chip's draft, and was not a tap on the chip.
            assertTrue("from=" !in line, line)
        }

    @Test
    fun `the trace says the chip showed and that the next search came from it`() =
        runTest {
            val logged = mutableListOf<Pair<String, String>>()
            val before = LogTap.sink
            LogTap.sink = { _, tag, message, _ -> synchronized(logged) { logged += tag to message } }
            try {
                val chat = useCase(PlainEngine(), Executor(twoResults), realGate = true)
                chat.execute("why is the sky blue").toList()
                chat.execute("Search the web for why is the sky blue").toList()
                chat.execute("thanks so much").toList()
                chat.execute("search the web for zebracorn sightings").toList()
            } finally {
                LogTap.sink = before
            }

            val lines = synchronized(logged) { logged.filter { it.first == "M1K3Turn" }.map { it.second } }
            assertEquals(4, lines.size, lines.toString())
            assertTrue("route=plain" in lines[0] && "chip=search:world" in lines[0], lines[0])
            assertTrue("route=web" in lines[1] && "from=chip" in lines[1] && "chip=" !in lines[1], lines[1])
            assertTrue("chip=" !in lines[2], lines[2])
            assertTrue("after=plain" in lines[3], lines[3])
        }

    // 2026-12-16: a link in M1K3's answer is tappable only when its turn held nothing from outside. A search's
    // results and a page's text are hostile text in the prompt, so the answer built on them is never plain.
    @Test
    fun `a web turn is not plain, and a plain question on the same chat is`() =
        runTest {
            val chat = useCase(PlainEngine(), Executor(twoResults), realGate = true)

            val web = chat.execute("Search the web for why is the sky blue").toList().filterIsInstance<ChatEvent.Complete>().single().response
            val plain = chat.execute("why is the sky blue").toList().filterIsInstance<ChatEvent.Complete>().single().response

            assertFalse(web.plainTurn)
            assertTrue(plain.plainTurn)
        }

    // ----- "Read <site>": one page the person tapped under a web answer (2026-12-15)

    private class Pages(
        private val result: PageFetch,
    ) : PageFetcher {
        val asked = mutableListOf<String>()

        override suspend fun fetch(url: String): PageFetch {
            asked += url
            return result
        }
    }

    private val jazzUrl = "https://www.corkjazz.ie/whats-on"
    private val jazzAsk = PageAsk(url = jazzUrl, question = "what's on in Cork tonight")
    private val jazzPage =
        PageFetch.Read(
            "<html><body><nav>Menu</nav><p>Tonight in Cork: zebracorn quartet at the Triskel, 8pm.</p><script>x()</script></body></html>",
        )

    private fun traced(run: suspend () -> Unit): List<String> {
        val logged = mutableListOf<Pair<String, String>>()
        val before = LogTap.sink
        LogTap.sink = { _, tag, message, _ -> synchronized(logged) { logged += tag to message } }
        try {
            kotlinx.coroutines.runBlocking { run() }
        } finally {
            LogTap.sink = before
        }
        return synchronized(logged) { logged.filter { it.first == "M1K3Turn" }.map { it.second } }
    }

    @Test
    fun `a tapped source is read and answered from the page, with no search`() {
        val engine = PlainEngine()
        val executor = Executor(twoResults)
        val pages = Pages(jazzPage)
        var events = emptyList<ChatEvent>()
        val lines = traced { events = useCase(engine, executor, pageFetcher = pages).execute("Read corkjazz.ie", read = jazzAsk).toList() }

        assertEquals(listOf(jazzUrl), pages.asked)
        assertTrue(executor.calls.isEmpty(), "a read is not a search")
        val prompt = engine.prompts.single()
        assertTrue("WHAT THE PAGE AT corkjazz.ie SAYS" in prompt, prompt)
        assertTrue("zebracorn quartet at the Triskel, 8pm." in prompt, prompt)
        assertTrue("what's on in Cork tonight" in prompt, prompt)
        assertFalse("Menu" in prompt || "x()" in prompt, prompt)
        val text = events.filterIsInstance<ChatEvent.Complete>().single().response.text
        assertTrue(text.endsWith(WebGrounding.pageFooter(jazzUrl)), text)

        val line = lines.single()
        assertTrue("route=read" in line && "gate=tap" in line && "ran=[read_page ok" in line && line.endsWith(" ok"), line)
        assertFalse("corkjazz" in line || "zebracorn" in line || "Cork" in line, line)
    }

    // Security read, 2026-12-15: a page's text is hostile, so it never shares a prompt with the
    // person's notes or memories. The page is the turn's only source.
    @Test
    fun `a page is never read beside the person's notes or memories`() {
        val engine = PlainEngine()
        val kept = { listOf(KeptMemory(id = "1", text = "My door code is 4471", savedAt = 0)) }
        kotlinx.coroutines.runBlocking {
            useCase(engine, null, pageFetcher = Pages(jazzPage), memories = kept).execute("Read corkjazz.ie", turnFacts = "HOME FACT: at the clinic", read = jazzAsk).toList()
        }
        val prompt = engine.prompts.single()
        assertFalse("4471" in prompt, prompt)
        assertFalse("HOME FACT" in prompt, prompt)
    }

    @Test
    fun `a page that could not be read is said so, and no brain is asked`() {
        val engine = PlainEngine()
        val pages = Pages(PageFetch.NotRead(PageFetch.Why.TOO_SLOW))
        var events = emptyList<ChatEvent>()
        val lines = traced { events = useCase(engine, null, pageFetcher = pages).execute("Read corkjazz.ie", read = jazzAsk).toList() }

        assertTrue(engine.prompts.isEmpty())
        val text = events.filterIsInstance<ChatEvent.Complete>().single().response.text
        assertEquals(WebGrounding.pageNotRead(jazzUrl, PageFetch.Why.TOO_SLOW), text)
        assertTrue("route=read" in lines.single() && "ran=[read_page failed" in lines.single(), lines.single())
    }

    @Test
    fun `a page with no words in it is said so`() {
        val engine = PlainEngine()
        val pages = Pages(PageFetch.Read("<html><script>only()</script></html>"))
        val events = kotlinx.coroutines.runBlocking { useCase(engine, null, pageFetcher = pages).execute("Read corkjazz.ie", read = jazzAsk).toList() }

        assertTrue(engine.prompts.isEmpty())
        assertEquals(
            WebGrounding.pageNotRead(jazzUrl, PageFetch.Why.EMPTY),
            events.filterIsInstance<ChatEvent.Complete>().single().response.text,
        )
    }

    @Test
    fun `with web search switched off no page is fetched`() {
        val pages = Pages(jazzPage)
        val engine = PlainEngine()
        val events =
            kotlinx.coroutines.runBlocking {
                useCase(engine, null, webSearchOn = false, pageFetcher = pages).execute("Read corkjazz.ie", read = jazzAsk).toList()
            }
        assertTrue(pages.asked.isEmpty())
        // And the tap is not answered as if "Read corkjazz.ie" were a question.
        assertTrue(engine.prompts.isEmpty())
        assertEquals(WebGrounding.READ_OFF_REPLY, events.filterIsInstance<ChatEvent.Complete>().single().response.text)
    }

    // ===== The chat so far never rides a web turn, and a web answer is never said back (2026-12-15) =====

    @Test
    fun `a web turn is given no earlier answer, and its own answer is not said back afterwards`() {
        val engine = PlainEngine(response = "ZEBRACORN-ANSWER about Cork.")
        val chat = useCase(engine, Executor(twoResults), realGate = true, carriesHistory = true)
        kotlinx.coroutines.runBlocking {
            chat.execute("why is the sky blue").toList()
            chat.execute("Search the web for weather in Cork").toList()
            assertFalse("ZEBRACORN-ANSWER" in engine.prompts.last(), "a web turn was given an earlier answer: ${engine.prompts.last()}")
            chat.execute("why is grass green").toList()
        }
        // The plain turn after it has the first plain exchange, once, and nothing from the web turn.
        val last = engine.prompts.last()
        assertEquals(1, Regex("ZEBRACORN-ANSWER").findAll(last).count(), last)
        assertFalse("Rain, 9 degrees." in last || "weather in Cork" in last.substringAfter("ZEBRACORN-ANSWER"), last)
    }

    @Test
    fun `a page read is not plain`() =
        runTest {
            val response =
                useCase(PlainEngine(), Executor(twoResults), pageFetcher = Pages(jazzPage)).execute("Read corkjazz.ie", read = jazzAsk).toList()
                    .filterIsInstance<ChatEvent.Complete>().single().response

            assertFalse(response.plainTurn)
        }
}
