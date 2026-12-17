//
//  M1K3LocalModel.swift
//  M1K3LocalModel
//
//  M1K3, as Apple's Foundation Models `LanguageModel` (macOS 27), for other apps
//  on this Mac. An app writes
//
//      let session = LanguageModelSession(model: M1K3LocalModel(apiKey: key))
//
//  and each turn goes to the brain M1K3 has loaded, through the Local API the user
//  switched on and the key they copied. Nothing new is exposed: the server keeps
//  its own rules (the key, the user first, the brains the user offers). This is
//  ADR 0001's "other apps import M1K3 as a local LanguageModel", built on the
//  Local API instead of linking M1K3's engines into someone else's process.
//
//  Text in, text out. The Local API takes no tools, images or schemas, so the
//  model declares no capabilities and refuses a transcript that holds them;
//  another model's reasoning in the transcript is dropped, not sent.
//
//  Signed: Kev + claude-opus-5.5, 2026-12-17, Confidence 0.7, Prior: none (new file)
//  Review: Kev + claude-opus-5.5, 2026-12-17 — review fold: each streamed piece counts one token, or
//  streamResponse showed nothing until the end; 0/0 usage (unknown) is not reported; an earlier guided
//  prompt no longer breaks the session; a spent cloud allowance stays M1K3's own error (rateLimited said
//  "wait a little"); a too-long conversation marks its counts unknown. Driven locally through the real
//  Local API server code with a stub brain (a scratch harness, not committed; 8 of 8). Confidence 0.75.
//  Open: one run against the app itself, with a real brain loaded (M1K3 ▸ Settings ▸ Server ▸ Local API on).
//  Review: Kev + claude-opus-5.5, 2026-12-17 — code-quality fold: idleTimeout in the configuration; an earlier guided
//  prompt is left out, not sent unanswered.
//

#if compiler(>=6.4) && canImport(FoundationModels)
    import Foundation
    import FoundationModels

    /// One of M1K3's brains, as a Foundation Models `LanguageModel`.
    @available(macOS 27.0, *)
    public struct M1K3LocalModel: LanguageModel {
        public typealias Executor = M1K3LocalModelExecutor

        public let executorConfiguration: M1K3LocalModelExecutor.Configuration

        /// - Parameters:
        ///   - brain: which brain to ask. Nil (the default) asks, at each turn, the brain M1K3 has ready on
        ///     this Mac, since M1K3 answers only with that one. The cloud brain is used only when named.
        ///   - apiKey: the key M1K3 shows in Settings ▸ Server ▸ Local API. Ask the user for it; never ship one.
        ///   - baseURL: the Local API's base, if the user moved its port. Must be `http://127.0.0.1:<port>/v1`.
        ///   - idleTimeout: seconds to wait for the next byte of an answer. A cold brain can take a while.
        public init(
            brain: M1K3Brain? = nil, apiKey: String, baseURL: URL = M1K3LocalClient.defaultBaseURL,
            idleTimeout: TimeInterval = 300
        ) {
            executorConfiguration = .init(baseURL: baseURL, brain: brain, apiKey: apiKey, idleTimeout: idleTimeout)
        }

        /// None: the Local API is text only (no tools, images, guided generation or reasoning events).
        public var capabilities: LanguageModelCapabilities {
            LanguageModelCapabilities([])
        }
    }

    @available(macOS 27.0, *)
    public struct M1K3LocalModelExecutor: LanguageModelExecutor {
        public typealias Model = M1K3LocalModel

        /// What an executor is built from. Foundation Models keys its executors on this, so it holds only values.
        public struct Configuration: Hashable, Sendable, CustomStringConvertible, CustomDebugStringConvertible,
            CustomReflectable
        {
            public var baseURL: URL
            public var brain: M1K3Brain?
            public var apiKey: String
            public var idleTimeout: TimeInterval

            /// Never shows the key.
            public var description: String {
                "M1K3LocalModel(\(brain?.rawValue ?? "the ready brain") at \(baseURL.absoluteString))"
            }

            public var debugDescription: String {
                description
            }

            public var customMirror: Mirror {
                Mirror(self, children: ["baseURL": baseURL, "brain": brain as Any], displayStyle: .struct)
            }
        }

        private let client: M1K3LocalClient
        private let brain: M1K3Brain?

        public init(configuration: Configuration) throws {
            client = try M1K3LocalClient(
                baseURL: configuration.baseURL, apiKey: configuration.apiKey, idleTimeout: configuration.idleTimeout
            )
            brain = configuration.brain
        }

        public nonisolated(nonsending) func respond(
            to request: LanguageModelExecutorGenerationRequest,
            model _: M1K3LocalModel,
            streamingInto channel: LanguageModelExecutorGenerationChannel
        ) async throws {
            if request.schema != nil {
                throw LanguageModelError.unsupportedCapability(.init(
                    capability: .guidedGeneration,
                    debugDescription: "M1K3's Local API answers in text; it cannot follow a generation schema."
                ))
            }
            if !request.enabledToolDefinitions.isEmpty {
                throw LanguageModelError.unsupportedCapability(.init(
                    capability: .toolCalling, debugDescription: "M1K3's Local API takes no tools."
                ))
            }
            let messages = try M1K3TranscriptMapping.messages(from: request.transcript)
            let options = M1K3TranscriptMapping.options(from: request.generationOptions)
            do {
                let brain: M1K3Brain = if let brain { brain } else { try await readyBrain() }
                let ending = try await client.streamChat(model: brain, messages: messages, options: options) { text in
                    // M1K3 writes about one token per piece. A count of 0 holds back every streamResponse
                    // snapshot until the end; the real counts, when M1K3 has them, replace these below.
                    await channel.send(.response(action: .appendText(text, tokenCount: 1)))
                }
                // 0/0 is how M1K3 says "no counts" (Apple's brains): keep the per-piece estimate then.
                if let input = ending.promptTokens, let output = ending.completionTokens, input + output > 0 {
                    await channel.send(.response(action: .updateUsage(
                        input: .init(totalTokenCount: input, cachedTokenCount: 0),
                        output: .init(totalTokenCount: output, reasoningTokenCount: 0)
                    )))
                }
            } catch let error as M1K3LocalModelError {
                throw error.languageModelError ?? error
            } catch let error as URLError where error.code == .timedOut {
                throw LanguageModelError.timeout(.init(debugDescription: "M1K3 sent nothing for too long."))
            }
        }
    }

    @available(macOS 27.0, *)
    extension M1K3LocalModelExecutor {
        /// The brain M1K3 has ready: the first local brain it lists. Never the cloud brain, which sends the
        /// conversation off this Mac and so must be named by the app.
        private nonisolated(nonsending) func readyBrain() async throws -> M1K3Brain {
            guard let ready = try await client.models().first(where: { $0 != .cloud }) else {
                throw M1K3LocalModelError.noBrainReady
            }
            return ready
        }
    }

    /// Turns a Foundation Models transcript and options into what the Local API reads.
    @available(macOS 27.0, *)
    enum M1K3TranscriptMapping {
        /// The conversation as chat messages. Throws `unsupportedTranscriptContent` naming every entry the
        /// Local API cannot read (tool calls and outputs, attachments, structured content).
        ///
        /// A prompt with a response format is left out. M1K3 never answers one (it declares no guided
        /// generation), so it is the trace of a refused call that the framework keeps in the transcript:
        /// refusing it would break every later turn, and sending it would leave an unanswered question.
        /// This turn's own schema is refused in `respond` (`request.schema`).
        static func messages(from transcript: Transcript) throws -> [LocalChatMessage] {
            var messages: [LocalChatMessage] = []
            var unsupported: [Transcript.Entry] = []
            for entry in transcript {
                switch entry {
                case let .instructions(instructions):
                    guard instructions.toolDefinitions.isEmpty, let text = text(of: instructions.segments) else {
                        unsupported.append(entry)
                        continue
                    }
                    messages.append(.init(role: .system, content: text))
                case let .prompt(prompt) where prompt.responseFormat != nil:
                    continue
                case let .prompt(prompt):
                    guard let text = text(of: prompt.segments) else {
                        unsupported.append(entry)
                        continue
                    }
                    messages.append(.init(role: .user, content: text))
                case let .response(response):
                    guard let text = text(of: response.segments) else {
                        unsupported.append(entry)
                        continue
                    }
                    messages.append(.init(role: .assistant, content: text))
                case .reasoning:
                    // Another model's thinking: not M1K3's to read, and not part of what was said.
                    continue
                default:
                    // Tool calls, tool output, data entries (27.2), and anything newer.
                    unsupported.append(entry)
                }
            }
            guard unsupported.isEmpty else {
                throw LanguageModelError.unsupportedTranscriptContent(.init(
                    unsupportedContent: unsupported,
                    debugDescription: "M1K3's Local API reads text turns only: no tool calls, attachments "
                        + "or structured content."
                ))
            }
            return messages
        }

        /// The segments' text, joined by newlines. Nil when any segment is not text.
        private static func text(of segments: [Transcript.Segment]) -> String? {
            var parts: [String] = []
            for segment in segments {
                guard case let .text(text) = segment else { return nil }
                parts.append(text.content)
            }
            return parts.joined(separator: "\n")
        }

        /// What M1K3 honours: the response limit and the temperature (greedy as 0). A seed, top-k and
        /// top-p are not sent: the Local API does not take them.
        static func options(from options: GenerationOptions) -> LocalChatOptions {
            let greedy = options.samplingMode == .greedy
            return LocalChatOptions(
                maxTokens: options.maximumResponseTokens, temperature: greedy ? 0 : options.temperature
            )
        }
    }

    @available(macOS 27.0, *)
    extension M1K3LocalModelError {
        /// The Foundation Models error an app already handles, where one means the same thing. Nil keeps this
        /// error, including a spent cloud allowance: `rateLimited` would tell the app to wait a little, and the
        /// reset can be hours away.
        var languageModelError: LanguageModelError? {
            switch self {
            case let .busy(message, retryAfter):
                .rateLimited(.init(
                    resetDate: retryAfter.map { Date(timeIntervalSinceNow: TimeInterval($0)) },
                    debugDescription: message
                ))
            case let .contentFiltered(message):
                .guardrailViolation(.init(debugDescription: message))
            case let .contextTooLong(message):
                // M1K3 limits a conversation by characters (Mini also by its window), and reports neither
                // count, so both are 0 here and the description says so (the framework drops an executor's
                // metadata on the way to the app): never divide by them.
                .contextSizeExceeded(.init(
                    contextSize: 0, tokenCount: 0, debugDescription: message + " (M1K3 doesn't report the counts.)"
                ))
            default:
                nil
            }
        }
    }
#endif
