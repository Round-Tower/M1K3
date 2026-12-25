//
//  MemoryGroundingTests.swift
//  M1K3ChatTests
//
//  The WHAT I KNOW ABOUT YOU block: memory hits (kind .memory) are injected
//  as uncited personal facts between KNOWLEDGE and RULES. The first two tests
//  pin the no-memory output BYTE-IDENTICALLY to the pre-memory implementation
//  (captured verbatim 2026-06-12) — documents/calls/notes grounding must not
//  move by a single character.
//
//  Signed: Kev + claude-fable-5, 2026-06-12, Confidence 0.9, Prior: Unknown
//  Review: Kev + claude-opus-4-8, 2026-06-13 — verbatim pins moved DELIBERATELY:
//  added an anti-fabrication RULE (both styles) and replaced the empty-grounding
//  "answer directly" licence with honest abstention, killing the off-store
//  confabulation (live sourdough/honey). The intent is also pinned by content
//  tests below so the wording can evolve without losing the guard.
//  Review: Kev + claude-opus-5, 2026-09-12, Confidence 0.85 — verbatim pins moved DELIBERATELY
//  again: the carve names build/make and a whole web page, and the web route covers the newest,
//  this year's results and unrecognised names (Kev: "isn't searching the internet much").
//  Review: Kev + claude-opus-5, 2026-09-14, Confidence 0.85 — the ReAct pin's web route reads "even
//  when notes appear below": the floor's rules now ride its stable head, above the turn's notes.
//  Review: Kev + claude-opus-5.6, 2026-12-25 — Plain moves the small-talk rule and nothing else. Confidence 0.85.

import Foundation
import M1K3Agent
@testable import M1K3Chat
import M1K3Inference
@testable import M1K3Knowledge
import Testing

private let allTools: Set<String> = ["web_search", "search_knowledge", "fetch_page"]

/// Local scripted provider (AgentRAGResponderTests' fake is file-private).
private final class ScriptedProvider: InferenceProvider, @unchecked Sendable {
    let name = "memory-scripted"
    let isAvailable = true
    private let lock = NSLock()
    private var responses: [String]
    private(set) var prompts: [String] = []

    init(_ responses: [String]) {
        self.responses = responses
    }

    private func next(_ prompt: String) -> String {
        lock.withLock {
            prompts.append(prompt)
            return responses.isEmpty ? "" : responses.removeFirst()
        }
    }

    func generate(prompt: String) async throws -> String {
        next(prompt)
    }

    func generateStreaming(prompt: String) -> AsyncStream<String> {
        let response = next(prompt)
        return AsyncStream { continuation in
            continuation.yield(response)
            continuation.finish()
        }
    }

    var allPrompts: [String] {
        lock.withLock { prompts }
    }
}

private func docHit() -> ChunkHit {
    ChunkHit(
        chunkID: UUID(), itemID: UUID(), itemTitle: "Plant Notes", kind: .document,
        heading: "3.2 Seals", content: "The hydraulic seal failed.", similarity: 0.8
    )
}

private func memHit(_ content: String) -> ChunkHit {
    ChunkHit(
        chunkID: UUID(), itemID: UUID(), itemTitle: "Kev's sister", kind: .memory,
        heading: nil, content: content, similarity: 0.7
    )
}

struct MemoryGroundingTests {
    // MARK: - Byte-identical pins (no memories → grounding output, verbatim)

    //
    // Captured from the pre-memory implementation 2026-06-12; the self-question
    // rule was added deliberately the same day (meta-question confabulation
    // fix), the empty-lookup uncertainty bullet was added deliberately
    // 2026-06-14 (grounding nudges, 83ff7e37), and the KNOWLEDGE head gained its
    // irrelevance hedge deliberately 2026-08-12 — asked what he had for dinner on
    // 3 March, M1K3 retrieved a fragment of a stored SCREENPLAY and narrated it
    // ("a pomegranate being worked on by the High Priestess") before correctly
    // saying it didn't know. Retrieval returns the least-bad match for ANY
    // question; the head must not present it as material the question is about.
    // Any OTHER drift is accidental and should fail here.

    @Test("react grounding with chunks and no memories is byte-identical to the pre-memory output")
    func reactPinnedVerbatim() {
        let expected = """
        KNOWLEDGE (excerpts from the user's own documents, calls and notes, \
        retrieved by similarity — they may be irrelevant to this question; use \
        only what genuinely answers it, and ignore the rest rather than working \
        it into the answer):
        1. [Plant Notes §3.2 Seals]
        The hydraulic seal failed.

        RULES:
        - A request to write, build, make, create, code, or compose something — a poem, \
        a script, a whole web page — is a task to DO, not a lookup: produce it, complete. \
        Asked whether you CAN make it, make it. No tools, no grounding, no citations, \
        no "found nothing"; those are for factual questions.
        - Use tools proactively. When a question could benefit from a lookup, \
        search, or check — call the tool rather than guessing. Combine multiple \
        tool calls across iterations when the question has several parts.
        - Pure small talk — greetings, banter — needs no tools or knowledge: \
        reply starting with "CONCLUSION:", in your own voice, picking up one \
        real thread (what they said, a memory of them, the hour). A question about the \
        current world is NOT small talk, even phrased casually.
        - If the KNOWLEDGE already fully answers the question, reply \
        starting with "CONCLUSION:" — citing it directly.
        - Cite knowledge sources inline with citation tokens like \
        [Title §heading]; never invent citations.
        - Never present a fact, figure, or date you can't ground or verify \
        as certain; if you're unsure, say so plainly. Honesty beats a confident guess.
        - If a search or lookup comes back empty or fails, answer with explicit \
        uncertainty — name what you couldn't confirm — rather than presenting a guess as fact.
        - Never repeat a tool call with the same argument.
        - Questions about yourself — your configuration, design, or abilities — \
        are answered from your persona; never search stored documents for them.
        - For current or external information — weather, news, prices, results, anything \
        happening now or this year, the newest or latest of anything, or a name you don't \
        recognise — use web_search, even when notes appear below: your notes hold the \
        past, not what's on now. Before saying something doesn't exist or hasn't happened, search. \
        search_knowledge only finds documents already stored on this machine.
        - web_search returns snippets AND automatically reads the \
        top result's page for you; after a search, use fetch_page only to read a \
        DIFFERENT result in full, then conclude from the page text.
        - When the user gives an address — a URL or a domain like example.com — \
        read it directly with fetch_page; do not web_search for it.
        - Describe a page only from what a tool returned — if it could not be read, \
        say so instead of describing it.
        """
        // "appear below" (2026-09-14): the ReAct floor's rules ride its stable head,
        // ABOVE the turn's notes; this composition keeps the rules after them only
        // because `grounding` is the native layout (ReActStableFirstResponderTests).
        let actual = AgentRAGResponder.grounding(
            chunks: [docHit()], toolNames: allTools, style: .react
        )
        #expect(actual == expected)
    }

    @Test("on Plain the small-talk rule stops asking for M1K3's greeting; no other rule moves", arguments: [
        AgentRAGResponder.PromptStyle.react, .native,
    ])
    func plainRulesDropTheGreetingMove(style: AgentRAGResponder.PromptStyle) {
        func lines(_ pack: PersonaPack) -> [String] {
            AgentRAGResponder.rules(toolNames: allTools, style: style, pack: pack).components(separatedBy: "\n")
        }
        let (own, plain) = (lines(.default), lines(.plain))
        #expect(own.count == plain.count)
        let moved = zip(own, plain).filter { $0 != $1 }
        #expect(moved.count == 1)
        #expect(moved.first?.0.contains("one real thread") == true)
        #expect(moved.first?.1.contains("real thread") == false)
        #expect(moved.first?.1.contains("friendly") == true)
        #expect(moved.first?.1.contains("NOT small talk, even phrased casually") == true)
    }

    @Test("native grounding with no chunks and no memories is byte-identical to the pre-memory output")
    func nativeEmptyPinnedVerbatim() {
        let expected = """
        No stored knowledge was injected — the user's documents are \
        NOT in this context. If the question could concern their \
        stored documents, calls, or notes, call search_knowledge; \
        otherwise answer from what you genuinely know — and if you \
        don't, say so plainly rather than guessing.

        RULES:
        - A request to write, build, make, create, code, or compose something — a poem, \
        a script, a whole web page — is a task to DO, not a lookup: produce it, complete. \
        Asked whether you CAN make it, make it. No tools, no grounding, no citations, \
        no "found nothing"; those are for factual questions.
        - Use tools proactively. When a question could benefit from a lookup, \
        search, or check — call the tool rather than guessing. Call multiple \
        tools in a single turn when the question has several parts.
        - Pure small talk — greetings, banter — needs no tools or knowledge — reply in \
        your own voice and pick up one real thread (what they said, a memory of them, the \
        hour). A question about the current world is NOT small talk, even phrased casually.
        - If the KNOWLEDGE above fully answers the question, answer from it directly.
        - Cite knowledge sources inline with citation tokens like \
        [Title §heading]; never invent citations.
        - Never present a fact, figure, or date you can't ground or verify \
        as certain; if you're unsure, say so plainly. Honesty beats a confident guess.
        - If a search or lookup comes back empty or fails, answer with explicit \
        uncertainty — name what you couldn't confirm — rather than presenting a guess as fact.
        - Never repeat a tool call with the same argument.
        - Questions about yourself — your configuration, design, or abilities — \
        are answered from your persona; never search stored documents for them.
        - For current or external information — weather, news, prices, results, anything \
        happening now or this year, the newest or latest of anything, or a name you don't \
        recognise — use web_search, even when notes were injected above: your notes hold the \
        past, not what's on now. Before saying something doesn't exist or hasn't happened, search. \
        search_knowledge only finds documents already stored on this machine.
        - web_search returns snippets AND automatically reads the \
        top result's page for you; after a search, use fetch_page only to read a \
        DIFFERENT result in full, then conclude from the page text.
        - When the user gives an address — a URL or a domain like example.com — \
        read it directly with fetch_page; do not web_search for it.
        - Describe a page only from what a tool returned — if it could not be read, \
        say so instead of describing it.
        """
        let actual = AgentRAGResponder.grounding(
            chunks: [], toolNames: allTools, style: .native
        )
        #expect(actual == expected)
    }

    // MARK: - Anti-confabulation on empty grounding

    //
    // The off-store hole (2026-06-13): with nothing gated in, the empty head used
    // to say "answer directly", which a model reads as licence to invent (the live
    // sourdough/honey confabulation). Empty grounding must instead bias toward
    // honest abstention while still allowing small talk.

    @Test("both styles carry the anti-fabrication rule")
    func antiFabricationRulePresent() {
        for style in [AgentRAGResponder.PromptStyle.react, .native] {
            let out = AgentRAGResponder.grounding(chunks: [docHit()], toolNames: allTools, style: style)
            #expect(out.contains("Never present a fact, figure, or date you can't ground or verify"))
        }
    }

    @Test("empty grounding asks for honesty, not a bare answer-directly licence")
    func emptyGroundingDiscouragesGuessing() {
        let out = AgentRAGResponder.grounding(chunks: [], toolNames: allTools, style: .native)
        // The old confabulation licence is gone…
        #expect(!out.contains("otherwise answer directly."))
        // …replaced by an explicit say-so-if-you-don't-know instruction.
        #expect(out.contains("say so plainly rather than guessing"))
    }

    // MARK: - The memory block

    @Test("memories render as an uncited block between KNOWLEDGE and RULES")
    func memoryBlockBetweenKnowledgeAndRules() throws {
        let out = AgentRAGResponder.grounding(
            chunks: [docHit()],
            memories: [memHit("Kev's sister is called Aoife."), memHit("Prefers metric units.")],
            toolNames: allTools, style: .native
        )
        let knowledgeAt = try #require(out.range(of: "KNOWLEDGE ("))
        let memoryAt = try #require(out.range(of: "WHAT I KNOW ABOUT YOU"))
        let rulesAt = try #require(out.range(of: "RULES:"))
        #expect(knowledgeAt.lowerBound < memoryAt.lowerBound)
        #expect(memoryAt.lowerBound < rulesAt.lowerBound)
        // Bulleted facts, no citation labels — these are not citable sources.
        #expect(out.contains("- Kev's sister is called Aoife."))
        #expect(out.contains("- Prefers metric units."))
        #expect(!out.contains("[Kev's sister"))
        // Told not to cite them — and to speak TO the user, not about them.
        #expect(out.contains("never cite, quote, or bracket"))
        #expect(out.contains("speak to them as \"you\""))
    }

    @Test("memory-only grounding keeps the no-knowledge hint, then the memory block")
    func memoryOnlyKeepsHint() throws {
        let out = AgentRAGResponder.grounding(
            chunks: [],
            memories: [memHit("Kev's sister is called Aoife.")],
            toolNames: allTools, style: .native
        )
        let hintAt = try #require(out.range(of: "No stored knowledge was injected"))
        let memoryAt = try #require(out.range(of: "WHAT I KNOW ABOUT YOU"))
        let rulesAt = try #require(out.range(of: "RULES:"))
        #expect(hintAt.lowerBound < memoryAt.lowerBound)
        #expect(memoryAt.lowerBound < rulesAt.lowerBound)
    }

    @Test("no memories → no WHAT I KNOW ABOUT YOU block at all")
    func noMemoriesNoBlock() {
        let out = AgentRAGResponder.grounding(
            chunks: [docHit()], toolNames: allTools, style: .react
        )
        #expect(!out.contains("WHAT I KNOW ABOUT YOU"))
    }

    // MARK: - End to end through answerStreaming

    @Test("a stored memory reaches the prompt as a personal fact and the turn's sources")
    func memoryFlowsEndToEnd() async throws {
        let store = try KnowledgeStore()
        let embedder = HashingEmbeddingService()
        let ingester = DocumentIngester(store: store, embedder: embedder)
        try await ingester.ingest(
            title: "Kev's sister",
            text: "Kev's sister is called Aoife.",
            kind: .memory,
            source: .user
        )
        let provider = ScriptedProvider(["CONCLUSION: Aoife."])
        let responder = AgentRAGResponder(
            store: store, embedder: embedder, provider: provider, tools: []
        )

        // Strong lexical overlap so the hashing embedder clears the memory bar
        // (threshold mechanics are pinned in GroundingGateTests).
        let (sources, stream) = try await responder.answerStreaming("sister is called Aoife?")
        _ = await collectStream(stream)

        #expect(sources.contains { $0.kind == .memory })
        let prompt = try #require(provider.allPrompts.first)
        #expect(prompt.contains("WHAT I KNOW ABOUT YOU"))
        // Tier 1 (dream-cycle): the live store lane dates its hits, so the
        // end-to-end line carries the freshly-ingested recency prefix.
        #expect(prompt.contains("- (learned today) Kev's sister is called Aoife."))
    }
}

private func collectStream(_ stream: AsyncStream<String>) async -> String {
    var text = ""
    for await chunk in stream {
        text = chunk.hasPrefix(text) ? chunk : text + chunk
    }
    return text
}
