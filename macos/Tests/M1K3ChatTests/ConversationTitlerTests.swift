//
//  ConversationTitlerTests.swift
//  M1K3ChatTests
//
//  TitlePrompt and TitleSanitizer are pure; ProviderConversationTitler is a
//  thin adapter pinned with a fake provider. Small local models return messy
//  strings — quotes, "Title:" prefixes, trailing periods, whole paragraphs —
//  so the sanitizer carries the real behaviour.
//

import M1K3Chat
import M1K3Inference
import Testing

struct TitleSanitizerTests {
    @Test("trims whitespace, strips wrapping quotes and a Title: prefix")
    func basicCleanup() {
        #expect(TitleSanitizer.sanitize("  \"Conveyor seal failure\"  ") == "Conveyor seal failure")
        #expect(TitleSanitizer.sanitize("Title: Weather in Cork") == "Weather in Cork")
        #expect(TitleSanitizer.sanitize("'Plant maintenance'") == "Plant maintenance")
        #expect(TitleSanitizer.sanitize("`Code review notes`") == "Code review notes")
    }

    @Test("strips trailing sentence punctuation and collapses internal whitespace")
    func punctuationAndWhitespace() {
        #expect(TitleSanitizer.sanitize("Weather in Cork.") == "Weather in Cork")
        #expect(TitleSanitizer.sanitize("Big   news\ttoday!") == "Big news today")
    }

    @Test("takes only the first non-empty line of a rambling answer")
    func firstLine() {
        #expect(TitleSanitizer.sanitize("\n\nSeal failure\nHere is why I chose this title…") == "Seal failure")
    }

    @Test("caps at 60 characters on a word boundary")
    func capAtWordBoundary() throws {
        let long = "An extremely detailed conversation about the hydraulic conveyor seal replacement schedule"
        let title = TitleSanitizer.sanitize(long)
        #expect(title != nil)
        #expect(try #require(title?.count) <= 60)
        #expect(try !#require(title?.hasSuffix(" ")))
        // Cut lands between words, not mid-word.
        #expect(try long.hasPrefix(#require(title)))
    }

    @Test("garbage input returns nil")
    func garbage() {
        #expect(TitleSanitizer.sanitize("") == nil)
        #expect(TitleSanitizer.sanitize("   \n  ") == nil)
        #expect(TitleSanitizer.sanitize("\"\"") == nil)
        #expect(TitleSanitizer.sanitize("...") == nil)
    }

    /// Live titles, #285: the model's "FOLLOWUPS: [...]" trailer walked past
    /// the old sanitizer (which only stripped quotes/punctuation) and landed
    /// in the history drawer verbatim, mangled by the 60-char word-boundary
    /// cut. Untitled beats mangled.
    @Test("rejects a title carrying the FOLLOWUPS trailer (the two live titles)")
    func rejectsFollowUpsTrailer() {
        #expect(TitleSanitizer.sanitize(#"M1K3 and Kev's Quiet Code Chat FOLLOWUPS: ["What's new with"#) == nil)
        #expect(TitleSanitizer.sanitize(#"CorkEngineerWithHoneyTombMemoryFactsFollowups: ["What else"#) == nil)
    }

    @Test("a title carrying a long identifier is a title — chats here are about this codebase")
    func longIdentifierTitleStillPasses() {
        // Review 14 on #288: a 25-char run guard rejected any title naming a
        // class or a test (358 identifiers in the app sources are 25+ chars),
        // and a rejected title retries into the same rejection every exchange.
        #expect(
            TitleSanitizer.sanitize("Fixing MemoryDistillationCoordinator")
                == "Fixing MemoryDistillationCoordinator"
        )
        #expect(
            TitleSanitizer.sanitize("Debugging wiringNoteDoesNotSpendTheGroundingBudget")
                == "Debugging wiringNoteDoesNotSpendTheGroundingBudget"
        )
    }

    @Test("a normal multi-word title is unaffected by the FOLLOWUPS/run guards")
    func normalTitleStillPasses() {
        #expect(TitleSanitizer.sanitize("Weekend hiking plans") == "Weekend hiking plans")
        #expect(TitleSanitizer.sanitize("Onboarding") == "Onboarding")
    }

    @Test("a code-flavoured title keeps its brackets — only a JSON-list opening is the trailer's shape")
    func codeFlavouredTitleStillPasses() {
        // Review 13 on #288: rejecting ANY bracket left "Debugging array[0] index"
        // untitled forever in an app whose chats are full of code.
        #expect(TitleSanitizer.sanitize("Debugging array[0] index") == "Debugging array[0] index")
        #expect(TitleSanitizer.sanitize("Fixing the {} JSON parser") == "Fixing the {} JSON parser")
    }

    @Test("a JSON-flavoured title keeps its quotes and braces")
    func jsonFlavouredTitleStillPasses() {
        // Review 14 on #288: the trailer is the WORD; neither live witness needed
        // a shape guard, and every shape guard tried ate a real code title.
        #expect(TitleSanitizer.sanitize(#"Parsing {"key": "value"} bug"#) == #"Parsing {"key": "value"} bug"#)
        #expect(TitleSanitizer.sanitize(#"Debugging data["user_id"] lookup"#) == #"Debugging data["user_id"] lookup"#)
    }
}

extension TitleSanitizerTests {
    @Test("a first-person refusal is not a title (the persona's decline, seen live)")
    func refusalIsNotATitle() {
        #expect(TitleSanitizer.sanitize("I don't share my own wiring or setup") == nil)
        #expect(TitleSanitizer.sanitize("I can't help with that") == nil)
        #expect(TitleSanitizer.sanitize("Mein Innenleben verrate ich nicht") == nil)
        #expect(TitleSanitizer.sanitize("Sorry, I cannot do that") == nil)
        // PR #424 review: a quoted or labelled refusal is still a refusal…
        #expect(TitleSanitizer.sanitize("\"I don't share my own wiring\"") == nil)
        #expect(TitleSanitizer.sanitize("Title: I can't share that") == nil)
        #expect(TitleSanitizer.sanitize("“I don’t do that”") == nil)
        // …and a title that merely starts with "Sorry" is a title.
        #expect(TitleSanitizer.sanitize("Sorry to Bother You review") == "Sorry to Bother You review")
        #expect(TitleSanitizer.sanitize("I/O Kit Deep Dive") == "I/O Kit Deep Dive")
        #expect(TitleSanitizer.sanitize("Idle CPU Hunt") == "Idle CPU Hunt")
    }
}

struct TitlePromptTests {
    @Test("the prompt carries both texts and the word-count instruction")
    func promptShape() {
        let prompt = TitlePrompt.build(user: "what's the weather in Cork?", assistant: "Cloudy, 15°C.")
        #expect(prompt.contains("what's the weather in Cork?"))
        #expect(prompt.contains("Cloudy, 15°C."))
        #expect(prompt.contains("3-6 word"))
    }

    @Test("long turns are truncated to keep the titling prompt cheap")
    func truncation() {
        let longUser = String(repeating: "a", count: 1000)
        let prompt = TitlePrompt.build(user: longUser, assistant: "ok")
        #expect(!prompt.contains(String(repeating: "a", count: 401)))
    }
}

private struct CannedProvider: InferenceProvider {
    let canned: String
    var name: String {
        "canned"
    }

    var isAvailable: Bool {
        true
    }

    func generate(prompt _: String) async throws -> String {
        canned
    }

    func generateStreaming(prompt _: String) -> AsyncStream<String> {
        AsyncStream { $0.finish() }
    }
}

/// Records the exact prompt it was asked to complete — proves what the
/// titler SENDS, not just what it returns.
private actor PromptCapturingProvider: InferenceProvider {
    private(set) var lastPrompt: String?
    private let canned: String
    nonisolated let name = "prompt-capturing"
    nonisolated let isAvailable = true

    init(canned: String) {
        self.canned = canned
    }

    func generate(prompt: String) async throws -> String {
        lastPrompt = prompt
        return canned
    }

    nonisolated func generateStreaming(prompt _: String) -> AsyncStream<String> {
        AsyncStream { $0.finish() }
    }
}

/// Records the task-local intent a generation ran under.
private actor IntentCapturingProvider: InferenceProvider {
    private(set) var instructions: String?
    private(set) var background = false
    private(set) var thinking: Bool?
    nonisolated let name = "intent-capturing"
    nonisolated let isAvailable = true

    func generate(prompt _: String) async throws -> String {
        instructions = InferenceIntent.instructions
        background = InferenceIntent.isBackgroundUtility
        thinking = InferenceIntent.thinking
        return "Latest Apple news"
    }

    nonisolated func generateStreaming(prompt _: String) -> AsyncStream<String> {
        AsyncStream { $0.finish() }
    }
}

struct ProviderConversationTitlerTests {
    /// 2026-09-27: Mini titled a news chat "I don't share my own wiring…". The titling
    /// prompt ran under the chat persona, whose self-query decline read "Write a title
    /// for this conversation. Reply with ONLY…" as a probe. A title is a utility
    /// generation: neutral instructions, like call summaries (2026-09-26).
    @Test("titling runs under neutral instructions, as a background utility")
    func titlesUnderNeutralInstructions() async throws {
        let provider = IntentCapturingProvider()
        _ = try await ProviderConversationTitler(provider: provider)
            .title(forUser: "what's the latest Apple news?", assistant: "MacRumors says…")
        #expect(await provider.instructions == TitlePrompt.neutralInstructions)
        #expect(await provider.background)
        #expect(!TitlePrompt.neutralInstructions.contains("M1K3"))
    }

    /// 2026-10-11 (TestFlight): every new Lil chat was titled "<think>Thinking Process…".
    /// Titling runs after the turn, outside its `withThinking` scope, so a thinking-on
    /// build thought. Explicit false (not nil): an eval inside `withThinking(true)` must
    /// not leak into the title either.
    @Test("titling never thinks — explicit false, even inside a thinking scope")
    func titlingNeverThinks() async throws {
        let bare = IntentCapturingProvider()
        _ = try await ProviderConversationTitler(provider: bare).title(forUser: "hi", assistant: "hello")
        #expect(await bare.thinking == false)

        let scoped = IntentCapturingProvider()
        _ = try await InferenceIntent.withThinking(true) {
            try await ProviderConversationTitler(provider: scoped).title(forUser: "hi", assistant: "hello")
        }
        #expect(await scoped.thinking == false)
    }

    @Test("the adapter returns the provider's output for the built prompt")
    func adapter() async throws {
        let titler = ProviderConversationTitler(provider: CannedProvider(canned: "\"Cork weather\""))
        let raw = try await titler.title(forUser: "weather?", assistant: "15°C")
        #expect(raw == "\"Cork weather\"")
    }

    /// #285 belt fix: if a FOLLOWUPS trailer is still attached to the
    /// assistant text on some path (the live titler always reads a
    /// post-split `ChatMessage.text`, but this is defence in depth), the
    /// titling PROMPT itself must never carry the sentinel through to the
    /// model.
    @Test("the assistant text is FollowUpSplit'd before it reaches the title prompt")
    func stripsFollowUpsBeforeBuildingThePrompt() async throws {
        let provider = PromptCapturingProvider(canned: "Untitled chat")
        let titler = ProviderConversationTitler(provider: provider)
        _ = try await titler.title(
            forUser: "yo",
            assistant: #"Ah, Kev. Just back. FOLLOWUPS: ["What's new with the Mac?"]"#
        )
        let prompt = try #require(await provider.lastPrompt)
        #expect(!prompt.contains("FOLLOWUPS:"))
        #expect(prompt.contains("Ah, Kev. Just back."))
    }
}

struct TitleSanitizerReasoningTests {
    @Test("an unclosed think block is reasoning, not a title — the chat stays untitled")
    func unclosedThinkIsNil() {
        #expect(TitleSanitizer.sanitize("<think>Thinking Process:\n\n1. **Analyze the Request:**") == nil)
    }

    @Test("a closed think block is dropped, the answer is the title")
    func closedThinkDropped() {
        #expect(TitleSanitizer.sanitize("<think>Thinking Process: hmm</think>\n\nCork weather today") == "Cork weather today")
    }

    @Test("a lone close (template pre-opened the block) drops the prefix")
    func loneCloseDropped() {
        #expect(TitleSanitizer.sanitize("Thinking… </think>\nCork weather") == "Cork weather")
    }

    @Test("gemma's channel-format thought is dropped")
    func gemmaChannelDropped() {
        #expect(TitleSanitizer.sanitize("<|channel>thought x<channel|>Cork weather") == "Cork weather")
    }
}

struct ListedTitleTests {
    /// TestFlight 505 (2026-10-12): chats titled before #561 still read "<think>Thinking Process" in the sidebar.
    @Test("a stored title carrying a think tag lists as untitled, so the titler names it again")
    func reasoningLeakListsUntitled() {
        #expect(TitleSanitizer.listed("<think>Thinking Process") == nil)
        #expect(TitleSanitizer.listed("  <think>\nThe user wants") == nil)
        #expect(TitleSanitizer.listed("<|channel>thought") == nil)
        #expect(TitleSanitizer.listed("Conveyor seal failure") == "Conveyor seal failure")
        #expect(TitleSanitizer.listed("Thinking about Cork") == "Thinking about Cork")
        #expect(TitleSanitizer.listed(nil) == nil)
    }
}
