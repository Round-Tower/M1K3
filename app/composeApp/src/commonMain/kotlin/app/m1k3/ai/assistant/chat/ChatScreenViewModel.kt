package app.m1k3.ai.assistant.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.m1k3.ai.assistant.ai.BaseLlmEngine
import app.m1k3.ai.assistant.chat.usecase.ChatWithToolsUseCase
import app.m1k3.ai.assistant.chat.usecase.ContextRetrievalUseCase
import app.m1k3.ai.assistant.database.MaDatabase
import app.m1k3.ai.assistant.history.ConversationRepository
import app.m1k3.ai.assistant.memory.MemoryManager
import app.m1k3.ai.assistant.platform.DeviceInfoProviderInterface
import app.m1k3.ai.assistant.platform.PreferenceKeys
import app.m1k3.ai.assistant.platform.PreferencesStoreInterface
import app.m1k3.ai.assistant.platform.getDeviceTier
import app.m1k3.ai.assistant.utils.Logger
import app.m1k3.ai.domain.ai.BigEngineChoice
import app.m1k3.ai.domain.ai.BrainConfig
import app.m1k3.ai.domain.ai.LlmModel
import app.m1k3.ai.domain.ai.ThinkingPolicy
import app.m1k3.ai.domain.chat.ChatError
import app.m1k3.ai.domain.chat.EnrichedContext
import app.m1k3.ai.domain.chat.GenerationStats
import app.m1k3.ai.domain.chat.PersonaLeakGuard
import app.m1k3.ai.domain.chat.StreamingThinkTagParser
import app.m1k3.ai.domain.chat.events.ChatEvent
import app.m1k3.ai.domain.chat.services.ContextAssembler
import app.m1k3.ai.domain.chat.services.DefaultChatFormatter
import app.m1k3.ai.domain.chat.services.DeviceContextFormatter
import app.m1k3.ai.domain.chat.services.UnifiedPromptBuilder
import app.m1k3.ai.domain.history.UNTITLED_CONVERSATION_TITLE
import app.m1k3.ai.domain.platform.DateTimeProviderInterface
import app.m1k3.ai.domain.platform.DeviceContext
import app.m1k3.ai.domain.sound.Earcon
import app.m1k3.ai.domain.sound.EarconCues
import app.m1k3.ai.domain.system.MaSystemPromptBuilder
import app.m1k3.ai.domain.system.SystemPromptInput
import app.m1k3.ai.domain.system.SystemPromptTier
import app.m1k3.ai.domain.tools.ToolResult
import app.m1k3.ai.domain.tools.services.ToolRegistry
import app.m1k3.ai.domain.usecases.chat.LlmOutputProcessor
import app.m1k3.ai.domain.voice.SpeechTextPolish
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.time.Clock

private val logger = Logger.withTag("ChatScreenViewModel")

/**
 * ChatScreenViewModel - Manages ChatScreen UI state with MVVM architecture.
 *
 * This ViewModel consolidates all state management previously scattered across
 * ChatScreen.kt's 12+ responsibilities into a single, testable class.
 *
 * **Architecture (MVVM with Use Cases):**
 * - Single StateFlow for all UI state (ChatUiState)
 * - Delegates to use cases for business logic:
 *   - ContextRetrievalUseCase: RAG + memory retrieval
 *   - GenerationConfigBuilder: Device-adaptive config
 * - Handles side effects: database, state updates
 *
 * **Responsibilities:**
 * - UI state management via ChatUiState
 * - AI engine initialization
 * - Coordinating message flow with use cases
 * - Error handling
 */
class ChatScreenViewModel(
    private var aiEngine: BaseLlmEngine,
    private val conversationRepo: ConversationRepository,
    private val database: MaDatabase,
    private val deviceInfo: DeviceInfoProviderInterface,
    private val preferences: PreferencesStoreInterface,
    private val projectId: String = "",
    private val memoryManager: MemoryManager? = null,
    private val passageRetriever: app.m1k3.ai.domain.passages.usecases.RetrievePassagesUseCase? = null,
    /** Reads a tapped web source ("Read <site>"); null where there is no reader, and no chip then. */
    private val pageFetcher: app.m1k3.ai.domain.tools.web.PageFetcher? = null,
    // Tool calling support (optional - when provided, enables agentic capabilities)
    private val toolRegistry: ToolRegistry? = null,
    private val processLlmOutput: LlmOutputProcessor? = null,
    // DateTime provider for context-aware prompts (optional for backwards compatibility)
    private val dateTimeProvider: DateTimeProviderInterface? = null,
    // Engine factory for runtime model switching (optional)
    private val engineFactory: ((LlmModel) -> BaseLlmEngine)? = null,
    // Model download check (platform-injected, optional — for large downloadable models)
    private val isModelDownloaded: ((LlmModel) -> Boolean)? = null,
    // Model download trigger (platform-injected, optional)
    private val downloadModel: ModelDownloader? = null,
    /** Deletes a model's weights from disk — the retry path after a file that downloaded but won't load. */
    private val deleteModel: ((LlmModel) -> Boolean)? = null,
    /**
     * What the person has said yes to fetching. Given, no brain's file is fetched from here without
     * a yes: a fetch nobody accepted becomes a [FetchAsk] on the screen and waits ([askThenFetch]).
     * The download manager refuses a file that is not in this record, so the ask cannot be skipped
     * by leaving this out: a fetch would then fail, not run.
     */
    private val fetchConsent: app.m1k3.ai.domain.download.DownloadConsent? = null,
    // TTS callbacks (platform-injected, optional)
    private val onSpeakText: (suspend (String) -> Unit)? = null,
    /** Silences the voice [onSpeakText] speaks with (platform-injected, optional). */
    private val onStopSpeech: (suspend () -> Unit)? = null,
    // User's first name for a personalised welcome (platform-injected, optional)
    private val userNameProvider: (() -> String?)? = null,
    // Tool execution history (optional — logs every tool call for analytics)
    private val toolExecutionDataSource: app.m1k3.ai.assistant.tools.ToolExecutionDataSource? = null,
    // The brain actually loaded into [aiEngine] (platform-injected). Without
    // this, ChatUiState's default (LlmModel.default = Lil) is what Settings'
    // Brain section shows as selected — regardless of which tier onboarding
    // actually installed and this engine actually loaded.
    private val initialModel: LlmModel = LlmModel.default,
    /**
     * The engines Big can run on (platform-injected; the rows say whether each one's
     * model file is on the device). Every Android build hands them over since
     * 2026-12-10; with none, [pickBigEngine] does nothing. See [BigEngineChoice].
     */
    private val bigEngineMenu: () -> List<BigEngineChoice.Option> = { emptyList() },
    /** Plays one of M1K3's short sounds (platform-injected; the player owns the on/off setting and the never-over-speech rule). */
    private val playEarcon: ((Earcon) -> Unit)? = null,
    /**
     * When the brain sleeps after the chat goes quiet (app-scoped, so it outlives
     * this chat; M1K3 Home, Kev 2026-12-06). Null keeps the brain loaded.
     */
    private val brainIdle: app.m1k3.ai.assistant.ai.BrainIdleClock? = null,
    /**
     * Told when a switch has built a new engine (app-scoped: [app.m1k3.ai.assistant.ai.LiveBrain]),
     * so a chat opened later in this process is handed the brain that is loaded.
     */
    private val onBrainBuilt: ((LlmModel, BaseLlmEngine) -> Unit)? = null,
    /**
     * Where what the person asks to have remembered is kept (this project's book). Null: this
     * chat keeps no memories, and "remember that..." is answered like anything else.
     */
    private val memoryBook: app.m1k3.ai.domain.memory.MemoryBook? = null,
    /** The title of one of the person's documents, by id: what an answer read is shown by title, never by id. */
    private val documentTitle: (suspend (String) -> String?)? = null,
) : ViewModel() {
    // ===== Use Cases (lazy initialization) =====

    private val contextRetrieval: ContextRetrievalUseCase by lazy {
        ContextRetrievalUseCase(
            deviceInfo = deviceInfo,
            preferences = preferences,
            database = database,
            projectId = projectId,
            memoryManager = memoryManager,
            passageRetriever = passageRetriever,
            sourceTitle = documentTitle,
            // A prompt remembers this chat's earlier turns, never another chat's.
            conversation = { currentConversationId },
            // Saved notes are worded for the brain, and the engine, that will read them (NoteLines).
            framedNotes = {
                app.m1k3.ai.domain.passages.services.NoteLines
                    .framed(BrainConfig.tierFor(_uiState.value.currentModel), _uiState.value.bigEngine)
            },
        )
    }

    private val configBuilder: GenerationConfigBuilder by lazy {
        GenerationConfigBuilder(deviceInfo)
    }

    /**
     * DeviceContextFormatter for prompt enrichment.
     */
    private val deviceContextFormatter = DeviceContextFormatter()

    /**
     * UnifiedPromptBuilder for consistent prompt formatting.
     * Rebuilt on model switch to use the correct ChatFormat.
     */
    private var promptBuilder: UnifiedPromptBuilder = createPromptBuilder(initialModel)

    private fun createPromptBuilder(model: LlmModel): UnifiedPromptBuilder {
        // Thinking is per-brain (ThinkingPolicy): the formatter pre-closes the
        // think block for Mini/Lil so they answer instead of reasoning for minutes.
        val formatter = DefaultChatFormatter(model.chatFormat, thinking = ThinkingPolicy.enabled(model))
        val assembler = ContextAssembler()
        return UnifiedPromptBuilder(formatter, assembler, deviceContextFormatter)
    }

    /**
     * ChatWithToolsUseCase for agentic capabilities.
     * Only created when tool dependencies are provided AND tools are enabled in preferences.
     * Rebuilt on model switch to use the updated engine and prompt builder.
     */
    private var chatWithTools: ChatWithToolsUseCase? = createChatWithTools()

    private fun createChatWithTools(): ChatWithToolsUseCase? {
        val toolsEnabled = preferences.getBoolean(PreferenceKeys.TOOLS_ENABLED, true)
        return if (toolsEnabled && toolRegistry != null && processLlmOutput != null) {
            ChatWithToolsUseCase(
                aiEngine = aiEngine,
                contextRetrieval = contextRetrieval,
                processLlmOutput = processLlmOutput,
                toolRegistry = toolRegistry,
                configBuilder = configBuilder,
                promptBuilder = promptBuilder,
                webSearchEnabled = { preferences.getBoolean(PreferenceKeys.WEB_SEARCH_ENABLED, true) },
                // A voice-mode turn is said aloud: asked for a few sentences and capped (SpokenTurn).
                // Here, not in init: a model switch rebuilds this use case (pre-push review).
                spokenTurns = { voiceModeActive },
                pageFetcher = pageFetcher,
                answerStyle = { app.m1k3.ai.domain.chat.AnswerStyle.picked(preferences.getString(app.m1k3.ai.domain.chat.AnswerStyle.PREF_KEY, null)) },
                // The same brain that carries memories follows a conversation (MemoryRide: Big).
                // Every brain: Big was measured first, then Mini (docs/evals/2026-12-15-multi-turn: with
                // the turns its follow-ups stay on the subject, with the old topics line they ramble).
                // Lil sits between the two and was not run.
                carriesHistory = { true },
                // Only a brain measured to carry them answers with them (MemoryRide, ADR 0012).
                memories =
                    memoryBook?.let { book ->
                        {
                            app.m1k3.ai.domain.memory.MemoryRide
                                .forBrain(BrainConfig.tierFor(_uiState.value.currentModel), book::all)
                        }
                    },
            )
        } else {
            null
        }
    }

    /**
     * Whether the brain that is loaded can be shown a picture or played a sound right now: the
     * engine's own word ([app.m1k3.ai.assistant.ai.MediaCapable.projectorReady]). Look's gate asks
     * it for LiteRT, whose file is its own projector, so there is no download to watch instead.
     */
    fun brainSees(): Boolean = (aiEngine as? app.m1k3.ai.assistant.ai.MediaCapable)?.projectorReady() == true

    /** Whether tool calling is enabled */
    val isToolCallingEnabled: Boolean
        get() = chatWithTools != null

    /** System prompt builder — builds tiered M1K3 personality prompts */
    private val systemPromptBuilder = MaSystemPromptBuilder()

    /**
     * Compact system prompt — built once after context is loaded, injected
     * into every message. COMPACT tier to preserve context window budget.
     */
    private var compactSystemPrompt: String? = null

    // Track confirmed tools for re-execution
    private val confirmedToolIds = mutableSetOf<String>()

    /** The brain's saved setting (tier and Big's engine): read at launch, written when a brain is up. */
    private val brainConfig: app.m1k3.ai.domain.ai.BrainConfigStore = app.m1k3.ai.domain.ai.PrefsBrainConfigStore(preferences)

    // ===== State =====

    private val _uiState =
        MutableStateFlow(
            bigEngineMenu().let { menu ->
                ChatUiState(
                    currentModel = initialModel,
                    bigEngineMenu = menu,
                    bigEngine = brainConfig.read().effectiveBigEngine(menu),
                )
            },
        )
    val uiState: StateFlow<ChatUiState> = _uiState.asStateFlow()

    // Session tracking
    private var currentConversationId: Long? = null

    init {
        resumeLastChat()
        loadAutoVoiceReplyPreference()
        watchBrainIdle()
    }

    /** Whether a turn is decoding (the brain must not sleep under it, and the idle clock waits). */
    private fun ChatUiState.decoding(): Boolean =
        generationState is GenerationState.Thinking || generationState is GenerationState.Streaming

    /**
     * Tells the app's idle clock when this chat is quiet with a loaded brain and when
     * a turn runs. The clock reads [aiEngine] as it was at the last quiet, so a brain
     * switch is honoured. Nothing happens on [onCleared]: the window outlives the chat.
     */
    private fun watchBrainIdle() {
        val clock = brainIdle ?: return
        viewModelScope.launch {
            // Keyed on the message count too: a turn quick enough that this never sees it
            // busy (StateFlow conflates) still restarts the window when it lands.
            _uiState
                .map { Triple(it.engineState is EngineState.Ready && !it.decoding(), it.engineState is EngineState.Failed, it.messages.size) }
                .distinctUntilChanged()
                .collect { (quiet, failed, _) ->
                    when {
                        quiet -> clock.quiet(aiEngine)
                        // No brain came up: the home must not be told one is awake (BrainPresence).
                        failed -> clock.lost()
                        else -> clock.busy()
                    }
                }
        }
    }

    // ===== Public Actions =====

    /**
     * Initialize the AI engine.
     * Call this from LaunchedEffect(Unit) in the composable.
     */

    /**
     * Retry engine initialization — called from the "Re-download" / "Retry" button
     * shown when EngineState.Failed. It goes back to Loading and either runs the load again,
     * fetches the brain's file again, or (Big with nothing to read) waits for LiteRT's file.
     */
    fun retryEngineInit() {
        // Big on LiteRT that would not load: the fix is the other engine, never a fresh GGUF.
        if (fallBackFromLiteRt(null)) return
        // Big saved as the brain with nothing to read (settings restored without their files, say):
        // what it is missing is the file a new Big fetches, not the 3.1 GB GGUF (challenger, 2026-12-10).
        if (_uiState.value.currentModel == LlmModel.Gemma4_E2B) {
            val whenTheFetchBegins = {
                // Off the failed screen, so the fetch and how it ends can be seen, and nothing
                // is loaded until the file lands ([brainAwaitsFile]). Not before the person's
                // yes: until then the failed screen, which asked, is still the screen.
                aiEngine.release()
                brainAwaitsFile = true
                _uiState.update { it.copy(engineState = EngineState.Loading, error = null) }
            }
            when (setUpBigOnLiteRt(whenTheFetchBegins)) {
                BigSetUpStep.FETCHING -> {
                    return
                }

                BigSetUpStep.SWITCHING -> {
                    return
                }

                BigSetUpStep.NOTHING, BigSetUpStep.CANNOT -> {
                    Unit
                }
            }
            // Big reads LiteRT's file, which is here and whole (it is held to its size and hash),
            // and would not load: fetching the llama.cpp file would fix nothing and cost 3.1 GB.
            // The retry is the load, again.
            if (retryLoadsWithoutFetching()) {
                aiEngine.release()
                _uiState.update { it.copy(engineState = EngineState.Loading, error = null) }
                initializeEngine(force = true)
                return
            }
        }
        val model = _uiState.value.currentModel
        val factory = engineFactory
        // A file that downloaded but won't load is the common case here (a bad
        // conversion, a torn write). Re-running init on the same bytes can't help —
        // throw the file away and fetch it again when we have the means to. Only after a yes
        // that named the size: this button used to delete the file and fetch gigabytes on one
        // touch that said only "Download again" (challenger, 2026-12-11).
        if (factory != null && downloadModel != null) {
            askThenFetch(file = model, brain = model, again = isModelDownloaded?.invoke(model) == true) {
                aiEngine.release()
                // Waiting on the file, like Big's fetch above: off the failed screen the chat
                // starts a load at once, and a load of the file just thrown away would fail over
                // the download (pre-push review, 2026-12-11).
                brainAwaitsFile = true
                _uiState.update { it.copy(engineState = EngineState.Loading, error = null) }
                deleteModel?.invoke(model) // false = nothing on disk, which also wants a download
                startModelDownload(model, factory = factory)
            }
            return
        }
        aiEngine.release()
        _uiState.update { it.copy(engineState = EngineState.Loading, error = null) }
        initializeEngine(force = true)
    }

    private var pendingFetch: (() -> Unit)? = null

    /**
     * The one way a brain's file is fetched from here. Nothing is fetched, deleted or unloaded:
     * [FetchAsk] goes up, and [acceptFetch] or [declineFetch] settles it. Every touch asks, whatever
     * yes is already on record: a yes left by a fetch that stopped last week, or by an onboarding
     * pick that was abandoned, must not start gigabytes on a touch today (pre-push reviews,
     * 2026-12-11). The first version skipped the ask for those, and for the LiteRT rows.
     *
     * Signed: Kev + claude-fable-5.2, 2026-12-11. Prior: Unknown (the rest of this file is
     * unsigned). Kev: "downloads should be handled via the user accepting them". Confidence 0.8
     * (ChatScreenViewModelFetchAskTest, every way in; the sheet itself is seen on an emulator).
     */
    private fun askThenFetch(
        file: LlmModel,
        brain: LlmModel,
        again: Boolean = false,
        fetch: () -> Unit,
    ) {
        val consent = fetchConsent
        if (consent == null) {
            fetch()
            return
        }
        pendingFetch = {
            consent.accept(file.id)
            fetch()
        }
        // One download at a time: a yes to this one stops the other, and the ask says so.
        val stops = activeDownload?.first?.takeIf { it != file }
        _uiState.update { it.copy(fetchAsk = FetchAsk(file = file, brain = brain, again = again, stops = stops)) }
    }

    /** The person said yes to the download on the screen: it is written down, and the fetch begins. */
    fun acceptFetch() {
        val go = pendingFetch ?: return
        pendingFetch = null
        _uiState.update { it.copy(fetchAsk = null) }
        go()
    }

    /** Not now: nothing was fetched, deleted or unloaded, and nothing is. */
    fun declineFetch() {
        pendingFetch = null
        _uiState.update { it.copy(fetchAsk = null) }
    }

    /**
     * Whether the failed screen's button will only load again: Big reads LiteRT's file and the
     * file is here. Everywhere else the button fetches a file, and should say so.
     */
    fun retryLoadsWithoutFetching(): Boolean =
        _uiState.value.currentModel == LlmModel.Gemma4_E2B &&
            bigSetUp()?.let { it.engine != BigEngineChoice.LLAMA_CPP && it.fetch == null } == true

    fun initializeEngine(force: Boolean = false) {
        // An init already in flight counts as done: ChatScreen's LaunchedEffect
        // re-enters whenever the Failed branch flips back to Loading, which used to
        // fire a second load on top of every retry (two loads per tap on the Pixel).
        // (Can't key this off EngineState.Loading — that's also the initial state.)
        if (!force && (_uiState.value.engineState is EngineState.Ready || engineInitInFlight)) {
            logger.d { "Engine already initialized or initializing" }
            return
        }
        // The brain's file is still being fetched: a load now would fail straight back to the
        // failed screen and hide the fetch. It is loaded when the file lands.
        if (!force && brainAwaitsFile) {
            logger.d { "The brain's file is still coming; nothing to load yet" }
            return
        }
        engineInitInFlight = true

        viewModelScope.launch {
            try {
                logger.i { "Initializing AI engine..." }
                _uiState.update { it.copy(engineState = EngineState.Loading) }

                val result = aiEngine.initialize()

                result
                    .onSuccess {
                        _uiState.update { it.copy(engineState = EngineState.Ready) }
                        logger.i { "AI engine ready" }
                        // Usually what is saved already. Not when a switch's chat was left while
                        // the new brain loaded: the app carried the brain here, unsaved.
                        rememberBrain(_uiState.value.currentModel)

                        // Primed whatever is on screen: a cold start that resumed an older chat
                        // ran its turns with no system prompt at all ("SYSTEM: 0 chars" on Kev's
                        // Pixel, 2026-12-10). Kev + claude-opus-5.5, 2026-12-15.
                        primeSystemPrompt()
                    }.onFailure { e ->
                        if (fallBackFromLiteRt(e)) return@onFailure
                        val error = ChatError.EngineInitError(e.message ?: "Initialization failed")
                        _uiState.update { it.copy(engineState = EngineState.Failed(error)) }
                        logger.e(e) { "Engine initialization failed" }
                    }
            } catch (e: Exception) {
                logger.e(e) { "Failed to initialize AI engine" }
                val error = mapExceptionToError(e)
                _uiState.update { it.copy(engineState = EngineState.Failed(error)) }
            } finally {
                engineInitInFlight = false
            }
        }
    }

    private var engineInitInFlight = false

    /**
     * The chat's brain has no file to read and a fetch is bringing it ([retryEngineInit] on a Big
     * with nothing on the phone). While it is set the state is Loading with nothing loading, so
     * [initializeEngine] holds off and another brain may be switched to.
     *
     * Review: Kev + claude-fable-5.2, 2026-12-10 (the bot's pass on 108bd87c) — it ends when a
     * brain starts loading ([performModelSwitch]), not only when the fetch ends. It used to
     * outlive a switch to a brain that was already here: while the fetch ran, a second tap loaded
     * a brain beside the one coming up, and a fetch that then failed called the working brain
     * failed. It is KEPT when another brain's fetch replaces this one: the chat is still on a
     * brain with nothing to read, and that fetch's end (either way) is what ends the wait.
     */
    private var brainAwaitsFile = false

    /**
     * Update the input text field.
     */
    fun updateInputText(text: String) {
        _uiState.update { it.copy(inputText = text) }
    }

    /** Whether "Web search in chat" is on (Settings → Grounding). */
    fun isWebSearchOn(): Boolean = preferences.getBoolean(PreferenceKeys.WEB_SEARCH_ENABLED, true)

    /**
     * The source a "Read <site>" chip under the last answer would read, or null for no chip
     * (WebGrounding.readOffer): the answer came from a web search in this sitting, web search is
     * on, and this chat can read pages.
     */
    /** Whether this chat has a page reader at all (the chip is never drawn without one). */
    val canReadPages: Boolean get() = pageFetcher != null && chatWithTools != null

    fun readOffer(): String? {
        if (pageFetcher == null || chatWithTools == null || _uiState.value.generationState.isGenerating) return null
        val answer = _uiState.value.messages.lastOrNull()?.takeIf { !it.isUser } ?: return null
        return app.m1k3.ai.domain.tools.web.WebGrounding.readOffer(
            answer = answer.text,
            answerUsedWeb = answer.toolResults.any { it.toolId == "web_search" },
            webOn = isWebSearchOn(),
        )
    }

    /**
     * The person tapped "Read <site>": that one page is fetched and the question is answered again
     * from it. Only an address that is a source under the last answer is ever fetched, so nothing a
     * model wrote and nothing from another screen can name a page (ADR 0006, addendum 2026-12-15).
     *
     * Signed: Kev + claude-opus-5.5, 2026-12-15, for [readOffer] and [readSource] only.
     * Confidence 0.75: pinned in ChatScreenViewModelReadPageTest; real pages are a phone check.
     */
    fun readSource(url: String) {
        if (readOffer() == null) return
        val messages = _uiState.value.messages
        val answer = messages.last()
        if (!app.m1k3.ai.domain.tools.web.WebGrounding.isSourceOf(answer.text, url)) return
        // The question that answer was for: what the search itself sent, so a bare "search the
        // web" reads the page for the question before it (code review, 2026-12-15).
        val asked = messages.filter { it.isUser }
        val last = asked.lastOrNull() ?: return
        val question =
            app.m1k3.ai.domain.tools.web.WebGrounding
                .query(
                    last.text,
                    earlier = asked.dropLast(1).map { app.m1k3.ai.domain.tools.web.AskedBefore(it.text, it.timestamp) },
                    nowMs = last.timestamp,
                ).takeIf { it.isNotBlank() } ?: return
        stopSpeaking()
        val line = app.m1k3.ai.domain.tools.web.WebGrounding.readAsk(url)
        viewModelScope.launch {
            try {
                val userMessage = ChatMessage(text = line, isUser = true, timestamp = Clock.System.now().toEpochMilliseconds())
                _uiState.update { it.copy(messages = it.messages + userMessage, generationState = GenerationState.Thinking, error = null) }
                recordMessage(line, "user", 0, conversationId = chatForNewTurn())
                generateResponseWithTools(line, read = app.m1k3.ai.domain.tools.web.PageAsk(url = url, question = question))
            } catch (e: Exception) {
                logger.e(e) { "Failed to read a page" }
                val error = mapExceptionToError(e)
                _uiState.update { it.copy(generationState = GenerationState.Failed(error), error = error) }
            }
        }
    }

    /**
     * Send a message and generate AI response.
     */
    fun sendMessage() {
        val inputText = _uiState.value.inputText.trim()
        if (inputText.isBlank()) return
        if (_uiState.value.generationState.isGenerating) return
        // A new question silences the answer still being read: the person has moved on.
        stopSpeaking()

        viewModelScope.launch {
            try {
                // Clear input and add user message
                val userMessage =
                    ChatMessage(
                        text = inputText,
                        isUser = true,
                        timestamp = Clock.System.now().toEpochMilliseconds(),
                    )

                _uiState.update {
                    it.copy(
                        inputText = "",
                        messages = it.messages + userMessage,
                        generationState = GenerationState.Thinking,
                        error = null,
                    )
                }

                // Record user message
                recordMessage(inputText, "user", 0, conversationId = chatForNewTurn())

                // Generate AI response
                generateResponse(inputText)
            } catch (e: Exception) {
                logger.e(e) { "Failed to send message" }
                val error = mapExceptionToError(e)
                _uiState.update {
                    it.copy(
                        generationState = GenerationState.Failed(error),
                        error = error,
                    )
                }
            }
        }
    }

    /**
     * Stop the in-flight generation. The native loop breaks at its next token
     * and returns whatever was produced; the normal success path then finalizes
     * that partial answer. No-op when nothing is generating.
     */
    fun stopGeneration() {
        if (!_uiState.value.generationState.isGenerating) return
        logger.i { "User stopped generation" }
        aiEngine.stopGeneration()
    }

    /**
     * Clear the current error.
     */
    fun clearError() {
        _uiState.update { it.copy(error = null) }
    }

    /**
     * Switch the active LLM model.
     *
     * Releases the current engine, creates a new one via the factory,
     * and re-initializes. Disables input during the switch.
     */
    fun switchModel(model: LlmModel) {
        val factory =
            engineFactory ?: run {
                logger.w { "No engine factory, cannot switch models" }
                return
            }

        if (model == _uiState.value.currentModel) return
        if (_uiState.value.generationState.isGenerating) return

        // Nothing is bundled any more — every brain's weights are downloaded
        // (or, for Mini on a Nano device, reported present by the system-model
        // probe). The old `minRamGB > 0` gate skipped Mini (minRamGB = 0) and sent
        // it straight to an engine init with no file on disk.
        // Big may read LiteRT's own file and have no GGUF at all: a tap on Big must not fetch
        // 3.1 GB that nothing will read (pre-push review, 2026-12-10), and a Big set up from
        // nothing is LiteRT's (Kev, the same day). [bigSetUp] says which this phone is.
        var bigReadsLiteRt = false
        if (model == LlmModel.Gemma4_E2B) {
            when (setUpBigOnLiteRt()) {
                BigSetUpStep.FETCHING, BigSetUpStep.SWITCHING -> {
                    return
                }

                BigSetUpStep.CANNOT -> {
                    logger.w { "Big needs LiteRT's file and there is no way to fetch it; staying on ${_uiState.value.currentModel.displayName}" }
                    return
                }

                BigSetUpStep.NOTHING -> {
                    bigReadsLiteRt = bigSetUp()?.let { it.engine != BigEngineChoice.LLAMA_CPP } == true
                }
            }
        }
        if (!bigReadsLiteRt && isModelDownloaded?.invoke(model) == false) {
            logger.i { "Model ${model.displayName} needs download" }
            askThenFetch(file = model, brain = model) { startModelDownload(model, factory = factory) }
            return
        }

        // A brain that is still loading cannot be released (its handle is not set
        // yet), so a switch now would load a second multi-GB model beside it and
        // let the first one's "ready" unlock an engine that is not. A download may
        // still start while one loads (above): it switches only when it lands.
        // A brain that is only WAITING for its file is loading nothing, so it may be left.
        if (_uiState.value.engineState is EngineState.Loading && !brainAwaitsFile) {
            logger.i { "Brain still loading, switch to ${model.displayName} ignored" }
            return
        }

        performModelSwitch(model, factory)
    }

    /**
     * What Big needs on this phone before it can answer ([BigEngineChoice.setUp]). Null where the
     * rule has no say: a platform with no second engine, one that cannot tell what is on the
     * phone, and an eval run (it builds llama.cpp whatever is saved, so the GGUF is what counts).
     */
    private fun bigSetUp(): BigEngineChoice.SetUp? {
        if (app.m1k3.ai.assistant.eval.EvalAudition.running) return null
        val menu = bigEngineMenu()
        if (menu.isEmpty()) return null
        val ggufOnPhone = isModelDownloaded?.invoke(LlmModel.Gemma4_E2B) ?: return null
        return BigEngineChoice.setUp(
            savedKey = brainConfig.savedBigEngineKey(),
            ggufOnPhone = ggufOnPhone,
            liteRtOnPhone = menu.any { it.choice != BigEngineChoice.LLAMA_CPP && it.available },
        )
    }

    /** What [setUpBigOnLiteRt] did. */
    private enum class BigSetUpStep {
        /** Nothing to set up: Big is llama.cpp's here, or LiteRT's with its file here and its engine saved. */
        NOTHING,

        /** LiteRT's file is being fetched (started now, or already coming); Big loads on it when it lands. */
        FETCHING,

        /** LiteRT's file was here and its engine was never saved: handed to [pickBigEngine], which saves it and loads Big. */
        SWITCHING,

        /** Big needs LiteRT's file and there is no way to fetch it. */
        CANNOT,
    }

    /**
     * Big is LiteRT's on this phone but is not set up yet (its file is not here, or its engine was
     * never saved): set it up. The file is fetched like any brain's, the engine is saved when it
     * has arrived, and what loads is Big.
     *
     * Signed: Kev + claude-fable-5.2, 2026-12-10, Confidence 0.7 (unit-tested from the chat's Big
     * tap and from retry; a new Big was seen once on an emulator, through onboarding). Kev: "yes -
     * i think bigs default should be lite RT". Prior: Unknown (the rest of this file is unsigned).
     *
     * Review: Kev + claude-fable-5.2, 2026-12-10 (the pre-push review) — it says what it did. It
     * used to hand everything to [pickBigEngine] and report "done" whatever that did: a tap while
     * a brain was loading did nothing, a retry left the failed screen up over the fetch, and a tap
     * on Big during a GPU row's fetch turned the pick into CPU.
     */
    private fun setUpBigOnLiteRt(
        /** Run once the fetch is under way (now, or after the person's yes); never when they say not now. */
        whenTheFetchBegins: () -> Unit = {},
    ): BigSetUpStep {
        val setUp = bigSetUp() ?: return BigSetUpStep.NOTHING
        if (setUp.engine == BigEngineChoice.LLAMA_CPP) return BigSetUpStep.NOTHING
        if (setUp.fetch != null) {
            val factory = engineFactory ?: return BigSetUpStep.CANNOT
            if (downloadModel == null) return BigSetUpStep.CANNOT
            // A fetch of this file that is already running is for the row that was touched: what
            // it is for when it lands is left alone.
            if (activeDownload?.first == LlmModel.Gemma4_E2B_LiteRt) {
                whenTheFetchBegins()
            } else {
                // FETCHING also covers "asked, and waiting for the yes": either way the caller
                // has nothing more to do, and nothing is loaded or switched meanwhile.
                askThenFetch(file = LlmModel.Gemma4_E2B_LiteRt, brain = LlmModel.Gemma4_E2B) {
                    fetchLiteRtThenLoadBig(setUp.engine, factory)
                    whenTheFetchBegins()
                }
            }
            return BigSetUpStep.FETCHING
        }
        if (brainConfig.savedBigEngineKey() == setUp.engine.key) return BigSetUpStep.NOTHING
        pickBigEngine(setUp.engine)
        return BigSetUpStep.SWITCHING
    }

    /** Saves Big's engine and shows it. Only ever when that engine's file is on the phone. */
    private fun saveEnginePick(choice: BigEngineChoice) {
        brainConfig.saveBigEngine(choice)
        // Read again: a file that has just arrived changes what the rows can do.
        _uiState.update { it.copy(bigEngine = choice, bigEngineMenu = bigEngineMenu()) }
        logger.i { "Big's engine: ${choice.label}" }
    }

    /** LiteRT's own file, fetched like any brain's. What loads when it lands is Big, on [choice], saved then. */
    private fun fetchLiteRtThenLoadBig(
        choice: BigEngineChoice,
        factory: (LlmModel) -> BaseLlmEngine,
    ) {
        startModelDownload(LlmModel.Gemma4_E2B_LiteRt, thenLoad = LlmModel.Gemma4_E2B, replacesPending = true) { model ->
            saveEnginePick(choice)
            factory(model)
        }
    }

    /**
     * Choose the engine that answers for Big, and load Big on it (every build, since 2026-12-10).
     *
     * The pick is saved first, then Big is (re)built through the engine factory,
     * which reads the saved pick: the brain stays "Big" whichever runtime reads
     * it. Like any brain switch this starts a new chat. A row that is not in the
     * menu does nothing, and a LiteRT row whose file is missing fetches it (since
     * 2026-12-07; see the reviews below). A pick while a brain is loading or
     * answering does nothing (nothing is saved then, so the menu cannot say one
     * engine while another is in memory).
     *
     * Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.7: the rule is
     * unit-tested (ChatScreenViewModelBigEngineTest); Prior: Unknown (the rest
     * of this file is unsigned).
     *
     * Review: Kev + claude-fable-5.2, 2026-12-04 (later) — a code review found the
     * one case where that promise broke: llama.cpp picked while its file still
     * had to be downloaded was saved before the download. It is now saved when
     * the engine is built.
     *
     * Review: Kev + claude-fable-5.2, 2026-12-07 — a LiteRT row whose file is not on the
     * phone fetches it (Kev: "we need to ensure it's well supported"; the optimized build
     * cannot be handed a file over adb). Same rule as above: saved when the file has
     * arrived, and the brain that loads is Big, never the audition model. Confidence 0.75:
     * unit-tested; the 2.6 GB fetch itself is tried on the Pixel.
     *
     * Review: Kev + claude-fable-5.2, 2026-12-07 (later) — the pick is saved through `BrainConfig`,
     * and Big becomes the saved TIER when it comes up ([rememberBrain]): on a phone set up as Lil
     * the pick used to be saved and then never read, because the next open was Lil.
     */
    fun pickBigEngine(choice: BigEngineChoice) {
        val factory = engineFactory ?: return
        val menu = bigEngineMenu()
        val row = menu.firstOrNull { it.choice == choice } ?: return
        // A row that cannot run yet is only worth a touch when its file can be fetched.
        if (!row.available && (choice == BigEngineChoice.LLAMA_CPP || downloadModel == null)) return
        // An engine that is already here, touched while LiteRT's file is still coming, is the
        // person changing their mind: the file may land, but it no longer switches anything.
        if (row.available && activeDownload?.first == LlmModel.Gemma4_E2B_LiteRt) whenFileLands = null
        val state = _uiState.value
        if (state.generationState.isGenerating) return
        if (state.engineState is EngineState.Loading) return

        val big = LlmModel.Gemma4_E2B
        val answering = brainConfig.read().effectiveBigEngine(menu)
        if (state.currentModel == big && choice == answering) return

        val save = { saveEnginePick(choice) }

        if (!row.available) {
            // The row reads "Touch to fetch its model file · about 2.6 GB" and names no host:
            // it asks like every other brain file.
            askThenFetch(file = LlmModel.Gemma4_E2B_LiteRt, brain = big) { fetchLiteRtThenLoadBig(choice, factory) }
            return
        }

        // LiteRT reads its own file (the menu row vouches for it); only llama.cpp needs Big's GGUF.
        if (choice == BigEngineChoice.LLAMA_CPP && isModelDownloaded?.invoke(big) == false) {
            // Saved when the file has arrived and the engine is being built, not before:
            // a download that fails leaves the old engine answering and the menu saying so.
            // The llama.cpp row names no size, so this one asks.
            askThenFetch(file = big, brain = big) {
                startModelDownload(big, replacesPending = true) { model ->
                    save()
                    factory(model)
                }
            }
            return
        }
        save()
        performModelSwitch(big, factory)
    }

    /**
     * Big's second engine would not load (a GPU with no OpenCL, a torn file): Big goes back to
     * llama.cpp, the pick is unsaved so the next launch does not fail the same way, and the
     * chat says which engine gave up. When Big's llama.cpp file is not on the phone it fetches
     * nothing by itself: it stops, says so, and the retry button is the person's own fetch. An
     * eval run is left alone. Returns true when it took over; false when LiteRT was not what
     * was answering, and the failure is the caller's to show.
     *
     * Signed: Kev + claude-fable-5.2, 2026-12-07, Confidence 0.75 (unit-tested; no load has
     * failed on a phone yet). Found by the gap audit the same day: the pick stayed saved, every
     * launch failed again, and the screen's one button deleted Big's llama.cpp file. Prior: Unknown.
     *
     * Review: Kev + claude-fable-5.2, 2026-12-10 — the paragraph above is the rule for a phone
     * that HAS Big's llama.cpp file, and is unchanged there. With no such file (a new Big is
     * LiteRT's since that day) it no longer saves llama.cpp and stops to ask for 3.1 GB: GPU steps
     * down to CPU on the file that is here and says so, and a CPU load that fails keeps its pick
     * and returns false, so the failure is shown and the retry loads again. Seen on an emulator
     * with no OpenCL the same day, before the change: the GPU row left one button, "Fetch Big's
     * file", and no way back to CPU. Confidence 0.7: unit-tested, and the step down was seen on
     * that emulator after the change (ADR 0008).
     */
    private fun fallBackFromLiteRt(cause: Throwable?): Boolean {
        // An eval run names its own engine and must leave the person's saved pick as it found it.
        if (app.m1k3.ai.assistant.eval.EvalAudition.running) return false
        val factory = engineFactory ?: return false
        val big = LlmModel.Gemma4_E2B
        if (_uiState.value.currentModel != big) return false
        val picked = brainConfig.read().effectiveBigEngine(bigEngineMenu())
        if (picked == BigEngineChoice.LLAMA_CPP) return false

        if (isModelDownloaded?.invoke(big) == false) {
            // No llama.cpp file here: this Big is LiteRT's (a new Big, since 2026-12-10), and
            // llama.cpp is a 3.1 GB fetch away, not a fallback. What it can fall back to is on the
            // file it already has.
            if (picked != BigEngineChoice.LITERT_GPU) {
                // CPU has nothing under it. The pick stays, the failure is shown as it is, and
                // the retry button loads again ([retryEngineInit]).
                logger.w(cause) { "${picked.label} would not load, and there is no other engine on this phone" }
                return false
            }
            val cpu = BigEngineChoice.LITERT_CPU
            logger.w(cause) { "${picked.label} would not load; Big steps down to ${cpu.label} on the same file" }
            saveEnginePick(cpu)
            performModelSwitch(big, factory, ChatError.Notice("${picked.label} would not load on this phone. Big is on ${cpu.label}."))
            return true
        }

        logger.w(cause) { "${picked.label} would not load; Big goes back to llama.cpp" }
        saveEnginePick(BigEngineChoice.LLAMA_CPP)
        // Not a failure to start: Big is answering, on the other engine.
        performModelSwitch(big, factory, ChatError.Notice("${picked.label} would not load on this phone. Big is back on llama.cpp."))
        return true
    }

    /**
     * What the file being fetched is for: the brain to load and how to build it. Null while a
     * fetch runs means the person has chosen otherwise since: the file lands and nothing switches.
     */
    private var whenFileLands: Pair<LlmModel, (LlmModel) -> BaseLlmEngine>? = null

    /**
     * Start downloading a model, then switch to it on completion.
     *
     * Review: Kev + claude-fable-5.2, 2026-12-07 — what a fetch is for can change while it runs,
     * and only on purpose: a second engine row for the same file replaces it ([replacesPending]);
     * a plain brain tap for the same file does not (it would swap a pick that saves the engine
     * for one that saves nothing); an engine that is already here, picked meanwhile, withdraws it.
     */
    private fun startModelDownload(
        model: LlmModel,
        /** The brain to load once the file is here: the model itself, or Big for Big's LiteRT file. */
        thenLoad: LlmModel = model,
        /** An engine row's touch: when this file is already coming, this is what it is now for. */
        replacesPending: Boolean = false,
        factory: (LlmModel) -> BaseLlmEngine,
    ) {
        val download =
            downloadModel ?: run {
                logger.w { "No download function, cannot download ${model.displayName}" }
                return
            }

        // One download at a time. Picking a second brain mid-download used to run
        // both: each overwrote the same progress state (the "pulsing between Qwen
        // & Gemma" Kev saw, 2026-08-22) and whichever finished LAST won the brain.
        activeDownload?.let { (active, handle) ->
            if (active == model) {
                // One file can serve two picks (Big's LiteRT rows): the last row touched is
                // what the file is for when it lands.
                logger.d { "${model.displayName} is already downloading" }
                if (replacesPending) whenFileLands = thenLoad to factory
                return
            }
            logger.i { "Cancelling download of ${active.displayName} — ${model.displayName} picked instead" }
            handle.cancel()
            // They chose another brain: the yes to the first one's download goes with it.
            fetchConsent?.withdraw(active.id)
        }

        _uiState.update {
            it.copy(modelDownload = ModelDownloadState.Starting(model.displayName))
        }
        // The brain the chat is on as the fetch begins. If the person has chosen another by the
        // time the file lands, their choice stands: the file stays on the phone for a later pick.
        val brainAtStart = _uiState.value.currentModel
        whenFileLands = thenLoad to factory

        val handle =
            download(model) { state ->
                // A cancelled download can still emit a straggler; only the
                // active one may touch the UI or switch the brain.
                if (activeDownload?.first != model) return@download
                _uiState.update { it.copy(modelDownload = state) }

                if (state is ModelDownloadState.Complete) {
                    activeDownload = null
                    val pending = whenFileLands
                    whenFileLands = null
                    val awaited = brainAwaitsFile
                    brainAwaitsFile = false
                    val brainNow = _uiState.value.currentModel
                    if (pending == null) {
                        logger.i { "${model.displayName} is here; another engine was chosen meanwhile, so nothing switches" }
                        // A brain that was waiting on this fetch is still not loaded: try it, and
                        // let a failure say so with its retry, never a wait with no end.
                        if (awaited) initializeEngine(force = true)
                    } else if (brainNow != brainAtStart && brainNow != pending.first) {
                        logger.i { "${model.displayName} is here; the chat moved to ${brainNow.displayName} meanwhile, so it stays there" }
                    } else {
                        // Loading the brain the chat is already on (a refetch) is not a change of
                        // brain: what was written stays.
                        performModelSwitch(pending.first, pending.second, keepChat = pending.first == brainNow)
                    }
                    // Read again: a file that has just arrived changes what the rows can do.
                    _uiState.update { it.copy(modelDownload = null, bigEngineMenu = bigEngineMenu()) }
                } else if (state is ModelDownloadState.Failed) {
                    activeDownload = null
                    whenFileLands = null
                    // The fetch is over: its yes goes with it. The next try is asked for again.
                    fetchConsent?.withdraw(model.id)
                    if (brainAwaitsFile) {
                        // The brain was waiting on this file and has nothing to load: back to the
                        // failed screen, which says why and has the retry.
                        brainAwaitsFile = false
                        val stopped = ChatError.EngineInitError("The download stopped. ${state.error}")
                        _uiState.update { it.copy(engineState = EngineState.Failed(stopped)) }
                    }
                    // Clear download state after a delay
                    viewModelScope.launch {
                        kotlinx.coroutines.delay(3000)
                        _uiState.update { it.copy(modelDownload = null) }
                    }
                }
            }
        activeDownload = model to handle
    }

    /** The in-flight weights download, if any — see [startModelDownload]. */
    private var activeDownload: Pair<LlmModel, DownloadHandle>? = null

    /**
     * The brain that has just come up is the brain at the next open (Kev, 2026-12-07: "let's
     * persist the model choice across opens"). Saved here, when it is answering, never when it
     * was picked: a brain that will not load must not be what the next open tries. An eval run
     * names its own brain and saves none, and a model that is no tier's is not saved either.
     *
     * Signed: Kev + claude-fable-5.2, 2026-12-07, Confidence 0.8 (ChatScreenViewModelBrainConfigTest;
     * a restart is seen on the emulator). Prior: Unknown (the rest of this file is unsigned).
     */
    private fun rememberBrain(model: LlmModel) {
        if (app.m1k3.ai.assistant.eval.EvalAudition.running) return
        BrainConfig.tierFor(model)?.let(brainConfig::saveTier)
    }

    /**
     * Perform the actual model switch (release old, create new, init).
     */
    private fun performModelSwitch(
        model: LlmModel,
        factory: (LlmModel) -> BaseLlmEngine,
        /**
         * Set when the switch is one the person did not ask for (a fallback): it is said once the
         * new brain is up, and the chat is KEPT. A switch they picked starts a new chat, which
         * they were asked about; one they did not pick must never delete what they wrote.
         */
        notice: ChatError? = null,
        /** Also kept when the brain being loaded is the one the chat is already on (a refetch). */
        keepChat: Boolean = notice != null,
    ) {
        // The brain is changing another way: an ask still up is about a world that has moved on.
        declineFetch()
        // From here a brain IS loading, so a wait for a file is over whatever fetch started it.
        // Cleared before the launch: the next tap must already find a load it has to wait for.
        brainAwaitsFile = false
        viewModelScope.launch {
            try {
                // A download can finish while a turn is decoding, and release() takes no engine
                // lock: freeing the brain under a turn (a look can run for tens of seconds) is a
                // native use-after-free. The switch waits for the turn (pre-push review, 2026-12-06).
                _uiState.first { !it.generationState.isGenerating }
                logger.i { "Switching model to ${model.displayName}" }
                _uiState.update {
                    it.copy(
                        currentModel = model,
                        engineState = EngineState.Loading,
                    )
                }

                // Release old engine
                aiEngine.release()

                // Create and initialize new engine
                aiEngine = factory(model)
                onBrainBuilt?.invoke(model, aiEngine)

                // Rebuild prompt builder and tools for new model's chat format
                promptBuilder = createPromptBuilder(model)
                chatWithTools = createChatWithTools()

                val result = aiEngine.initialize()

                result
                    .onSuccess {
                        // A new brain starts a new chat; the one it leaves is kept (History). The
                        // chat is reset BEFORE the brain is called ready: an ask waiting on "ready"
                        // would otherwise put its question in the old chat and its answer in a new one.
                        if (!keepChat) {
                            currentConversationId = null
                            showMessagesOf(null)
                        } else {
                            // The chat stays (a refetch, a LiteRT fallback) but the use case is new
                            // and knows none of it (review, 2026-12-15).
                            carryOnFrom(_uiState.value.messages)
                        }
                        _uiState.update { it.copy(engineState = EngineState.Ready) }
                        logger.i { "Switched to ${model.displayName}" }
                        rememberBrain(model)
                        // Always: the use case was rebuilt above with no prompt at all, so a switch
                        // that keeps the chat (a LiteRT fallback, a refetch) answered unprimed
                        // (code review, 2026-12-15). Priming adds nothing to the chat.
                        primeSystemPrompt()
                        notice?.let { said -> _uiState.update { it.copy(error = said) } }
                    }.onFailure { e ->
                        if (fallBackFromLiteRt(e)) return@onFailure
                        val error = ChatError.EngineInitError("Failed to load ${model.displayName}: ${e.message}")
                        _uiState.update { it.copy(engineState = EngineState.Failed(error), error = error) }
                        logger.e(e) { "Model switch failed" }
                    }
            } catch (e: Exception) {
                logger.e(e) { "Model switch error" }
                _uiState.update {
                    it.copy(
                        engineState = EngineState.Failed(mapExceptionToError(e)),
                        error = mapExceptionToError(e),
                    )
                }
            }
        }
    }

    /**
     * Send text from an external share intent.
     *
     * Bypasses the input field — adds user message and generates response immediately.
     */
    fun sendSharedText(
        text: String,
        /** M1K3 Home's facts for this one turn (TurnFacts): context for the model, never saved. */
        turnFacts: String? = null,
        /**
         * True when the person typed these words themselves (M1K3 Home's field). False for text
         * another app shared: a forwarded line that starts "don't forget..." is not the person
         * telling M1K3 to keep something, so it is never kept as a memory (pre-push review of
         * memories, 2026-12-07).
         */
        ownWords: Boolean = false,
    ) {
        val trimmed = text.trim()
        if (trimmed.isBlank()) return

        viewModelScope.launch {
            // Shares and home asks queue: each waits for a loaded, idle brain, so two asks
            // during a cold load (or one mid-answer) are answered one after the other.
            // Review: Kev + claude-opus-5.5, 2026-12-06 — M1K3 Home's first ask on the emulator
            // failed with "Engine not initialized"; the pre-push review found two asks during a
            // load ran at once and a fallback overwrote a typed draft. Confidence 0.85.
            sharedTextTurns.withLock {
                val ready =
                    _uiState.first {
                        it.engineState is EngineState.Failed ||
                            (it.engineState is EngineState.Ready && !it.generationState.isGenerating)
                    }
                if (ready.engineState !is EngineState.Ready) {
                    // No brain: the text waits in the composer, unless something is typed there.
                    if (_uiState.value.inputText.isBlank()) updateInputText(trimmed)
                    return@launch
                }
                sendNow(trimmed, turnFacts, ownWords)
            }
        }
    }

    /** One share or home ask at a time ([sendSharedText]). */
    private val sharedTextTurns = kotlinx.coroutines.sync.Mutex()

    /**
     * One picture or sound as a turn: what was asked, then what M1K3 saw or heard. Waits for a
     * loaded, idle brain in the same queue as a share. The media is handed to the brain and
     * dropped: the chat shows and saves words only ([MediaPrompts.shown] and the answer). The
     * answer stays in the chat to read, but no later turn is given it (a turn carries the
     * person's recent asks, never M1K3's answers), so a follow-up does not know what was seen.
     * A brain that cannot see or hear is never handed the bytes.
     *
     * Kev + claude-fable-5.2, 2026-12-06 (Kev: "I think we do need Vision on device").
     * Confidence 0.75: tested against a fake; the real answer is a device check.
     */
    fun sendMedia(
        media: ByteArray,
        question: String = "",
        kind: app.m1k3.ai.domain.ai.MediaKind = app.m1k3.ai.domain.ai.MediaKind.IMAGE,
    ) {
        if (media.isEmpty()) return
        viewModelScope.launch {
            sharedTextTurns.withLock {
                val ready =
                    _uiState.first {
                        it.engineState is EngineState.Failed ||
                            (it.engineState is EngineState.Ready && !it.generationState.isGenerating)
                    }
                val eyes = (aiEngine as? app.m1k3.ai.assistant.ai.MediaCapable)?.takeIf { it.projectorReady() }
                if (ready.engineState !is EngineState.Ready || eyes == null) {
                    val why =
                        if (kind == app.m1k3.ai.domain.ai.MediaKind.IMAGE) {
                            "This brain can't look at pictures yet."
                        } else {
                            "This brain can't listen to sounds yet."
                        }
                    _uiState.update { it.copy(error = ChatError.Unknown(why)) }
                    return@launch
                }
                stopSpeaking()
                val shown =
                    app.m1k3.ai.domain.ai.MediaPrompts
                        .shown(kind, question)
                val now = Clock.System.now().toEpochMilliseconds()
                _uiState.update {
                    it.copy(
                        messages = it.messages + ChatMessage(text = shown, isUser = true, timestamp = now) + ChatMessage(text = "", isUser = false, timestamp = now),
                        generationState = GenerationState.Thinking,
                        error = null,
                    )
                }
                recordMessage(shown, "user", 0, conversationId = chatForNewTurn())

                var tokenCount = 0
                val heard = StringBuilder()
                val result =
                    try {
                        eyes.describeMedia(
                            media = media,
                            prompt =
                                app.m1k3.ai.domain.ai.MediaPrompts
                                    .ask(kind, question),
                        ) { piece ->
                            tokenCount++
                            heard.append(piece)
                            val soFar = cleanFormatTokens(heard.toString())
                            _uiState.update { state ->
                                val messages = state.messages.toMutableList()
                                if (messages.isNotEmpty()) messages[messages.lastIndex] = messages.last().copy(text = soFar)
                                state.copy(messages = messages, generationState = GenerationState.Streaming(partialText = soFar, tokenCount = tokenCount))
                            }
                        }
                    } catch (e: Exception) {
                        Result.failure(e)
                    }
                result
                    .onSuccess { said ->
                        val finalText = PersonaLeakGuard.guarded(cleanFormatTokens(said.text))
                        val duration = Clock.System.now().toEpochMilliseconds() - now
                        val stats =
                            GenerationStats(
                                tokenCount = tokenCount,
                                durationMs = duration,
                                tokensPerSecond = if (duration > 0) tokenCount * 1000f / duration else 0f,
                            )
                        _uiState.update { state ->
                            val messages = state.messages.toMutableList()
                            if (messages.isNotEmpty()) {
                                messages[messages.lastIndex] = messages.last().copy(text = finalText, inferenceStats = stats.formatFull())
                            }
                            state.copy(messages = messages, generationState = GenerationState.Complete(finalText = finalText, stats = stats))
                        }
                        recordMessage(content = finalText, role = "assistant", tokens = tokenCount, conversationId = turnConversationId)
                        logger.i { "Media turn (${said.kind}): $tokenCount tokens in ${duration}ms, ${media.size} bytes in" }
                        answerLanded()
                    }.onFailure { failure ->
                        if (failure is app.m1k3.ai.assistant.ai.LookStopped) {
                            // Stopped before a word: their own doing. The empty reply goes; no
                            // error sound, no banner.
                            _uiState.update { it.copy(messages = it.messages.dropLast(1), generationState = GenerationState.Idle) }
                        } else {
                            handleGenerationFailure(failure)
                        }
                    }
            }
        }
    }

    private suspend fun sendNow(
        trimmed: String,
        turnFacts: String?,
        ownWords: Boolean,
    ) {
        val userMessage = ChatMessage(text = trimmed, isUser = true, timestamp = Clock.System.now().toEpochMilliseconds())
        _uiState.update {
            it.copy(
                messages = it.messages + userMessage,
                generationState = GenerationState.Thinking,
                error = null,
            )
        }
        recordMessage(trimmed, "user", 0, conversationId = chatForNewTurn())
        generateResponse(trimmed, turnFacts, ownWords)
    }

    /**
     * Synthesize and play speech for a message.
     *
     * Uses the platform-injected TTS callback.
     */
    fun speakMessage(text: String) {
        val speak =
            onSpeakText ?: run {
                logger.w { "TTS not available" }
                return
            }
        // One reading at a time: a second one stops the first rather than talking over it.
        stopSpeaking()

        speechJob =
            viewModelScope.launch {
                val me = coroutineContext[Job]
                try {
                    _uiState.update { it.copy(isLoadingTts = true, isSpeaking = true) }
                    // The "Web sources" lines are for reading: a list of addresses is not said aloud.
                    val spoken =
                        app.m1k3.ai.domain.tools.web.WebGrounding
                            .withoutFooter(text)
                    speak(SpeechTextPolish.polish(spoken).ifBlank { spoken })
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e // a stop, not a failure
                } catch (e: Exception) {
                    logger.e(e) { "TTS playback failed" }
                } finally {
                    // Only this reading's own end clears the flag: a stopped one ending late must not
                    // clear it under the reading that replaced it. (Null: stopped, or finished before
                    // the job was stored.)
                    val current = speechJob
                    if (current == null || current === me) {
                        speechJob = null
                        _uiState.update { it.copy(isLoadingTts = false, isSpeaking = false) }
                    }
                }
            }
    }

    /** The reading in progress, if any: [stopSpeaking] cancels it. */
    private var speechJob: Job? = null

    /**
     * Stop reading an answer aloud, now. Kev: "we also need a way to stop the auto narration
     * as sometimes I don't want to hear it all". Nothing happens if nothing is being read.
     *
     * Signed (this function and the stops in [sendMessage] and [speakMessage]): Kev + claude-opus-5.5, 2026-12-05
     * Prior: Unknown (this file's earlier parts are unsigned here).
     * Confidence: 0.8: tested against a voice that reads until stopped; heard on the Pixel is owed.
     */
    fun stopSpeaking() {
        val job = speechJob ?: return
        speechJob = null
        if (!job.isActive) return
        job.cancel()
        _uiState.update { it.copy(isLoadingTts = false, isSpeaking = false) }
        val stop = onStopSpeech ?: return
        viewModelScope.launch {
            runCatching { stop() }.onFailure { logger.e(it) { "TTS stop failed" } }
        }
    }

    /**
     * Toggle auto voice reply on/off.
     *
     * Persists preference and updates UI state.
     */
    fun toggleAutoVoiceReply() {
        val newValue = !_uiState.value.autoVoiceReply
        preferences.setBoolean(PreferenceKeys.VOICE_AUTO_REPLY, newValue)
        _uiState.update { it.copy(autoVoiceReply = newValue) }
        logger.i { "Auto voice reply: $newValue" }
    }

    /**
     * Load auto voice reply preference from storage.
     */

    /**
     * True while the full-screen voice mode is running its turns through this
     * view model. Its own loop speaks each answer, so chat must not speak the
     * answer as well, and must not chime into the start of that voice.
     */
    @Volatile
    var voiceModeActive: Boolean = false

    /**
     * An answer has landed: the short sound, or the voice, never both. Settings
     * may have changed "Speak replies aloud" since this chat opened, so it is
     * read again here.
     */
    private fun answerLanded() {
        loadAutoVoiceReplyPreference()
        val voiceMode = voiceModeActive
        cue(EarconCues.answerLanded(willBeSpoken = voiceMode || _uiState.value.shouldAutoSpeak))
        if (!voiceMode) autoSpeakIfEnabled()
    }

    private fun loadAutoVoiceReplyPreference() {
        val enabled = preferences.getBoolean(PreferenceKeys.VOICE_AUTO_REPLY, false)
        _uiState.update { it.copy(autoVoiceReply = enabled) }
    }

    /**
     * Auto-speak the completed response if auto voice reply is enabled.
     *
     * Called after generation completes. Checks shouldAutoSpeak guard.
     */

    /** One of M1K3's short sounds, if there is one for this moment and a player to play it. */
    private fun cue(earcon: Earcon?) {
        if (earcon != null) playEarcon?.invoke(earcon)
    }

    private fun autoSpeakIfEnabled() {
        val state = _uiState.value
        if (!state.shouldAutoSpeak) return

        val finalText = (state.generationState as? GenerationState.Complete)?.finalText ?: return
        speakMessage(finalText)
    }

    /**
     * Chats are kept. Until 2026-12-07 "New chat" and every brain or engine switch DELETED every
     * message and every conversation of the project (Kev: "was trying to get to an older chat,
     * and it's not showing"), and each open of the app left an empty conversation behind. Now:
     * the app opens on the last chat that has anything in it; a new chat, or a new brain, leaves
     * the old one in the history; a conversation is created when its first message is recorded,
     * so an empty one is never left; and only the person (History) or an eval (its own project)
     * deletes anything.
     *
     * Signed: Kev + claude-fable-5.2, 2026-12-07, Confidence 0.8 (ChatScreenViewModelHistoryTest;
     * the screens are seen on the emulator). Prior: Unknown (the rest of this file is unsigned).
     */
    private fun resumeLastChat() {
        viewModelScope.launch {
            try {
                // Newest first; one with nothing said in it is not a chat (the old code left one per open).
                val last = conversationRepo.getChatsByProject(projectId).firstOrNull()
                currentConversationId = last?.id
                showMessagesOf(last?.id)
            } catch (e: Exception) {
                logger.e(e) { "Failed to open the last chat" }
            }
        }
    }

    /** Puts [conversationId]'s messages on screen; none for a chat nothing has been said in. */
    private fun showMessagesOf(conversationId: Long?) {
        val chatMessages =
            conversationId
                ?.let { database.messageQueries.getMessagesByConversation(it).executeAsList() }
                .orEmpty()
                .map { msg ->
                    ChatMessage(
                        text = msg.content,
                        isUser = msg.role == "user",
                        timestamp = msg.timestamp,
                        isError = false,
                        inferenceStats = msg.tokens?.let { "⚡ $it tokens" },
                        ragSources = msg.rag_sources,
                    )
                }
        _uiState.update { it.copy(messages = chatMessages, error = null, toolState = ToolState()) }
        carryOnFrom(chatMessages)
        confirmedToolIds.clear()
        logger.i { "Showing ${chatMessages.size} messages" }
    }

    /**
     * The chat on screen is carried on from: its last exchanges, a question and the answer right
     * under it, are known to the next turn. One answered from the person's notes is left out, as a
     * web answer is ([ChatWithToolsUseCase.resume] decides the rest).
     */
    private fun carryOnFrom(messages: List<ChatMessage>) {
        chatWithTools?.resume(
            messages
                .zipWithNext()
                .filter { (asked, answered) -> asked.isUser && !answered.isUser && !answered.isError && answered.ragSources.isNullOrBlank() }
                .map { (asked, answered) -> asked.text to answered.text },
        )
    }

    /** A new chat. The one it leaves is kept, and is in the history from its first message on. */
    /** Opens the page sheet on [artifact]; it stays open through a rotation, and goes with the chat it was opened in. */
    fun openArtifact(artifact: app.m1k3.ai.domain.chat.artifact.CodeArtifact) {
        _uiState.update { it.copy(openArtifact = artifact) }
    }

    fun closeArtifact() {
        _uiState.update { it.copy(openArtifact = null) }
    }

    fun startNewChat() {
        _uiState.update { it.copy(openArtifact = null) }
        viewModelScope.launch {
            currentConversationId = null
            showMessagesOf(null)
            primeSystemPrompt()
        }
    }

    /**
     * Opens an older chat from the history: it is shown, and what is said next goes into it.
     * False when it was not opened (an answer is still being written, or the chat is gone): the
     * caller stays where it is, so a tap on one chat never lands the person in another.
     */
    fun openConversation(conversationId: Long): Boolean {
        if (_uiState.value.generationState.isGenerating) return false
        val chat = conversationRepo.getConversationById(conversationId)?.takeIf { it.projectId == projectId } ?: return false
        currentConversationId = chat.id
        _uiState.update { it.copy(openArtifact = null) }
        showMessagesOf(chat.id)
        viewModelScope.launch { primeSystemPrompt() }
        return true
    }

    /**
     * The chat is on screen again (back from the history, by any way back): if the chat that
     * was open was deleted meanwhile, an empty new one takes its place.
     */
    fun ensureChatStillThere() {
        val open = currentConversationId ?: return
        if (conversationRepo.getConversationById(open) == null) {
            currentConversationId = null
            showMessagesOf(null)
        }
    }

    /**
     * Deletes every chat of THIS project. For an eval run, whose project is its own and whose
     * questions must not see each other; nothing in the app's own chat calls it.
     */
    fun forgetAllChats(): kotlinx.coroutines.Job =
        viewModelScope.launch {
            try {
                logger.i { "Forgetting every chat of project: $projectId" }
                database.messageQueries.deleteMessagesForProject(projectId)
                conversationRepo.getConversationsByProject(projectId).forEach { conversationRepo.deleteConversation(it.id) }
                currentConversationId = null
                showMessagesOf(null)
                primeSystemPrompt()
            } catch (e: Exception) {
                logger.e(e) { "Failed to forget the project's chats" }
                _uiState.update { it.copy(error = ChatError.Unknown("Failed to clear: ${e.message}")) }
            }
        }

    /**
     * Confirm a pending tool execution.
     *
     * @param confirmationId The ID of the confirmation to approve
     */
    fun confirmTool(confirmationId: String) {
        val confirmation =
            _uiState.value.toolState.pendingConfirmations
                .find { it.id == confirmationId }
        if (confirmation == null) {
            logger.w { "Confirmation not found: $confirmationId" }
            return
        }

        logger.i { "User confirmed tool: ${confirmation.toolId}" }
        confirmedToolIds.add(confirmation.toolId)

        // Remove from pending and re-execute
        _uiState.update { state ->
            state.copy(
                toolState =
                    state.toolState.copy(
                        pendingConfirmations = state.toolState.pendingConfirmations.filter { it.id != confirmationId },
                    ),
            )
        }

        // Re-send the last user message to trigger tool execution
        val lastUserMessage = _uiState.value.messages.lastOrNull { it.isUser }
        if (lastUserMessage != null) {
            viewModelScope.launch {
                generateResponseWithTools(lastUserMessage.text)
            }
        }
    }

    /**
     * Deny a pending tool execution.
     *
     * @param confirmationId The ID of the confirmation to deny
     */
    fun denyTool(confirmationId: String) {
        val confirmation =
            _uiState.value.toolState.pendingConfirmations
                .find { it.id == confirmationId }
        if (confirmation == null) {
            logger.w { "Confirmation not found: $confirmationId" }
            return
        }

        logger.i { "User denied tool: ${confirmation.toolId}" }

        // Remove from pending
        _uiState.update { state ->
            state.copy(
                toolState =
                    state.toolState.copy(
                        pendingConfirmations = state.toolState.pendingConfirmations.filter { it.id != confirmationId },
                    ),
                generationState = GenerationState.Idle,
            )
        }
    }

    // ===== Internal Methods =====

    /**
     * Build and install the system prompt M1K3 uses for every real turn in
     * this conversation. No LLM call, no message added to the transcript.
     *
     * This used to be `generateWelcomeMessage()`: building the prompt was a
     * side effect of also having the model generate a spoken self-intro
     * ("Good morning, M1K3. I'm here...") — the model greeting itself, on
     * an "empty" chat that was never actually empty. iOS has no welcome
     * generation; the hero face + starter chips ARE the empty state
     * (doctrine: chat shows messages, nothing else).
     */
    private suspend fun primeSystemPrompt() {
        // Guard: don't attempt if engine isn't ready (race during model switch)
        if (_uiState.value.engineState != EngineState.Ready) {
            logger.w { "Skipping system-prompt priming — engine not ready (${_uiState.value.engineState})" }
            return
        }

        // Fetch the user's name so replies can be personalised.
        val userName =
            try {
                userNameProvider?.invoke()
            } catch (_: Exception) {
                null
            }
        if (userName != null) {
            _uiState.update { it.copy(userName = userName) }
        }

        val deviceTier = deviceInfo.getDeviceTier()
        // Context window scales with device tier
        val maxContextTokens =
            when (deviceTier) {
                app.m1k3.ai.domain.platform.DeviceTier.FLAGSHIP -> 8192
                app.m1k3.ai.domain.platform.DeviceTier.HIGH_END -> 6144
                app.m1k3.ai.domain.platform.DeviceTier.MID_RANGE -> 4096
                else -> 2048
            }

        try {
            val dayOfWeek = dateTimeProvider?.getDayOfWeekName()
            val currentDate = dateTimeProvider?.getFormattedDate()
            val promptInput =
                SystemPromptInput(
                    tier = SystemPromptTier.COMPACT,
                    userName = userName,
                    dayOfWeek = dayOfWeek,
                    currentDate = currentDate,
                    deviceTierName = deviceTier.name.lowercase().replaceFirstChar { it.uppercase() },
                    contextWindowTokens = maxContextTokens,
                    // No brain's persona teaches the artifact tag now: a page is asked for in a chat of its own
                    // (MakingAsk), and the "charts, timers, calculators" Big was told to write need a script no sealed page runs.
                    teachesArtifacts = app.m1k3.ai.domain.chat.MakingAsk.taughtInThePersona(_uiState.value.currentModel),
                    teachesThinking = ThinkingPolicy.enabled(_uiState.value.currentModel),
                    availableTools =
                        if (chatWithTools != null) {
                            toolRegistry?.getAllTools()?.map { it.id } ?: emptyList()
                        } else {
                            emptyList()
                        },
                )
            compactSystemPrompt = systemPromptBuilder.build(promptInput)
            chatWithTools?.systemPrompt = compactSystemPrompt ?: ""
            // A web answer is read and spoken, never a page: its turn is not taught artifacts
            // (Kev's Pixel, 2026-12-05: Big answered a search as HTML). Kev + claude-opus-5.5.
            chatWithTools?.webSystemPrompt =
                if (promptInput.teachesArtifacts) systemPromptBuilder.build(promptInput.copy(teachesArtifacts = false)) else ""
            chatWithTools?.thinkingEnabled = ThinkingPolicy.enabled(_uiState.value.currentModel)
            logger.i { "System prompt primed (${compactSystemPrompt?.length ?: 0} chars)" }
        } catch (e: Exception) {
            logger.e(e) { "Failed to prime system prompt" }
        }
    }

    /**
     * The person telling M1K3 to remember something: it is kept, in their words, and M1K3 says
     * exactly what was kept. No brain is asked: the words are the same on every tier, the brain
     * may be asleep, and a small brain asked to confirm is as likely to say it cannot remember
     * things. True when the turn was answered here. A book that cannot be written to answers
     * nothing: the turn goes to the brain, and nothing is claimed kept.
     *
     * Signed (this function, its call in [generateResponse] and the `memoryBook` parameter):
     * Kev + claude-fable-5.2, 2026-12-07. Prior: Unknown (this file's earlier parts are unsigned
     * here). Kev: "no memories either..", then "Let's do all 3 pal".
     * Confidence 0.8 (ChatScreenViewModelMemoryTest).
     */
    private suspend fun keptOnSaySo(said: String): Boolean {
        val book = memoryBook ?: return false
        val fact =
            app.m1k3.ai.domain.memory.SaidToRemember
                .fact(said) ?: return false
        // Let what is watching the chat see the turn begin before it ends. Answered in the step
        // it was sent in, the turn was never seen to start: the eval's waiter timed out on it.
        kotlinx.coroutines.yield()
        val kept =
            try {
                book.keep(fact)
            } catch (e: Exception) {
                // The type only: the log can be shared, and the fact is the person's.
                logger.w { "A memory could not be kept: ${e::class.simpleName}" }
                null
            } ?: return false
        val reply =
            app.m1k3.ai.domain.memory.SaidToRemember.reply(
                fact = kept.memory.text,
                alreadyKept = kept.alreadyKept,
                // Said plainly when the brain in use keeps a memory but will not answer with it.
                unusedBy =
                    app.m1k3.ai.domain.memory.MemoryRide
                        .unusedBy(BrainConfig.tierFor(_uiState.value.currentModel)),
            )
        _uiState.update { state ->
            state.copy(
                messages = state.messages + ChatMessage(text = reply, isUser = false, timestamp = Clock.System.now().toEpochMilliseconds()),
                generationState =
                    GenerationState.Complete(
                        finalText = reply,
                        stats =
                            app.m1k3.ai.domain.chat
                                .GenerationStats(tokenCount = 0, durationMs = 0, tokensPerSecond = 0f),
                    ),
            )
        }
        recordMessage(content = reply, role = "assistant", tokens = 0, conversationId = turnConversationId)
        logger.i { "A memory was kept on the person's say-so (already there: ${kept.alreadyKept})" }
        answerLanded()
        return true
    }

    private suspend fun generateResponse(
        prompt: String,
        turnFacts: String? = null,
        /** Whether [prompt] is the person's own words (typed or spoken), not text another app shared. */
        ownWords: Boolean = true,
    ) {
        if (ownWords && keptOnSaySo(prompt)) return
        // No turn runs unprimed, however the chat was reached (a share that woke on "ready"
        // before the load's own priming finished; a resumed chat).
        if (compactSystemPrompt == null) primeSystemPrompt()
        // Use ChatWithToolsUseCase if available for agentic capabilities
        // Facts go only with the tools path, the app's normal one; with tools switched
        // off the turn is answered without them (M1K3 Home, 2026-12-06).
        if (chatWithTools != null) {
            generateResponseWithTools(prompt, turnFacts, ownWords = ownWords)
            return
        }

        // Legacy path: direct AI generation without tool support
        val placeholderMessage =
            ChatMessage(
                text = "",
                isUser = false,
                timestamp = Clock.System.now().toEpochMilliseconds(),
            )

        _uiState.update {
            it.copy(messages = it.messages + placeholderMessage)
        }

        try {
            // Use ContextRetrievalUseCase for context building
            val context = contextRetrieval.retrieveContext(prompt)

            // Update context window state for UI display
            updateContextWindowState(context)

            // Use GenerationConfigBuilder for device-adaptive config
            val config = configBuilder.buildFromIntent(context.intentCategory)

            // Build device context for context-aware prompts
            val deviceTier = deviceInfo.getDeviceTier()
            val deviceContext =
                dateTimeProvider?.let { dtProvider ->
                    DeviceContext.from(
                        dateTimeProvider = dtProvider,
                        deviceInfoProvider = deviceInfo,
                        deviceTier = deviceTier,
                    )
                }

            val thinkParser = StreamingThinkTagParser()
            var tokenCount = 0
            val startTime = Clock.System.now().toEpochMilliseconds()

            // Build full prompt with context using UnifiedPromptBuilder
            val fullPrompt =
                promptBuilder.build(
                    userPrompt = prompt,
                    context = context,
                    tools = emptyList(), // Legacy path has no tools
                    systemPrompt = compactSystemPrompt ?: "",
                    deviceContext = deviceContext,
                )

            val result =
                aiEngine.generateStreaming(
                    prompt = fullPrompt,
                    config = config,
                    onToken = { token ->
                        if (token.isNotEmpty()) {
                            thinkParser.feed(token)
                            tokenCount++
                            // #150: guard the growing visible answer here too — this
                            // legacy path builds its own thinkParser rather than going
                            // through ChatWithToolsUseCase, so it needs the same fix.
                            val guardedText = PersonaLeakGuard.guarded(thinkParser.visibleText)

                            _uiState.update { state ->
                                val updatedMessages = state.messages.toMutableList()
                                if (updatedMessages.isNotEmpty()) {
                                    updatedMessages[updatedMessages.lastIndex] =
                                        updatedMessages.last().copy(
                                            text = guardedText,
                                            thinkingContent = thinkParser.thinkingContent,
                                        )
                                }
                                state.copy(
                                    messages = updatedMessages,
                                    generationState =
                                        GenerationState.Streaming(
                                            partialText = guardedText,
                                            tokenCount = tokenCount,
                                            thinkingPartial = thinkParser.thinkingContent,
                                            isThinking = thinkParser.isThinking,
                                        ),
                                )
                            }
                        }
                    },
                )

            result
                .onSuccess {
                    handleGenerationSuccess(thinkParser, tokenCount, startTime, context, ownWords)
                }.onFailure { e ->
                    handleGenerationFailure(e)
                }
        } catch (e: Exception) {
            handleGenerationFailure(e)
        }
    }

    /**
     * Generate response using ChatWithToolsUseCase for agentic capabilities.
     * Handles tool execution, confirmations, and result display.
     */
    private suspend fun generateResponseWithTools(
        prompt: String,
        turnFacts: String? = null,
        /** A tap on "Read <site>" ([readSource]); [prompt] is then the chat's line for it. */
        read: app.m1k3.ai.domain.tools.web.PageAsk? = null,
        /** False for text another app shared in: no tool runs from it and its links are not tapped (the use case's rule). */
        ownWords: Boolean = true,
    ) {
        // No turn runs unprimed, by any way in (a read, a confirmed tool, a rebuilt use case).
        if (chatWithTools?.systemPrompt.isNullOrBlank()) primeSystemPrompt()
        val useCase =
            chatWithTools ?: run {
                logger.w { "ChatWithToolsUseCase not available, falling back to legacy path" }
                return
            }

        // Build device context for context-aware prompts
        val deviceTier = deviceInfo.getDeviceTier()
        val deviceContext =
            dateTimeProvider?.let { dtProvider ->
                DeviceContext.from(
                    dateTimeProvider = dtProvider,
                    deviceInfoProvider = deviceInfo,
                    deviceTier = deviceTier,
                )
            }

        val placeholderMessage =
            ChatMessage(
                text = "",
                isUser = false,
                timestamp = Clock.System.now().toEpochMilliseconds(),
            )

        _uiState.update {
            it.copy(
                messages = it.messages + placeholderMessage,
                // A new turn starts with no tools run: the last turn's results stayed on, so every
                // answer after one web search read as a web answer, and was never offered the
                // search chip again in that chat (found 2026-12-15, Kev + claude-opus-5.5).
                toolState = it.toolState.copy(isExecuting = false, executedTools = emptyList()),
            )
        }

        try {
            useCase.execute(prompt, confirmedToolIds, deviceContext, turnFacts, read, ownWords = ownWords).collect { event ->
                when (event) {
                    is ChatEvent.Started -> {
                        _uiState.update { it.copy(generationState = GenerationState.Thinking) }
                    }

                    is ChatEvent.RetrievingContext -> {
                        // Keep thinking state while retrieving context
                    }

                    is ChatEvent.ContextRetrieved -> {
                        updateContextWindowState(event.context)
                    }

                    is ChatEvent.Generating -> {
                        // Keep thinking state while generating
                    }

                    is ChatEvent.Streaming -> {
                        _uiState.update { state ->
                            val updatedMessages = state.messages.toMutableList()
                            if (updatedMessages.isNotEmpty()) {
                                updatedMessages[updatedMessages.lastIndex] =
                                    updatedMessages.last().copy(
                                        text = event.partialText,
                                        // Show live thinking content during streaming
                                        thinkingContent = event.thinkingPartial,
                                    )
                            }
                            state.copy(
                                messages = updatedMessages,
                                generationState =
                                    GenerationState.Streaming(
                                        partialText = event.partialText,
                                        tokenCount = event.tokenCount,
                                        thinkingPartial = event.thinkingPartial,
                                        isThinking = event.isThinking,
                                    ),
                            )
                        }
                    }

                    is ChatEvent.ToolsStarted -> {
                        cue(Earcon.TOOL_CALL)
                        _uiState.update {
                            it.copy(toolState = it.toolState.copy(isExecuting = true, runningToolId = event.toolIds.firstOrNull()))
                        }
                    }

                    is ChatEvent.ToolsExecuted -> {
                        handleToolsExecuted(event)
                        persistToolExecutions(event.results, prompt)
                    }

                    is ChatEvent.Complete -> {
                        handleToolsComplete(event)
                    }

                    is ChatEvent.Failed -> {
                        cue(Earcon.ERROR)
                        val chatError = event.error
                        _uiState.update { state ->
                            val updatedMessages = state.messages.dropLast(1)
                            state.copy(
                                messages = updatedMessages,
                                generationState = GenerationState.Failed(chatError),
                                error = chatError,
                                toolState = state.toolState.copy(isExecuting = false),
                            )
                        }
                    }
                }
            }
        } catch (e: Exception) {
            handleGenerationFailure(e)
        }
    }

    private fun handleToolsExecuted(event: ChatEvent.ToolsExecuted) {
        val executedResults =
            event.results.map { result ->
                when (result) {
                    is ToolResult.Success -> {
                        ToolExecutionResult(
                            toolId = result.toolId,
                            displayResult = result.output,
                            isSuccess = true,
                        )
                    }

                    is ToolResult.Failure -> {
                        ToolExecutionResult(
                            toolId = result.toolId,
                            displayResult = result.error.displayMessage,
                            isSuccess = false,
                            errorMessage = result.error.displayMessage,
                        )
                    }

                    is ToolResult.RequiresConfirmation -> {
                        ToolExecutionResult(
                            toolId = result.toolId,
                            displayResult = "Awaiting confirmation",
                            isSuccess = false,
                        )
                    }
                }
            }

        val pendingConfirmations =
            event.results
                .filterIsInstance<ToolResult.RequiresConfirmation>()
                .map { result ->
                    ToolConfirmation(
                        id = "confirm_${result.toolId}_${Clock.System.now().toEpochMilliseconds()}",
                        toolId = result.toolId,
                        toolName = result.toolId.replace("_", " ").replaceFirstChar { it.uppercase() },
                        description = result.confirmationPrompt,
                        arguments = result.pendingCall.arguments,
                    )
                }

        _uiState.update { state ->
            state.copy(
                toolState =
                    ToolState(
                        pendingConfirmations = pendingConfirmations,
                        executedTools = executedResults,
                        isExecuting = false,
                    ),
            )
        }

        logger.i { "Tools executed: ${executedResults.size}, pending confirmations: ${pendingConfirmations.size}" }
    }

    @OptIn(kotlin.uuid.ExperimentalUuidApi::class)
    private fun persistToolExecutions(
        results: List<app.m1k3.ai.domain.tools.ToolResult>,
        userQuery: String,
    ) {
        val ds = toolExecutionDataSource ?: return
        val now = Clock.System.now().toEpochMilliseconds()
        viewModelScope.launch(Dispatchers.IO) {
            results.forEach { result ->
                try {
                    val id =
                        kotlin.uuid.Uuid
                            .random()
                            .toString()
                    when (result) {
                        is app.m1k3.ai.domain.tools.ToolResult.Success -> {
                            ds.record(
                                id = id,
                                toolId = result.toolId,
                                query = userQuery,
                                result = result.output,
                                success = true,
                                errorMessage = null,
                                executionTimeMs = result.executionTimeMs,
                                timestamp = now,
                                messageId = null,
                                projectId = projectId,
                            )
                        }

                        is app.m1k3.ai.domain.tools.ToolResult.Failure -> {
                            ds.record(
                                id = id,
                                toolId = result.toolId,
                                query = userQuery,
                                result = null,
                                success = false,
                                errorMessage = result.error.displayMessage,
                                executionTimeMs = result.executionTimeMs,
                                timestamp = now,
                                messageId = null,
                                projectId = projectId,
                            )
                        }

                        is app.m1k3.ai.domain.tools.ToolResult.RequiresConfirmation -> { /* skip */ }
                    }
                } catch (e: Exception) {
                    logger.w { "Failed to persist tool execution: ${e.message}" }
                }
            }
        }
    }

    private fun handleToolsComplete(event: ChatEvent.Complete) {
        val response = event.response
        val stats = response.stats

        // Build display text including tool results
        val displayText = response.getDisplayText()

        _uiState.update { state ->
            val updatedMessages = state.messages.toMutableList()
            if (updatedMessages.isNotEmpty()) {
                updatedMessages[updatedMessages.lastIndex] =
                    updatedMessages.last().copy(
                        text = displayText,
                        inferenceStats = stats.formatFull(),
                        ragSources = stats.ragSources,
                        toolResults = state.toolState.executedTools,
                        plainTurn = response.plainTurn,
                    )
            }
            state.copy(
                messages = updatedMessages,
                generationState =
                    GenerationState.Complete(
                        finalText = displayText,
                        stats = stats,
                    ),
                ragInfo = stats.ragInfo,
                toolState = state.toolState.copy(isExecuting = false),
            )
        }

        recordMessage(
            content = displayText,
            role = "assistant",
            tokens = stats.tokenCount,
            ragSources = stats.ragSources,
            ragConfidence = stats.ragConfidence,
            conversationId = turnConversationId,
        )

        // A page the person asked for opens by itself when it is whole (ChatResponse.madePage), and only over the
        // chat it was asked in: a person who moved to another chat while it was written finds it there, unopened.
        if (response.madePage && app.m1k3.ai.domain.chat.artifact.ArtifactOpenPolicy.opensOver(askedIn = turnConversationId, showing = currentConversationId)) {
            app.m1k3.ai.domain.chat.artifact.ArtifactOpenPolicy.autoOpen(displayText)?.let(::openArtifact)
        }

        // A held web search waits in the composer for the person to read and send (#945's review),
        // unless they have typed something meanwhile: that is never overwritten (security read).
        response.composerDraft?.takeIf { _uiState.value.inputText.isBlank() }?.let(::updateInputText)

        logger.i { "Response with tools: ${stats.tokenCount} tokens in ${stats.durationMs}ms" }

        answerLanded()
    }

    private fun handleGenerationSuccess(
        thinkParser: StreamingThinkTagParser,
        tokenCount: Int,
        startTime: Long,
        context: EnrichedContext,
        /** False for text another app shared in: a link written under it is not tapped. */
        ownWords: Boolean,
    ) {
        val duration = Clock.System.now().toEpochMilliseconds() - startTime
        val stats =
            GenerationStats(
                tokenCount = tokenCount,
                durationMs = duration,
                tokensPerSecond = if (duration > 0) tokenCount * 1000f / duration else 0f,
                ragInfo = context.ragInfo,
                ragSources = context.ragSources,
                ragConfidence = context.ragConfidence,
            )

        // Finalize parser — handles unclosed <think> tags
        thinkParser.finalize()

        // Legacy (tools-off) path — cover it with the same persona-leak guard
        // the tool path applies in ChatWithToolsUseCase.cleanAnswer, so a user
        // who turns tools off in Settings isn't left with an unguarded answer.
        // And the same cut of a "Web sources" list the model typed: the chat makes that
        // footer tappable, and with tools off there is no search for it to have come from.
        val finalText =
            app.m1k3.ai.domain.tools.web.WebGrounding
                .withoutTypedSources(
                    PersonaLeakGuard.guarded(
                        // An artifact tag around plain words comes off, as on the tools path (2026-12-07).
                        app.m1k3.ai.domain.chat.artifact.ArtifactParser
                            .unwrapWords(cleanFormatTokens(thinkParser.visibleText)),
                    ),
                )

        _uiState.update { state ->
            val updatedMessages = state.messages.toMutableList()
            if (updatedMessages.isNotEmpty()) {
                // A page in the answer is not attached here: it is found from the text when the answer is drawn
                // (CodeBlockDetector), so this path and the tools path, and a chat reloaded from History, show it alike.
                updatedMessages[updatedMessages.lastIndex] =
                    updatedMessages.last().copy(
                        text = finalText,
                        inferenceStats = stats.formatFull(),
                        ragSources = context.ragSources,
                        // No tool and no web on this path: plain when no notes or memories rode the context.
                        plainTurn =
                            app.m1k3.ai.domain.chat.LinkOpenPolicy.plainTurn(
                                route = app.m1k3.ai.domain.chat.LinkOpenPolicy.PLAIN_ROUTE,
                                ranTools = false,
                                notes = context.hasRagContext,
                                memories = context.hasMemoryContext || context.memoryTurn != null,
                                homeFacts = context.hasTurnFacts,
                                media = false,
                                shared = !ownWords,
                            ),
                        thinkingContent = thinkParser.thinkingContent,
                        thinkingDurationMs = if (thinkParser.thinkingContent != null) thinkParser.thinkingDurationMs else null,
                    )
            }
            state.copy(
                messages = updatedMessages,
                generationState =
                    GenerationState.Complete(
                        finalText = finalText,
                        stats = stats,
                    ),
                ragInfo = context.ragInfo,
            )
        }

        recordMessage(
            content = finalText,
            role = "assistant",
            tokens = tokenCount,
            ragSources = context.ragSources,
            ragConfidence = context.ragConfidence,
            conversationId = turnConversationId,
        )

        logger.i { "Response generated: $tokenCount tokens in ${duration}ms (${stats.formatSpeed()})" }

        answerLanded()
    }

    private fun handleGenerationFailure(e: Throwable) {
        logger.e(e as? Exception ?: RuntimeException(e)) { "Generation failed" }
        cue(Earcon.ERROR)
        val chatError = mapExceptionToError(e as? Exception ?: RuntimeException(e))
        _uiState.update { state ->
            val updatedMessages = state.messages.dropLast(1)
            state.copy(
                messages = updatedMessages,
                generationState = GenerationState.Failed(chatError),
                error = chatError,
            )
        }
    }

    /** The chat the turn in flight belongs to: fixed when its question is recorded ([chatForNewTurn]). */
    private var turnConversationId: Long? = null

    /**
     * The chat a new turn goes into, decided HERE, as the turn starts, and not when its two
     * halves are written: the chat on screen can change while M1K3 answers (the history can
     * delete it; a new brain starts a new one), and a reply written to "the current chat" then
     * landed in another chat, or made a hidden one of its own. A chat exists from its first
     * message, never before; one deleted behind the chat's back is replaced, not written under.
     */
    private fun chatForNewTurn(): Long {
        val open = currentConversationId?.takeIf { conversationRepo.getConversationById(it) != null }
        val chat = open ?: conversationRepo.createConversation(projectId = projectId, title = UNTITLED_CONVERSATION_TITLE)
        currentConversationId = chat
        turnConversationId = chat
        return chat
    }

    private fun recordMessage(
        content: String,
        role: String,
        tokens: Int,
        ragSources: String? = null,
        ragConfidence: Double? = null,
        /** The turn's chat. A reply whose chat is gone (deleted while it was written) is not kept. */
        conversationId: Long?,
    ) {
        viewModelScope.launch {
            try {
                val now = Clock.System.now().toEpochMilliseconds()
                val messageId = "msg_${now}_${(0..9999).random()}"
                if (conversationId == null || conversationRepo.getConversationById(conversationId) == null) {
                    logger.i { "A $role message was not kept: its chat is gone" }
                    return@launch
                }

                database.messageQueries.insertMessage(
                    id = messageId,
                    project_id = projectId,
                    conversation_id = conversationId,
                    role = role,
                    content = content,
                    tokens = tokens.toLong(),
                    timestamp = now,
                    image_uri = null,
                    sentiment_valence = null,
                    sentiment_arousal = null,
                    sentiment_dominance = null,
                    sentiment_emotion = null,
                    sentiment_intensity = null,
                    rag_sources = ragSources,
                    rag_confidence = ragConfidence,
                )

                if (role == "user") {
                    conversationId.let { convId ->
                        val conv = conversationRepo.getConversationById(convId)
                        if (conv?.title == UNTITLED_CONVERSATION_TITLE) {
                            val title = content.take(50) + if (content.length > 50) "..." else ""
                            conversationRepo.updateConversationTitle(convId, title)
                        }
                        conversationRepo.incrementMessageCount(convId, tokens.toLong())
                    }
                }
            } catch (e: Exception) {
                logger.w(e) { "Failed to record message" }
            }
        }
    }

    private fun updateContextWindowState(context: EnrichedContext) {
        val historyLines = context.conversationHistory?.lines()?.size ?: 0
        val historyMessageCount = (historyLines + 1) / 2 // Approximate: 2 lines per message pair

        // Estimate tokens: ~4 chars per token for English text
        val estimatedTokens = (context.context.length * 0.25f).toInt()

        // Get device tier info
        val ramGb = deviceInfo.getDeviceRamGB()
        val deviceTier =
            when {
                ramGb >= 12 -> "Flagship"
                ramGb >= 8 -> "High-End"
                ramGb >= 6 -> "Mid-Range"
                else -> "Budget"
            }

        // Max context based on device tier (rough approximation)
        val maxContext =
            when {
                ramGb >= 12 -> 8192
                ramGb >= 8 -> 6144
                ramGb >= 6 -> 4096
                else -> 2048
            }

        _uiState.update { state ->
            state.copy(
                contextWindow =
                    ContextWindowState(
                        historyMessageCount = historyMessageCount,
                        historyTokens = estimatedTokens,
                        maxContextTokens = maxContext,
                        deviceTier = deviceTier,
                    ),
            )
        }
    }

    private fun mapExceptionToError(e: Exception): ChatError {
        val message = e.message ?: "Unknown error"
        return when {
            message.contains("OutOfMemory", ignoreCase = true) -> ChatError.OutOfMemory(message)
            message.contains("timeout", ignoreCase = true) -> ChatError.Timeout(message)
            message.contains("model", ignoreCase = true) -> ChatError.ModelError(message)
            else -> ChatError.Unknown(message)
        }
    }

    companion object {
        /** Strip format tokens from accumulated text (handles split-token reassembly). */
        private val FORMAT_TOKEN_REGEX =
            Regex(
                "</?\\s*(?:start|end)[_\\s]*(?:of)[_\\s]*(?:turn)\\s*>|" +
                    // Gemma 4's own turn markers (not Gemma 3's), with an opening one's role.
                    "<\\|turn>(?:model|user|system)?\\n?|<turn\\|>|" +
                    "</?\\s*tool_?call\\s*>|" +
                    "<\\|im_(?:start|end)\\|?>|<\\|endoftext\\|?>|" +
                    "<eos>|<bos>|" +
                    "(?:start|end)[_\\s]+of[_\\s]+turn",
                RegexOption.IGNORE_CASE,
            )

        fun cleanFormatTokens(text: String): String = FORMAT_TOKEN_REGEX.replace(text, "").trim()
    }
}

/**
 * Collect ChatScreenViewModel state as Compose State.
 */
@Composable
fun ChatScreenViewModel.collectAsState(): State<ChatUiState> = uiState.collectAsState()
