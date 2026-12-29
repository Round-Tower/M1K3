//
//  ToolNeedRouterTests.swift
//  M1K3ChatTests
//
//  The tool router's pure math, its fail-open language gate (every length ×
//  signal × confidence cell pinned across the PR #414 review rounds), the
//  shipping weights over the real embedder on fixtures they never trained on,
//  and the one gate both shells read.
//
//  Signed: Kev + claude-opus-5-5, 2026-09-26, Confidence 0.85. Prior: Unknown.
//  Review: Kev + claude-opus-5-5, 2026-10-17 — pins #622's held-out rig lines: thanks and news go tool-free,
//  past-session look-backs keep their tools. Confidence 0.8 (the OS sentence embedding can shift scores).
//  Review: Kev + claude-opus-5-5, 2026-09-27 — `routeSeesThroughFacades`: the Mac responder holds
//  the app's RuntimeInferenceProvider, which the route never saw through (build 373 shipped
//  with the router dead on the Mac). A runtime-shaped façade pins it. Confidence 0.9.
//  Review: Kev + claude-opus-5.5, 2026-11-02 — `embeddingResolvesLate` / `nonEnglishSkipsTheLookup`: a
//  missing embedding is asked for again on the next turn and kept once found. Confidence 0.85.
//  Review: Kev + claude-opus-5.5, 2026-11-02 — `isContentFree` tables both ways and a pin that no eval prompt reads as
//  content-free. Confidence 0.85.
//

import Foundation
@testable import M1K3Chat
@testable import M1K3Eval
import M1K3Inference
import NaturalLanguage
import Synchronization
import Testing

/// The per-turn tool router (Kev, 2026-09-26): a live A/B measured Mini's chat
/// turn at 51.5 s with the tool palette and 13.4 s without, so a turn that
/// needs no tool should not pay for them. The router is a logistic layer over
/// Apple's built-in sentence embedding (scratch/laya-spike FINDINGS, round 3),
/// and it fails OPEN: anything it can't read keeps the tools.
struct ToolNeedRouterTests {
    @Test("fails open: no embedding, a wrong-sized one, or a non-finite score keeps the tools")
    func failsOpen() {
        #expect(ToolNeedRouter.verdict(for: "hello", embed: { _ in nil }) == .tools)
        #expect(ToolNeedRouter.verdict(for: "hello", embed: { _ in [0.1, 0.2] }) == .tools)
        #expect(ToolNeedRouter.verdict(probability: nil) == .tools)
        #expect(ToolNeedRouter.verdict(probability: .nan) == .tools)
    }

    @Test("the threshold splits the verdict: at or above keeps the tools")
    func threshold() {
        let t = ToolNeedRouterWeights.threshold
        #expect(ToolNeedRouter.verdict(probability: t) == .tools)
        #expect(ToolNeedRouter.verdict(probability: t - 0.001) == .chat)
        #expect(ToolNeedRouter.verdict(probability: 1) == .tools)
        #expect(ToolNeedRouter.verdict(probability: 0) == .chat)
    }

    @Test("probability is the logistic of the L2-normalised dot product")
    func probabilityMath() throws {
        let dimension = ToolNeedRouterWeights.weights.count
        #expect(dimension == 512)
        // A zero vector has no direction: fail open rather than divide by zero.
        #expect(ToolNeedRouter.probability([Double](repeating: 0, count: dimension)) == nil)
        // Scaling the input must not change the score (the vector is normalised).
        var unit = [Double](repeating: 0, count: dimension)
        unit[0] = 1
        let p1 = try #require(ToolNeedRouter.probability(unit))
        let p2 = try #require(ToolNeedRouter.probability(unit.map { $0 * 7 }))
        #expect(abs(p1 - p2) < 1e-12)
        let z = ToolNeedRouterWeights.weights[0] + ToolNeedRouterWeights.bias
        #expect(abs(p1 - 1 / (1 + exp(-z))) < 1e-12)
    }

    /// Kev's iPhone, 2026-11-02: the embedding asset isn't ready at launch ("Unable to locate
    /// Asset for sentence embedding model"), and a moment later it is. The gate cached that first
    /// nil for the process, so every turn read `tools p=none` and the picker ran on small talk.
    @Test("an embedding missing at launch is asked for again on the next turn, then kept")
    func embeddingResolvesLate() {
        let attempts = Mutex(0)
        let embedder = NLSentenceEmbedder {
            let attempt = attempts.withLock { count in
                count += 1
                return count
            }
            guard attempt > 1 else { return nil }
            return { _ in [1, 0, 0] }
        }
        #expect(embedder.vector("What's up, kid? How are you keeping?") == nil)
        #expect(embedder.vector("What's up, kid? How are you keeping?") == [1, 0, 0])
        #expect(embedder.vector("What's the latest in tech news?") == [1, 0, 0])
        #expect(attempts.withLock { $0 } == 2, "found once, the embedding is kept: no lookup per turn")
    }

    @Test("a turn that doesn't read as English never asks for the embedding")
    func nonEnglishSkipsTheLookup() {
        let attempts = Mutex(0)
        let embedder = NLSentenceEmbedder {
            attempts.withLock { $0 += 1 }
            return { _ in [1] }
        }
        #expect(embedder.vector("Busca mi correo electrónico de ayer, por favor") == nil)
        #expect(attempts.withLock { $0 } == 0)
    }

    @Test("a word or a phrase in another language is chat, whatever the gate scores", arguments: [
        "how do you say good morning in French?", "Translate \u{201C}thank you\u{201D} into Japanese", "German for \u{201C}I\u{2019}m running late\u{201D}",
        "What\u{2019}s the Dutch word for bicycle?", "Give me \u{201C}please sit down\u{201D} in Mandarin", "what does bonjour mean in English?", "say no worries in Portuguese", "translate good morning to french", "translate the phrase see you later into Irish",
        "what's 'cheese' in Irish",
    ])
    func wordsInALanguage(_ text: String) {
        #expect(ToolNeedRouter.decide(for: text) { _ in nil }.verdict == .chat)
    }

    @Test("a lookup that names a language keeps its tools", arguments: [
        "give me the weather in Spanish", "What\u{2019}s the latest news from France?", "Can you translate this entire website into English?",
        "what does my note say in French?", "Translate the attached Spanish contract document to English", "German for beginners", "What is the capital of Portugal?",
        "what is the weather like in Irish", "Thai for dinner near me", "Italian for tonight, somewhere open", "Chinese for takeout", "Polish for the table", "Translate today\u{2019}s headlines into Spanish",
        "Translate the latest BBC story into French", "Translate tonight's TV listings into German", "Translate the lease I uploaded into English",
        "What did I say about the budget in English?", "What does my calendar say for Friday in English?", "Translate my calendar entry for Friday into French",
        "translate the text message I just got from my landlord in English", "Find the attachment the client sent and translate it into French", "https://example.com translate to French", "Find English subtitles for this Korean film",
    ])
    func lookupsThatNameALanguage(_ text: String) {
        #expect(ToolNeedRouter.decide(for: text) { _ in nil }.verdict == .tools)
    }

    @Test("asked to make something, an unsure gate says chat", arguments: [
        "Write a polite email asking for an extension", "Give me a 20 minute beginner workout at home",
        "can you proofread a text message for me", "give me five dinner ideas", "I need you to write a short poem about the sea",
    ])
    func makingIsWork(_ text: String) {
        #expect(ToolNeedRouter.asksToMakeSomething(text))
    }

    @Test("made from something that has to be looked up, it keeps the gate's answer", arguments: [
        "Suggest a good time to go for a run based on today's air quality index", "Write a summary of today's news", "make a packing list for tomorrow's weather",
        "write a script that renames my files", "Help me write a bio of the current Prime Minister", "Give me the opening hours of the local pool",
        "Create a study guide based on the syllabus I uploaded", "write up what we talked about", "Plan my day", "Give me my agenda", "Suggest a time for the meeting with Tom", "Create a contact for Jane",
        "Make a list of my tasks", "Give me directions to the airport", "Give me the population of Ireland", "Give me the lyrics to Bohemian Rhapsody",
        "Write a reply to the email from Sam", "make a list of the tallest buildings in dubai", "Draft a caption mentioning how many awards Adele has won",
        "design a menu based on the recipes in my dinner ideas note", "suggest a dinner spot in dublin", "plan a date night in cork", "suggest a lunch place",
        "give me names of good restaurants", "write a poem about Keanu Reeves", "give me the names of the beatles", "why is the sky blue", "how do I make bread",
    ])
    func makingFromALookup(_ text: String) {
        #expect(!ToolNeedRouter.asksToMakeSomething(text))
    }

    @Test("a sure gate is never overruled")
    func aSureGateStands() {
        // No vector: the gate can't score it, and that means tools.
        #expect(ToolNeedRouter.decide(for: "Write a polite email asking for an extension") { _ in nil }.verdict == .tools)
    }
}

/// The shipping weights over the real embedder, scored on the eval fixtures the
/// weights were NOT trained on. Needs Apple's English sentence embedding.
@Suite(.enabled(if: NLEmbedding.sentenceEmbedding(for: .english) != nil))
struct ToolNeedRouterFixtureTests {
    private let embedder = NLSentenceEmbedder()

    @Test("every tool-use fixture keeps its tools (a miss would hide the tool it needs)")
    func toolAsksKeepTools() {
        let misses = ChatEvalFixtures.toolUse.filter {
            ToolNeedRouter.verdict(for: $0.prompt, embed: embedder.vector) != .tools
        }
        #expect(misses.isEmpty, "routed to chat: \(misses.map(\.id))")
    }

    @Test("a real share of plain chat goes tool-free (the point of the router)")
    func chatGoesToolFree() {
        let chat = ChatEvalFixtures.openChat + ChatEvalFixtures.humour + ChatEvalFixtures.worldKnowledge
        let free = chat.filter { ToolNeedRouter.verdict(for: $0.prompt, embed: embedder.vector) == .chat }
        // Spike, frozen threshold: 28/74 of all no-tool fixtures. Chat-shaped kinds sit
        // higher; the floor pins "the router does something", not a tuned number.
        #expect(free.count * 4 >= chat.count, "only \(free.count)/\(chat.count) chat fixtures went tool-free")
    }

    /// #622: a question that points back at this conversation is answered from it, never a tool's
    /// output, when the chat has history. Not one tool-use fixture may trip it.
    @Test("no tool-use fixture reads as pointing back at the chat")
    func toolAsksNeverPointBack() {
        let tripped = ChatEvalFixtures.toolUse.filter { ToolNeedRouter.pointsBackInChat($0.prompt) }
        #expect(tripped.isEmpty, "tripped: \(tripped.map(\.prompt))")
    }

    /// Kev's iPhone, 2026-11-02: after a story offer, "Yes. Please." scored tools and Apple's
    /// picker, which reads only this message, invented a New York weather search. A reply made only
    /// of yes, no, thanks, praise and fillers carries nothing for a tool to read.
    @Test("a reply of only yes, no, thanks or praise is content-free", arguments: [
        "Yes. Please.", "yes please", "ok", "Ok, thanks", "No thanks", "no ta", "do it later", "Great, thanks",
        "That's ok", "That'd be lovely", "Cheers Mike", "go on so", "Sí, claro", "oui, merci", "Sea", "mhm",
        "👍", "👍👍", "👍🏽", "🙌🏿", "Yes!!", "  yeah  ", "Ah no, go on", "Thank you so much", "yeah sound", "fire away",
        "that's all, ta", "ja, gerne", "Night!",
    ])
    func contentFree(_ reply: String) {
        #expect(ToolNeedRouter.isContentFree(reply))
    }

    /// Any word off the list keeps today's route: a miss costs nothing, and "again", "more",
    /// "next" and "another" want a fresh read.
    @Test("a reply with anything else in it is not content-free", arguments: [
        "yes, Cork", "do it again", "more", "next", "another one", "what time is it?", "tell me more",
        "yes and the weather in Paris", "the sea", "🍿", "", "   ", "?", "Thanks for the news about Cork",
        "hit me with a joke", "yeah check", "sound effects", "done for tonight?", "ja, mach das",
    ])
    func notContentFree(_ reply: String) {
        #expect(!ToolNeedRouter.isContentFree(reply))
    }

    @Test("no eval prompt reads as content-free")
    func evalPromptsAreNeverContentFree() {
        let tripped = ChatEvalFixtures.all.filter { ToolNeedRouter.isContentFree($0.prompt) }
        #expect(tripped.isEmpty, "tripped: \(tripped.map(\.prompt))")
    }

    @Test("questions about what was said in this chat point back", arguments: [
        "What did you say about names earlier?",
        "Who did I say is coming to stay, and why does that matter for the cat?",
        "What was the name you suggested a minute ago?",
        "Can you repeat what you just said?",
        "What did you say just now?",
        "What was that name you mentioned earlier today?",
        "What did you mean by that?",
        "Which one did you recommend?",
        // Kev's iPhone soak, 2026-11-29 (LFM3 as Pocket): each went to a tool (datetime twice, web_search) and
        // answered off the chat. Kept narrow on the challenger's read: a demonstrative or "your", never a bare "the".
        "What did I ask you first in this chat?",
        "Which of those needs the least preparation?",
        "Now explain it to a biology student, in one paragraph.",
        "What was the first thing I asked you in this conversation?",
        "Which of these would suit a beginner?",
        "Summarise your answer in one line.",
        "Rewrite that in plain English.",
        "Can you translate your story into Irish?",
        "give that ending a twist",
    ])
    func pointsBack(question: String) {
        #expect(ToolNeedRouter.pointsBackInChat(question))
    }

    @Test("past sessions and the user's stores do not", arguments: [
        "What did we talk about yesterday?",
        "What did you say last week about the garage?",
        "What did I tell you on Monday?",
        "Search my notes for what I said about the boiler.",
        "What did I say in the meeting recording?",
        "Check my calendar for what I told Anna.",
        "What's the weather in Cork tomorrow?",
        "Thanks Mike, that's really helpful.",
        // Challenger, 2026-10-17: everyday requests whose verbs read like a look-back.
        "Can you tell me the weather in Cork?",
        "Could you tell me the time?",
        "Can you recommend a podcast?",
        "Can you suggest somewhere to eat near me?",
        "Can you call my mum?",
        "I told you to set a timer.",
        "What's the latest on what you told me about the election?",
        "We talked about booking flights, what are prices now?",
        // Code review, 2026-10-17: acting on what was said, corrections, and do-you-recommend asks.
        "Open the link you mentioned.",
        "Play the song you recommended.",
        "Set a timer for the length you mentioned.",
        "Remind me about what you suggested.",
        "Add what we discussed to my list.",
        "No, I meant Cork, Ireland. What's the weather there?",
        "You said it would be sunny. Will it rain this weekend?",
        "What laptop do you recommend?",
        "Which restaurants near me do you recommend?",
        // Challenger, 2026-11-29: a chat verdict drops the knowledge excerpts too (#430), so a store read
        // that looks like a back-reference would answer ungrounded. A bare "the" never counts.
        "What's the answer to question 4 on the worksheet?",
        "What's the code for the Wi-Fi?",
        "Is milk on the list?",
        "What does the paragraph on page 4 of my thesis say?",
        "I asked my landlord for the deposit back, what are my rights?",
        "Remind me what the plan is at 5pm.",
        "Remind me which of those to buy when I'm at the shop.",
        "Remind me what the fox did in the story.",
        "Which of these laptops is cheapest right now?",
        "Find that recipe I saved.",
        "Summarise that photo I took this morning.",
        "Translate that screenshot for me.",
        "Explain that article in my documents.",
        "I asked you to set an alarm for seven.",
        // Pre-push review, 2026-11-29: a find or a check reads something; an "is any of them open" wants hours.
        "Find that recipe.",
        "Check your plan against my diary.",
        "Is any of them open?",
    ])
    func doesNotPointBack(question: String) {
        #expect(!ToolNeedRouter.pointsBackInChat(question))
    }

    /// #622: lines the voice rig sent to tools, held out of training. Thanks, news and a plain question
    /// sit near 0.05–0.10 against a ~0.32 threshold; the look-backs at a past session sit near 0.87.
    @Test("mid-conversation turns go tool-free; look-backs at a past session keep their tools", arguments: [
        ("Thanks Mike, that's really helpful.", ToolNeedRouter.Verdict.chat),
        ("My sister Rachel is coming to stay next month, and she's really allergic to cats.", .chat),
        ("Do cats really need a scratching post?", .chat),
        ("What did we talk about yesterday?", .tools),
        ("Mike, what's on my calendar tomorrow?", .tools),
    ])
    func conversationalTurns(prompt: String, verdict: ToolNeedRouter.Verdict) {
        #expect(ToolNeedRouter.verdict(for: prompt, embed: embedder.vector) == verdict)
    }

    /// Challenger review, 2026-09-26: NLLanguageRecognizer reads "hi" as Catalan,
    /// "lol" as Dutch, "ok cool" as Polish, so a strict dominant-language gate sent
    /// the easiest chat turns of all to the tool palette.
    @Test("short chat turns are read as English, not failed open on a noisy language guess")
    func shortTurnsGetAVector() {
        for text in ["hi", "lol", "ok cool", "thanks!", "Hey M1K3", "nice one"] {
            #expect(embedder.vector(text) != nil, "\(text) abstained")
        }
    }

    /// PR #414 review: skipping the guess for every short turn also scored short
    /// NON-English tool asks with the English model. A confident non-English guess
    /// (measured: es 0.93–0.98, fr 0.99, de 1.00) abstains at any length; the noisy
    /// short-English misreads are low-confidence ("hi" ca 0.80, "lol" nl 0.24).
    @Test("a short but confidently non-English turn abstains, so its tools stay")
    func shortNonEnglishFailsOpen() {
        for text in ["busca mi correo", "envía un email", "wie spät ist es?", "abre la web"] {
            #expect(embedder.vector(text) == nil, "\(text) was scored as English")
        }
    }

    /// PR #414 review (fe9a04ac): a long turn with NO language signal (the recognizer
    /// returns nil for digits and emoji) must abstain, as it did before the short-turn fold.
    @Test("a long turn with no language signal abstains; a short one is still read")
    func noSignalLongTurnFailsOpen() {
        #expect(embedder.vector("1234567890 0987654321 1122334455") == nil)
        #expect(embedder.vector(String(repeating: "🙂", count: 30)) == nil)
        #expect(NLSentenceEmbedder.readsAsEnglish("123"))
    }

    @Test("the embedder abstains on non-English text, so the router keeps the tools")
    func nonEnglishFailsOpen() {
        #expect(embedder.vector("¿Cuál es la capital de Australia y por qué la eligieron?") == nil)
        #expect(ToolNeedRouter.verdict(for: "Quelle heure est-il maintenant, s'il vous plaît ?", embed: embedder.vector) == .tools)
    }
}

/// Both shells ask one place whether this turn gets the router: the flag is on
/// AND the brain answering is Apple's on-device model (Mini). The pocket Mini
/// (LFM2 on MLX) and Lil/Big never see it: their prompt cache is keyed on the
/// palette, and the A/B that justified the route was measured on AFM.
struct ToolRouterWiringTests {
    private struct OtherBrain: InferenceProvider {
        let name = "other"
        let isAvailable = true
        func generate(prompt _: String) async throws -> String {
            ""
        }

        func generateStreaming(prompt _: String) -> AsyncStream<String> {
            AsyncStream { $0.finish() }
        }
    }

    @Test("only Mini (AFM) with the flag on gets a route, directly or behind the swappable façade")
    func gate() {
        let mini = AppleFoundationModelsProvider()
        #expect(ToolRouterWiring.route(provider: mini, enabled: true) != nil)
        #expect(ToolRouterWiring.route(provider: mini, enabled: false) == nil)
        #expect(ToolRouterWiring.route(provider: OtherBrain(), enabled: true) == nil)
        #expect(ToolRouterWiring.route(provider: SwappableInferenceProvider(mini), enabled: true) != nil)
        #expect(ToolRouterWiring.route(provider: SwappableInferenceProvider(OtherBrain()), enabled: true) == nil)
    }

    /// Kev, 2026-09-26: default ON. An absent key is on; only an explicit false
    /// turns the router off (the escape hatch if a build needs it gone).
    @Test("dispatch has its own kill switch, also on by default; the route carries a picker only when it's on")
    func dispatchFlag() throws {
        let suite = "ToolDispatchFlag.\(UUID().uuidString)"
        let defaults = try #require(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }
        #expect(ToolRouterWiring.dispatchEnabled(defaults))
        defaults.set(false, forKey: ToolRouterWiring.dispatchKey)
        #expect(!ToolRouterWiring.dispatchEnabled(defaults))
        let mini = AppleFoundationModelsProvider()
        #expect(ToolRouterWiring.route(provider: mini, enabled: true, dispatch: true)?.pick != nil)
        #expect(ToolRouterWiring.route(provider: mini, enabled: true, dispatch: false)?.pick == nil)
    }

    @Test("the flag defaults on: absent reads on, an explicit false reads off")
    func defaultsOn() throws {
        let suite = "ToolRouterWiringTests.\(UUID().uuidString)"
        let defaults = try #require(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }
        #expect(ToolRouterWiring.isEnabled(defaults))
        defaults.set(false, forKey: ToolRouterWiring.enabledKey)
        #expect(!ToolRouterWiring.isEnabled(defaults))
        defaults.set(true, forKey: ToolRouterWiring.enabledKey)
        #expect(ToolRouterWiring.isEnabled(defaults))
    }

    /// 2026-09-26, reversed on evidence: on Mini's dispatch arm the standard persona
    /// narrated 12 of 39 answers in the third person ("M1K3, the AI who wears every
    /// sci-fi villain's grin…"); Mini's own trimmed persona narrated 0 of 100 across
    /// every arm, and was faster (tool turns 10.1 s against 13.1 s). The route keeps
    /// the provider's own persona (nil), the one Mini's synthesised answers always used.
    @Test("the app route keeps Mini's own persona (no override)")
    func routeUsesMiniPersona() {
        let mini = AppleFoundationModelsProvider()
        #expect(ToolRouterWiring.route(provider: mini, enabled: true)?.instructions == nil)
        #expect(ToolRouterWiring.route(provider: SwappableInferenceProvider(mini), enabled: true)?.instructions == nil)
    }

    /// Build 373, 2026-09-27: the Mac responder holds the app's RuntimeInferenceProvider,
    /// not a SwappableInferenceProvider, so `servedMini` never found AFM and the route
    /// never ran in the shipped Mac app ("what's the latest Apple news?" took the
    /// native session, overflowed at 5,509 tokens, and answered from local notes).
    /// Every eval handed the bare provider. The router asks which brain serves through
    /// `BackendRouting`, however many façades deep.
    @Test("the route reaches Mini through any façade, and stays off for other brains")
    func routeSeesThroughFacades() {
        let mini = AppleFoundationModelsProvider()
        #expect(ToolRouterWiring.route(provider: RoutingFacade(mini), enabled: true) != nil)
        #expect(ToolRouterWiring.route(provider: RoutingFacade(SwappableInferenceProvider(mini)), enabled: true) != nil)
        #expect(ToolRouterWiring.route(provider: RoutingFacade(OtherBrain()), enabled: true) == nil)
        #expect(ToolRouterWiring.route(provider: RoutingFacade(SwappableInferenceProvider(OtherBrain())), enabled: true) == nil)
    }
}

/// The app's RuntimeInferenceProvider in miniature: routes each turn to one backend.
private final class RoutingFacade: InferenceProvider, BackendRouting, Sendable {
    let name = "runtime-shaped"
    let routedBackend: any InferenceProvider
    init(_ backend: any InferenceProvider) {
        routedBackend = backend
    }

    var isAvailable: Bool {
        routedBackend.isAvailable
    }

    func generate(prompt: String) async throws -> String {
        try await routedBackend.generate(prompt: prompt)
    }

    func generateStreaming(prompt: String) -> AsyncStream<String> {
        routedBackend.generateStreaming(prompt: prompt)
    }
}
