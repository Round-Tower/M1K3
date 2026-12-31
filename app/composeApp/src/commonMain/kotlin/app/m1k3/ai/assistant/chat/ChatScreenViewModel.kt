package app.m1k3.ai.assistant.chat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.m1k3.ai.assistant.ai.BaseLlmEngine
import app.m1k3.ai.assistant.ai.BrainIdleClock
import app.m1k3.ai.assistant.ai.LookStopped
import app.m1k3.ai.assistant.ai.MediaCapable
import app.m1k3.ai.assistant.chat.usecase.ChatWithToolsUseCase
import app.m1k3.ai.assistant.chat.usecase.ContextRetrievalUseCase
import app.m1k3.ai.assistant.database.MaDatabase
import app.m1k3.ai.assistant.eval.EvalAudition
import app.m1k3.ai.assistant.history.ConversationRepository
import app.m1k3.ai.assistant.memory.MemoryManager
import app.m1k3.ai.assistant.platform.DeviceInfoProviderInterface
import app.m1k3.ai.assistant.platform.PreferencesStoreInterface
import app.m1k3.ai.assistant.platform.getDeviceTier
import app.m1k3.ai.assistant.utils.Logger
import app.m1k3.ai.domain.ai.BigEngineChoice
import app.m1k3.ai.domain.ai.BrainConfig
import app.m1k3.ai.domain.ai.BrainConfigStore
import app.m1k3.ai.domain.ai.LlmModel
import app.m1k3.ai.domain.ai.MediaKind
import app.m1k3.ai.domain.ai.MediaPrompts
import app.m1k3.ai.domain.ai.PrefsBrainConfigStore
import app.m1k3.ai.domain.ai.ThinkingPolicy
import app.m1k3.ai.domain.care.CrisisReply
import app.m1k3.ai.domain.care.phoneRegion
import app.m1k3.ai.domain.chat.ChatHistory
import app.m1k3.ai.domain.chat.AnswerStyle
import app.m1k3.ai.domain.chat.ChatError
import app.m1k3.ai.domain.chat.LongWork
import app.m1k3.ai.domain.chat.EnrichedContext
import app.m1k3.ai.domain.chat.TimeAway
import app.m1k3.ai.domain.chat.GenerationStats
import app.m1k3.ai.domain.chat.Greeter
import app.m1k3.ai.domain.chat.PersonaLeakGuard
import app.m1k3.ai.domain.chat.artifact.ArtifactOpenPolicy
import app.m1k3.ai.domain.chat.artifact.CodeArtifact
import app.m1k3.ai.domain.chat.events.ChatEvent
import app.m1k3.ai.domain.chat.services.ContextAssembler
import app.m1k3.ai.domain.chat.services.DefaultChatFormatter
import app.m1k3.ai.domain.chat.services.DeviceContextFormatter
import app.m1k3.ai.domain.chat.services.UnifiedPromptBuilder
import app.m1k3.ai.domain.download.DownloadConsent
import app.m1k3.ai.domain.history.UNTITLED_CONVERSATION_TITLE
import app.m1k3.ai.domain.memory.MemoryBook
import app.m1k3.ai.domain.memory.MemoryRide
import app.m1k3.ai.domain.memory.SaidToRemember
import app.m1k3.ai.domain.passages.services.NoteLines
import app.m1k3.ai.domain.passages.usecases.RetrievePassagesUseCase
import app.m1k3.ai.domain.platform.DateTimeProviderInterface
import app.m1k3.ai.domain.platform.DeviceContext
import app.m1k3.ai.domain.platform.DeviceTier
import app.m1k3.ai.domain.platform.PreferenceKeys
import app.m1k3.ai.domain.sound.Earcon
import app.m1k3.ai.domain.sound.EarconCues
import app.m1k3.ai.domain.system.MaSystemPromptBuilder
import app.m1k3.ai.domain.system.SystemPromptInput
import app.m1k3.ai.domain.system.SystemPromptTier
import app.m1k3.ai.domain.tools.ToolResult
import app.m1k3.ai.domain.tools.services.ToolRegistry
import app.m1k3.ai.domain.tools.web.AskedBefore
import app.m1k3.ai.domain.tools.web.PageAsk
import app.m1k3.ai.domain.tools.web.PageFetcher
import app.m1k3.ai.domain.read.DocumentAsk
import app.m1k3.ai.domain.recorder.Moment
import app.m1k3.ai.domain.read.ReadSource
import app.m1k3.ai.domain.tools.web.WebGrounding
import app.m1k3.ai.domain.usecases.chat.LlmOutputProcessor
import app.m1k3.ai.domain.voice.SpokenAnswer
import kotlin.coroutines.cancellation.CancellationException
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import app.m1k3.ai.domain.chat.FollowUp
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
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
 *
 * Review: Kev + claude-sonnet-5-6, 2026-12-31: the fixed crisis reply comes before every turn, and the chat after it
 * is quiet (#1045; the section "The crisis reply"). Prior: Unknown (the class note is unsigned). Confidence 0.75.
 * Review: Kev + claude-sonnet-5-6, 2026-12-31 (after an independent review): the reply waits for nothing, stops a
 * running answer, and survives a brain switch, a return after time away and failing storage. Confidence 0.8, tested
 * against fakes; not run on a phone.
 * Review: Kev + claude-opus-5-6, 2026-12-31 (the PR's review): every event of a turn is checked against its being stopped.
 * Review: Kev + claude-opus-5-6, 2026-12-31 — an answer that read a recording is given its moment ([offerMoment]). Prior: Unknown (this
 * note is unsigned). Confidence 0.8, tested.
 */
class ChatScreenViewModel(
    private var aiEngine: BaseLlmEngine,
    private val conversationRepo: ConversationRepository,
    private val database: MaDatabase,
    private val deviceInfo: DeviceInfoProviderInterface,
    private val preferences: PreferencesStoreInterface,
    private val projectId: String = "",
    private val memoryManager: MemoryManager? = null,
    private val passageRetriever: RetrievePassagesUseCase? = null,
    /** Reads a tapped web source ("Read <site>"); null where there is no reader, and no chip then. */
    private val pageFetcher: PageFetcher? = null,
    // The phone's tools and the reader of a brain's tool calls: every turn runs the turn pipeline with them.
    private val toolRegistry: ToolRegistry,
    private val processLlmOutput: LlmOutputProcessor,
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
    private val fetchConsent: DownloadConsent? = null,
    // TTS callbacks (platform-injected, optional)
    private val onSpeakText: (suspend (String) -> Unit)? = null,
    /** Silences the voice [onSpeakText] speaks with (platform-injected, optional). */
    private val onStopSpeech: (suspend () -> Unit)? = null,
    // User's first name for a personalised welcome (platform-injected, optional)
    private val userNameProvider: (() -> String?)? = null,
    /** M1K3's hello for an empty chat; null is this phone's own ([greeterOnThisPhone]). A test hands in a fixed morning. */
    greeter: Greeter? = null,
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
    /** Keeps long work going while M1K3 is out of sight, and says when it is ready ([BackgroundWork]). */
    private val backgroundWork: BackgroundWork? = null,
    /**
     * When the brain sleeps after the chat goes quiet (app-scoped, so it outlives
     * this chat; M1K3 Home, Kev 2026-12-06). Null keeps the brain loaded.
     */
    private val brainIdle: BrainIdleClock? = null,
    /**
     * Told when a switch has built a new engine (app-scoped: [app.m1k3.ai.assistant.ai.LiveBrain]),
     * so a chat opened later in this process is handed the brain that is loaded.
     */
    private val onBrainBuilt: ((LlmModel, BaseLlmEngine) -> Unit)? = null,
    /**
     * Where what the person asks to have remembered is kept (this project's book). Null: this
     * chat keeps no memories, and "remember that..." is answered like anything else.
     */
    private val memoryBook: MemoryBook? = null,
    /** The title of one of the person's documents, by id: what an answer read is shown by title, never by id. */
    private val documentTitle: (suspend (String) -> String?)? = null,
    /** A document's whole text, by id, for asking about it ([readDocument]); null where none can be read. */
    private val documentText: (suspend (String) -> String?)? = null,
    /** Whether answers are offered a follow-up ([FollowUp]): off for an eval run, whose timings it would move. */
    private val offerFollowUps: () -> Boolean = { true },
    /** Where in the person's recordings an answer came from ([app.m1k3.ai.assistant.recorder.MomentFinder]); null: never looked for. */
    private val findMoment: (suspend (question: String, answer: String) -> Moment?)? = null,
    /** The time now, in epoch milliseconds: what [TimeAway] reads. A test runs it ahead. */
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
    /** The country whose number is given ([CrisisReply]): the app passes the phone's network first (CareCountry). */
    private val region: () -> String? = ::phoneRegion,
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
                NoteLines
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
     * The turn pipeline: every turn goes through it (there is no other path since 2026-12-16).
     * Rebuilt on model switch to use the updated engine and prompt builder.
     */
    private var chatWithTools: ChatWithToolsUseCase = createChatWithTools(initialModel)

    /** [model] is the brain it is built for: passed, not read from the state, which does not exist yet at construction. */
    private fun createChatWithTools(model: LlmModel = _uiState.value.currentModel): ChatWithToolsUseCase =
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
            // The brain's own policy from the start, not the use case's default of true: a turn sent before the
            // prime (an engine not ready, a prompt that failed to build) would read as thought out, lose its
            // spoken cap, and start its stream parser inside a think block (code review, 2026-12-17).
            thinkingEnabled = ThinkingPolicy.enabled(model),
            pageFetcher = pageFetcher,
            answerStyle = { AnswerStyle.picked(preferences.getString(AnswerStyle.PREF_KEY, null)) },
            // The same brain that carries memories follows a conversation (MemoryRide: Big).
            // Every brain: Big was measured first, then Mini (docs/evals/2026-12-15-multi-turn: with
            // the turns its follow-ups stay on the subject, with the old topics line they ramble).
            // Lil sits between the two and was not run.
            carriesHistory = { true },
            // Only a brain measured to carry them answers with them (MemoryRide, ADR 0012).
            memories =
                memoryBook?.let { book ->
                    {
                        MemoryRide
                            .forBrain(BrainConfig.tierFor(_uiState.value.currentModel), book::all)
                    }
                },
        )

    /**
     * Whether the brain that is loaded can be shown a picture or played a sound right now: the
     * engine's own word ([app.m1k3.ai.assistant.ai.MediaCapable.projectorReady]). Look's gate asks
     * it for LiteRT, whose file is its own projector, so there is no download to watch instead.
     */
    fun brainSees(): Boolean = (aiEngine as? MediaCapable)?.projectorReady() == true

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
    private val brainConfig: BrainConfigStore = PrefsBrainConfigStore(preferences)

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

    // Above init, and it has to be: the last chat can be opened inside the constructor (the main dispatcher
    // runs it at once), and a property declared further down is still null then.
    private val hello: Greeter = greeter ?: greeterOnThisPhone(preferences)

    // Above init too: a turn may arrive before the last chat is opened.

    /** How many turns have been put on screen: what a brain switch or the opening of the last chat must not wipe. */
    private var turnsBegun = 0

    /** The coroutine writing the answer on screen, and those told to stop that the engine has not let go of yet. */
    private var answering: Job? = null
    private val stoppedAnswers = mutableListOf<Job>()

    /** When the fixed crisis reply was last given ([now]). */
    private var replyGivenAt: Long? = null

    /** The day [ChatUiState.greeting] was worked out for (`Greeter.day`). */
    private var greetingDay: Long? = null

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
        claimEngine()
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
        claimEngine()

        loadBrain {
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
                val error = ChatError.fromException(e)
                _uiState.update { it.copy(engineState = EngineState.Failed(error)) }
            } finally {
                engineInitInFlight = false
            }
        }
    }

    private var engineInitInFlight = false

    /** One load or swap at a time ([loadBrain]). */
    private val brainLoads = kotlinx.coroutines.sync.Mutex()

    /**
     * Every load and every swap runs here, one after the other. A brain still loading cannot be freed (its handle is
     * not set yet), and a file can land while another brain loads: the swap then freed a half-loaded model, and the old
     * load's end was read as the new brain's ("ready" with nothing loaded, or "failed" over a brain that was fine).
     * A swap that arrives mid-load now waits. A fallback starts its own load from inside one: it queues, and runs next.
     *
     * Signed: Kev + Claude Code, 2026-12-24. Prior: Unknown (the rest of this file is unsigned).
     * Context: Kev: "we need to easily and robustly be able to swap engines". Confidence 0.8: unit-tested, seen red first.
     */
    private fun loadBrain(load: suspend () -> Unit) {
        viewModelScope.launch { brainLoads.withLock { load() } }
    }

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
    val canReadPages: Boolean get() = pageFetcher != null

    fun readOffer(): String? {
        if (pageFetcher == null || _uiState.value.generationState.isGenerating || _uiState.value.messages.isQuietChat()) return null
        val answer = _uiState.value.messages.lastOrNull()?.takeIf { !it.isUser } ?: return null
        return WebGrounding.readOffer(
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
        if (!WebGrounding.isSourceOf(answer.text, url)) return
        // The question that answer was for: what the search itself sent, so a bare "search the
        // web" reads the page for the question before it (code review, 2026-12-15).
        val asked = messages.filter { it.isUser }
        val last = asked.lastOrNull() ?: return
        val question =
            WebGrounding
                .query(
                    last.text,
                    earlier = asked.dropLast(1).map { AskedBefore(it.text, it.timestamp) },
                    nowMs = last.timestamp,
                ).takeIf { it.isNotBlank() } ?: return
        stopSpeaking()
        val line = WebGrounding.readAsk(url)
        viewModelScope.launch {
            answering = coroutineContext[Job]
            try {
                val userMessage = ChatMessage(text = line, isUser = true, timestamp = Clock.System.now().toEpochMilliseconds())
                _uiState.update { it.copy(messages = it.messages + userMessage, generationState = GenerationState.Thinking, error = null) }
                recordMessage(line, "user", 0, conversationId = chatForNewTurn())
                generateResponseWithTools(line, read = PageAsk(url = url, question = question))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.e(e) { "Failed to read a page" }
                val error = ChatError.fromException(e)
                _uiState.update { it.copy(generationState = GenerationState.Failed(error), error = error) }
            }
        }
    }

    /** The follow-up being written after the last answer ([offerFollowUp]), until it lands or the brain is wanted. */
    private var followUpJob: Job? = null

    /**
     * The brain is wanted for something else: a follow-up still being written is given up at once, by its own
     * job (never the engine's shared stop, which could empty the real turn as it wakes: challenger, 2026-12-18).
     * Called where the brain is really taken, after a caller's own early returns: the chat screen asks for a load each
     * time it is shown, and that used to cost the answer its chip. The follow-up is not a turn, so no isGenerating guard
     * sees it. The job is kept, so a swap can wait for it to be gone ([performModelSwitch]).
     */
    private fun claimEngine() {
        followUpJob?.cancel()
    }

    /**
     * Asks for the one next message ([FollowUp]) a second after an answer lands, and shows it under that answer.
     * The loaded ENGINE says whether it can take a small ask between turns ([BaseLlmEngine.keepsPromptPrefix]), never
     * the brain's name: Big is one model here whichever engine reads it. Only under a plain turn
     * ([app.m1k3.ai.domain.chat.LinkOpenPolicy.plainTurn]): a tap sends the words as the person's own, so nothing from
     * another app, a page, a document, a note or a tool may have had a hand in them. Never for small talk, and never
     * by waking a brain that has gone to sleep.
     * Kev + claude-opus-5.5, 2026-12-18 (Kev chose a separate ask, and the chip in voice mode too). Prior: Unknown.
     * Review: Kev + Claude Code, 2026-12-24: it read the brain's model, so it never ran on a phone; and it ran under
     * shared text and pages. Confidence 0.8.
     */
    private fun offerFollowUp(plainTurn: Boolean) {
        val engine = aiEngine
        if (!plainTurn || engine.keepsPromptPrefix || !offerFollowUps()) return
        val state = _uiState.value
        if (state.messages.isQuietChat()) return
        // With a document in hand the next message is read from it, not asked as this chip means it.
        if (state.reading != null) return
        val answer = state.messages.lastOrNull()?.takeIf { !it.isUser } ?: return
        val question = state.messages.getOrNull(state.messages.lastIndex - 1)?.takeIf { it.isUser }?.text ?: return
        if (!FollowUp.wanted(question, answer.text)) return
        claimEngine()
        val count = state.messages.size
        followUpJob =
            viewModelScope.launch {
                delay(FOLLOW_UP_AFTER_MS)
                // Another engine may have been swapped in while this waited.
                if (aiEngine !== engine || !engine.isLoaded || _uiState.value.generationState.isGenerating) return@launch
                val said = chatWithTools.suggestFollowUp(question, answer.text) ?: return@launch
                _uiState.update { now ->
                    val last = now.messages.lastOrNull()
                    val same = last != null && !last.isUser && now.messages.size == count && last.text == answer.text
                    if (!same || now.generationState.isGenerating) now else now.copy(messages = now.messages.dropLast(1) + last!!.copy(followUp = said))
                }
            }
    }

    /**
     * "Hear it" under an answer that read a recording: the sentence is looked for once the answer is whole, and only the
     * answer it was looked for is given it. Kev + claude-opus-5-6, 2026-12-31 (Kev: "asking recordings"). Prior: Unknown.
     */
    private fun offerMoment() {
        val find = findMoment ?: return
        val state = _uiState.value
        // What a tool said is the tool's, whatever was found beside it.
        val answer = state.messages.lastOrNull()?.takeIf { !it.isUser && it.toolResults.isEmpty() } ?: return
        val question = state.messages.getOrNull(state.messages.lastIndex - 1)?.takeIf { it.isUser }?.text ?: return
        viewModelScope.launch {
            val moment = find(question, answer.text) ?: return@launch
            _uiState.update { now ->
                now.copy(messages = now.messages.map { if (!it.isUser && it.timestamp == answer.timestamp && it.text == answer.text) it.copy(moment = moment) else it })
            }
        }
    }

    /**
     * A follow-up chip tapped: sent at once as the person's next message (Kev, 2026-12-24: "send straight away").
     * What they have half typed stays in the composer.
     */
    fun sendFollowUp(text: String) = send(text.trim(), fromComposer = false)

    /**
     * Ask about one of the person's documents: a "Reading" chip shows in the composer, and each question while it is
     * there is read from that document alone (the read route: [answerFromDocument]). Kev, 2026-12-17: "documents M1K3
     * reads and remembers". Signed: Kev + claude-opus-5.5, 2026-12-17. Prior: Unknown. Confidence 0.7.
     */
    fun readDocument(
        id: String,
        title: String,
    ) {
        _uiState.update { it.copy(reading = ReadingDocument(id, title)) }
    }

    /** The chip is closed: questions go back to being plain turns. */
    fun stopReading() {
        _uiState.update { it.copy(reading = null) }
    }

    /** [question] read from [reading]'s text; a document deleted meanwhile is said to be gone, and the chip goes. */
    private suspend fun answerFromDocument(
        question: String,
        reading: ReadingDocument,
    ) {
        val source = documentText?.invoke(reading.id)?.let { ReadSource.create(reading.title, it) }
        if (source == null) {
            val now = Clock.System.now().toEpochMilliseconds()
            // Complete, not Idle: voice and the eval wait for a turn's end (code review, 2026-12-17).
            _uiState.update {
                it.copy(
                    reading = null,
                    messages = it.messages + ChatMessage(text = ReadingDocument.GONE, isUser = false, timestamp = now, readFromText = true),
                    generationState =
                        GenerationState.Complete(
                            finalText = ReadingDocument.GONE,
                            stats =
                                app.m1k3.ai.domain.chat
                                    .GenerationStats(tokenCount = 0, durationMs = 0, tokensPerSecond = 0f),
                        ),
                )
            }
            recordMessage(content = ReadingDocument.GONE, role = "assistant", tokens = 0, conversationId = turnConversationId)
            answerLanded()
            return
        }
        generateResponseWithTools(question, document = DocumentAsk(source, question))
    }

    /**
     * Send a message and generate AI response.
     */
    fun sendMessage() = send(_uiState.value.inputText.trim(), fromComposer = true)

    private fun send(
        inputText: String,
        fromComposer: Boolean,
    ) {
        if (inputText.isBlank()) return
        // Read once a turn, and before anything can turn it away: clear words stop an answer to be heard.
        CrisisReply.cue(inputText)?.let {
            replyNow(inputText, it, fromComposer)
            return
        }
        if (_uiState.value.generationState.isGenerating) return
        claimEngine()
        // A new question silences the answer still being read: the person has moved on.
        stopSpeaking()

        viewModelScope.launch {
            answering = coroutineContext[Job]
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
                        inputText = if (fromComposer) "" else it.inputText,
                        messages = it.messages + userMessage,
                        generationState = GenerationState.Thinking,
                        error = null,
                    )
                }

                // Record user message
                recordMessage(inputText, "user", 0, conversationId = chatForNewTurn())
                val long = LongWork.of(inputText).takeUnless { _uiState.value.messages.isQuietChat() }
                val ticking = if (long != null) workingSounds() else null
                if (long != null) backgroundWork?.started(long)

                // Generate AI response. Long work's sounds and card end however the turn does: landed, failed or stopped.
                try {
                    // Voice draws no chip and has no way to put a document down: there a question is a plain turn.
                    val reading = _uiState.value.reading?.takeUnless { voiceModeActive }
                    // In a quiet chat a read of a document is still a read, as on the Mac.
                    when {
                        reading != null -> answerFromDocument(inputText, reading)
                        !answeredQuietly(inputText) -> generateResponse(inputText)
                    }
                } finally {
                    ticking?.cancel()
                    if (long != null) {
                        // One that was stopped for other words did not land: what is complete now is not it.
                        val answer = (_uiState.value.generationState as? GenerationState.Complete)?.finalText?.takeIf { coroutineContext.isActive }
                        backgroundWork?.finished(long, landed = answer != null && LongWork.landed(long, answer))
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.e(e) { "Failed to send message" }
                val error = ChatError.fromException(e)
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
        if (EvalAudition.running) return null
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
        if (EvalAudition.running) return false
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
        if (EvalAudition.running) return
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
        claimEngine()
        // The brain is changing another way: an ask still up is about a world that has moved on.
        declineFetch()
        // From here a brain IS loading, so a wait for a file is over whatever fetch started it.
        // Cleared before the launch: the next tap must already find a load it has to wait for.
        brainAwaitsFile = false
        val begunBefore = turnsBegun
        loadBrain {
            try {
                // A download can finish while a turn is decoding, and release() takes no engine
                // lock: freeing the brain under a turn (a look can run for tens of seconds) is a
                // native use-after-free. The switch waits for the turn (pre-push review, 2026-12-06).
                _uiState.first { !it.generationState.isGenerating }
                // Nor under a follow-up, which is no turn: given up, and waited for.
                followUpJob?.cancelAndJoin()
                // Nor under an answer told to stop that the engine is still writing.
                stoppedAnswers.toList().forEach { it.join() }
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
                        // Decided now, not when the switch was asked for: something may have been said while the
                        // brain loaded, and the fixed crisis reply is never wiped.
                        if (!keepChat && turnsBegun == begunBefore && !_uiState.value.messages.isQuietChat()) {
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
                        engineState = EngineState.Failed(ChatError.fromException(e)),
                        error = ChatError.fromException(e),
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
        // Their own clear words wait for no brain and no queue; another app's text is not their words.
        val cue = if (ownWords) CrisisReply.cue(trimmed) else null
        if (cue != null) {
            replyNow(trimmed, cue, fromComposer = false)
            return
        }
        claimEngine()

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
        kind: MediaKind = MediaKind.IMAGE,
    ) {
        // The words asked beside a picture or a sound: clear ones are answered, and the media is dropped.
        CrisisReply.cue(question)?.let {
            replyNow(question.trim(), it, fromComposer = false)
            return
        }
        if (media.isEmpty()) return
        claimEngine()
        viewModelScope.launch {
            sharedTextTurns.withLock {
                val ready =
                    _uiState.first {
                        it.engineState is EngineState.Failed ||
                            (it.engineState is EngineState.Ready && !it.generationState.isGenerating)
                    }
                claimEngine()
                answering = coroutineContext[Job]
                val turn = coroutineContext[Job]
                val eyes = (aiEngine as? MediaCapable)?.takeIf { it.projectorReady() }
                if (ready.engineState !is EngineState.Ready || eyes == null) {
                    val why =
                        if (kind == MediaKind.IMAGE) {
                            "This brain can't look at pictures yet."
                        } else {
                            "This brain can't listen to sounds yet."
                        }
                    _uiState.update { it.copy(error = ChatError.Unknown(why)) }
                    return@launch
                }
                stopSpeaking()
                val shown =
                    MediaPrompts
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
                                MediaPrompts
                                    .ask(kind, question),
                        ) { piece ->
                            // The engine may still be calling after the answer was stopped for other words.
                            if (turn?.isActive == false) return@describeMedia
                            tokenCount++
                            heard.append(piece)
                            val soFar = cleanFormatTokens(heard.toString())
                            _uiState.update { state ->
                                val messages = state.messages.toMutableList()
                                if (messages.isNotEmpty()) messages[messages.lastIndex] = messages.last().copy(text = soFar)
                                state.copy(messages = messages, generationState = GenerationState.Streaming(partialText = soFar, tokenCount = tokenCount))
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Result.failure(e)
                    }
                coroutineContext.ensureActive()
                result
                    .onSuccess { said ->
                        val finalText = PersonaLeakGuard.guarded(cleanFormatTokens(said.text))
                        val duration = Clock.System.now().toEpochMilliseconds() - now
                        val stats =
                            GenerationStats.of(tokenCount, duration)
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
                        if (failure is LookStopped) {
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
        answering = currentCoroutineContext()[Job]
        recordMessage(trimmed, "user", 0, conversationId = chatForNewTurn())
        if (!answeredQuietly(trimmed)) generateResponse(trimmed, turnFacts, ownWords)
    }

    // ===== The crisis reply =====
    // The Mac's rule (#1045): clear words get fixed words before any search, tool, memory, page or model, and the
    // rest of that chat is quiet. Nothing here is logged, not even that it happened.
    //
    // Signed (this section, and its calls above): Kev + claude-sonnet-5-6, 2026-12-31. Prior: Unknown (the rest of
    // this file is others' work). Confidence 0.75 (ChatScreenViewModelCrisisReplyTest; not run on a phone).

    /**
     * The fixed reply, on screen before anything else can get in its way: no brain, queue, answer still being written
     * or storage is waited for, and nothing here suspends. It is written down afterwards, if it can be.
     */
    private fun replyNow(
        said: String,
        cue: CrisisReply.Cue,
        fromComposer: Boolean,
    ) {
        stopAnswering()
        claimEngine()
        stopSpeaking()
        val open = CrisisReply.isOpen(_uiState.value.messages.filterNot { it.isUser }.map { it.text })
        val words = CrisisReply.text(cue.kind, runCatching { region() }.getOrNull(), cue.language, again = open)
        val at = Clock.System.now().toEpochMilliseconds()
        replyGivenAt = now()
        turnsBegun++
        _uiState.update {
            it.copy(
                inputText = if (fromComposer) "" else it.inputText,
                messages = it.messages + ChatMessage(text = said, isUser = true, timestamp = at) + ChatMessage(text = words, isUser = false, timestamp = at),
                generationState = GenerationState.Complete(finalText = words, stats = GenerationStats.of(0, 0)),
                toolState = ToolState(),
                error = null,
            )
        }
        try {
            val chat = chatForNewTurn()
            recordMessage(said, "user", 0, conversationId = chat, untitledAs = QUIET_TITLE, unlogged = true)
            recordMessage(words, "assistant", 0, conversationId = chat, unlogged = true)
        } catch (e: Exception) {
            // Not kept, and not logged: the words are on screen, which is what matters.
        }
        // No sound and no follow-up; it is still read aloud for someone who asked for that.
        loadAutoVoiceReplyPreference()
        if (!voiceModeActive) autoSpeakIfEnabled()
    }

    /**
     * Stops the answer being written so that other words can be answered now. Its coroutine is cancelled, so nothing
     * of it lands afterwards; what it had written stays in the chat.
     */
    private fun stopAnswering() {
        if (!_uiState.value.generationState.isGenerating) return
        answering?.let { job ->
            job.cancel()
            // Pruned here, on the main thread: a job can finish on another.
            stoppedAnswers.removeAll { it.isCompleted }
            stoppedAnswers += job
        }
        aiEngine.stopGeneration()
        val cut = _uiState.value.messages.lastOrNull()?.takeIf { !it.isUser } ?: return
        if (cut.text.isBlank()) {
            _uiState.update { it.copy(messages = it.messages.dropLast(1)) }
        } else {
            recordMessage(cut.text, "assistant", 0, ragSources = cut.ragSources, conversationId = turnConversationId, unlogged = true)
        }
    }

    /**
     * A later message of a quiet chat, whose question is last on screen. False: the chat is an ordinary one.
     */
    private suspend fun answeredQuietly(said: String): Boolean {
        val language = CrisisReply.openLanguage(_uiState.value.messages.filterNot { it.isUser }.map { it.text }) ?: return false
        val before = _uiState.value.messages.dropLast(1)
        // Seen to start before it is seen to end, like any turn (voice mode waits for both).
        kotlinx.coroutines.yield()
        _uiState.update {
            it.copy(messages = it.messages + ChatMessage(text = "", isUser = false, timestamp = Clock.System.now().toEpochMilliseconds()), toolState = ToolState())
        }
        val words = listened(said, before, language)
        // Stopped for other words while the brain was on it: an engine can come back normally all the same.
        currentCoroutineContext().ensureActive()
        _uiState.update {
            it.copy(
                messages = it.messages.withLastSaying(words),
                generationState = GenerationState.Complete(finalText = words, stats = GenerationStats.of(0, 0)),
                error = null,
            )
        }
        recordMessage(content = words, role = "assistant", tokens = 0, conversationId = turnConversationId)
        loadAutoVoiceReplyPreference()
        if (!voiceModeActive) autoSpeakIfEnabled()
        return true
    }

    /** The answer's words put under the question; nothing to put them under if the chat was cleared meanwhile. */
    private fun List<ChatMessage>.withLastSaying(words: String) = lastOrNull()?.let { dropLast(1) + it.copy(text = words) } ?: this

    /**
     * A later message of a quiet chat: the brain, under [CrisisReply.gentleInstructions] and nothing else. With no
     * brain, or nothing from it, our own words; words of an attempt, a way or a time bring the number back.
     */
    private suspend fun listened(
        said: String,
        before: List<ChatMessage>,
        language: String,
    ): String {
        val answer =
            if (_uiState.value.engineState is EngineState.Ready) {
                val chat = before.filterNot { it.isStatusMessage || it.isError }.map { ChatHistory.Turn(fromUser = it.isUser, text = it.text) }
                val turn = currentCoroutineContext()[Job]
                chatWithTools.listen(said, chat) { soFar ->
                    // The engine may still be calling after the answer was stopped for other words.
                    if (turn?.isActive == false) return@listen
                    _uiState.update {
                        it.copy(
                            messages = it.messages.withLastSaying(soFar),
                            generationState = GenerationState.Streaming(partialText = soFar, tokenCount = 0),
                        )
                    }
                }
            } else {
                ""
            }
        val fallback = CrisisReply.stillHere(region(), language)
        return when {
            answer.isBlank() || PersonaLeakGuard.leaks(answer) -> fallback
            CrisisReply.needsTheNumberAgain(said) -> answer + "\n\n" + CrisisReply.reach(region(), language)
            else -> answer
        }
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
                    // Said as voice mode says it (SpokenAnswer): no "Web sources" addresses, and a page or code is
                    // "on screen", never read out tag by tag (Kev's Pixel log, 2026-12-17: two minutes of HTML).
                    val said = SpokenAnswer.of(text)
                    if (said.isNotBlank()) speak(said)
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

    /**
     * Long work ([LongWork]: a page, a quiz, code) takes a minute or more: its working sound plays as it starts and
     * again every [LongWork.HEARTBEAT_MS] while it is written, so a minute of quiet does not read as a hang. The caller
     * cancels it when the work ends, however it ends (code review: it ran on into the next answer). Kev, build
     * 19: "Ear cons / heads up when M1K3 is working or starting something long form". Signed: Kev + claude-opus-5.5,
     * 2026-12-17. Prior: Unknown. Confidence 0.6: whether a tick every ten seconds is welcome is for the Pixel.
     */
    private fun workingSounds(): Job {
        // In voice mode M1K3 says it is starting (LongWork.headsUp): a sound at the same moment would be said over.
        if (!voiceModeActive) cue(Earcon.THINKING_TICK)
        return viewModelScope.launch {
            while (true) {
                delay(LongWork.HEARTBEAT_MS)
                cue(Earcon.THINKING_TICK)
            }
        }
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
                // An hour or more since anything was said in it: a new chat, greeted; the last one is kept (TimeAway).
                val lastSaidAt =
                    last?.let { chat ->
                        database.messageQueries
                            .getMessagesByConversation(chat.id)
                            .executeAsList()
                            .maxOfOrNull { it.timestamp }
                    }
                val at = now()
                val fresh = TimeAway.opensFresh(lastSaidAt, at)
                if (fresh) logger.i { "The last chat was ${(at - lastSaidAt!!) / 60_000} min ago: opening a new one" }
                val open = last?.takeUnless { fresh }
                // Something said before this ran (an ask that opened the app) stays on screen.
                if (turnsBegun > 0) return@launch
                currentConversationId = open?.id
                showMessagesOf(open?.id)
            } catch (e: Exception) {
                logger.e(e) { "Failed to open the last chat" }
            }
        }
    }

    /**
     * The name the hello uses: the one the person gave M1K3 (onboarding, or Settings), and no other. The
     * persona is also given a guess from the phone's account when none was given; a guess is not said to
     * someone's face ("Morning, Kpmmmurphy.").
     */
    private fun nameForHello(): String? = preferences.getString(PreferenceKeys.USER_NAME, null)

    private fun greetToday(): String {
        greetingDay = hello.day()
        return hello.chat(nameForHello())
    }

    /**
     * The hello has been typed in, all of it, where the person could see it. Now it counts as said: the next
     * one is a different line. A line worked out and never seen (a question asked before it arrived, an
     * eval's chat, a brain's arrival in its place) used nothing up.
     */
    fun helloLanded() {
        val state = _uiState.value
        if (state.hello == null || state.greetingLanded) return
        // The hello's day turned while the line waited (five o'clock came with the keyboard up): that line
        // was yesterday's. Today's takes its place, still to be typed in, and nothing is counted yet.
        if (greetingDay != hello.day()) {
            helloForToday()
            return
        }
        _uiState.update { it.copy(greetingLanded = true) }
        hello.said()
    }

    /**
     * The chat screen is in front again. An empty chat left open since yesterday says today's hello, not
     * last night's "How did the day go?"; and a line that never landed is worked out again, because M1K3 may
     * have said good morning aloud since (voice mode), and does not say it twice.
     */
    fun helloForToday() {
        val state = _uiState.value
        if (state.hello == null) return
        if (state.greetingLanded && greetingDay == hello.day()) return
        val greeting = greetToday()
        _uiState.update { it.copy(greeting = greeting, greetingLanded = false) }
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
        // An empty chat is greeted, once: showing the same empty chat again (a second tap on New chat, a brain
        // switch) says nothing new, and a chat with anything in it is not talked over.
        val before = _uiState.value
        // Only a line that landed is kept as it is. One still waiting has not been counted, so it is worked
        // out again: the same words, unless a hello was said somewhere else meanwhile (voice mode).
        val sameEmptyChat = chatMessages.isEmpty() && before.hello != null && before.greetingLanded && greetingDay == hello.day()
        val greeting =
            when {
                chatMessages.isNotEmpty() -> null
                sameEmptyChat -> before.greeting
                else -> greetToday()
            }
        _uiState.update {
            it.copy(
                messages = chatMessages,
                greeting = greeting,
                greetingLanded = sameEmptyChat && it.greetingLanded,
                error = null,
                toolState = ToolState(),
            )
        }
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
        chatWithTools.resume(
            messages
                .zipWithNext()
                .filter { (asked, answered) -> asked.isUser && !answered.isUser && !answered.isError && answered.ragSources.isNullOrBlank() && !answered.readFromText }
                .map { (asked, answered) -> asked.text to answered.text },
        )
    }

    /** A new chat. The one it leaves is kept, and is in the history from its first message on. */
    /** Opens the page sheet on [artifact]; it stays open through a rotation, and goes with the chat it was opened in. */
    fun openArtifact(artifact: CodeArtifact) {
        _uiState.update { it.copy(openArtifact = artifact) }
    }

    fun closeArtifact() {
        _uiState.update { it.copy(openArtifact = null) }
    }

    fun startNewChat() {
        claimEngine()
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
        claimEngine()
        currentConversationId = chat.id
        _uiState.update { it.copy(openArtifact = null) }
        showMessagesOf(chat.id)
        viewModelScope.launch { primeSystemPrompt() }
        return true
    }

    /**
     * M1K3 is in front again after [awayMs] behind other apps ([TimeAway.Absence]): an hour or more away, the open
     * chat gives way to a new one, greeted, and the one it leaves is kept. The person was here until they left, so
     * the chat's age does not count: a chat opened from History is not left for being old. Not while an answer is
     * being written, and not in voice mode, which is a conversation still going on.
     *
     * Signed: Kev + claude-opus-5.5, 2026-12-17 (this and the check in [resumeLastChat]). Prior: Unknown.
     * Context: Kev: "new chat after time away please pal". Confidence 0.75: the hour is my pick.
     * Review: Kev + claude-opus-5.5, 2026-12-17 (final review of #995) — it read the chat's age at every return to the
     * screen, so a chat opened from History was left at once. It now reads the time behind other apps, taken once.
     */
    fun freshAfterTimeAway(awayMs: Long) {
        if (currentConversationId == null || voiceModeActive) return
        if (_uiState.value.generationState.isGenerating) return
        if (!TimeAway.awayLongEnough(awayMs)) return
        // A fixed crisis reply given since they left is not replaced by a new chat.
        if (replyGivenAt?.let { now() - it < awayMs } == true) return
        logger.i { "Back after ${awayMs / 60_000} min away: a new chat" }
        startNewChat()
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
        // No tool runs in a quiet chat, not even one that was waiting for this yes.
        if (lastUserMessage != null && !_uiState.value.messages.isQuietChat()) {
            viewModelScope.launch {
                answering = coroutineContext[Job]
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
        val maxContextTokens = deviceTier.contextWindowTokens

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
                    teachesThinking = ThinkingPolicy.enabled(_uiState.value.currentModel),
                    availableTools = toolRegistry.getAllTools().map { it.id },
                )
            compactSystemPrompt = systemPromptBuilder.build(promptInput)
            chatWithTools.systemPrompt = compactSystemPrompt ?: ""
            chatWithTools.thinkingEnabled = ThinkingPolicy.enabled(_uiState.value.currentModel)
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
            SaidToRemember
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
            SaidToRemember.reply(
                fact = kept.memory.text,
                alreadyKept = kept.alreadyKept,
                // Said plainly when the brain in use keeps a memory but will not answer with it.
                unusedBy =
                    MemoryRide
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
        generateResponseWithTools(prompt, turnFacts, ownWords = ownWords)
    }

    /**
     * Generate response using ChatWithToolsUseCase for agentic capabilities.
     * Handles tool execution, confirmations, and result display.
     */
    private suspend fun generateResponseWithTools(
        prompt: String,
        turnFacts: String? = null,
        /** A tap on "Read <site>" ([readSource]); [prompt] is then the chat's line for it. */
        read: PageAsk? = null,
        /** A question about one of the person's documents ([readDocument]). */
        document: DocumentAsk? = null,
        /** False for text another app shared in: no tool runs from it and its links are not tapped (the use case's rule). */
        ownWords: Boolean = true,
    ) {
        // Here too: a queued share claimed on arrival, before the answer ahead of it had a follow-up to give up.
        claimEngine()
        // No turn runs unprimed, by any way in (a read, a confirmed tool, a rebuilt use case).
        if (chatWithTools.systemPrompt.isBlank()) primeSystemPrompt()
        val useCase = chatWithTools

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
            useCase.execute(prompt, confirmedToolIds, deviceContext, turnFacts, read, document = document, ownWords = ownWords).collect { event ->
                // Nothing of an answer that was stopped for other words lands after them (the fixed crisis reply).
                currentCoroutineContext().ensureActive()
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
                                        // And how long it took, once it is over: the finished answer keeps its
                                        // "Thought for 4s" and the reasoning under it can be opened again. Both
                                        // come from the same pass, so a second pass with no thinking shows neither.
                                        thinkingDurationMs = event.thinkingDurationMs,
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
        } catch (e: CancellationException) {
            throw e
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
                        searchWithheld = response.searchWithheld,
                        readFromText = response.readFromText,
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

        offerFollowUp(plainTurn = response.plainTurn)
        if (stats.ragSources != null) offerMoment()

        // A page the person asked for opens by itself when it is whole (ChatResponse.madePage), and only over the
        // chat it was asked in: a person who moved to another chat while it was written finds it there, unopened.
        if (response.madePage && ArtifactOpenPolicy.opensOver(askedIn = turnConversationId, showing = currentConversationId)) {
            ArtifactOpenPolicy.autoOpen(displayText)?.let(::openArtifact)
        }

        // A held web search waits in the composer for the person to read and send (#945's review),
        // unless they have typed something meanwhile: that is never overwritten (security read).
        response.composerDraft?.takeIf { _uiState.value.inputText.isBlank() }?.let(::updateInputText)

        logger.i { "Response with tools: ${stats.tokenCount} tokens in ${stats.durationMs}ms" }

        answerLanded()
    }

    private fun handleGenerationFailure(e: Throwable) {
        logger.e(e as? Exception ?: RuntimeException(e)) { "Generation failed" }
        cue(Earcon.ERROR)
        val chatError = ChatError.fromException(e as? Exception ?: RuntimeException(e))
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
        turnsBegun++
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
        /** The title a chat with none yet takes, in place of its first words. */
        untitledAs: String? = null,
        /** The crisis reply's turns log nothing, a failure included. */
        unlogged: Boolean = false,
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
                            val title = untitledAs ?: (content.take(50) + if (content.length > 50) "..." else "")
                            conversationRepo.updateConversationTitle(convId, title)
                        }
                        conversationRepo.incrementMessageCount(convId, tokens.toLong())
                    }
                }
            } catch (e: Exception) {
                if (!unlogged) logger.w(e) { "Failed to record message" }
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

        val maxContext = DeviceTier.fromRamGB(ramGb).contextWindowTokens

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

    companion object {
        /** The plain title of a chat that should not be described (the Mac's). */
        private const val QUIET_TITLE = "Chat"

        /** How long after an answer lands its follow-up is asked for: not in the moment a reply is most likely typed. */
        const val FOLLOW_UP_AFTER_MS = 1_000L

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
