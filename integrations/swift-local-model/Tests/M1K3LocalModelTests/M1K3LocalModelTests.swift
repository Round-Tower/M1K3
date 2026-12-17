//
//  M1K3LocalModelTests.swift
//  M1K3LocalModelTests
//
//  M1K3 as a Foundation Models `LanguageModel`, driven the way an app drives it:
//  a real LanguageModelSession over a loopback stub of the Local API. Pins what
//  reaches the server (the whole conversation, instructions first, options), the
//  answer and usage that come back, the errors an app already handles, and the
//  transcript content the Local API cannot read.
//
//  Compiles only where the SDK has the macOS 27 protocol, like the source.
//
//  Signed: Kev + claude-opus-5.5, 2026-12-17, Confidence 0.7, Prior: none (new file)
//  Review: Kev + claude-opus-5.5, 2026-12-17 — code-quality fold: usage 7 against 2 pieces (replaced, not summed),
//  the timeout, the guided prompt left out of the next turn.
//

#if compiler(>=6.4) && canImport(FoundationModels)
    import Foundation
    import FoundationModels
    @testable import M1K3LocalModel
    import Testing

    @available(macOS 27.0, *)
    private func session(
        _ pieces: [Data], instructions: String? = nil, brain: M1K3Brain? = .lil,
        _ body: (LanguageModelSession, StubServer) async throws -> Void
    ) async throws {
        try await session(replies: [pieces], instructions: instructions, brain: brain, body)
    }

    @available(macOS 27.0, *)
    private func session(
        replies: [[Data]], instructions: String? = nil, brain: M1K3Brain?, tools: [any Tool] = [],
        pause: DispatchTimeInterval = .milliseconds(5),
        _ body: (LanguageModelSession, StubServer) async throws -> Void
    ) async throws {
        let server = try StubServer(replies: replies, pause: pause)
        let url = try await server.start()
        defer { server.stop() }
        let model = M1K3LocalModel(brain: brain, apiKey: "sk-test", baseURL: url)
        try await body(LanguageModelSession(model: model, tools: tools, instructions: instructions), server)
    }

    @available(macOS 27.0, *)
    @Generable struct Thing {
        var name: String
    }

    @available(macOS 27.0, *)
    struct EchoTool: Tool {
        let name = "echo"
        let description = "Repeats the text."

        @Generable struct Arguments {
            var text: String
        }

        func call(arguments: Arguments) async throws -> String {
            arguments.text
        }
    }

    private func messages(_ request: Data?) -> [[String: String]] {
        (request?.requestJSON?["messages"] as? [[String: String]]) ?? []
    }

    @Suite(.enabled(if: ProcessInfo.processInfo.operatingSystemVersion.majorVersion >= 27))
    struct LanguageModelSessionTests {
        @available(macOS 27.0, *)
        @Test func answersThroughASession() async throws {
            try await session(Reply.answer(["Hello", " pal"], prompt: 30, completion: 7),
                              instructions: "Be brief.")
            { session, server in
                let response = try await session.respond(to: "Hi")
                #expect(response.content == "Hello pal")
                let sent = try #require(server.requests.first)
                #expect(sent.requestJSON?["model"] as? String == "lil-m1k3")
                #expect(messages(sent) == [
                    ["role": "system", "content": "Be brief."],
                    ["role": "user", "content": "Hi"],
                ])
                #expect(session.usage.input.totalTokenCount == 30)
                // 7, not the 2 pieces: M1K3's count replaces the per-piece estimate.
                #expect(session.usage.output.totalTokenCount == 7)
            }
        }

        @available(macOS 27.0, *)
        @Test func theSecondTurnSendsTheWholeConversation() async throws {
            // One reply per connection; the stub serves the same answer twice.
            try await session(Reply.answer(["Fine."]), brain: .big) { session, server in
                _ = try await session.respond(to: "How are you?")
                _ = try await session.respond(to: "And now?")
                #expect(server.requests.count == 2)
                #expect(messages(server.requests.last) == [
                    ["role": "user", "content": "How are you?"],
                    ["role": "assistant", "content": "Fine."],
                    ["role": "user", "content": "And now?"],
                ])
                #expect(server.requests.last?.requestJSON?["model"] as? String == "big-m1k3")
            }
        }

        @available(macOS 27.0, *)
        @Test func withNoBrainNamedItAsksTheReadyOne() async throws {
            let list = Reply.json(200, #"{"object":"list","data":[{"id":"big-m1k3"},{"id":"cloud-m1k3"}]}"#)
            try await session(replies: [list, Reply.answer(["Hi from Big."])], brain: nil) { session, server in
                let response = try await session.respond(to: "Hi")
                #expect(response.content == "Hi from Big.")
                #expect(server.requests.first?.requestHead.hasPrefix("GET /v1/models ") == true)
                #expect(server.requests.last?.requestJSON?["model"] as? String == "big-m1k3")
            }
        }

        @available(macOS 27.0, *)
        @Test func theCloudBrainIsNeverPickedForTheApp() async throws {
            let list = Reply.json(200, #"{"object":"list","data":[{"id":"cloud-m1k3"}]}"#)
            try await session(replies: [list], brain: nil) { session, server in
                await #expect(throws: M1K3LocalModelError.noBrainReady) { try await session.respond(to: "Hi") }
                #expect(server.requests.count == 1)
            }
        }

        @available(macOS 27.0, *)
        @Test func streamedPiecesArriveBeforeTheAnswerEnds() async throws {
            // 150 ms between pieces: a stream that only shows the whole answer at the end would give one snapshot.
            try await session(
                replies: [Reply.answer(["One", " two", " three", " four"])], brain: .lil, pause: .milliseconds(150)
            ) { session, _ in
                var snapshots: [String] = []
                for try await snapshot in session.streamResponse(to: "Count") {
                    if snapshots.last != snapshot.content { snapshots.append(snapshot.content) }
                }
                #expect(snapshots.last == "One two three four")
                #expect(snapshots.count > 2, "\(snapshots)")
                #expect(snapshots.dropLast().allSatisfy { "One two three four".hasPrefix($0) })
            }
        }

        @available(macOS 27.0, *)
        @Test func usageThatSaysZeroIsNotReported() async throws {
            // Apple-backed brains report 0/0, meaning unknown: the per-piece counts stand instead.
            try await session(Reply.answer(["a", "b", "c"], prompt: 0, completion: 0)) { session, _ in
                _ = try await session.respond(to: "Hi")
                #expect(session.usage.output.totalTokenCount == 3)
            }
        }

        @available(macOS 27.0, *)
        @Test func aSpentCloudAllowanceIsM1K3sOwnError() async throws {
            // Not rateLimited: that tells an app to wait a little, and the reset can be hours away.
            let body = #"{"error":{"message":"This Mac has reached its limit.","type":"insufficient_quota","code":"insufficient_quota"}}"#
            try await session(Reply.json(429, body), brain: .cloud) { session, _ in
                await #expect(throws: M1K3LocalModelError.quotaExhausted("This Mac has reached its limit.")) {
                    try await session.respond(to: "Hi")
                }
            }
        }

        @available(macOS 27.0, *)
        @Test func aTooLongConversationSaysItsCountsAreUnknown() async throws {
            let body = #"{"error":{"message":"Too long.","type":"invalid_request_error","code":"context_length_exceeded"}}"#
            try await session(Reply.json(400, body)) { session, _ in
                do {
                    _ = try await session.respond(to: "Hi")
                    Issue.record("a too-long conversation answered")
                } catch let LanguageModelError.contextSizeExceeded(exceeded) {
                    #expect(exceeded.contextSize == 0 && exceeded.tokenCount == 0)
                    // The framework passes the description through and drops an executor's metadata, so the note rides
                    // there.
                    #expect(exceeded.debugDescription.contains("doesn't report the counts"))
                }
            }
        }

        @available(macOS 27.0, *)
        @Test func toolsAreRefusedBeforeAnythingIsSent() async throws {
            try await session(replies: [Reply.answer(["no"])], brain: .lil, tools: [EchoTool()]) { session, server in
                // The framework refuses it ("does not support tool calling") from the empty capabilities.
                await #expect(throws: (any Error).self) { try await session.respond(to: "Echo hi") }
                #expect(server.requests.isEmpty)
            }
        }

        @available(macOS 27.0, *)
        @Test func guidedGenerationIsRefusedAndTheSessionGoesOn() async throws {
            try await session(Reply.answer(["Fine."])) { session, server in
                await #expect(throws: (any Error).self) { try await session.respond(
                    to: "A thing",
                    generating: Thing.self
                ) }
                #expect(server.requests.isEmpty)
                // The refused call stays in the transcript; the next plain turn must neither break on it nor
                // send its unanswered prompt.
                let next = try await session.respond(to: "Hi")
                #expect(next.content == "Fine.")
                #expect(messages(server.requests.last) == [["role": "user", "content": "Hi"]])
            }
        }

        @available(macOS 27.0, *)
        @Test func aSilentServerIsATimeout() async throws {
            let server = try StubServer(
                pieces: Reply.sse([Reply.role]) + [Data(": late\n\n".utf8)],
                pause: .milliseconds(1500)
            )
            let url = try await server.start()
            defer { server.stop() }
            let session = LanguageModelSession(model: M1K3LocalModel(
                brain: .lil,
                apiKey: "sk-test",
                baseURL: url,
                idleTimeout: 0.5
            ))
            do {
                _ = try await session.respond(to: "Hi")
                Issue.record("a silent server answered")
            } catch LanguageModelError.timeout {}
        }

        @available(macOS 27.0, *)
        @Test func greedyIsTemperatureZeroAndTheLimitIsSent() async throws {
            try await session(Reply.answer(["ok"])) { session, server in
                _ = try await session.respond(
                    to: "Hi", options: GenerationOptions(
                        samplingMode: .greedy,
                        temperature: 0.9,
                        maximumResponseTokens: 32
                    )
                )
                let body = try #require(server.requests.first?.requestJSON)
                #expect(body["temperature"] as? Double == 0)
                #expect(body["max_tokens"] as? Int == 32)
            }
        }

        @available(macOS 27.0, *)
        @Test func busyBecomesRateLimitedWithAResetDate() async throws {
            let body = #"{"error":{"message":"M1K3 is answering you first.","type":"rate_limit_error","code":"busy"}}"#
            try await session(Reply.json(429, body, headers: ["Retry-After": "30"])) { session, _ in
                do {
                    _ = try await session.respond(to: "Hi")
                    Issue.record("a busy M1K3 answered")
                } catch let LanguageModelError.rateLimited(limited) {
                    let reset = try #require(limited.resetDate)
                    #expect(reset.timeIntervalSinceNow > 20 && reset.timeIntervalSinceNow <= 31)
                }
            }
        }

        @available(macOS 27.0, *)
        @Test func aFilteredAnswerIsAGuardrailViolation() async throws {
            let body = #"{"error":{"message":"Filtered.","type":"invalid_request_error","code":"content_filter"}}"#
            try await session(Reply.json(400, body)) { session, _ in
                do {
                    _ = try await session.respond(to: "Hi")
                    Issue.record("a filtered answer came back")
                } catch LanguageModelError.guardrailViolation {}
            }
        }

        @available(macOS 27.0, *)
        @Test func aWrongKeyReachesTheAppAsItIs() async throws {
            let body = #"{"error":{"message":"Incorrect API key.","type":"invalid_request_error","code":"invalid_api_key"}}"#
            try await session(Reply.json(401, body)) { session, _ in
                await #expect(throws: M1K3LocalModelError.unauthorized("Incorrect API key.")) {
                    try await session.respond(to: "Hi")
                }
            }
        }

        @available(macOS 27.0, *)
        @Test func aNonLoopbackAddressNeverSendsTheKey() async throws {
            let model = try M1K3LocalModel(
                apiKey: "sk-test",
                baseURL: #require(URL(string: "http://192.168.1.4:4141/v1"))
            )
            let session = LanguageModelSession(model: model)
            await #expect(throws: M1K3LocalModelError.notLoopback("http://192.168.1.4:4141")) {
                try await session.respond(to: "Hi")
            }
        }
    }

    // MARK: - Transcript mapping

    @Suite(.enabled(if: ProcessInfo.processInfo.operatingSystemVersion.majorVersion >= 27))
    struct TranscriptMappingTests {
        @available(macOS 27.0, *)
        private func text(_ content: String) -> [Transcript.Segment] {
            [.text(.init(content: content))]
        }

        @available(macOS 27.0, *)
        @Test func textTurnsMapToRolesInOrder() throws {
            let transcript = Transcript(entries: [
                .instructions(.init(segments: text("Be kind."), toolDefinitions: [])),
                .prompt(.init(segments: text("One") + text("Two"))),
                .response(.init(assetIDs: [], segments: text("Three"))),
                .prompt(.init(segments: text("Four"))),
            ])
            #expect(try M1K3TranscriptMapping.messages(from: transcript) == [
                .init(role: .system, content: "Be kind."),
                .init(role: .user, content: "One\nTwo"),
                .init(role: .assistant, content: "Three"),
                .init(role: .user, content: "Four"),
            ])
        }

        @available(macOS 27.0, *)
        @Test func toolTurnsAreRefusedByName() throws {
            let call = Transcript.ToolCall(id: "c1", toolName: "weather", arguments: GeneratedContent(properties: [:]))
            let calls = Transcript.Entry.toolCalls(.init([call]))
            let transcript = Transcript(entries: [.prompt(.init(segments: text("Weather?"))), calls])
            do {
                _ = try M1K3TranscriptMapping.messages(from: transcript)
                Issue.record("a tool call was sent as text")
            } catch let LanguageModelError.unsupportedTranscriptContent(refused) {
                #expect(refused.unsupportedContent == [calls])
            }
        }

        @available(macOS 27.0, *)
        @Test func instructionsWithToolsAndStructuredPromptsAreRefused() throws {
            let tool = Transcript.ToolDefinition(
                name: "weather", description: "Weather", parameters: GenerationSchema(type: String.self, properties: [])
            )
            let withTools = Transcript.Entry.instructions(.init(segments: text("Use tools."), toolDefinitions: [tool]))
            let structured = Transcript.Entry.prompt(.init(segments: [
                .structure(.init(source: "Thing", content: GeneratedContent(properties: [:]))),
            ]))
            let transcript = Transcript(entries: [withTools, structured, .prompt(.init(segments: text("Hi")))])
            do {
                _ = try M1K3TranscriptMapping.messages(from: transcript)
                Issue.record("unsupported content was sent")
            } catch let LanguageModelError.unsupportedTranscriptContent(refused) {
                #expect(refused.unsupportedContent == [withTools, structured])
            }
        }

        @available(macOS 27.0, *)
        @Test func anEarlierGuidedPromptIsLeftOut() throws {
            // M1K3 never answers a guided prompt, so one in the transcript is a refused call's trace.
            let transcript = Transcript(entries: [
                .prompt(.init(segments: text("Name a thing"), responseFormat: .init(type: Thing.self))),
                .prompt(.init(segments: text("Hi"))),
            ])
            #expect(try M1K3TranscriptMapping.messages(from: transcript) == [.init(role: .user, content: "Hi")])
        }

        @available(macOS 27.0, *)
        @Test func unsetOptionsStayUnset() {
            #expect(M1K3TranscriptMapping.options(from: GenerationOptions()) == LocalChatOptions())
            #expect(M1K3TranscriptMapping.options(from: GenerationOptions(temperature: 0.4)) == .init(temperature: 0.4))
        }

        @available(macOS 27.0, *)
        @Test func theConfigurationNeverShowsTheKey() {
            let model = M1K3LocalModel(apiKey: "sk-secret-456")
            let configuration = model.executorConfiguration
            #expect(!String(describing: configuration).contains("sk-secret-456"))
            #expect(!String(reflecting: configuration).contains("sk-secret-456"))
            var dumped = ""
            dump(configuration, to: &dumped)
            #expect(!dumped.contains("sk-secret-456"))
        }
    }
#endif
