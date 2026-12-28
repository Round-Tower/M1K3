//
//  RuntimeInferenceProvider.swift
//  M1K3App
//
//  A façade that forwards to whichever backend the runtime picker has selected,
//  so flipping AFM ↔ MLX Gemma in Settings changes who answers the *next* turn
//  without rebuilding the RAGResponder or ChatSession (the chat transcript
//  survives the swap). The selection lives in a lock-protected box so this
//  Sendable provider can read it off the main actor at generate-time while the
//  @Observable UI mutates it on the main actor.
//
//  Generation only — the embedder is deliberately NOT switched here: it defines
//  the stored vector space, so swapping it would require a re-index.
//
//  Signed: Kev + claude-opus-4-8, 2026-06-06, Confidence 0.8, Prior: Unknown
//  Review: Kev + claude-fable-5, 2026-07-16 (concurrency deep pass) — both types
//  move from NSLock + `@unchecked Sendable` to `Mutex` + checked `Sendable`
//  (the Swappable*-family house shape): the box holds its slot in a Mutex, and
//  with that the provider's stored properties are all immutable Sendables, so
//  the compiler proves what the escape hatch used to assert.
//  Review: Kev + claude-opus-5, 2026-09-12, Confidence 0.85 — forwards `nativePromptShape` (missing since #232:
//  the live app never gave pocket its grounding-in-system layout) and the new `personaVariant`.
//  Review: Kev + claude-opus-5-5, 2026-09-27, Confidence 0.85 — conforms to `BackendRouting`, so
//  code gated on WHICH brain serves (the Mini tool router) sees through this façade. Without it
//  the router never ran on the Mac (build 373). Compile-checked; verify-by-launch owed via the
//  `tool router:` notice on a Mini turn.
//  Review: Kev + claude-fable-5.1, 2026-10-09 — forwards `ImageCaptioning` (caption memory), the app mirror of
//  SwappableInferenceProvider's forward.
//  Review: Kev + claude-opus-5-5, 2026-10-19 — forwards `ThinkBudgetForcing` (the responder's cut stands back to a
//  net while Lil forces its close), the app mirror of SwappableInferenceProvider's forward.
//  Review: Kev + claude-fable-5.2, 2026-11-09 — forwards `ImageLooking` (#768, the streamed look), the app mirror of
//  SwappableInferenceProvider's forward. Compile-checked; the Mac has no look surface yet.
//  Review: Kev + claude-fable-5.2, 2026-11-11 — forwards `RawChatCompleting` (the Local API's seam), per the
//  every-façade-forwards rule. Confidence 0.85.
//  Review: Kev + claude-opus-5.5, 2026-11-14 — forwards `TextReading` (the read) and its window, the app mirror of
//  the package façade's forward (TextReadingTests). Compile-checked.
//  Review: Kev + claude-opus-5-6, 2026-12-28 — forwards `SharedReading` (one reading for the web check and the answer). Confidence 0.85.
//  Review: Kev + claude-opus-5-6, 2026-12-28 — forwards `OneLineAnswering`. Confidence 0.9.

import Foundation
import M1K3Inference
import Synchronization

/// Thread-safe holder for the picker's current selection. The @Observable
/// AppEnvironment writes it on the main actor; the façade reads it anywhere.
final class RuntimeSelectionBox: Sendable {
    private let stored: Mutex<RuntimeOption>

    init(_ initial: RuntimeOption) {
        stored = Mutex(initial)
    }

    var value: RuntimeOption {
        get { stored.withLock { $0 } }
        set { stored.withLock { $0 = newValue } }
    }
}

/// The interim-Mini bridge's routing override (InterimBrainPolicy, M1K3Inference):
/// while the selected weight-backed brain is still downloading and AFM can serve,
/// AppEnvironment sets this to `.appleFoundationModels` so turns route to Mini
/// WITHOUT touching `selectedRuntime` (whose didSet owns warm-up/cancel side
/// effects) or the persisted brain choice. nil = no override, route normally.
final class RuntimeOverrideBox: Sendable {
    private let stored = Mutex<RuntimeOption?>(nil)

    var value: RuntimeOption? {
        get { stored.withLock { $0 } }
        set { stored.withLock { $0 = newValue } }
    }
}

/// Routes each generation to the selected backend. Unknown / not-yet-wired
/// selections fall back to Apple Foundation Models.
final class RuntimeInferenceProvider: InferenceProvider, Sendable {
    let name = "runtime"

    private let selection: RuntimeSelectionBox
    private let interimOverride: RuntimeOverrideBox
    private let backends: [RuntimeOption: any InferenceProvider]
    private let fallback: any InferenceProvider

    init(
        selection: RuntimeSelectionBox,
        interimOverride: RuntimeOverrideBox,
        backends: [RuntimeOption: any InferenceProvider],
        fallback: any InferenceProvider
    ) {
        self.selection = selection
        self.interimOverride = interimOverride
        self.backends = backends
        self.fallback = fallback
    }

    private var active: any InferenceProvider {
        backends[interimOverride.value ?? selection.value] ?? fallback
    }

    var isAvailable: Bool {
        active.isAvailable
    }

    func generate(prompt: String) async throws -> String {
        try await active.generate(prompt: prompt)
    }

    func generateStreaming(prompt: String) -> AsyncStream<String> {
        active.generateStreaming(prompt: prompt)
    }
}

/// Which brain serves this turn — the question a capability forward can't answer.
/// The tool router is Mini-only and asks it through here (build 373 shipped without it).
extension RuntimeInferenceProvider: BackendRouting {
    var routedBackend: any InferenceProvider {
        active
    }
}

// MARK: - Native tool calling (Phase 12c)

/// Forwards tool-calling to the selected backend. When MLX (Lil/Big) is active
/// the agent runs the native loop; when AFM is active (no conformance until
/// Phase 12b) `supportsToolCalls` is false and the agent uses the ReAct floor.
extension RuntimeInferenceProvider: ToolCallingProvider {
    var supportsToolCalls: Bool {
        (active as? ToolCallingProvider)?.supportsToolCalls ?? false
    }

    /// Forwarded like every capability (the façade-forwarding rule, #133/#134).
    /// Missing until 2026-09-12: the agent holds THIS façade, so pocket's
    /// measured grounding-in-system layout (#232) fell back to the default in
    /// the shipped app while the eval, holding the bare provider, measured it.
    var nativePromptShape: NativePromptShape {
        (active as? ToolCallingProvider)?.nativePromptShape ?? .groundingInUser
    }

    var personaVariant: PersonaVariant {
        (active as? ToolCallingProvider)?.personaVariant ?? .standard
    }

    func continueToolTurn(messages: [ToolMessage], tools: [ToolDefinition]) async throws -> ToolTurn {
        // Defensive against the swap race, not against logic: `active` may
        // have been re-pointed (Settings brain switch) between LocalAgent
        // reading supportsToolCalls and this call. Throwing surfaces the rare
        // mid-turn swap; the responder's plain-RAG fallback absorbs it.
        guard let toolProvider = active as? ToolCallingProvider else {
            throw InferenceError.generationFailed("active backend does not support tool calls")
        }
        return try await toolProvider.continueToolTurn(messages: messages, tools: tools)
    }

    /// Forward session creation to the ACTIVE provider so its real session
    /// (e.g. MLX's KV-cache session) is reached — falling through to the
    /// stateless default here would silently lose the per-turn cache reuse.
    func makeToolTurnSession(
        tools: [ToolDefinition],
        options: ToolTurnOptions
    ) async throws -> any ToolTurnSession {
        guard let toolProvider = active as? ToolCallingProvider else {
            throw InferenceError.generationFailed("active backend does not support tool calls")
        }
        return try await toolProvider.makeToolTurnSession(tools: tools, options: options)
    }
}

// MARK: - Persona carrying (the #117 dedup, through the façade)

/// Forwards the persona-carrying capability to the active backend. THIS WAS THE
/// HOLE (found 2026-08-16): the live responder holds this façade, not the bare
/// AFM provider, so `LocalAgent+ReAct`'s `as? PersonaCarrying` cast failed in
/// production and Mini was sent the persona twice — in the prompt body AND in
/// session instructions — while every eval (which constructs the bare provider)
/// showed the dedup working. Mirrors SwappableInferenceProvider's forwarding,
/// which is the package-testable twin (ReActPersonaDuplicationTests' façade
/// cases); this app-target copy is compile-checked + verify-by-launch via the
/// `afm turn: body=` log (a Mini chat turn's body should NOT carry ~3.8k
/// persona chars).
extension RuntimeInferenceProvider: PersonaCarrying {
    var carriesStandingPersona: Bool {
        (active as? PersonaCarrying)?.carriesStandingPersona ?? false
    }
}

/// Second instance of the same hole (2026-08-16): the grounding cap's
/// `provider as? TokenCounting` cast failed on this façade, so every tier's
/// cap estimated (~4.4 chars/token) instead of measuring with the real MLX
/// tokenizer. nil through here still means "estimate, never skip".
extension RuntimeInferenceProvider: TokenCounting {
    func tokenCount(_ text: String) async -> Int? {
        await (active as? TokenCounting)?.tokenCount(text)
    }
}

/// Forwards the brain's own thinking budget to the responder's cut — same every-façade-forwards rule as its
/// siblings: dropped here, the 4,000-character cut races Lil's forced close on the Mac.
extension RuntimeInferenceProvider: ThinkBudgetForcing {
    var forcedThinkingTokens: Int? {
        (active as? ThinkBudgetForcing)?.forcedThinkingTokens
    }
}

/// Forwards the one reading for a check and an answer; nil from a brain that can't.
extension RuntimeInferenceProvider: SharedReading {
    func yesOverNo(after shared: String, asking question: String, next: String) async -> Double? {
        await (active as? SharedReading)?.yesOverNo(after: shared, asking: question, next: next)
    }

    func forgetReading() {
        (active as? SharedReading)?.forgetReading()
    }
}

/// Forwards the one-line answer the web pick asks for; nil from a brain that can't.
extension RuntimeInferenceProvider: OneLineAnswering {
    func oneLine(instructions: String, message: String) async -> String? {
        await (active as? OneLineAnswering)?.oneLine(instructions: instructions, message: message)
    }
}

/// Forwards the end-of-turn warm signal (the AFM prewarm re-arm) — same
/// every-façade-forwards rule as its siblings above.
extension RuntimeInferenceProvider: TurnWarmable {
    func prepareForNextTurn(promptPrefix: String?) {
        (active as? TurnWarmable)?.prepareForNextTurn(promptPrefix: promptPrefix)
    }
}

/// Forwards the raw (persona-free) completion capability to the routed
/// backend — same every-façade-forwards rule as its siblings above. Brain at
/// Home holds THIS façade, so without the forward the LAN raw route would
/// read "unavailable" on every tier (the #134 capability-hole shape).
extension RuntimeInferenceProvider: RawCompletionProviding {
    func generateRawStreaming(prompt: String, maxTokens: Int?) -> AsyncStream<String>? {
        (active as? RawCompletionProviding)?.generateRawStreaming(prompt: prompt, maxTokens: maxTokens)
    }
}

/// Forwards the Local API's chat seam (RawChatCompletion.swift) to the routed backend. The Local API holds
/// THIS façade, so without the forward every brain would read "unavailable".
extension RuntimeInferenceProvider: RawChatCompleting {
    func completeRawChat(_ request: RawChatRequest) -> RawChatStream? {
        (active as? RawChatCompleting)?.completeRawChat(request)
    }
}

/// Forwards neutral image captioning (caption memory) to the routed backend --
/// same every-façade-forwards rule as its siblings above. Miss it and the
/// `as? ImageCaptioning` cast fails silently on the Mac.
extension RuntimeInferenceProvider: ImageCaptioning {
    func caption(image: ImageAttachment, prompt: String) async throws -> String {
        guard let captioner = active as? ImageCaptioning else {
            throw InferenceError.generationFailed("active backend cannot caption images")
        }
        return try await captioner.caption(image: image, prompt: prompt)
    }
}

/// Forwards the streamed look (#768) to the routed backend, by the same
/// every-façade-forwards rule. A backend without eyes fails the stream.
extension RuntimeInferenceProvider: ImageLooking {
    func look(image: ImageAttachment, instructions: String, prompt: String) -> LookStream {
        guard let looker = active as? ImageLooking else {
            return AsyncThrowingStream { $0.finish(throwing: ImageLookingError.cannotLook) }
        }
        return looker.look(image: image, instructions: instructions, prompt: prompt)
    }
}

/// Forwards the read (text, instructions only) to the routed backend, by the same
/// every-façade-forwards rule. A backend that cannot read on this device fails the stream.
extension RuntimeInferenceProvider: TextReading {
    func read(instructions: String, prompt: String) -> LookStream {
        guard let reader = active as? TextReading else {
            return AsyncThrowingStream { $0.finish(throwing: TextReadingError.cannotRead) }
        }
        return reader.read(instructions: instructions, prompt: prompt)
    }

    var readContextTokens: Int {
        (active as? TextReading)?.readContextTokens ?? 0
    }
}
