//
//  LiteRTBrainProvider.swift
//  M1K3LiteRT
//
//  A Gemma 4 E-series brain on Google's LiteRT-LM engine (ADR 0013). It is the MLX gemma-4
//  brain with the engine swapped: the prompt is rendered by the MLX path's own message
//  mapping and (healed) chat template, sent to LiteRT through a pass-through template, and
//  the reply is parsed by the same mlx-swift-lm tool-call processor. LiteRT only runs it.
//
//  Why a second engine at all: Gemma 4 E4B tied Qwen3.5-4B for Lil in Oct 2026 and lost on
//  memory alone (10.3 GB own peak on MLX against Lil's 5 GB cap). On LiteRT the 2026-12-17
//  spike measured 2.2 GB with vision and a 3.4K prompt at an 8K window, 3.1 GB at the full
//  32K window. Kev, 2026-12-17: "LiteRT for Gemma is a big win, especially because of US
//  open weight models usage."
//
//  Engine-backed, so like MLX it is verified by launch (SelfTest CHATEVAL), not `swift test`.
//  The pure halves (catalogue and pins, delta, thought channel, sampling, the old marker's clean-up) are unit-tested.
//
//  Safety, from the 2026-12-17 challenger pass:
//  - one generation at a time (LiteRTGate), so a background utility cannot open a second
//    conversation on the engine mid-turn;
//  - a conversation is never destroyed while LiteRT may still call back into it (upstream
//    #2613 / #3771): replaced or cancelled ones wait in `retired` until only we hold them;
//  - after every send the KV's own token count is checked against what the session believes
//    it holds, and any drift forces a fresh prefill next time (logged), so an appended tail
//    can never land on a cache that differs from the render;
//  - the render is checked to re-encode to the template's own token ids (logged when not).
//
//  Signed: Kev + claude-opus-5-5, 2026-12-17, Confidence 0.7 (spike-proven pieces, first
//  assembly; the audition decides). Prior: Unknown (new file).
//  Open: no persona-prefix KV reuse across turns yet (Conversation.clone() could carry one);
//  no ImageLooking / ImageCaptioning / TextReading / RawChat / ThinkBudgetForcing surfaces
//  (ADR 0013 lists them as owed before any swap); iOS compiles but is wired nowhere; a text
//  turn never appends (its KV sits past the mirror); no shutdown drains stopped conversations.
//  Review: Kev + claude-opus-5-5, 2026-12-17 — the branch review and the live soak folded in. A stop
//  before the stream starts no longer cancels-then-sends on one conversation (`StopState`, and a
//  cancellation check before the engine is touched); a restart no longer holds the old conversation
//  (which made every turn after a stop wait 3 s+); a fresh seed per conversation; `card-mode` reaches
//  the sampler; plain turns carry the instructions override or the persona, as MLX's do. The
//  cancel-storm soak (LiteRTLiveSoakTests) now passes on this Mac, so it leaves the Open line.
//  Confidence 0.75.
//  Review: Kev + claude-opus-5-5, 2026-12-17 — `maxWindowTokens` now reads `LiteRTWindow.max`, where the eval's
//  window knob is parsed and tested. No behaviour change. Confidence unchanged.
//  Review: Kev + claude-opus-5-5, 2026-12-17 — the `litert send` log line now carries the window and per-send
//  timings (openMs: retire + purge + open; firstMs: send to first streamed piece, so prefill; sendMs; pieces),
//  so the window A/B measures prefill and decode instead of modelling them. Log only. Confidence unchanged.
//  Review: Kev + claude-opus-5-5, 2026-12-17 — a failed send now logs `litert send failed` (window, elapsed,
//  pieces, cause) before it rethrows: the agent's fallback answer is scored like any other, so a failure that
//  left no line could pass for a fast turn (the code-quality review). Log only. Confidence unchanged.
//  Review: Kev + claude-opus-5-5, 2026-12-18 — `defaultWindowTokens` (`LiteRTWindow.standard`, 16,384) is the
//  convenience init's default window, from the in-app A/B; the clamp stays `maxWindowTokens`, so 32,000 is still
//  reachable. Eval-only: no send guard yet (ADR 0013). Confidence 0.85.
//  Review: Kev + claude-opus-5-5, 2026-12-18 — `ensureLoaded` downloads the tokenizer files and the bundle with the
//  catalogue's pins (`MLXPathShared.download(repo:pin:)`): every file is hash-checked, a load whose files verify makes
//  no Hub call (each load received 48,559 B and sent 19,362 B before), and a pinned file still missing is refused by
//  name. `LiteRTFileCheck` still re-checks the bundle for now. Confidence 0.75 — verified by launch only: the
//  skip log line twice per load, nettop at 0 bytes, and a load with Wi-Fi off are owed.
//  Review: Kev + claude-opus-5-5, 2026-12-18 — LiteRTFileCheck retired (Kev's call): the bundle pin through the shared
//  downloader is the one check before the engine opens the file, so no second 3.5 GB hash; a bundle that fails it is
//  deleted and refused (ADR 0002), and with `.litertlm` now a weight file an interrupted download resumes. Before the
//  bundle download, `ensureLoaded` deletes any `<file>.verified` marker an earlier build left in the folder.
//  Confidence 0.75 — verified by launch only, as above; the kill-at-half resume drill is owed too.
//  Review: Kev + Claude Code, 2026-12-24 — every send counts its render first (`LiteRTSendBudget`, images included): the
//  answer is capped to the room left, and a prompt with none is refused as `LiteRTContextTooLong` before a conversation
//  opens. The agent still falls back as it did; a reply a person reads is owed with the brain itself. Confidence 0.85.

#if canImport(LiteRTLM)
    import Foundation
    import LiteRTLM
    import M1K3Inference
    import M1K3MLX
    import MLXLMCommon
    import MLXVLM
    import os
    import Synchronization

    let liteRTLog = Logger(subsystem: "app.m1k3", category: "litert")

    public final class LiteRTBrainProvider: ToolCallingProvider, ModelPreloading, TokenCounting, @unchecked Sendable {
        /// LiteRT's largest window for the main E-series bundles (`LiteRTWindow.max`).
        public static let maxWindowTokens = LiteRTWindow.max
        /// The window a provider built without one gets (`LiteRTWindow.standard`, 16,384).
        public static let defaultWindowTokens = LiteRTWindow.standard

        public let model: LiteRTModel
        public let maxTokens: Int
        let sampling: LiteRTSampling
        let runner: LiteRTRunner

        /// - Parameters:
        ///   - maxTokens: the generation cap the tier is built with (HistoryBudgetPolicy).
        ///   - windowTokens: the KV window. LiteRT allocates all of it up front, and decode
        ///     slows as it grows (E4B on an M1 Max: ~52 tok/s at 8K, ~36 at 32K). Unset takes
        ///     `defaultWindowTokens` (16,384); anything above `maxWindowTokens` is clamped to it.
        ///   - environment: `M1K3_SAMPLING` picks the sampling arm, as for MLX;
        ///     `M1K3_LITERT_APPEND=0` turns off appending to a live conversation (every send
        ///     prefills the whole render), the A/B arm for the delta path.
        public convenience init(
            model: LiteRTModel, maxTokens: Int, windowTokens: Int = LiteRTBrainProvider.defaultWindowTokens,
            environment: [String: String] = ProcessInfo.processInfo.environment
        ) {
            self.init(
                model: model, maxTokens: maxTokens, windowTokens: windowTokens,
                sampling: LiteRTSampling(
                    profile: SamplingProfile.resolve(modelID: model.id, environment: environment, thinking: false)
                ),
                appendAllowed: environment["M1K3_LITERT_APPEND"] != "0"
            )
        }

        /// The seam the live tests use (greedy sampling, the append path on or off).
        init(model: LiteRTModel, maxTokens: Int, windowTokens: Int, sampling: LiteRTSampling, appendAllowed: Bool) {
            self.model = model
            self.maxTokens = maxTokens
            self.sampling = sampling
            runner = LiteRTRunner(
                model: model, windowTokens: min(windowTokens, Self.maxWindowTokens), appendAllowed: appendAllowed
            )
        }

        public var name: String {
            model.id
        }

        public var isAvailable: Bool {
            true
        }

        public var supportsToolCalls: Bool {
            true
        }

        public func prepare(progress: @escaping @Sendable (Double) -> Void) async throws {
            try await runner.gate.run { _ = try await runner.ensureLoaded(progress: progress) }
        }

        public func tokenCount(_ text: String) async -> Int? {
            runner.loadedTokenizer?.encode(text: text, addSpecialTokens: false).count
        }

        /// The system turn a plain generation carries, as on the MLX path: the task's override
        /// (`InferenceIntent.withInstructions`, e.g. summaries), else the compact persona.
        var plainTurn: ToolMessage {
            .system(InferenceIntent.instructions ?? M1K3Persona.compactPrompt(for: personaVariant))
        }

        public func generate(prompt: String) async throws -> String {
            let session = LiteRTToolTurnSession(provider: self, tools: [])
            let turn = try await session.send([plainTurn, .user(prompt)], onToken: { _ in })
            await session.finish()
            switch turn {
            case let .text(text): return text
            case let .rejectedToolCalls(_, text): return text
            case .toolCalls: return ""
            }
        }

        public func generateStreaming(prompt: String) -> AsyncStream<String> {
            AsyncStream { continuation in
                let task = Task {
                    let session = LiteRTToolTurnSession(provider: self, tools: [])
                    do {
                        _ = try await session.send([plainTurn, .user(prompt)], onToken: { continuation.yield($0) })
                    } catch {
                        liteRTLog.error("litert streaming failed: \(String(describing: error), privacy: .public)")
                    }
                    await session.finish()
                    continuation.finish()
                }
                continuation.onTermination = { _ in task.cancel() }
            }
        }

        public func continueToolTurn(messages: [ToolMessage], tools: [ToolDefinition]) async throws -> ToolTurn {
            let session = LiteRTToolTurnSession(provider: self, tools: tools)
            let turn = try await session.send(messages, onToken: { _ in })
            await session.finish()
            return turn
        }

        public func makeToolTurnSession(
            tools: [ToolDefinition], options _: ToolTurnOptions
        ) async throws -> any ToolTurnSession {
            // Gemma 4's template is not in ThinkingToggleSupport, so the MLX gemma-4 path passes no
            // enable_thinking and the template's default (off) holds. This brain does the same.
            LiteRTToolTurnSession(provider: self, tools: tools)
        }

        /// The whole transcript as the MLX gemma-4 brain would render it, as text with `<bos>`
        /// dropped, plus the images its user turns carry, in order.
        func render(
            _ transcript: [ToolMessage], tools: [ToolDefinition], tokenizer: any MLXLMCommon.Tokenizer
        ) throws -> (text: String, images: [URL], specs: [ToolSpec]?) {
            let inputs = MLXPathShared.templateInputs(
                transcript: transcript, tools: tools, format: .gemma4, imagesAllowed: model.seesImages
            )
            let messages = Gemma4MessageGenerator().generate(messages: inputs.chat)
            let ids = try tokenizer.applyChatTemplate(messages: messages, tools: inputs.specs, additionalContext: nil)
            let decoded = tokenizer.decode(tokenIds: ids, skipSpecialTokens: false)
            // The text goes back through a tokenizer (LiteRT's) on the far side, so check that it
            // re-encodes to the template's own ids. A miss is logged, not fatal: same vocabulary.
            let again = tokenizer.encode(text: decoded, addSpecialTokens: false)
            if again != ids {
                let at = zip(again, ids).enumerated().first { $0.element.0 != $0.element.1 }?.offset
                    ?? min(again.count, ids.count)
                liteRTLog.notice(
                    "litert render roundtrip differs: ids=\(ids.count) reencoded=\(again.count) firstDiff=\(at)"
                )
            }
            let images: [URL] = model.seesImages
                ? transcript.flatMap { message -> [URL] in
                    if case let .user(_, attached) = message { return attached.map(\.url) }
                    return []
                }
                : []
            return (LiteRTPromptDelta.strippingBOS(decoded), images, inputs.specs)
        }
    }

    /// One agent turn on LiteRT. Re-renders the whole transcript each send (as the MLX session
    /// does) and lets the runner send only the new tail when the live conversation holds the rest.
    final class LiteRTToolTurnSession: ToolTurnSession, @unchecked Sendable {
        private let id = UUID()
        private let provider: LiteRTBrainProvider
        private let tools: [ToolDefinition]
        private let transcript = Mutex(ToolTurnTranscript())

        init(provider: LiteRTBrainProvider, tools: [ToolDefinition]) {
            self.provider = provider
            self.tools = tools
        }

        func send(
            _ messages: [ToolMessage], onToken: @escaping @Sendable (String) -> Void
        ) async throws -> ToolTurn {
            let full = transcript.withLock { state in
                state.recordSent(messages)
                return state.full
            }
            let runner = provider.runner
            let provider = provider
            let tools = tools
            let owner = id
            let turn: ToolTurn = try await runner.gate.run {
                try Task.checkCancellation() // stopped while queued: don't open or prefill anything
                let loaded = try await runner.ensureLoaded(progress: { _ in })
                let rendered = try provider.render(full, tools: tools, tokenizer: loaded.tokenizer)
                let processor = ToolCallProcessor(format: .gemma4, tools: rendered.specs, toolCallPolicy: .init())
                var thought = LiteRTThoughtStream()
                var visible = ""
                var calls: [ParsedToolCall] = []
                var rejections: [RejectedToolCall] = []
                func take(_ outputs: [ToolCallProcessor.Output]) {
                    for output in outputs {
                        switch output {
                        case let .response(text):
                            guard !text.isEmpty else { continue }
                            visible += text
                            onToken(text)
                        case let .toolCall(call):
                            calls.append(MLXPathShared.parsedToolCall(call))
                        case let .rejectedToolCall(rejection):
                            rejections.append(rejection)
                            MLXPathShared.logRejected(rejection, label: "litertToolTurn")
                        }
                    }
                }
                try await runner.sendLocked(
                    owner: owner, fullRender: rendered.text, images: rendered.images,
                    sampling: provider.sampling, maxOutputTokens: provider.maxTokens
                ) { piece, thoughtDelta in
                    take(processor.processChunkOutputs(thought.feed(text: piece, thought: thoughtDelta)))
                }
                let tail = thought.finish()
                if !tail.isEmpty { take(processor.processChunkOutputs(tail)) }
                take(processor.processEOSOutputs())
                if !calls.isEmpty { return .toolCalls(calls) }
                let prose = visible.trimmingCharacters(in: .whitespacesAndNewlines)
                return rejections.isEmpty
                    ? .text(prose)
                    : .rejectedToolCalls(reason: MLXPathShared.rejectionSummary(rejections), text: prose)
            }
            transcript.withLock { $0.recordGenerated(turn) }
            return turn
        }

        func finish() async {
            provider.runner.release(owner: id)
        }
    }

    /// The engine, and the ONE live conversation (one KV window at a time, as an MLX session holds
    /// one cache). Every touch of either happens inside `gate`, strictly in order.
    final class LiteRTRunner: @unchecked Sendable {
        struct Loaded {
            let engine: Engine
            let tokenizer: any MLXLMCommon.Tokenizer
        }

        /// Renders nothing of its own: M1K3's render goes to the tokenizer untouched (the spike:
        /// same KV count and same greedy output as LiteRT's own Gemma 4 template).
        static let passThroughTemplate = """
        {%- for m in messages -%}{%- if m['content'] is string -%}{{ m['content'] }}{%- else -%}\
        {%- for c in m['content'] -%}{%- if c['type'] == 'text' -%}{{ c['text'] }}{%- endif -%}{%- endfor -%}\
        {%- endif -%}{%- endfor -%}
        """

        let gate = LiteRTGate()
        private let model: LiteRTModel
        private let windowTokens: Int
        private let appendAllowed: Bool
        private let state = Mutex(State())

        private struct State {
            var loaded: Loaded?
            var conversation: Conversation?
            var owner: UUID?
            var held = ""
            /// Conversations we no longer use but LiteRT may still hold (an in-flight stream keeps
            /// its conversation alive until its final callback). Dropped only once ours is the
            /// last reference, so the native delete never runs on LiteRT's callback thread.
            var retired: [Conversation] = []
            var appends = 0
            var restarts = 0
            var kvMismatches = 0
            /// The last send's KV count and what its mirror tokenises to.
            var lastKV = (actual: 0, mirror: 0)
            /// The answer cap the last send was given (`LiteRTSendBudget`).
            var lastAnswerCap = 0
        }

        init(model: LiteRTModel, windowTokens: Int, appendAllowed: Bool) {
            self.model = model
            self.windowTokens = windowTokens
            self.appendAllowed = appendAllowed
        }

        var loadedTokenizer: (any MLXLMCommon.Tokenizer)? {
            state.withLock { $0.loaded?.tokenizer }
        }

        /// How sends went so far: appended to a held conversation, restarted from the whole render,
        /// or found the KV count off its mirror. Read by the live soak; the same numbers are logged.
        var counts: (appends: Int, restarts: Int, kvMismatches: Int, retiredHeld: Int, lastKV: (actual: Int, mirror: Int)) {
            state.withLock { s in
                let retiredHeld: Int = s.retired.count
                return (s.appends, s.restarts, s.kvMismatches, retiredHeld, s.lastKV)
            }
        }

        /// What the last send's answer was held to: read by the drill.
        var lastAnswerCap: Int {
            state.withLock { $0.lastAnswerCap }
        }

        /// Call inside `gate`.
        func ensureLoaded(progress: @escaping @Sendable (Double) -> Void) async throws -> Loaded {
            if let loaded = state.withLock({ $0.loaded }) { return loaded }
            let clock = ContinuousClock()
            let started = clock.now
            // Both downloads carry the catalogue's pin, so a folder that already verifies returns before any Hub
            // call, a mismatch is deleted and refused, and a file still missing is refused by name.
            let tokenizerFolder = try await MLXPathShared.download(repo: model.tokenizerRepo, pin: model.tokenizerPin)
            let tokenizer = try await MLXPathShared.loadTokenizer(from: tokenizerFolder)
            // The retired LiteRTFileCheck left `<file>.verified` inside the bundle folder: a file with no Hub record,
            // which Hub's offline walk reads as a broken download. The download's own check replaces it.
            let id = model.id, bundle = model.file
            if LiteRTFileCheck.removeLegacyMarker(in: MLXPathShared.localFolder(repo: id), file: bundle) {
                liteRTLog.notice("litert removed the retired .verified marker beside \(bundle, privacy: .public)")
            }
            // The bundle pin is the only check before the engine opens the file: verified, or deleted and refused.
            let bundleFolder = try await MLXPathShared.download(
                repo: id, pin: model.bundlePin, progress: { progress($0.fractionCompleted * 0.95) }
            )
            let file = bundleFolder.appendingPathComponent(bundle)
            let cache = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0]
                .appendingPathComponent("litert", isDirectory: true)
            try FileManager.default.createDirectory(at: cache, withIntermediateDirectories: true)
            // Speculative decoding stays off, explicitly: every kind of it lost on M1-class GPUs
            // (measured four times; the standing rule is not to re-run it there).
            let config = try EngineConfig(
                modelPath: file.path, backend: .gpu, visionBackend: model.seesImages ? .gpu : nil,
                maxNumTokens: windowTokens, cacheDir: cache.path,
                speculativeDecodingConfig: SpeculativeDecodingConfig(mode: .off)
            )
            let engine = Engine(engineConfig: config)
            try await engine.initialize()
            let loaded = Loaded(engine: engine, tokenizer: tokenizer)
            state.withLock { $0.loaded = loaded }
            progress(1)
            let window = windowTokens, append = appendAllowed
            let seconds = Int((clock.now - started).components.seconds)
            liteRTLog.notice("litert loaded \(id, privacy: .public) window=\(window) append=\(append) in \(seconds)s")
            return loaded
        }

        /// One generation. Call inside `gate`. `onChunk` gets each streamed text delta and its
        /// thought-channel delta, synchronously, in order.
        func sendLocked(
            owner: UUID, fullRender: String, images: [URL], sampling: LiteRTSampling, maxOutputTokens: Int,
            onChunk: (String, String?) -> Void
        ) async throws {
            let loaded = try await ensureLoaded(progress: { _ in })
            await purgeRetired()
            try Task.checkCancellation()
            // Counted on the whole render, appended or not: the window holds all of it either way. Before anything
            // opens, so a refusal leaves the live conversation as it was.
            let answerTokens: Int
            do {
                answerTokens = try LiteRTSendBudget.answerTokens(
                    promptTokens: loaded.tokenizer.encode(text: fullRender, addSpecialTokens: true).count,
                    images: images.count, cap: maxOutputTokens, window: windowTokens
                )
            } catch {
                liteRTLog.error("litert send refused: \(String(describing: error), privacy: .public)")
                throw error
            }
            state.withLock { $0.lastAnswerCap = answerTokens }
            // Only the text: a reference to the live conversation held here across a restart would
            // keep it from ever reading as ours alone, so the purge would wait out its deadline.
            let held = state.withLock { s in
                appendAllowed && s.owner == owner && s.conversation != nil ? s.held : ""
            }
            let conversation: Conversation
            let text: String
            // Per-send timings for the log line (the window A/B, 2026-12-17): LiteRT records none in the
            // scorecards, so prefill and decode are read from here.
            let clock = ContinuousClock()
            let opened = clock.now
            switch LiteRTPromptDelta.plan(held: held, fullRender: fullRender) {
            case let .append(tail):
                // `held` is only non-empty with a live conversation of this owner, and the gate
                // keeps it there.
                conversation = state.withLock { $0.conversation }!
                text = tail
                state.withLock { $0.appends += 1 }
            case let .restart(whole):
                conversation = try await openConversation(loaded, sampling: sampling, owner: owner)
                text = whole
                state.withLock { $0.restarts += 1 }
            }
            let placeholders = text.components(separatedBy: "<|image|>").count - 1
            var contents: [Content] = placeholders > 0 ? images.suffix(placeholders).map { .imageFile($0.path) } : []
            contents.append(.text(text))
            let repetition = sampling.repetitionPenalty.map {
                RepetitionPenaltyConfig(repetitionPenalty: $0, windowSize: sampling.repetitionWindow)
            }
            var generated = ""
            var pieces = 0
            let sent = clock.now
            var firstPiece: ContinuousClock.Instant?
            // LiteRT: a conversation is never used after `cancel()`, and no two calls on it overlap.
            // So a stop that arrives before or during the (synchronous) send call is held until the
            // call returns, and `cancel()` runs once, after it.
            let stop = Mutex(StopState.notStarted)
            do {
                try Task.checkCancellation()
                try await withTaskCancellationHandler {
                    let stream = conversation.sendMessageStream(
                        Message(contents: Contents(contents: contents), role: .user),
                        repetitionPenaltyConfig: repetition, maxOutputTokens: answerTokens
                    )
                    if stop.withLock({ $0.started() }) { try? conversation.cancel() }
                    for try await message in stream {
                        let piece = message.contents.toString
                        if firstPiece == nil { firstPiece = clock.now }
                        pieces += 1
                        generated += piece
                        onChunk(piece, message.channels["thought"])
                    }
                } onCancel: {
                    if stop.withLock({ $0.requested() }) { try? conversation.cancel() }
                }
                try Task.checkCancellation()
            } catch {
                // A failed or cancelled conversation is never reused (upstream #4612): retire it
                // and let the next send prefill afresh.
                retireCurrent()
                // Logged so a failed send is counted: the agent then falls back to a plain answer, which
                // the eval scores like any other (the 2026-12-17 review). Cancellation is a stop, not a failure.
                if !(error is CancellationError) {
                    let window = windowTokens, chars = text.count, elapsedMs = Self.ms(clock.now - sent)
                    let cause = String(describing: error)
                    let streamed = pieces
                    liteRTLog.error(
                        """
                        litert send failed window=\(window) chars=\(chars) elapsedMs=\(elapsedMs) \
                        pieces=\(streamed): \(cause, privacy: .public)
                        """
                    )
                }
                throw error
            }
            let done = clock.now
            let openMs = Self.ms(sent - opened), sendMs = Self.ms(done - sent)
            let firstMs = firstPiece.map { Self.ms($0 - sent) } ?? -1
            let window = windowTokens
            // What the session believes the KV holds, checked against the KV's own count (BOS
            // included). Drift of any kind means the next send must not append.
            let mirror = fullRender + generated
            let tokenizer = loaded.tokenizer
            let count = { (text: String) in tokenizer.encode(text: text, addSpecialTokens: true).count }
            let expected = count(mirror)
            let actual = (try? conversation.getTokenCount()) ?? -1
            let nowHeld = LiteRTPromptDelta.heldAfterTurn(mirror: mirror, kvTokens: actual, tokenCount: count)
            let stats = state.withLock { s -> (Int, Int, Int) in
                s.lastKV = (actual, expected)
                if let nowHeld {
                    s.held = nowHeld
                } else {
                    s.held = ""
                    s.kvMismatches += 1
                }
                return (s.appends, s.restarts, s.kvMismatches)
            }
            liteRTLog.notice(
                """
                litert send \(text.count == fullRender.count ? "full" : "append", privacy: .public) \
                chars=\(text.count)/\(fullRender.count) kv=\(actual) mirror=\(expected) generated=\(generated.count) \
                appends=\(stats.0) restarts=\(stats.1) kvMismatches=\(stats.2) \
                answerCap=\(answerTokens)/\(maxOutputTokens) window=\(window) \
                openMs=\(openMs) firstMs=\(firstMs) sendMs=\(sendMs) pieces=\(pieces)
                """
            )
        }

        static func ms(_ duration: Duration) -> Int {
            Int(duration / .milliseconds(1))
        }

        private func openConversation(_ loaded: Loaded, sampling: LiteRTSampling, owner: UUID) async throws -> Conversation {
            // Retire the old conversation BEFORE opening the next, so only one KV window is live.
            retireCurrent()
            await purgeRetired(waitingUpTo: .seconds(3))
            // A stop during that wait ends the purge early: open nothing, so a second KV window never
            // sits beside one LiteRT still holds. (`retireCurrent` already cleared owner and held.)
            try Task.checkCancellation()
            let sampler = try SamplerConfig(
                topK: sampling.topK, topP: sampling.topP, temperature: sampling.temperature,
                seed: Int.random(in: 0 ... Int(Int32.max))
            )
            let conversation = try await loaded.engine.createConversation(
                with: ConversationConfig(
                    samplerConfig: sampler, automaticToolCalling: false,
                    speculativeDecodingConfig: SpeculativeDecodingConfig(mode: .off),
                    chatTemplate: Self.passThroughTemplate
                )
            )
            state.withLock { s in
                s.conversation = conversation
                s.owner = owner
                s.held = ""
            }
            return conversation
        }

        private func retireCurrent() {
            state.withLock { s in
                if let old = s.conversation { s.retired.append(old) }
                s.conversation = nil
                s.owner = nil
                s.held = ""
            }
        }

        /// Drop every retired conversation that only we still hold. With a wait, keep checking
        /// for a while (a cancelled stream reaches its final callback shortly after `cancel()`).
        private func purgeRetired(waitingUpTo limit: Duration = .zero) async {
            let clock = ContinuousClock()
            let deadline = clock.now + limit
            while true {
                var released: [Conversation] = []
                let left = state.withLock { s -> Int in
                    // Each is MOVED out of the array before the check, so the array's own reference
                    // cannot make it read as shared. A unique one leaves the lock in `released`, and is
                    // freed (the native delete) on our side, after the lock is let go.
                    var kept: [Conversation] = []
                    while var conversation = s.retired.popLast() {
                        if isKnownUniquelyReferenced(&conversation) {
                            released.append(conversation)
                        } else {
                            kept.append(conversation)
                        }
                    }
                    s.retired = kept
                    return kept.count
                }
                released.removeAll()
                if left == 0 || clock.now >= deadline {
                    if left > 0 { liteRTLog.notice("litert \(left) retired conversation(s) still held by LiteRT") }
                    return
                }
                do { try await Task.sleep(for: .milliseconds(20)) } catch { return }
            }
        }

        /// The session is over: forget whose the conversation is, so the next session cannot append
        /// to it. It stays allocated until the next one replaces it.
        func release(owner: UUID) {
            state.withLock { s in
                if s.owner == owner {
                    s.owner = nil
                    s.held = ""
                }
            }
        }
    }

    /// Who calls `cancel()` on a send: the stop handler if the stream has started, else the send
    /// itself, right after its native call returns. Exactly one of them, at most once.
    enum StopState: Equatable {
        case notStarted, started, stopRequested, cancelled

        /// The send call returned. True if a stop came in meanwhile, so the caller cancels now.
        mutating func started() -> Bool {
            if self == .stopRequested {
                self = .cancelled
                return true
            }
            self = .started
            return false
        }

        /// A stop arrived. True if the stream is running, so the handler cancels now.
        mutating func requested() -> Bool {
            switch self {
            case .started:
                self = .cancelled
                return true
            case .notStarted:
                self = .stopRequested
                return false
            case .stopRequested, .cancelled:
                return false
            }
        }
    }

    /// A FIFO async lock: one generation on the engine at a time, in arrival order.
    final class LiteRTGate: Sendable {
        private struct State {
            var busy = false
            var waiters: [CheckedContinuation<Void, Never>] = []
        }

        private let state = Mutex(State())

        func run<T>(_ body: () async throws -> T) async throws -> T {
            await acquire()
            defer { release() }
            return try await body()
        }

        private func acquire() async {
            await withCheckedContinuation { (continuation: CheckedContinuation<Void, Never>) in
                let now = state.withLock { s -> Bool in
                    if !s.busy {
                        s.busy = true
                        return true
                    }
                    s.waiters.append(continuation)
                    return false
                }
                if now { continuation.resume() }
            }
        }

        private func release() {
            let next = state.withLock { s -> CheckedContinuation<Void, Never>? in
                guard !s.waiters.isEmpty else {
                    s.busy = false
                    return nil
                }
                return s.waiters.removeFirst()
            }
            next?.resume()
        }
    }
#endif
