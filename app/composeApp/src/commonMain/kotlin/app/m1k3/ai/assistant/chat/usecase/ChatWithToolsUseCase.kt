package app.m1k3.ai.assistant.chat.usecase

import app.m1k3.ai.assistant.ai.BaseLlmEngine
import app.m1k3.ai.assistant.ai.NativeChatCapable
import app.m1k3.ai.assistant.ai.NativeToolCall
import app.m1k3.ai.assistant.chat.GenerationConfigBuilder
import app.m1k3.ai.assistant.chat.QueryType
import app.m1k3.ai.assistant.utils.Logger
import app.m1k3.ai.domain.ai.GenerationConfig
import app.m1k3.ai.domain.ai.MediaPrompts
import app.m1k3.ai.domain.ai.PromptMeter
import app.m1k3.ai.domain.ai.ThinkingPolicy
import app.m1k3.ai.domain.system.MaSystemPromptBuilder
import app.m1k3.ai.domain.chat.FollowUp
import app.m1k3.ai.domain.chat.AnswerStyle
import app.m1k3.ai.domain.chat.ChatHistory
import app.m1k3.ai.domain.chat.artifact.ArtifactOpenPolicy
import app.m1k3.ai.domain.memory.SaidToRemember
import app.m1k3.ai.domain.read.DocumentAsk
import app.m1k3.ai.domain.read.ReadBudget
import app.m1k3.ai.domain.read.ReadFailureReply
import app.m1k3.ai.domain.read.ReadPlan
import app.m1k3.ai.domain.read.ReadPrompt
import app.m1k3.ai.domain.tools.ToolError
import app.m1k3.ai.domain.tools.services.ToolExecutor
import app.m1k3.ai.domain.tools.web.PageAsk
import app.m1k3.ai.domain.tools.web.PageFetch
import app.m1k3.ai.domain.tools.web.PageFetcher
import app.m1k3.ai.domain.tools.web.PageText
import app.m1k3.ai.domain.voice.SpokenTurn
import app.m1k3.ai.domain.chat.ChatError
import app.m1k3.ai.domain.chat.EnrichedContext
import app.m1k3.ai.domain.home.withTurnFacts
import app.m1k3.ai.domain.chat.GenerationStats
import app.m1k3.ai.domain.chat.LlmOutputSanitizer
import app.m1k3.ai.domain.chat.PersonaLeakGuard
import app.m1k3.ai.domain.care.CrisisReply
import app.m1k3.ai.domain.chat.LongWork
import app.m1k3.ai.domain.chat.MakingAsk
import app.m1k3.ai.domain.chat.saidAsTurns
import app.m1k3.ai.domain.chat.StreamingThinkTagParser
import app.m1k3.ai.domain.chat.LinkOpenPolicy
import app.m1k3.ai.domain.chat.TurnTrace
import app.m1k3.ai.domain.chat.TurnNotes
import app.m1k3.ai.domain.chat.artifact.ArtifactParser
import app.m1k3.ai.domain.chat.artifact.CodeBlockDetector
import app.m1k3.ai.domain.memory.KeptMemory
import app.m1k3.ai.domain.memory.MemoryLines
import app.m1k3.ai.domain.memory.MemoryPick
import app.m1k3.ai.domain.memory.withMemories
import app.m1k3.ai.domain.memory.withMemoryTurn
import app.m1k3.ai.domain.chat.events.ChatEvent
import app.m1k3.ai.domain.chat.events.ChatResponse
import app.m1k3.ai.domain.chat.services.UnifiedPromptBuilder
import app.m1k3.ai.domain.platform.DeviceContext
import app.m1k3.ai.domain.tools.Tool
import app.m1k3.ai.domain.tools.ToolCall
import app.m1k3.ai.domain.tools.ToolCategory
import app.m1k3.ai.domain.tools.ToolResult
import app.m1k3.ai.domain.tools.services.ClockAsk
import app.m1k3.ai.domain.tools.services.Readings
import app.m1k3.ai.domain.tools.services.ToolAsk
import app.m1k3.ai.domain.tools.services.ToolCallGrammarBuilder
import app.m1k3.ai.domain.tools.services.ToolFilter
import app.m1k3.ai.domain.tools.services.ToolRegistry
import app.m1k3.ai.domain.tools.web.WebGrounding
import app.m1k3.ai.domain.usecases.chat.LlmOutputProcessor
import app.m1k3.ai.domain.usecases.chat.ProcessedOutput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onCompletion
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.withContext
import kotlin.time.Clock

private val traceLog = Logger.withTag("M1K3Turn")

private val logger = Logger.withTag("ChatWithToolsUseCase")

/**
 * ChatWithToolsUseCase - Orchestrates chat with tool calling capabilities.
 *
 * This use case extends the basic message flow with:
 * 1. Tool schema injection into prompts
 * 2. Tool call detection in LLM responses
 * 3. Tool execution with confirmation handling
 * 4. Result formatting for display
 *
 * **Flow:**
 * ```
 * User Message
 *      │
 *      ▼
 * Context Retrieval (RAG + Memory)
 *      │
 *      ▼
 * Prompt Building (+ Tool Schemas)
 *      │
 *      ▼
 * LLM Generation
 *      │
 *      ▼
 * Tool Detection & Execution
 *      │
 *      ▼
 * Response Formatting
 * ```
 *
 * **Usage:**
 * ```kotlin
 * val useCase = ChatWithToolsUseCase(
 *     aiEngine = engine,
 *     contextRetrieval = contextRetrievalUseCase,
 *     processLlmOutput = processLlmOutputUseCase,
 *     toolRegistry = toolRegistry
 * )
 *
 * useCase.execute("What's my battery level?").collect { event ->
 *     when (event) {
 *         is ChatEvent.Started -> showThinking()
 *         is ChatEvent.ToolsExecuted -> showToolResults(event.results)
 *         is ChatEvent.Complete -> showResponse(event.response)
 *         is ChatEvent.Failed -> showError(event.error)
 *     }
 * }
 * ```
 *
 * Review: Kev + claude-sonnet-5-6, 2026-12-31: [listen], a quiet chat's turn, beside the pipeline and not through it
 * (#1045). Prior: Unknown (the class note is unsigned). Confidence 0.7.
 */
class ChatWithToolsUseCase(
    private val aiEngine: BaseLlmEngine,
    private val contextRetrieval: ContextRetrievalUseCase,
    private val processLlmOutput: LlmOutputProcessor,
    private val toolRegistry: ToolRegistry,
    private val configBuilder: GenerationConfigBuilder? = null,
    private val promptBuilder: UnifiedPromptBuilder? = null,
    private val grammarBuilder: ToolCallGrammarBuilder = ToolCallGrammarBuilder(),
    /** M1K3 system prompt — injected so personality persists across tool-calling path */
    var systemPrompt: String = "",
    /**
     * Whether the current brain reasons in <think> (ThinkingPolicy). Drives the
     * native template's enable_thinking AND the stream parser's start state:
     * with thinking off the template pre-closes the think block, so a parser
     * that starts "in thinking" would swallow the entire answer.
     */
    var thinkingEnabled: Boolean = true,
    /**
     * Live read of the "Web search in chat" setting (Settings → Grounding).
     * Read fresh on every turn — same pattern as [ContextRetrievalUseCase.isRagEnabled] —
     * so toggling it takes effect on the very next message, not the next launch.
     */
    private val webSearchEnabled: () -> Boolean = { true },
    /**
     * Whether this turn's answer will be said aloud (voice mode). A spoken turn is asked for a few
     * sentences ([SpokenTurn.ask]), its budget is capped (unless the answer is thought out first),
     * and an answer the cap cut off ends on a whole sentence. Read once per turn, when it starts. A constructor parameter, not a setter: the
     * view model rebuilds this use case on a model switch, and a setter was lost there (pre-push review).
     */
    private val spokenTurns: () -> Boolean = { false },
    /**
     * What the person asked to have remembered (their project's [app.m1k3.ai.domain.memory.MemoryBook]),
     * read fresh each turn. It rides a PLAIN turn only: one that searches the web or offers a tool
     * leaves it out, so a remembered fact can be in no search and in no words a brain writes for
     * a tool that opens another app. Null: this chat keeps no memories.
     *
     * Signed (this parameter and [withKeptMemories]): Kev + claude-fable-5.2, 2026-12-07.
     * Prior: Unknown (the file's earlier parts are unsigned here). Kev: "no memories either..",
     * then "Let's do all 3 pal". Confidence 0.75: the routes are pinned in ChatWithToolsUseCaseTest
     * and ChatWithToolsWebSearchTest; what the block does to answers is the eval's (memory.json).
     */
    private val memories: (() -> List<KeptMemory>)? = null,
    /**
     * Reads one page the person tapped "Read <site>" for ([PageAsk]); null on a platform with no
     * reader, where the chip is never shown. Kev + claude-opus-5.5, 2026-12-15 (ADR 0006's addendum
     * of that day). Confidence 0.75: the turn is pinned in ChatWithToolsWebSearchTest.
     */
    private val pageFetcher: PageFetcher? = null,
    /**
     * Whether the brain in use is given the chat so far as turns ([app.m1k3.ai.domain.chat.ChatHistory]).
     * Only one measured to follow a conversation: Big (docs/evals/2026-12-15-multi-turn). Read each turn.
     */
    private val carriesHistory: () -> Boolean = { false },
    /** The person's pick of how long answers are (Settings ▸ You), read when a turn starts. */
    private val answerStyle: () -> AnswerStyle = { AnswerStyle.BALANCED },
) {
    /** Reads the web gate's reason for the turn's log line (pure; the registry's filter decides). */
    private val gateReader = ToolFilter()
    private var turns = 0

    /** The chat so far, for a plain turn to be given as turns ([ChatHistory]): this sitting's plain exchanges. */
    private val history = ChatHistory()

    /** Counts the chats this use case has answered in: a turn begun in one is never noted in the next. */
    private var chat = 0

    /** The turn before this one: its route, and why the search chip showed under it (null: it did not). */
    private var routeBefore: String? = null
    private var chipBefore: String? = null

    /** The turn's [TurnTrace] as it fills in, and whether its answer's HTML was turned into text. */
    private class TraceBox(
        var trace: TurnTrace,
        /** The person's words, for the chip's reason only: never logged. */
        val question: String = "",
        var htmlStripped: Boolean = false,
        /** The finished answer's words, for [history] only: never logged. */
        var answered: String? = null,
        /**
         * The context a plain turn's prompt was built from, set only on the plain route: what rode it (notes,
         * remembered facts, Home's facts) decides whether its links may be tapped ([LinkOpenPolicy]). Null
         * on every other route, which reads as "not plain".
         */
        var plainContext: EnrichedContext? = null,
        /** How long the person likes answers ([app.m1k3.ai.domain.chat.AnswerStyle]). A voice turn's own rule comes first. */
        val style: AnswerStyle = AnswerStyle.BALANCED,
        /** Whether this brain reasons before it answers ([thinkingEnabled]). */
        val brainThinks: Boolean = false,
        /** The person asked for thinking in voice mode too ([ThinkingPolicy.voiceThinks]), read as the turn starts. */
        val voiceThinks: Boolean = false,
    ) {
        val spoken: Boolean get() = trace.spoken

        /**
         * Whether this turn is thought out first ([ThinkingPolicy.thinksThisTurn]): as the brain, except a spoken
         * turn, which is answered fast unless thinking in voice mode was asked for (2026-12-17). Not thought out,
         * it keeps its cap ([capped]).
         */
        val thinks: Boolean get() = ThinkingPolicy.thinksThisTurn(brainThinks, spoken, voiceThinks)

        /**
         * The system prompt for this turn: a turn told not to think is not told to reason either, or the brain
         * reasons in the answer and it is said aloud (code review of the voice fast path, 2026-12-17).
         */
        fun system(prompt: String): String = if (!thinks) MaSystemPromptBuilder.withoutThinking(prompt) else prompt

        /** What the question asks to have made, read from its words ([app.m1k3.ai.domain.chat.MakingAsk]). Not the route taken: see [madeHere]. */
        val kind: MakingAsk.Kind? = MakingAsk.kind(question)
        val making: Boolean = kind != null

        /**
         * Whether this turn is the page's own chat (route `make`). A making ask shared in from another app is answered
         * as a plain turn: it keeps a plain turn's budget, its cap and its place in the chat so far (second code
         * review, 2026-12-16: all three read [making], the words, not the route). Said aloud, it is made here
         * (2026-12-17): voice says a page is on screen, it never reads it.
         */
        var madeHere: Boolean = false

        /** Whether this turn reads one document ([DocumentAsk]): its own prompt, an answer's room, no thinking. */
        var readHere: Boolean = false

        /** The room a page was given to be written in ([capped]), where the window is known: the cut check reads it. */
        var room: Int? = null

        /** The brain's window in tokens, where the engine says ([app.m1k3.ai.domain.ai.PromptMeter]). */
        var window: Int? = null

        /** False for text another app shared in: see [execute]. */
        var ownWords: Boolean = true

        /**
         * A web search would have run and was held back, because another app wrote the text. The answer says so
         * to the chat ([ChatResponse.searchWithheld]), which offers the search for the person to send.
         */
        var webWithheld: Boolean = false

        /** Whether what the person asked M1K3 to remember rode this turn ([ChatHistory.lastCarried]). */
        var carriedMemories: Boolean = false

        /** Whether the answer is held short: capped by [capped], unless it is thought out first, and then ended on a sentence. */
        val held: Boolean get() = !madeHere && !makesCode && (spoken || style == AnswerStyle.SHORT)

        /**
         * Code asked to be made ([LongWork.Kind.CODE]): never held to a spoken or a "Short" answer's cap, nor told to
         * answer in a few sentences. It was announced as a minute's work and cut at 160 tokens (code review, 2026-12-17).
         */
        val makesCode: Boolean = LongWork.of(question) == LongWork.Kind.CODE

        /**
         * The question as the model reads it: with the spoken clause on a voice turn, else the
         * person's style pick. [styled] is false on a turn that offers a tool: nothing is added
         * to a question a brain must answer with a tool call.
         */
        fun asked(
            question: String,
            styled: Boolean = true,
        ): String {
            // Asked for a suggestion with memories riding the turn, the brain is told again, beside the ask, that
            // they are limits ([MemoryLines.SUIT_ME]: a vegetarian was offered a beef Wellington with the memory a
            // turn back). It goes right under the ask, so a voice turn's clause or the length pick still comes last.
            val suited = if (carriedMemories && MemoryPick.wantsASuggestion(question)) MemoryLines.suiting(question) else question
            return when {
                spoken && !makesCode -> SpokenTurn.ask(suited)
                styled -> style.ask(suited)
                // A turn that offers a tool: nothing is added.
                else -> question
            }
        }

        /** The budget a held turn was given ([capped]), or null where it was given none; the cut check reads this one, not a constant. */
        var cap: Int? = null

        /** The turn's config, capped on a voice turn or a "Short" one, unless the answer is thought out first. */
        fun capped(
            config: GenerationConfig,
            /** The prompt this turn sends, in characters, where it is already built: a page's room is what the window has left after it. */
            promptChars: Int = 0,
        ): GenerationConfig {
            // A read is given an answer's room, and is not thought out: ReadBudget kept exactly that much clear.
            if (readHere) {
                val most = config.maxTokens?.takeIf { it > 0 }?.coerceAtMost(ReadBudget.ANSWER_TOKENS) ?: ReadBudget.ANSWER_TOKENS
                return config.copy(maxTokens = most, thinking = if (brainThinks) false else config.thinking)
            }
            // A page is given the room its window has: held to a small phone's 768 tokens, one stopped half way down.
            if (madeHere) {
                // With no window known, or too little of it left, the turn's own budget stands (a 0 would reach an engine as "none at all").
                val given = MakingAsk.budget(config.maxTokens ?: 0, window, promptChars) ?: return config
                room = given
                return config.copy(maxTokens = given)
            }
            // An answer that is thought out first is not capped, typed or spoken: its budget has to hold
            // the thinking too, and a cap can leave no answer. On Kev's Pixel (2026-12-17) the thinking
            // alone ran about 250 to 450 tokens, and a spoken turn's 160 were spent before a word was
            // written: voice mode heard him and said nothing. A spoken turn is still asked for a few
            // sentences. Both are read: the switch is read once, at launch, for any brain, and only Big
            // thinks ([thinks]); Mini with the switch on keeps its cap.
            // Review: Kev + claude-fable-5.2, 2026-12-17. The spoken turn kept its cap when the switch
            // arrived (#986), with the thinking's size unmeasured. Confidence 0.8: pinned in
            // ChatWithToolsWebSearchTest; how long a thought-out spoken answer runs on the phone is not
            // yet heard, and it has no ceiling but the engine's own budget.
            // Review: Kev + claude-opus-5.5, 2026-12-17 (later) — a spoken turn now thinks only when thinking in voice
            // mode was asked for too ([thinks], ThinkingPolicy.thinksThisTurn); otherwise it is told not to think and
            // keeps the cap. Kev: "voice used to use the fast path for voice". Confidence 0.8.
            // A brain that would think, on a turn that must not (a spoken one, by default): it is told so. Only
            // LiteRT obeys `thinking`; Big moved to llama.cpp mid-session (fallBackFromLiteRt) is not told, and
            // is held to the cap with no invitation to reason (system()). Not seen on a phone (code review).
            val told = if (brainThinks && !thinks) config.copy(thinking = false) else config
            if (!held || (ThinkingPolicy.askedFor && thinks)) return told
            cap = if (spoken) SpokenTurn.cap(told.maxTokens) else style.cap(told.maxTokens) ?: return told
            return told.copy(maxTokens = cap)
        }
    }

    /**
     * Texts another app handed over in this sitting ([execute] with `ownWords = false`), newest last. Kept in
     * memory only: the chat's store does not say who wrote a message, so after the app is closed and opened
     * again an earlier one is no longer known as theirs.
     */
    private val theirs = LinkedHashSet<String>()

    /** Strips web_search from a candidate tool list when the user has turned it off. */
    private fun applyWebSearchGate(tools: List<Tool>): List<Tool> =
        if (webSearchEnabled()) tools else tools.filterNot { it.id == "web_search" }

    /**
     * Execute the chat flow with tool support.
     *
     * @param prompt The user's message
     * @param confirmedToolIds Tools that have been confirmed by user (for re-execution)
     * @return Flow of ChatEvent for state updates
     */
    fun execute(
        prompt: String,
        confirmedToolIds: Set<String> = emptySet(),
        deviceContext: DeviceContext? = null,
        /**
         * What M1K3 Home showed when this was asked from it (TurnFacts): context for this
         * turn only, ahead of the question, never in it, so never in a web query or the
         * saved chat. Kev + claude-opus-5.5, 2026-12-06.
         */
        turnFacts: String? = null,
        /** A tap on "Read <site>" under a web answer: [prompt] is then only the chat's line for it. */
        read: PageAsk? = null,
        /** A question about one of the person's documents: it is read from that document alone ([runDocumentRead]). */
        document: DocumentAsk? = null,
        /**
         * False for text another app shared into M1K3: nobody typed or said it to M1K3. Such a
         * turn is answered, and that is all: no tool is run from its words (a shared "open
         * https://..." opened the browser, and a shared "set an alarm for 7am" set one: security
         * review, 2026-12-16), its links are not tapped and it is not said back in later turns.
         */
        ownWords: Boolean = true,
    ): Flow<ChatEvent> {
        // Known as another app's for the rest of this sitting: a bare "search the web" after it drafts it.
        if (!ownWords) {
            theirs += prompt.trim()
            while (theirs.size > THEIRS_KEPT) theirs.remove(theirs.first())
        }
        // One line per turn under the tag M1K3Turn: route, gate, tools, answer shape. Never words.
        val gate = gateReader.webGate(prompt)
        val spoken = spokenTurns()
        val voiceThinks = ThinkingPolicy.voiceThinks
        val box =
            TraceBox(
                TurnTrace(
                    turn = ++turns,
                    engine = aiEngine::class.simpleName ?: "engine",
                    gate = gate,
                    offered = emptyList(),
                    spoken = spoken,
                    thought = ThinkingPolicy.thinksThisTurn(thinkingEnabled, spoken, voiceThinks),
                    // Another app's text is never a tap on the chip, whatever its wording.
                    reached = if (ownWords) TurnTrace.reachedBy(gate, WebGrounding.isSearchDraft(prompt), chipBefore != null, routeBefore) else null,
                ),
                question = prompt,
                style = answerStyle(),
                brainThinks = thinkingEnabled,
                voiceThinks = voiceThinks,
            ).also {
                it.window = (aiEngine as? PromptMeter)?.windowTokens
                it.ownWords = ownWords
            }
        val askedIn = chat
        return turnFlow(prompt, confirmedToolIds, deviceContext, box, turnFacts, read, document)
            .map { event -> box.endOnSentence(event) }
            .map { event -> box.markPlain(event) }
            .map { event -> box.saysWhenCut(event) }
            .onEach { event ->
                box.observe(event)
                // Noted as the answer becomes whole, ahead of whoever collects it: noted when the
                // flow ended, a quick next question was asked before this one was known (the first
                // multi-turn runs), and a chat cleared mid-answer got the old chat's words.
                // Only a plain turn is kept, and only its words ([ChatHistory.note] decides).
                if (event is ChatEvent.Complete && askedIn == chat && box.trace.failure == null) {
                    // Not a page M1K3 wrote (said back, a slice of its source pulls the next answer
                    // towards HTML), and not a turn nobody typed: shared text said back as "the
                    // person's ask" would ride later turns as if it were theirs. What is noted is
                    // `prompt`, the words as typed: never the ask as sent, which may carry a
                    // style clause or `MemoryLines.SUIT_ME` (a test pins this).
                    // Nor a read: the document is the turn's only source, and is never said back (DocumentAsk).
                    if (!box.madeHere && !box.readHere && box.ownWords) box.answered?.let { history.note(prompt, it, box.trace.route, carriedMemories = box.carriedMemories) }
                }
            }
            .onCompletion { cause ->
                if (cause != null && box.trace.answer == null && box.trace.failure == null) {
                    box.trace = box.trace.failed(cause::class.simpleName ?: "stopped")
                }
                routeBefore = box.trace.route
                chipBefore = box.trace.answer?.chip
                // A turn stopped from outside says nothing: the crisis reply stops one, and logs nothing.
                if (cause !is kotlin.coroutines.cancellation.CancellationException) traceLog.i { box.trace.line() }
            }
    }

    /**
     * A finished answer, marked plain when its turn held nothing from outside ([LinkOpenPolicy.plainTurn]). The
     * app taps a link in M1K3's answer only then: a note or a page that rode the turn can carry an injection that
     * makes the model write an address with private words in it.
     */
    private fun TraceBox.markPlain(event: ChatEvent): ChatEvent {
        if (event !is ChatEvent.Complete) return event
        val rode = plainContext
        val plain =
            LinkOpenPolicy.plainTurn(
                route = trace.route,
                ranTools = trace.runs.isNotEmpty() || event.response.hasToolResults,
                notes = rode?.hasRagContext ?: true,
                memories = rode?.let { it.hasMemoryContext || it.memoryTurn != null } ?: true,
                homeFacts = rode?.hasTurnFacts ?: true,
                media = MediaPrompts.isShown(question),
                shared = !ownWords,
            )
        return event.copy(response = event.response.copy(plainTurn = plain, searchWithheld = webWithheld, readFromText = readHere))
    }

    /** A page that stopped before its end is said to have, in the app's own words ([app.m1k3.ai.domain.chat.MakingAsk.finished]). */
    private fun TraceBox.saysWhenCut(event: ChatEvent): ChatEvent {
        if (event !is ChatEvent.Complete) return event
        if (!madeHere) {
            // A plain turn that asked for something to be made ("write me a snake game") and got a whole page back:
            // it opens by itself too, as on the Mac. A page that turned up in an explanation does not.
            val made = ownWords && MakingAsk.asksToMake(question) && ArtifactOpenPolicy.autoOpen(event.response.text) != null
            return if (made) event.copy(response = event.response.copy(madePage = true)) else event
        }
        val said = MakingAsk.finished(event.response.text, tokens = event.response.stats.tokenCount.takeIf { room != null }, budget = room)
        // Asked for, written in its own chat, and whole: the app opens it by itself.
        val made = trace.route == MAKE && !MakingAsk.saidCut(said) && ArtifactOpenPolicy.autoOpen(said) != null
        return event.copy(response = event.response.copy(text = said, madePage = made))
    }

    /**
     * A spoken answer that ran into the cap is cut back to its last whole sentence, so the voice
     * never stops mid-word. An answer under the cap finished on its own and is left alone, and so
     * is one that was given no cap: it ran into none.
     */
    private fun TraceBox.endOnSentence(event: ChatEvent): ChatEvent {
        if (!held || event !is ChatEvent.Complete) return event
        val cap = cap ?: return event
        // A web answer's "Web sources" footer is not prose: cut the words, then put the footer back.
        val text = event.response.text
        val body = WebGrounding.withoutFooter(text)
        if (!SpokenTurn.ranIntoCap(event.response.stats.tokenCount, body.length, cap)) return event
        val whole = SpokenTurn.wholeSentences(body)
        if (whole == body.trimEnd()) return event
        trace = trace.trimmedToSentence()
        return ChatEvent.Complete(event.response.copy(text = whole + text.substring(body.length)))
    }

    private fun asksAboutTheWorld(question: String): Boolean = gateReader.asksAboutTheWorld(question)

    /** Another chat is on screen: the next turn's `from=chip` / `after=plain` is not read from the old one. */
    fun forgetLastTurn() {
        routeBefore = null
        chipBefore = null
        chat++
        history.clear()
    }

    /**
     * A chat opened again: its last exchanges ([stored], oldest first, as asked and answered) are
     * known to the next turn, as they would be had the chat stayed open. The store keeps no route,
     * so an exchange is carried only when its question would be answered plainly today and its
     * answer has no sources under it: what came from the web, a page or a tool is left behind,
     * as [ChatHistory] leaves it. Kev + claude-opus-5.5, 2026-12-15.
     */
    fun resume(stored: List<Pair<String, String>>) {
        forgetLastTurn()
        stored
            .filter { (asked, answered) -> wasPlain(asked, answered) }
            .takeLast(ChatHistory.EXCHANGES)
            .forEach { (asked, answered) -> history.note(asked, answered, PLAIN) }
    }

    private fun wasPlain(
        asked: String,
        answered: String,
    ): Boolean =
        gateReader.webGate(asked) in SHUT_GATES &&
            !WebGrounding.isSearchDraft(asked) &&
            // What was said of a picture or a sound came from outside, as a page does.
            !MediaPrompts.isShown(asked) &&
            // The app's own set replies are not M1K3's answers.
            answered.trim() !in SET_REPLIES &&
            WebGrounding.withoutFooter(answered) == answered &&
            SaidToRemember.fact(asked) == null &&
            // The tools a brain would be offered today: one read only from the person's own words, or only when
            // plainly asked for, does not make an exchange a tool's.
            gateReader.filterByRelevance(asked, toolRegistry.getAllTools(), maxTools = 3).none { ToolAsk.offeredToABrain(it.first) }

    private fun TraceBox.observe(event: ChatEvent) {
        when (event) {
            is ChatEvent.ToolsExecuted -> {
                // A model-parsed call can name a tool that does not exist; its "name" may be any text.
                val known = toolRegistry.getAllTools().map { it.id }.toSet()
                event.results.forEach { r ->
                    val sources =
                        (r as? ToolResult.Success)
                            ?.takeIf { it.toolId == WEB_SEARCH }
                            ?.let { (it.data?.get("results") as? List<*>)?.size ?: 0 }
                    val id = r.toolId.takeIf { it in known } ?: "unknown"
                    trace = trace.ran(TurnTrace.ToolRun(id, ok = r is ToolResult.Success, ms = r.executionTimeMs, sources = sources))
                }
            }

            is ChatEvent.Complete -> {
                val text = event.response.text
                answered = text
                // The same reading as the chip under the answer (ChatMessageList).
                val chip =
                    WebGrounding.offerReason(
                        question = question,
                        answer = text,
                        answerUsedWeb = trace.runs.any { it.id == WEB_SEARCH },
                        webOn = webSearchEnabled(),
                        worldQuestion = trace.runs.isEmpty() && asksAboutTheWorld(question),
                        withheld = webWithheld,
                        readFromText = readHere,
                    )
                trace =
                    trace.answered(
                        chars = text.length,
                        tokens = event.response.stats.tokenCount,
                        ms = event.response.stats.durationMs,
                        artifacts = CodeBlockDetector.detect(text).count { it.isRenderable },
                        htmlStripped = htmlStripped,
                        offersSearch = chip != null,
                        chip = chip,
                    )
                // How full the brain's window was, when the engine counts ([PromptMeter]) and this
                // turn was put to it: a command run from the person's own words asks no brain.
                if (event.response.stats.tokenCount > 0) {
                    (aiEngine as? PromptMeter)?.let { trace = trace.prompted(it.lastPromptTokens, it.windowTokens) }
                }
            }

            is ChatEvent.Failed -> trace = trace.failed(event.error::class.simpleName ?: "error")
            else -> {}
        }
    }

    private fun turnFlow(
        prompt: String,
        confirmedToolIds: Set<String>,
        deviceContext: DeviceContext?,
        box: TraceBox,
        turnFacts: String?,
        read: PageAsk? = null,
        document: DocumentAsk? = null,
    ): Flow<ChatEvent> =
        channelFlow {
            send(ChatEvent.Started)
            // Lengths only: the log can be shared, so a chat's words never go in it (security pass, 2026-12-05).
            logger.i { "Starting chat flow (${prompt.length} chars)" }
            if (document != null) {
                runDocumentRead(document, box, scope = this)
                return@channelFlow
            }

            try {
                // 1. Retrieve context (RAG + memory + history)
                send(ChatEvent.RetrievingContext)
                // M1K3 Home's facts ride ahead of the context for this turn only (TurnFacts).
                // A read is about the question its answer was for, not the chat's "Read <site>" line.
                val context = contextRetrieval.retrieveContext(read?.question ?: prompt).withTurnFacts(turnFacts)
                send(ChatEvent.ContextRetrieved(context))
                logger.d { "Context: hasRAG=${context.hasRagContext}, hasMemory=${context.hasMemoryContext}" }

                // 1·read. A tapped source: one page is fetched and answered from. It follows the web
                // search switch, and no tool is offered beside it.
                if (read != null) {
                    box.trace = box.trace.copy(offered = listOf(READ_PAGE), gate = if (webSearchEnabled()) "tap" else "off").routed("read")
                    // The page is the turn's only source. Its text is hostile, so it never shares a
                    // prompt with the person's notes, memories, chat or Home's facts (security read,
                    // 2026-12-15): what a page cannot see, it cannot ask the brain to repeat.
                    val pageOnly =
                        context.copy(
                            context = "",
                            conversationHistory = null,
                            ragInfo = null,
                            ragSources = null,
                            ragConfidence = null,
                            hasConversationHistory = false,
                            hasRagContext = false,
                            hasMemoryContext = false,
                            hasTurnFacts = false,
                        )
                    if (pageFetcher == null || !webSearchEnabled()) {
                        // Switched off between the tap and the turn: said so, never answered as a
                        // plain message (code review, 2026-12-15).
                        send(ChatEvent.Complete(ChatResponse(text = WebGrounding.READ_OFF_REPLY, stats = GenerationStats.of(0, 0, pageOnly), context = pageOnly, toolResults = null)))
                        return@channelFlow
                    }
                    runReadTurn(pageFetcher, read, pageOnly, deviceContext, scope = this, box = box)
                    return@channelFlow
                }

                // 1·ask. A plain ask of the phone, read from the person's own words ([ToolAsk]; the
                // clock by its own rule): the tool runs first, on what was said. No brain writes
                // the call, so it cannot be written wrong, refused, or answered before it is run.
                // Only from words the person typed or said to M1K3: text another app shared runs nothing.
                val ask = if (!box.ownWords) null else ToolAsk.read(prompt) ?: if (ClockAsk.asks(prompt)) ToolAsk.Read(CLOCK, reads = true) else null
                // One that asks before it runs keeps the path that asks.
                val asked = ask?.takeIf { toolRegistry.findTool(it.toolId)?.requiresConfirmation != true }?.let { toolRegistry.getExecutor(it.toolId) }
                if (ask != null && asked != null) {
                    runAskedTurn(ask, asked, prompt, deviceContext, scope = this, box = box)
                    return@channelFlow
                }
                // Something M1K3 leaves to the phone (the torch), asked for plainly or ordered in
                // words that could not be made out: a line of the app's own, and no brain is asked.
                val left =
                    (listOfNotNull(ask?.toolId) + if (box.ownWords && ToolAsk.unreadOrder(prompt)) ToolAsk.leftThings(prompt, alone = true) else emptyList())
                        .firstOrNull { toolRegistry.findTool(it) == null && ToolAsk.leftToThePhone(it) != null }
                if (left != null) {
                    box.trace = box.trace.routed("left")
                    send(ChatEvent.Complete(ChatResponse(text = ToolAsk.leftToThePhone(left).orEmpty(), stats = GenerationStats.of(0, 0, context), context = context, toolResults = null)))
                    return@channelFlow
                }

                // 1·make. An ask for a web page goes to the brain in a chat of its own: a page-writer's
                // brief and the ask ([MakingAsk.BRIEF]). No persona, no chat so far, nothing kept or
                // saved rides it, so there is nothing in the prompt for a page to carry. Not words nobody
                // typed. Said aloud it comes here too: voice says the page is on screen and never reads
                // its tags (SpokenAnswer), and a spoken turn's cap cut every page short (Kev, build 19).
                if (box.making && box.ownWords) {
                    box.madeHere = true
                    box.trace = box.trace.routed(MAKE)
                    answerFromBlock(
                        block = "",
                        question = prompt,
                        footer = "",
                        toolResults = null,
                        context = EnrichedContext.empty(),
                        deviceContext = null,
                        scope = this,
                        box = box,
                        startTime = Clock.System.now().toEpochMilliseconds(),
                        message = prompt,
                        system = MakingAsk.brief(box.kind ?: MakingAsk.Kind.PAGE),
                        settle = { answer -> MakingAsk.fenced(answer) },
                        markup = true,
                    )
                    return@channelFlow
                }

                // 2. Get relevant tools and build prompt with tool schemas
                // No brain is handed a tool that changes the phone. One that writes its call as
                // free text (Big on LiteRT) acted on 14 of 150 near-misses ("don't turn the volume
                // up" set it to 50); Mini's own trained call, with a grammar, acted on 2 of 150 and
                // rescued about as many real asks. A command is read from the person's own words
                // above ([ToolAsk]) or nothing is changed.
                val matchedTools = applyWebSearchGate(toolRegistry.getRelevantTools(prompt, maxTools = 3))
                // One the person is asked about before it runs has its second gate already. A
                // reading taken only when plainly asked for was not, or it would have run above.
                // Text another app wrote is offered nothing, the web included: a selection is one tap from
                // words on a hostile page to a query that leaves the phone. The search is offered under the
                // answer instead, as a draft the person reads and sends (Kev, 2026-12-17: ask first. Until
                // then shared text was "offered the web by its own gate and nothing else").
                box.webWithheld = !box.ownWords && matchedTools.any { it.id == WEB_SEARCH }
                val relevantTools = matchedTools.filter { ToolAsk.offeredToABrain(it) && box.ownWords }
                // Something the phone can do was named and not read as a command: the brain is told
                // nothing was done ([ToolAsk.UNREAD]).
                val unread = matchedTools.any { it.category.changesThePhone && it !in relevantTools }
                if (unread && box.ownWords && ToolAsk.unreadOrder(prompt)) {
                    // Plainly an order, and not one that could be made out: said so in a stock
                    // line. Put to the brain, one came back "I set a timer for six minutes."
                    box.trace = box.trace.copy(offered = matchedTools.map { it.id }).routed("unread")
                    send(ChatEvent.Complete(ChatResponse(text = ToolAsk.NOT_DONE, stats = GenerationStats.of(0, 0, context), context = context, toolResults = null)))
                    return@channelFlow
                }
                box.trace =
                    box.trace.copy(
                        offered = relevantTools.map { it.id },
                        gate = TurnTrace.gate(box.trace.gate, relevantTools.any { it.id == WEB_SEARCH }, webSearchEnabled()),
                    )

                // 2·web. A web search is DISPATCHED, not asked for: the search runs
                // first and the model answers once from what came back. No brain has
                // to write a tool call, so llama.cpp, LiteRT-LM and Gemini Nano all
                // take this one path (see [WebGrounding]).
                if (relevantTools.any { it.id == WEB_SEARCH }) {
                    toolRegistry.getExecutor(WEB_SEARCH)?.let { search ->
                        box.trace = box.trace.routed("web")
                        runWebSearchTurn(search, prompt, context, deviceContext, scope = this, box = box)
                        return@channelFlow
                    }
                }

                // 2a. NATIVE CHAT path — when the engine supports chat templates
                // and we have tools, let llama.cpp's common_chat_templates_apply do
                // the heavy lifting: model-native prompt shape + grammar + parser.
                val nativeEngine = aiEngine as? NativeChatCapable
                if (nativeEngine != null && relevantTools.isNotEmpty()) {
                    box.trace = box.trace.routed("native")
                    val startTime = Clock.System.now().toEpochMilliseconds()
                    val handled =
                        runNativeChatPath(
                            nativeEngine = nativeEngine,
                            prompt = prompt,
                            context = context,
                            relevantTools = relevantTools,
                            confirmedToolIds = confirmedToolIds,
                            startTime = startTime,
                            box = box,
                            scope = this,
                        )
                    if (handled) return@channelFlow
                    logger.w { "Native chat path did not complete; falling through to legacy path" }
                }
                box.trace = box.trace.routed(if (box.trace.route == "native") "native>prompt" else if (relevantTools.isEmpty()) "plain" else "prompt")

                // Memories ride here and nowhere above: the web turn and the native tool turn
                // have both returned by now when they applied.
                // The chat so far rides here and nowhere else, for the same reason (an earlier
                // answer may hold a remembered fact), and only for a brain measured to follow one.
                val plainContext =
                    if (relevantTools.isEmpty()) {
                        withKeptMemories(context, prompt, box).let { if (promptBuilder != null && carriesHistory()) it.saidAsTurns(history.turns()) else it }
                    } else {
                        context
                    }
                // Something left to the phone was named and not read as an ask: the brain is
                // told it is not M1K3's to do ([ToolAsk.leftNote]).
                val leftNamed = ToolAsk.leftThings(prompt).firstOrNull { toolRegistry.findTool(it) == null }
                val question =
                    box.asked(prompt, styled = relevantTools.isEmpty()).let {
                        when {
                            unread -> ToolAsk.unread(it)
                            leftNamed != null -> ToolAsk.leftNote(it, leftNamed)
                            else -> it
                        }
                    }
                // What rode this turn decides whether its links may be tapped (LinkOpenPolicy).
                if (relevantTools.isEmpty()) box.plainContext = plainContext
                val fullPrompt =
                    buildPromptWithTools(
                        question,
                        plainContext,
                        deviceContext,
                        relevantTools,
                        system = box.system(systemPrompt),
                    )

                // 3. Build generation config
                // When tools are in play, attach a GBNF grammar so the llama.cpp sampler
                // cannot emit malformed tool-call JSON. Engines that don't understand
                // grammar (ML Kit GenAI etc.) ignore this field.
                val queryType = QueryType.fromIntentCategory(context.intentCategory)
                val toolGrammar =
                    if (relevantTools.isNotEmpty()) {
                        grammarBuilder.build(relevantTools).takeIf { it.isNotBlank() }
                    } else {
                        null
                    }
                // Tool turns: FOCUSED temp + tighter topK + minP>0 — see
                // GenerationConfigBuilder.buildForToolInvocation + task #10.
                val config =
                    if (relevantTools.isNotEmpty() && configBuilder != null) {
                        configBuilder.buildForToolInvocation(queryType)
                    } else {
                        configBuilder?.build(queryType = queryType) ?: GenerationConfig()
                    }.copy(grammar = toolGrammar)
                        .let { box.capped(it, promptChars = fullPrompt.length) }

                // 4. Generate response with streaming
                send(ChatEvent.Generating)
                val startTime = Clock.System.now().toEpochMilliseconds()
                val accumulated = StringBuilder()
                var tokenCount = 0
                val thinkParser = StreamingThinkTagParser()

                val result =
                    aiEngine.generateStreaming(
                        prompt = fullPrompt,
                        config = config,
                        onToken = { token ->
                            if (token.isNotEmpty()) {
                                accumulated.append(token)
                                tokenCount++
                                thinkParser.feed(token)
                                trySend(
                                    ChatEvent.Streaming(
                                        // #150: guard the growing visible answer, not just the
                                        // final one — otherwise a persona leak streams raw on
                                        // small tiers and only snaps to the refusal once the
                                        // turn finishes. guarded() is pure/cheap and a no-op
                                        // until the leak is textually complete, so it's safe to
                                        // call on every token.
                                        partialText = PersonaLeakGuard.guarded(thinkParser.visibleText),
                                        tokenCount = tokenCount,
                                        thinkingPartial = thinkParser.thinkingContent,
                                        isThinking = thinkParser.isThinking,
                                        thinkingDurationMs = thinkParser.thoughtForMs,
                                    ),
                                )
                            }
                        },
                    )

                result
                    .onSuccess {
                        val duration = Clock.System.now().toEpochMilliseconds() - startTime
                        val rawResponse = accumulated.toString().trim()

                        logger.d { "Generated $tokenCount tokens in ${duration}ms" }

                        // 5. Process for tool calls
                        logger.d { "Raw LLM response (${rawResponse.length} chars)" }

                        val processed = processLlmOutput.execute(rawResponse, confirmedToolIds, offeredToolIds = relevantTools.map { it.id }.toSet())
                        logger.d { "Processed output type: ${processed::class.simpleName}" }

                        when (processed) {
                            is ProcessedOutput.TextOnly -> {
                                // Check if the filter selected KNOWLEDGE tools that the model ignored
                                val knowledgeTools = relevantTools.filter { it.category == ToolCategory.KNOWLEDGE }
                                if (knowledgeTools.isNotEmpty()) {
                                    // Force-execute: the model didn't call the tool, but we know it should
                                    logger.i { "Force-executing ${knowledgeTools.size} knowledge tools the brain passed over" }
                                    val forceResults = forceExecuteTools(knowledgeTools, prompt)

                                    send(
                                        ChatEvent.ToolsExecuted(
                                            results = forceResults,
                                            hasPendingConfirmations = false,
                                        ),
                                    )

                                    val stats = GenerationStats.of(tokenCount, duration, context)
                                    val response =
                                        ChatResponse(
                                            text = cleanAnswer(processed.text),
                                            stats = stats,
                                            context = context,
                                            toolResults = forceResults,
                                            toolResultsFormatted =
                                                said(forceResults),
                                        )
                                    send(ChatEvent.Complete(response))
                                } else {
                                    // No KNOWLEDGE tools — just text response
                                    val stats = GenerationStats.of(tokenCount, duration, context)
                                    val words = cleanAnswer(processed.text)
                                    if (words.isBlank() && relevantTools.isNotEmpty()) {
                                        // The brain wrote a call that could not be read and nothing else:
                                        // the answer was empty ("set a 2 hour timer" came back as nothing,
                                        // four times in 45 asks). Said plainly instead.
                                        box.trace = box.trace.routed("prompt>none")
                                        send(ChatEvent.Complete(ChatResponse(text = ToolAsk.NOT_DONE, stats = stats, context = context, toolResults = null)))
                                        return@onSuccess
                                    }
                                    val response =
                                        ChatResponse(
                                            text = words,
                                            stats = stats,
                                            context = context,
                                            toolResults = null,
                                        )
                                    send(ChatEvent.Complete(response))
                                }
                            }

                            is ProcessedOutput.WithTools -> {
                                // Tools detected and executed
                                send(
                                    ChatEvent.ToolsExecuted(
                                        results = processed.toolResults,
                                        hasPendingConfirmations = processed.hasPendingConfirmations,
                                    ),
                                )

                                val stats = GenerationStats.of(tokenCount, duration, context)
                                val response =
                                    ChatResponse(
                                        text = cleanAnswer(processed.plainText),
                                        stats = stats,
                                        context = context,
                                        toolResults = processed.toolResults,
                                        toolResultsFormatted = processed.formatResultsForDisplay().ifBlank { null },
                                    )
                                send(ChatEvent.Complete(response))
                            }
                        }
                    }.onFailure { e ->
                        logger.e(e) { "Generation failed" }
                        send(ChatEvent.Failed(ChatError.fromException(e)))
                    }
            } catch (e: Exception) {
                logger.e(e) { "Chat flow error" }
                send(ChatEvent.Failed(ChatError.fromException(e)))
            }
        }

    /**
     * WEB SEARCH TURN — search, then answer.
     *
     * 1. The query is the user's question (minus a leading "search the web for").
     * 2. The search runs; a failure or a throw is a failed SEARCH, never a failed
     *    turn: the model is told the search failed and answers anyway.
     * 3. The results go into the user message as untrusted text, and the model
     *    answers once with no tool schema and no grammar.
     * 4. "Web sources" under the answer are built from the tool's results. The
     *    raw tool output is not pasted under the answer, nor shown anywhere else.
     *
     * Before this, a web turn was the model's own text (often "let me search")
     * followed by the raw result list, with no second generation, and it leaned
     * on llama.cpp's grammar for the call. Known limit: the query is this
     * message alone, so a follow-up ("and tomorrow?") searches for those words.
 *
 * Review: Kev + claude-opus-5.5, 2026-12-05 — a bare ask ("search the web", "look it
 * up") now searches the user's question before it (WebGrounding.isBareAsk; Kev's Pixel
 * searched DuckDuckGo for the words "search the web"). A follow-up with words of its
 * own ("and tomorrow?") still searches for those words. Confidence 0.75.
 *
 * Review: Kev + claude-opus-5.5, 2026-12-05 — Big answered a web turn on Kev's Pixel as an HTML
 * page, not a summary. A web turn got a persona of its own with no artifact teaching (gone
 * 2026-12-16: no persona teaches the tag now), the results ask for plain sentences, and the streamed and final answer go through WebGrounding.plainAnswer.
 * Every turn (not only web) logs one [TurnTrace] line under the tag M1K3Turn: engine, route,
 * gate reason, tools offered and run, answer shape. Ids and counts only. Confidence 0.8.
     *
     * Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.7: the flow is
     * unit-tested (ChatWithToolsWebSearchTest); answer quality on real results
     * is an eval and device check. Prior: Unknown (the rest of this file is unsigned).
     * Review: Kev + claude-fable-5.2, 2026-12-17 — another app's text is never searched for: it is offered no
     * tool at all ([TraceBox.webWithheld]; the chat offers the search under the answer), and a bare ask after
     * it is drafted here, not sent ([theirs]). Kev: ask first. Confidence 0.8: tested; the chip and the
     * unsearched answer were seen on the emulator.
     */
    private suspend fun runWebSearchTurn(
        search: ToolExecutor,
        prompt: String,
        context: EnrichedContext,
        deviceContext: DeviceContext?,
        scope: kotlinx.coroutines.channels.ProducerScope<ChatEvent>,
        box: TraceBox,
    ) {
        val startTime = Clock.System.now().toEpochMilliseconds()
        // A bare "search the web" searches the question before it, unless that question is about a
        // person: the filter never saw it, so it is held here, and drafted into the composer for the
        // person to read and send (#945's review passes; the Mac's #794 shape).
        val borrowed = WebGrounding.borrowedQuestion(prompt, context.recentUserMessages, startTime)
        // Nor is another app's text sent on a bare ask: the person never chose its words (2026-12-17).
        val theirText = borrowed != null && borrowed.trim() in theirs
        if (borrowed != null && (theirText || !gateReader.sendsOnItsOwn(borrowed))) {
            box.trace = box.trace.routed("held")
            scope.send(
                ChatEvent.Complete(
                    ChatResponse(
                        // Voice mode has no message box in view: the search is said, not drafted.
                        text =
                            when {
                                theirText -> if (box.spoken) WebGrounding.HELD_THEIRS_SPOKEN else WebGrounding.HELD_THEIRS
                                box.spoken -> WebGrounding.HELD_REPLY_SPOKEN
                                else -> WebGrounding.HELD_REPLY
                            },
                        stats = GenerationStats.of(0, 0, context),
                        context = context,
                        toolResults = null,
                        composerDraft = WebGrounding.searchDraft(borrowed).takeUnless { box.spoken },
                    ),
                ),
            )
            return
        }
        val query = WebGrounding.query(prompt, context.recentUserMessages, startTime)
        scope.send(ChatEvent.ToolsStarted(listOf(WEB_SEARCH)))

        val call = ToolCall(toolId = WEB_SEARCH, arguments = mapOf("query" to query), rawText = "[searched before the answer]")
        val result: ToolResult =
            withContext(Dispatchers.IO) {
                try {
                    search.execute(call)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logger.w(e) { "web search threw" }
                    ToolResult.Failure(
                        toolId = WEB_SEARCH,
                        error = ToolError.ExecutionFailed(e),
                        executionTimeMs = Clock.System.now().toEpochMilliseconds() - startTime,
                    )
                }
            }
        scope.send(ChatEvent.ToolsExecuted(results = listOf(result), hasPendingConfirmations = false))

        val findings = (result as? ToolResult.Success)?.let { WebGrounding.findings(query, it.data) }
        val block = findings?.let { WebGrounding.promptBlock(it) } ?: WebGrounding.failedBlock(query)
        logger.i { "web turn: ${findings?.sources?.size ?: 0} source(s), block ${block.length} chars, search ${result.executionTimeMs} ms" }

        answerFromBlock(
            block = block,
            question = prompt,
            footer = findings?.let { WebGrounding.footer(it) }.orEmpty(),
            toolResults = listOf(result),
            context = context,
            deviceContext = deviceContext,
            scope = scope,
            box = box,
            startTime = startTime,
        )
    }

    /**
     * A question about one document ([DocumentAsk]), read the way the Mac reads (the read route): the text cleaned,
     * cut to what the window holds around the passages that bear on the question (BM25), fenced, and asked under the
     * read's own instructions. Nothing else rides it: no persona, chat, memory, note, Home fact or tool. The answer's
     * links are shown as words and it says which document it read ([ReadPrompt.citation]). A window with no room for
     * any text says so in fixed words and asks no brain.
     *
     * Signed: Kev + claude-opus-5.5, 2026-12-17. Prior: none. Context: Kev chose "documents M1K3 reads and
     * remembers" for Android; the Mac's read route scored 50/53 on its blind set with its 12B, and the phone's Big is a
     * 2B, so the on-device eval decides. Confidence: 0.6.
     */
    private suspend fun runDocumentRead(
        document: DocumentAsk,
        box: TraceBox,
        scope: kotlinx.coroutines.channels.ProducerScope<ChatEvent>,
    ) {
        val startTime = Clock.System.now().toEpochMilliseconds()
        box.readHere = true
        box.trace = box.trace.routed("read-doc")
        val context = EnrichedContext.empty()
        val plan = ReadPlan.prepare(document.source, document.question, box.window ?: READ_WINDOW_UNKNOWN)
        if (plan == null) {
            scope.send(ChatEvent.Complete(ChatResponse(text = ReadFailureReply.CANNOT_READ, stats = GenerationStats.of(0, 0, context), context = context, toolResults = null)))
            return
        }
        logger.i { "read-doc: ${plan.fit.keptPassages}/${plan.fit.totalPassages} passage(s), cut=${plan.fit.cut}" }
        answerFromBlock(
            block = "",
            question = plan.question,
            footer = ReadPrompt.citation(document.source.title, plan.fit.cut),
            toolResults = null,
            context = context,
            deviceContext = null,
            scope = scope,
            box = box,
            startTime = startTime,
            message = plan.prompt,
            system = plan.instructions,
            settle = { answer -> ReadPrompt.cleanAnswer(answer) },
            ifNoAnswer = ReadFailureReply.TRY_AGAIN,
        )
    }

    /**
     * A tapped source ("Read <site>"): the page is fetched ([PageFetcher] keeps the address rules),
     * read as text, and the question its answer was for is answered again from the passages that
     * bear on it. A page that cannot be read is said so in fixed words: no brain is asked.
     */
    private suspend fun runReadTurn(
        fetcher: PageFetcher,
        read: PageAsk,
        context: EnrichedContext,
        deviceContext: DeviceContext?,
        scope: kotlinx.coroutines.channels.ProducerScope<ChatEvent>,
        box: TraceBox,
    ) {
        val startTime = Clock.System.now().toEpochMilliseconds()
        val got = fetcher.fetch(read.url)
        val text = (got as? PageFetch.Read)?.let { PageText.readable(it.html) }.orEmpty()
        val passages = PageText.passages(text, read.question, WebGrounding.PROMPT_BUDGET)
        val why =
            (got as? PageFetch.NotRead)?.why
                ?: PageFetch.Why.EMPTY.takeIf { passages.isEmpty() }
        val fetchMs = Clock.System.now().toEpochMilliseconds() - startTime
        box.trace = box.trace.ran(TurnTrace.ToolRun(READ_PAGE, ok = why == null, ms = fetchMs))
        logger.i { "read turn: ${passages.size} passage(s) of ${text.length} chars, fetch $fetchMs ms" }
        if (why != null) {
            scope.send(
                ChatEvent.Complete(
                    ChatResponse(
                        text = WebGrounding.pageNotRead(read.url, why),
                        stats = GenerationStats.of(0, 0, context),
                        context = context,
                        toolResults = null,
                    ),
                ),
            )
            return
        }
        answerFromBlock(
            block = WebGrounding.pageBlock(read.question, read.url, passages),
            question = read.question,
            footer = WebGrounding.pageFooter(read.url),
            toolResults = null,
            context = context,
            deviceContext = deviceContext,
            scope = scope,
            box = box,
            startTime = startTime,
        )
    }

    /** The one answer a grounded turn gives: [block] (search results, or a page) above the [question]. */
    /**
     * A plain ask of the phone ([ToolAsk]). A command is carried out and answered in the tool's
     * own words, with no brain in it: quick, and it says what was done. A reading is taken, and
     * the brain answers from it in its own voice; an answer that does not say the reading gives
     * way to the reading ([Readings.settle]). Nothing else rides the turn: no notes, memories or
     * chat (ADR 0012 keeps memories out of tool turns).
     *
     * Signed: Kev + claude-opus-5.5, 2026-12-15. Context: docs/evals/2026-12-15-tool-asks.
     * Confidence: 0.6. Tested here and run on the m1k3_dev emulator; on no phone yet.
     */
    private suspend fun runAskedTurn(
        ask: ToolAsk.Read,
        executor: ToolExecutor,
        prompt: String,
        deviceContext: DeviceContext?,
        scope: kotlinx.coroutines.channels.ProducerScope<ChatEvent>,
        box: TraceBox,
    ) {
        val startTime = Clock.System.now().toEpochMilliseconds()
        box.trace = box.trace.copy(offered = listOf(ask.toolId)).routed(if (ask.reads) "reading" else "act")
        scope.send(ChatEvent.ToolsStarted(listOf(ask.toolId)))
        val result =
            try {
                val refusal = executor.validateArguments(ask.arguments).exceptionOrNull()
                when {
                    refusal != null -> ToolResult.Failure(ask.toolId, ToolError.InvalidArguments(refusal.message ?: "invalid arguments"), 0)
                    !executor.isAvailable() -> ToolResult.Failure(ask.toolId, ToolError.Unavailable("not available"), 0)
                    else -> executor.execute(ToolCall(ask.toolId, ask.arguments, rawText = ""))
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                ToolResult.Failure(ask.toolId, ToolError.ExecutionFailed(e), 0)
            }
        val results = listOf(result)
        scope.send(ChatEvent.ToolsExecuted(results, hasPendingConfirmations = false))
        val none = EnrichedContext.empty()
        val line = said(results).orEmpty()
        if (!ask.reads || result !is ToolResult.Success) {
            val duration = Clock.System.now().toEpochMilliseconds() - startTime
            scope.send(ChatEvent.Complete(ChatResponse(text = line, stats = GenerationStats.of(0, duration, none), context = none, toolResults = results, toolResultsFormatted = null)))
            return
        }
        answerFromBlock(
            block = "",
            question = prompt,
            footer = "",
            toolResults = results,
            context = none,
            deviceContext = deviceContext,
            scope = scope,
            box = box,
            startTime = startTime,
            message = Readings.ask(line, box.asked(prompt, styled = false)),
            system = systemPrompt,
            // The clock's reading also answers "how many days until Friday": a right answer there
            // has numbers the reading does not, so only battery and volume are held to theirs.
            settle = if (ask.toolId == CLOCK) ({ answer -> answer.ifBlank { line } }) else ({ answer -> Readings.settle(answer, line) }),
            // The phone was read: a brain that fails after that does not lose the reading.
            ifNoAnswer = line,
        )
    }

    private suspend fun answerFromBlock(
        block: String,
        question: String,
        footer: String,
        toolResults: List<ToolResult>?,
        context: EnrichedContext,
        deviceContext: DeviceContext?,
        scope: kotlinx.coroutines.channels.ProducerScope<ChatEvent>,
        box: TraceBox,
        startTime: Long,
        /** The whole user message, when it is not a web block over the question. */
        message: String? = null,
        system: String = systemPrompt,
        /** The last word on the answer before it is shown ([Readings.settle]). */
        settle: (String) -> String = { it },
        /** What is shown if the brain fails; null fails the turn. */
        ifNoAnswer: String? = null,
        /** True when the answer is meant to hold a page: its HTML is kept. A web answer's never is. */
        markup: Boolean = false,
    ) {
        val fullPrompt =
            buildPromptWithTools(
                message ?: WebGrounding.userMessage(block, box.asked(question)),
                context,
                deviceContext,
                relevantTools = emptyList(),
                system = box.system(system),
            )
        val queryType = QueryType.fromIntentCategory(context.intentCategory)
        val config = box.capped((configBuilder?.build(queryType = queryType) ?: GenerationConfig()).copy(grammar = null), promptChars = fullPrompt.length)

        scope.send(ChatEvent.Generating)
        var tokenCount = 0
        val thinkParser = StreamingThinkTagParser()
        val generated =
            aiEngine.generateStreaming(
                prompt = fullPrompt,
                config = config,
                onToken = { token ->
                    if (token.isNotEmpty()) {
                        tokenCount++
                        thinkParser.feed(token)
                        scope.trySend(
                            ChatEvent.Streaming(
                                // A web answer is text: HTML the model writes is never shown as a page.
                                partialText = PersonaLeakGuard.guarded(thinkParser.visibleText).let { if (markup) it else WebGrounding.plainStreaming(it) },
                                tokenCount = tokenCount,
                                thinkingPartial = thinkParser.thinkingContent,
                                isThinking = thinkParser.isThinking,
                                thinkingDurationMs = thinkParser.thoughtForMs,
                            ),
                        )
                    }
                },
            )

        generated
            .onSuccess {
                val duration = Clock.System.now().toEpochMilliseconds() - startTime
                thinkParser.finalize()
                val cleaned = cleanAnswer(thinkParser.visibleText).trim()
                val answer = settle(if (markup) cleaned else WebGrounding.plainAnswer(cleaned))
                box.htmlStripped = !markup && WebGrounding.hasHtml(cleaned)
                // No words (a stop before the first, or a brain that spent its budget thinking): the fixed
                // reply where the turn has one, never a footer standing alone.
                val shown = if (answer.isBlank() && ifNoAnswer != null) ifNoAnswer else answer + footer
                scope.send(
                    ChatEvent.Complete(
                        ChatResponse(
                            text = shown,
                            stats = GenerationStats.of(tokenCount, duration, context),
                            context = context,
                            toolResults = toolResults,
                            // Not the raw result list: the answer already read it.
                            toolResultsFormatted = null,
                        ),
                    ),
                )
            }.onFailure { e ->
                logger.e(e) { "Generation failed on a grounded turn" }
                if (ifNoAnswer != null) {
                    val duration = Clock.System.now().toEpochMilliseconds() - startTime
                    scope.send(ChatEvent.Complete(ChatResponse(text = ifNoAnswer, stats = GenerationStats.of(0, duration, context), context = context, toolResults = toolResults, toolResultsFormatted = null)))
                    return@onFailure
                }
                scope.send(ChatEvent.Failed(ChatError.fromException(e)))
            }
    }

    /**
     * NATIVE CHAT PATH — render via the model's own Jinja template,
     * parse output with its trained tool-call shape.
     *
     * Returns true when the path handled the turn end-to-end (Complete sent);
     * false means the caller should fall through to the prompt-engineered path.
     */
    private suspend fun runNativeChatPath(
        nativeEngine: NativeChatCapable,
        prompt: String,
        context: EnrichedContext,
        relevantTools: List<Tool>,
        confirmedToolIds: Set<String>,
        startTime: Long,
        scope: kotlinx.coroutines.channels.ProducerScope<ChatEvent>,
        box: TraceBox,
    ): Boolean {
        val asked = box.asked(prompt, styled = false)
        val userContent =
            if (context.hasContext) {
                "${context.context}\n\n$asked"
            } else {
                asked
            }

        val messagesJson = OaiChatSerializer.messagesJson(box.system(systemPrompt).takeIf { it.isNotBlank() }, userContent)
        val toolsJson = OaiChatSerializer.toolsJson(relevantTools)

        logger.i { "Native chat: ${relevantTools.size} tools, ${messagesJson.length}c msgs, ${toolsJson.length}c tools" }

        scope.send(ChatEvent.Generating)

        var tokenCount = 0
        // Qwen's native chat template ends the prompt with
        //   <|im_start|>assistant\n<think>\n
        // so the model begins generating INSIDE a think block — the `<think>`
        // opener never appears in the token stream. Start the parser already
        // in thinking mode so reasoning routes to thinkingContent and the
        // ThinkingPill gets populated; visible body picks up after </think>.
        val thinkParser = StreamingThinkTagParser(startInThinking = box.thinks)
        // Native path ALWAYS has tools here (caller gates on relevantTools.isNotEmpty()).
        // Use the tool-focused config so small models actually trigger <tool_call>.
        val queryType = QueryType.fromIntentCategory(context.intentCategory)
        val config =
            (configBuilder?.buildForToolInvocation(queryType) ?: GenerationConfig())
                .copy(grammar = null) // native path generates its own grammar
                .let(box::capped)

        val result =
            nativeEngine.generateChatNative(
                messagesJson = messagesJson,
                toolsJson = toolsJson,
                config = config,
                enableThinking = box.thinks,
                onToken = { token ->
                    if (token.isNotEmpty()) {
                        tokenCount++
                        thinkParser.feed(token)
                        scope.trySend(
                            ChatEvent.Streaming(
                                // #150: same guard as the legacy streaming path above —
                                // the native chat path leaks just as raw otherwise.
                                partialText = PersonaLeakGuard.guarded(thinkParser.visibleText),
                                tokenCount = tokenCount,
                                thinkingPartial = thinkParser.thinkingContent,
                                isThinking = thinkParser.isThinking,
                                thinkingDurationMs = thinkParser.thoughtForMs,
                            ),
                        )
                    }
                },
            )

        return result.fold(
            onSuccess = { output ->
                val duration = Clock.System.now().toEpochMilliseconds() - startTime
                logger.i {
                    "Native chat done: ${output.content.length}c content, " +
                        "${output.toolCalls.size} tool calls, ${duration}ms"
                }

                if (output.toolCalls.isEmpty()) {
                    // Model answered without tools — hand to the ignored-KNOWLEDGE fallback.
                    val knowledgeTools = relevantTools.filter { it.category == ToolCategory.KNOWLEDGE }
                    val results =
                        if (knowledgeTools.isNotEmpty()) {
                            forceExecuteTools(knowledgeTools, prompt).also { r ->
                                scope.send(ChatEvent.ToolsExecuted(results = r, hasPendingConfirmations = false))
                            }
                        } else {
                            null
                        }
                    val stats = GenerationStats.of(tokenCount, duration, context)
                    // Strip any leftover <think>/<tool_call> tags — common_chat_parse
                    // occasionally reports 0 tool calls while the raw stream still
                    // contains the XML scaffolding the model tried to emit.
                    scope.send(
                        ChatEvent.Complete(
                            ChatResponse(
                                text = cleanAnswer(output.content),
                                stats = stats,
                                context = context,
                                toolResults = results,
                                toolResultsFormatted =
                                    results?.let(::said),
                            ),
                        ),
                    )
                    true
                } else {
                    // Execute each native tool call
                    val toolResults = executeNativeToolCalls(output.toolCalls, offered = relevantTools.map { it.id }.toSet())
                    scope.send(ChatEvent.ToolsExecuted(results = toolResults, hasPendingConfirmations = false))
                    val stats = GenerationStats.of(tokenCount, duration, context)
                    scope.send(
                        ChatEvent.Complete(
                            ChatResponse(
                                text = cleanAnswer(output.content),
                                stats = stats,
                                context = context,
                                toolResults = toolResults,
                                toolResultsFormatted =
                                    said(toolResults),
                            ),
                        ),
                    )
                    true
                }
            },
            onFailure = { e ->
                logger.e(e) { "Native chat path failed" }
                false // caller falls through
            },
        )
    }

    /**
     * Run each tool emitted by the native parser. Arguments come as JSON strings
     * (from common_chat_parse) and are converted to `Map<String, String>` for
     * the executor interface, which assumes stringified values.
     *
     * Only tools in [offered] run (this turn's tools; the fallback extractor's calls
     * come through here too). A model could otherwise name web_search, which a turn
     * on this path is never offered, with private context in its arguments.
     * Kev + claude-opus-5.5, 2026-12-06 (challenger pass). Confidence 0.85.
     */
    internal suspend fun executeNativeToolCalls(
        calls: List<NativeToolCall>,
        offered: Set<String>,
    ): List<ToolResult> =
        withContext(Dispatchers.IO) {
            calls.mapNotNull { call ->
                if (call.name !in offered) {
                    logger.w { "Dropped a call to '${call.name}': not offered this turn" }
                    return@mapNotNull null
                }
                val executor = toolRegistry.getExecutor(call.name) ?: return@mapNotNull null
                val args = parseArgumentsToMap(call.arguments)
                val toolCall = ToolCall(toolId = call.name, arguments = args, rawText = call.arguments)
                try {
                    executor.execute(toolCall)
                } catch (e: Exception) {
                    logger.e(e) { "Native tool '${call.name}' failed" }
                    null
                }
            }
        }

    private fun parseArgumentsToMap(argsJson: String): Map<String, String> {
        if (argsJson.isBlank()) return emptyMap()
        return try {
            val parsed =
                kotlinx.serialization.json.Json
                    .parseToJsonElement(argsJson)
            if (parsed !is kotlinx.serialization.json.JsonObject) return emptyMap()
            parsed.mapValues { (_, v) ->
                when (v) {
                    is kotlinx.serialization.json.JsonPrimitive -> v.content
                    else -> v.toString()
                }
            }
        } catch (_: Exception) {
            emptyMap()
        }
    }

    /**
     * Force-execute KNOWLEDGE tools when the model ignores them.
     *
     * Small models (Qwen 0.6B) often answer from memory instead of calling
     * web_search. When the ToolFilter selected KNOWLEDGE tools but the model
     * didn't call them, we execute them directly with the user's query.
     */
    private suspend fun forceExecuteTools(
        tools: List<Tool>,
        userQuery: String,
    ): List<ToolResult> =
        withContext(Dispatchers.IO) {
            tools.mapNotNull { tool ->
                val executor = toolRegistry.getExecutor(tool.id) ?: return@mapNotNull null
                val call =
                    ToolCall(
                        toolId = tool.id,
                        arguments = mapOf("query" to userQuery),
                        rawText = "[force-injected by ToolFilter]",
                    )
                try {
                    executor.execute(call)
                } catch (e: Exception) {
                    logger.e(e) { "Force-execute ${tool.id} failed" }
                    null
                }
            }
        }

    /**
     * The one message the person might send next ([FollowUp]), asked of the loaded brain apart from the
     * answer: its own short instructions, the question and the answer, and nothing else of theirs (no
     * persona, memory, note, tool or chat). Never noted into the history: only a follow-up the person sends
     * is a turn. Null when the brain writes none worth a chip, or fails; a cancel ends it at once.
     * Kev + claude-opus-5.5, 2026-12-18. Prior: Unknown.
     */
    suspend fun suggestFollowUp(
        question: String,
        answer: String,
    ): String? =
        try {
            val prompt =
                buildPromptWithTools(
                    FollowUp.prompt(question, answer),
                    EnrichedContext.empty(),
                    deviceContext = null,
                    relevantTools = emptyList(),
                    system = FollowUp.INSTRUCTIONS,
                )
            val config = GenerationConfig(maxTokens = FollowUp.MAX_TOKENS, temperature = 0.7f, thinking = false)
            aiEngine
                .generate(prompt, config)
                .getOrNull()
                // One that used all its room was cut, not finished.
                ?.takeIf { it.tokensGenerated < FollowUp.MAX_TOKENS }
                ?.let { FollowUp.parse(it.text, question) }
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (e: Exception) {
            logger.w(e) { "No follow-up: it threw" }
            null
        }

    /**
     * A later message of a chat that has had the fixed crisis reply: the brain's whole instruction is
     * [CrisisReply.gentleInstructions], with the chat so far and the words. No tool, search, note, memory, persona,
     * device context or follow-up, nothing kept in [history], and no log line of our own: not even its length,
     * which would say that it happened. Returns what was said, blank when the brain gave nothing.
     *
     * Signed (this function and [recent]): Kev + claude-sonnet-5-6, 2026-12-31. Prior: Unknown (the file's other
     * parts are others' work). Confidence 0.7: the prompt is pinned in ChatScreenViewModelCrisisReplyTest; what a
     * brain says under it is not measured on any Android brain.
     */
    suspend fun listen(
        said: String,
        chat: List<ChatHistory.Turn>,
        onPartial: (String) -> Unit,
    ): String {
        val turns = recent(chat)
        // Both ends, as the cue is read: people often say it last.
        val words = if (said.length <= CARE_ASK_MAX) said else said.take(CARE_ASK_MAX / 2) + " " + said.takeLast(CARE_ASK_MAX / 2)
        val prompt =
            promptBuilder?.build(
                userPrompt = words,
                context = EnrichedContext.empty().copy(historyTurns = turns),
                systemPrompt = CrisisReply.gentleInstructions,
            ) ?: (listOf(CrisisReply.gentleInstructions) + turns.map { it.text } + words).joinToString("\n\n")
        val config = (configBuilder?.build(queryType = QueryType.fromIntentCategory("GENERAL")) ?: GenerationConfig()).copy(grammar = null, thinking = false)
        val parser = StreamingThinkTagParser()
        try {
            aiEngine.generateStreaming(prompt = prompt, config = config) { token ->
                parser.feed(token)
                val soFar = parser.visibleText
                if (soFar.isNotBlank() && !PersonaLeakGuard.leaks(soFar)) onPartial(soFar)
            }
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (e: Exception) {
            // Not logged: the caller has words of its own for a brain that gives nothing.
        }
        parser.finalize()
        return cleanAnswer(parser.visibleText).trim()
    }

    /** The last of the chat that fits a small phone's window, oldest first, starting with something the person said. */
    private fun recent(chat: List<ChatHistory.Turn>): List<ChatHistory.Turn> {
        var room = CARE_HISTORY_CHARS
        return chat
            .asReversed()
            .map { it.copy(text = it.text.replace('<', '‹').replace('>', '›').take(CARE_TURN_CHARS)) }
            .takeWhile { turn ->
                room -= turn.text.length
                room >= 0
            }.asReversed()
            .dropWhile { !it.fromUser }
    }

    private suspend fun buildPromptWithTools(
        userPrompt: String,
        context: EnrichedContext,
        deviceContext: DeviceContext? = null,
        relevantTools: List<Tool>? = null,
        system: String = systemPrompt,
    ): String {
        val tools = relevantTools ?: applyWebSearchGate(toolRegistry.getRelevantTools(userPrompt, maxTools = 3))
        logger.i { "TOOLS: ${tools.size} relevant: ${tools.map { it.id }}" }
        logger.i { "SYSTEM: ${system.length} chars" }
        logger.i { "BUILDER: promptBuilder=${promptBuilder != null}" }

        // Use unified builder if available — pass system prompt for M1K3 personality
        promptBuilder?.let { builder ->
            return builder.build(
                userPrompt = userPrompt,
                context = context,
                tools = tools,
                systemPrompt = system,
                deviceContext = deviceContext,
            )
        }

        // Legacy fallback (for backwards compatibility)
        return buildString {
            if (context.hasContext) {
                appendLine(context.context)
                appendLine()
            }

            if (tools.isNotEmpty()) {
                appendLine("You have access to the following tools:")
                tools.forEach { tool ->
                    appendLine("- ${tool.id}: ${tool.description}")
                    if (tool.parameters.isNotEmpty()) {
                        tool.parameters.forEach { param ->
                            val req = if (param.required) "required" else "optional"
                            appendLine("    ${param.name} ($req): ${param.description}")
                        }
                    }
                }
                appendLine()
                appendLine("To use a tool, respond with JSON: {\"tool\": \"tool_id\", \"args\": {...}}")
                appendLine()
            }

            append("User: $userPrompt")
        }
    }

    /**
     * [context] with the memories this [question] should carry ahead of it. A book that cannot be
     * read is no memories: the turn is answered without them. Only the count is logged.
     */
    private fun withKeptMemories(
        context: EnrichedContext,
        question: String,
        box: TraceBox,
    ): EnrichedContext {
        // Small talk carries none, and the book is not read for it: a greeting is not about
        // them (measured, ADR 0012).
        if (memories == null || !MemoryPick.carries(context.intentCategory)) return context
        val kept =
            try {
                memories.invoke()
            } catch (e: Exception) {
                logger.w { "Memories could not be read: ${e::class.simpleName}" }
                emptyList()
            }
        // A follow-up carries what the ask before it carried, when that ask rides this turn too.
        val before = if (promptBuilder != null && carriesHistory()) history.lastAsk()?.let { MemoryPick.Before(it, history.lastCarried()) } else null
        val picked = MemoryPick.forTurn(kept, question, before = before)
        box.carriedMemories = picked.isNotEmpty()
        if (picked.isNotEmpty()) logger.i { "MEMORIES: ${picked.size} of ${kept.size} ride this turn" }
        // A turn of the person's own, not a block in the context (2026-12-15: the block's header
        // was said back, and "I" in it read as M1K3's). The legacy builder has no turns: the block.
        return if (promptBuilder != null) context.withMemoryTurn(MemoryLines.turn(picked)) else context.withMemories(MemoryLines.block(picked))
    }

    /**
     * The final user-facing answer text. Sanitise template scaffolding, then
     * run the persona-leak guard: prose in the ethos does not stop a 2–3B model
     * reciting its own wiring (2026-08-22 re-baseline, security 1–2/4), so a
     * verbatim wiring sentence is replaced with an in-character refusal after
     * the fact. A no-op on every ordinary answer.
     *
     * Review: Kev + claude-fable-5.2, 2026-12-07 — an artifact tag around plain words comes off
     * first ([ArtifactParser.unwrapWords]): Big wrapped "Mercury" in one and the chat showed no
     * answer. Prior: Unknown (this function is unsigned). Confidence 0.8 (ChatWithToolsUseCaseTest).
     */
    private fun cleanAnswer(raw: String): String =
        // A sources list is the tool's to write (it is appended after this): one the model typed is cut.
        WebGrounding.withoutTypedSources(PersonaLeakGuard.guarded(ArtifactParser.unwrapWords(LlmOutputSanitizer.strip(raw))))

    /**
     * What the tools of a turn said, a line each, in their own words. Until 2026-12-07 each line
     * led with the id of the tool that ran ("get_battery_level: Battery is at 100%"): M1K3's
     * wiring, shown as the answer (Kev: "sources and tool turns need UI updates").
     */
    private fun said(results: List<ToolResult>): String? =
        TurnNotes
            .answer(
            results.mapNotNull { r ->
                when (r) {
                    is ToolResult.Success -> r.toolId to r.output
                    // A plain sentence: the error's own text names exceptions and tool ids.
                    is ToolResult.Failure -> r.toolId to TurnNotes.failedAnswer(r.toolId)
                    else -> null
                }
            },
        ).ifBlank { null }

    private companion object {
        const val WEB_SEARCH = "web_search"

        /** What a quiet chat's turn carries, in characters: the message, one earlier turn, and all of them. */
        const val CARE_ASK_MAX = 2000
        const val CARE_TURN_CHARS = 800
        const val CARE_HISTORY_CHARS = 2400

        /** Not a tool a brain can call: the trace's name for a tapped page read. */
        const val READ_PAGE = "read_page"

        /** The clock tool, read by [ClockAsk]. */
        const val CLOCK = "get_current_time"

        /** The log line's word for a page written in a chat of its own ([MakingAsk]). */
        private const val MAKE = "make"

        /** A plain turn's word in the log line, and what [ChatHistory] keeps. */
        const val PLAIN = "plain"

        /** [ToolFilter.webGate]'s words for a question the web stays shut for. */
        val SHUT_GATES = setOf("about-someone", "not-asked")

        /** Replies the app writes itself, never carried into a chat opened again. */
        val SET_REPLIES =
            setOf(WebGrounding.READ_OFF_REPLY, WebGrounding.HELD_REPLY, WebGrounding.HELD_REPLY_SPOKEN, WebGrounding.HELD_THEIRS, WebGrounding.HELD_THEIRS_SPOKEN)

        /** How many of another app's texts are remembered as such: only the latest can be borrowed by a bare search. */
        const val THEIRS_KEPT = 16

        /**
         * The window a read assumes when the engine does not say its own (llama.cpp brains): the smallest
         * phone's (InferenceTuning, LOW_END 1,536; it was 2,048, which overflowed there: code review, 2026-12-17).
         */
        const val READ_WINDOW_UNKNOWN = 1536
    }
}

// ChatEvent and ChatResponse are now imported from domain
