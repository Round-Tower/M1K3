//
//  SwappableCapabilityForwardingTests.swift
//  M1K3InferenceTests
//
//  Every capability seam reached by `as?` must be forwarded by every façade,
//  or production (which holds a wrapper) silently diverges from any eval that
//  holds the bare provider — the #65 RecordingProvider lesson, re-found
//  2026-08-16 when the #117 persona dedup turned out to be dead through the
//  live RuntimeInferenceProvider (fixed-in-eval, broken-in-production), and
//  the grounding cap's tokenizer cast turned out to estimate on every tier.
//  These pin the package façade; the app's RuntimeInferenceProvider mirrors
//  each conformance by hand (compile-checked, verify-by-launch).
//
//  Signed: Kev + claude-fable-5, 2026-08-16, Confidence 0.9, Prior: Unknown
//  Review: Kev + claude-opus-5, 2026-09-12, Confidence 0.85 — `promptLayoutFollowsSwap`: prompt shape and the
//  persona variant are forwarded through the façade and follow a swap (the app façade had dropped `nativePromptShape`).
//  Review: Kev + claude-opus-5-5, 2026-09-27 — `routedBackendFollowsSwap`: which brain serves is answered
//  through `BackendRouting`, and follows a swap (the Mini tool router gates on it).
//  Review: Kev + claude-opus-5-5, 2026-10-19 — `forcedThinkingFollowsSwap`: a brain's own thinking budget
//  (`ThinkBudgetForcing`) reaches the responder's cut through the façade, and follows a swap. Confidence 0.85.
//  Review: Kev + claude-opus-5-6, 2026-12-28 — `sharedReadingFollowsSwap`. Confidence 0.9.
//

import M1K3Inference
import Synchronization
import Testing

private struct CountingProvider: TokenCounting {
    let name = "counting"
    let isAvailable = true
    func generate(prompt _: String) async throws -> String {
        "counted"
    }

    func generateStreaming(prompt _: String) -> AsyncStream<String> {
        AsyncStream { $0.finish() }
    }

    func tokenCount(_ text: String) async -> Int? {
        text.count
    }
}

private struct PlainProvider: InferenceProvider {
    let name = "plain"
    let isAvailable = true
    func generate(prompt _: String) async throws -> String {
        "plain"
    }

    func generateStreaming(prompt _: String) -> AsyncStream<String> {
        AsyncStream { $0.finish() }
    }
}

private struct CarryingProvider: InferenceProvider, PersonaCarrying {
    let name = "carrying"
    let isAvailable = true
    let carriesStandingPersona = true
    func generate(prompt _: String) async throws -> String {
        "carrying"
    }

    func generateStreaming(prompt _: String) -> AsyncStream<String> {
        AsyncStream { $0.finish() }
    }
}

private struct LayoutProvider: ToolCallingProvider {
    let name = "layout"
    let isAvailable = true
    let supportsToolCalls = true
    let nativePromptShape: NativePromptShape
    let personaVariant: PersonaVariant
    func generate(prompt _: String) async throws -> String {
        "layout"
    }

    func generateStreaming(prompt _: String) -> AsyncStream<String> {
        AsyncStream { $0.finish() }
    }

    func continueToolTurn(messages _: [ToolMessage], tools _: [ToolDefinition]) async throws -> ToolTurn {
        .text("layout")
    }
}

private struct RawProvider: InferenceProvider, RawCompletionProviding {
    let name = "raw"
    let isAvailable = true
    func generate(prompt _: String) async throws -> String {
        "raw"
    }

    func generateStreaming(prompt _: String) -> AsyncStream<String> {
        AsyncStream { $0.finish() }
    }

    func generateRawStreaming(prompt: String, maxTokens: Int?) -> AsyncStream<String>? {
        AsyncStream { continuation in
            continuation.yield("raw:\(prompt):\(maxTokens.map(String.init) ?? "nil")")
            continuation.finish()
        }
    }
}

private struct ForcingProvider: ThinkBudgetForcing {
    let name = "forcing"
    let isAvailable = true
    let forcedThinkingTokens: Int? = 1024
    func generate(prompt _: String) async throws -> String {
        "forcing"
    }

    func generateStreaming(prompt _: String) -> AsyncStream<String> {
        AsyncStream { $0.finish() }
    }
}

private final class Counter: Sendable {
    let count = Mutex(0)
}

private struct OneReadProvider: SharedReading, OneLineAnswering {
    let name = "one-read"
    let isAvailable = true
    func yesOverNo(after shared: String, asking question: String, next: String) async -> Double? {
        "\(shared)|\(question)|\(next)" == "page|there?|RULES" ? 2.5 : 0
    }

    func oneLine(instructions: String, message: String) async -> String? {
        "\(instructions)|\(message)"
    }

    let forgotten: Counter
    func forgetReading() {
        forgotten.count.withLock { $0 += 1 }
    }

    func generate(prompt _: String) async throws -> String {
        "one-read"
    }

    func generateStreaming(prompt _: String) -> AsyncStream<String> {
        AsyncStream { $0.finish() }
    }
}

struct SwappableCapabilityForwardingTests {
    @Test("one reading for a check and its answer goes through the façade, and a brain that can't says nil (2026-12-28)")
    func sharedReadingFollowsSwap() async {
        let forgotten = Counter()
        let facade = SwappableInferenceProvider(OneReadProvider(forgotten: forgotten))
        let odds = await (facade as InferenceProvider as? SharedReading)?.yesOverNo(after: "page", asking: "there?", next: "RULES")
        #expect(odds == 2.5)
        #expect(await (facade as InferenceProvider as? OneLineAnswering)?.oneLine(instructions: "rules", message: "hi") == "rules|hi")
        facade.forgetReading()
        #expect(forgotten.count.withLock { $0 } == 1)
        facade.setProvider(PlainProvider())
        #expect(await facade.yesOverNo(after: "page", asking: "there?", next: "RULES") == nil)
        #expect(await facade.oneLine(instructions: "rules", message: "hi") == nil)
    }

    @Test("token counting reaches the real tokenizer through the façade")
    func tokenCountingForwards() async {
        let facade = SwappableInferenceProvider(CountingProvider())
        #expect(await facade.tokenCount("hello") == 5)
    }

    @Test("a backend without a tokenizer reads nil through the façade — estimate, never skip")
    func tokenCountingNilForBare() async {
        let facade = SwappableInferenceProvider(PlainProvider())
        #expect(await facade.tokenCount("hello") == nil)
    }

    @Test("a swap re-points the tokenizer — counts follow the ACTIVE backend")
    func tokenCountingFollowsSwap() async {
        let facade = SwappableInferenceProvider(PlainProvider())
        #expect(await facade.tokenCount("hi") == nil)
        facade.setProvider(CountingProvider())
        #expect(await facade.tokenCount("hi") == 2)
    }

    @Test("prompt shape and persona variant follow the active backend through the façade (2026-09-12)")
    func promptLayoutFollowsSwap() {
        // The agent reads both off the provider it HOLDS; a façade that drops
        // them hands every model the defaults (the #133/#134 lesson).
        let pocket = LayoutProvider(nativePromptShape: .groundingInSystem, personaVariant: .pocket)
        let facade = SwappableInferenceProvider(pocket)
        #expect(facade.nativePromptShape == .groundingInSystem)
        #expect(facade.personaVariant == .pocket)
        facade.setProvider(PlainProvider())
        #expect(facade.nativePromptShape == .groundingInUser)
        #expect(facade.personaVariant == .standard)
    }

    @Test("persona carriage follows the active backend through the façade")
    func personaCarryingFollowsSwap() {
        let facade = SwappableInferenceProvider(CarryingProvider())
        #expect(facade.carriesStandingPersona)
        facade.setProvider(PlainProvider())
        #expect(!facade.carriesStandingPersona)
    }

    @Test("raw completion reaches the real backend through the façade, maxTokens intact")
    func rawCompletionForwards() async throws {
        let facade = SwappableInferenceProvider(RawProvider())
        let stream = try #require(facade.generateRawStreaming(prompt: "hi", maxTokens: 64))
        var collected: [String] = []
        for await chunk in stream {
            collected.append(chunk)
        }
        #expect(collected == ["raw:hi:64"])
    }

    @Test("a backend without raw completion reads nil through the façade — a 503, never a persona-seeded fallback")
    func rawCompletionNilForBare() {
        let facade = SwappableInferenceProvider(PlainProvider())
        #expect(facade.generateRawStreaming(prompt: "hi", maxTokens: nil) == nil)
    }

    @Test("the façade names the backend it routes to, and follows a swap")
    func routedBackendFollowsSwap() {
        let facade = SwappableInferenceProvider(PlainProvider())
        #expect(facade.routedBackend.name == "plain")
        facade.setProvider(CarryingProvider())
        #expect(facade.routedBackend.name == "carrying")
    }

    @Test("a brain's own thinking budget reaches the cut through the façade, and follows a swap (2026-10-19)")
    func forcedThinkingFollowsSwap() {
        let facade = SwappableInferenceProvider(ForcingProvider())
        #expect((facade as InferenceProvider as? ThinkBudgetForcing)?.forcedThinkingTokens == 1024)
        facade.setProvider(PlainProvider())
        #expect((facade as InferenceProvider as? ThinkBudgetForcing)?.forcedThinkingTokens == nil)
    }
}
