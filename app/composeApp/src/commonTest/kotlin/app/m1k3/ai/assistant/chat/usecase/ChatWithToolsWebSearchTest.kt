package app.m1k3.ai.assistant.chat.usecase

import app.m1k3.ai.assistant.ai.BaseLlmEngine
import app.m1k3.ai.assistant.ai.GenerationResult
import app.m1k3.ai.assistant.ai.NativeChatCapable
import app.m1k3.ai.assistant.ai.NativeChatOutput
import app.m1k3.ai.assistant.mocks.MockDeviceInfoProvider
import app.m1k3.ai.assistant.mocks.TestPreferencesStore
import app.m1k3.ai.domain.ai.GenerationConfig
import app.m1k3.ai.domain.chat.events.ChatEvent
import app.m1k3.ai.domain.tools.Tool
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
        private val gate: app.m1k3.ai.domain.tools.services.ToolFilter? = null,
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
        configBuilder: app.m1k3.ai.assistant.chat.GenerationConfigBuilder? = null,
        memories: (() -> List<app.m1k3.ai.domain.memory.KeptMemory>)? = null,
        realGate: Boolean = false,
        pageFetcher: app.m1k3.ai.domain.tools.web.PageFetcher? = null,
        carriesHistory: Boolean = false,
    ): ChatWithToolsUseCase {
        val registry = Registry(webSearch, executor, if (realGate) app.m1k3.ai.domain.tools.services.ToolFilter() else null)
        return ChatWithToolsUseCase(
            carriesHistory = { carriesHistory },
            promptBuilder =
                if (carriesHistory) {
                    app.m1k3.ai.domain.chat.services.UnifiedPromptBuilder(
                        app.m1k3.ai.domain.chat.services.DefaultChatFormatter(app.m1k3.ai.domain.chat.format.ChatFormat.Gemma3),
                        app.m1k3.ai.domain.chat.services.ContextAssembler(),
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
            val before = app.m1k3.ai.assistant.utils.LogTap.sink
            app.m1k3.ai.assistant.utils.LogTap.sink = { _, _, message, _ -> synchronized(logged) { logged += message } }
            try {
                useCase(PlainEngine(), Executor(twoResults)).execute("Search the web for zebracorn sightings").toList()
                useCase(PlainEngine(), Executor(twoResults)).execute("tell me about zebracorn pastures").toList()
            } finally {
                app.m1k3.ai.assistant.utils.LogTap.sink = before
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
            val database = app.m1k3.ai.assistant.test.TestDatabaseFactory.createInMemoryDatabase()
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
            val kept = listOf(app.m1k3.ai.domain.memory.KeptMemory("k1", "I live on Elm Street and I'm vegetarian", 1L))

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
    // search as a page and never summarised it.
    @Test
    fun `a web turn is not taught artifacts and its answer is plain text`() =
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
                        app.m1k3.ai.domain.chat.services.UnifiedPromptBuilder(
                            app.m1k3.ai.domain.chat.services.DefaultChatFormatter(app.m1k3.ai.domain.chat.format.ChatFormat.Gemma3),
                            app.m1k3.ai.domain.chat.services.ContextAssembler(),
                        ),
                )
            useCase.systemPrompt = "PERSONA. For interactive content, wrap in <artifact> tags."
            useCase.webSystemPrompt = "PERSONA."

            val events = useCase.execute("search the web for what's on in Cork").toList()

            val prompt = engine.prompts.single()
            assertTrue("PERSONA." in prompt, prompt)
            assertFalse("<artifact> tags" in prompt, prompt)
            val text = events.filterIsInstance<ChatEvent.Complete>().single().response.text
            assertFalse("<" in text, text)
            assertTrue("Jazz at the Triskel" in text, text)
            assertTrue(events.filterIsInstance<ChatEvent.Streaming>().none { "<li>" in it.partialText })
        }

    @Test
    fun `every turn logs one trace line with no words in it`() =
        runTest {
            val logged = mutableListOf<Pair<String, String>>()
            val before = app.m1k3.ai.assistant.utils.LogTap.sink
            app.m1k3.ai.assistant.utils.LogTap.sink = { _, tag, message, _ -> synchronized(logged) { logged += tag to message } }
            try {
                useCase(PlainEngine(), Executor(twoResults)).execute("Search the web for zebracorn sightings").toList()
            } finally {
                app.m1k3.ai.assistant.utils.LogTap.sink = before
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

            assertTrue(engine.prompts.last().contains(app.m1k3.ai.domain.voice.SpokenTurn.CLAUSE))
            assertTrue((engine.configs.last().maxTokens ?: Int.MAX_VALUE) <= app.m1k3.ai.domain.voice.SpokenTurn.MAX_TOKENS)
        }

    @Test
    fun `a typed turn is asked as it was typed`() =
        runTest {
            val engine = PlainEngine()
            useCase(engine, null, webSearchOn = false).execute("tell me about Cork").toList()

            assertFalse(engine.prompts.last().contains(app.m1k3.ai.domain.voice.SpokenTurn.CLAUSE))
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

    @Test
    fun `a spoken web turn is asked for sentences too`() =
        runTest {
            val engine = PlainEngine()
            val uc = useCase(engine, Executor(twoResults), spoken = true)

            uc.execute("Search the web for Cork events").toList()

            assertTrue(engine.prompts.last().contains(app.m1k3.ai.domain.voice.SpokenTurn.CLAUSE))
            assertTrue((engine.configs.last().maxTokens ?: Int.MAX_VALUE) <= app.m1k3.ai.domain.voice.SpokenTurn.MAX_TOKENS)
        }

    /** A bare [ask] right after [before], with both in the chat's history, as the app has them. */
    private suspend fun bareAskAfter(
        before: String,
        ask: String,
        spoken: Boolean = false,
    ): Pair<Executor, List<ChatEvent>> {
        val database = app.m1k3.ai.assistant.test.TestDatabaseFactory.createInMemoryDatabase()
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
            assertEquals(app.m1k3.ai.domain.tools.web.WebGrounding.HELD_REPLY, response.text)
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
            assertEquals(app.m1k3.ai.domain.tools.web.WebGrounding.HELD_REPLY_SPOKEN, response.text)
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

            val body = app.m1k3.ai.domain.tools.web.WebGrounding.withoutFooter(text)
            assertTrue(body.trimEnd().endsWith("harbour."), body.takeLast(40))
            assertTrue(app.m1k3.ai.domain.tools.web.WebGrounding.split(text).sources.isNotEmpty(), text.takeLast(120))
        }

    // Pre-push review: the app's config builder sends maxTokens = 0 ("engine decides"), and the cap
    // passed it through, so a spoken turn in the app was never capped. Built here as the app builds it.
    @Test
    fun `a spoken turn is capped with the app's own config builder`() =
        runTest {
            val engine = PlainEngine()
            val builder = app.m1k3.ai.assistant.chat.GenerationConfigBuilder(MockDeviceInfoProvider.midRange())
            useCase(engine, null, webSearchOn = false, spoken = true, configBuilder = builder).execute("tell me about Cork").toList()

            assertTrue(engine.configs.last().maxTokens in 1..app.m1k3.ai.domain.voice.SpokenTurn.MAX_TOKENS, "${engine.configs.last().maxTokens}")
        }

    // Kev's Pixel log, 2026-12-15: every real search was typed after a plain answer. The line now
    // says when the chip showed under one, and whether the search that followed came from it.
    @Test
    fun `the trace says the chip showed and that the next search came from it`() =
        runTest {
            val logged = mutableListOf<Pair<String, String>>()
            val before = app.m1k3.ai.assistant.utils.LogTap.sink
            app.m1k3.ai.assistant.utils.LogTap.sink = { _, tag, message, _ -> synchronized(logged) { logged += tag to message } }
            try {
                val chat = useCase(PlainEngine(), Executor(twoResults), realGate = true)
                chat.execute("why is the sky blue").toList()
                chat.execute("Search the web for why is the sky blue").toList()
                chat.execute("thanks so much").toList()
                chat.execute("search the web for zebracorn sightings").toList()
            } finally {
                app.m1k3.ai.assistant.utils.LogTap.sink = before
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
        private val result: app.m1k3.ai.domain.tools.web.PageFetch,
    ) : app.m1k3.ai.domain.tools.web.PageFetcher {
        val asked = mutableListOf<String>()

        override suspend fun fetch(url: String): app.m1k3.ai.domain.tools.web.PageFetch {
            asked += url
            return result
        }
    }

    private val jazzUrl = "https://www.corkjazz.ie/whats-on"
    private val jazzAsk = app.m1k3.ai.domain.tools.web.PageAsk(url = jazzUrl, question = "what's on in Cork tonight")
    private val jazzPage =
        app.m1k3.ai.domain.tools.web.PageFetch.Read(
            "<html><body><nav>Menu</nav><p>Tonight in Cork: zebracorn quartet at the Triskel, 8pm.</p><script>x()</script></body></html>",
        )

    private fun traced(run: suspend () -> Unit): List<String> {
        val logged = mutableListOf<Pair<String, String>>()
        val before = app.m1k3.ai.assistant.utils.LogTap.sink
        app.m1k3.ai.assistant.utils.LogTap.sink = { _, tag, message, _ -> synchronized(logged) { logged += tag to message } }
        try {
            kotlinx.coroutines.runBlocking { run() }
        } finally {
            app.m1k3.ai.assistant.utils.LogTap.sink = before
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
        val kept = { listOf(app.m1k3.ai.domain.memory.KeptMemory(id = "1", text = "My door code is 4471", savedAt = 0)) }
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
        val pages = Pages(app.m1k3.ai.domain.tools.web.PageFetch.NotRead(app.m1k3.ai.domain.tools.web.PageFetch.Why.TOO_SLOW))
        var events = emptyList<ChatEvent>()
        val lines = traced { events = useCase(engine, null, pageFetcher = pages).execute("Read corkjazz.ie", read = jazzAsk).toList() }

        assertTrue(engine.prompts.isEmpty())
        val text = events.filterIsInstance<ChatEvent.Complete>().single().response.text
        assertEquals(WebGrounding.pageNotRead(jazzUrl, app.m1k3.ai.domain.tools.web.PageFetch.Why.TOO_SLOW), text)
        assertTrue("route=read" in lines.single() && "ran=[read_page failed" in lines.single(), lines.single())
    }

    @Test
    fun `a page with no words in it is said so`() {
        val engine = PlainEngine()
        val pages = Pages(app.m1k3.ai.domain.tools.web.PageFetch.Read("<html><script>only()</script></html>"))
        val events = kotlinx.coroutines.runBlocking { useCase(engine, null, pageFetcher = pages).execute("Read corkjazz.ie", read = jazzAsk).toList() }

        assertTrue(engine.prompts.isEmpty())
        assertEquals(
            WebGrounding.pageNotRead(jazzUrl, app.m1k3.ai.domain.tools.web.PageFetch.Why.EMPTY),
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
