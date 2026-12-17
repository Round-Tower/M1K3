//
//  M1K3LocalClientTests.swift
//  M1K3LocalModelTests
//
//  The client over a real loopback socket: what it sends, how it streams, how
//  it reads the end of a stream, and how each failure reaches the caller.
//
//  Signed: Kev + claude-opus-5.5, 2026-12-17, Confidence 0.75, Prior: none (new file)
//  Review: Kev + claude-opus-5.5, 2026-12-17 — code-quality fold: exact redirect and size errors, the session in use,
//  the idle timeout, the trimmed key, the cancel race; stopAndWait instead of a sleep.
//

import Foundation
@testable import M1K3LocalModel
import Testing

private func serving(_ pieces: [Data], _ body: (M1K3LocalClient, StubServer) async throws -> Void) async throws {
    let server = try StubServer(pieces: pieces)
    let url = try await server.start()
    defer { server.stop() }
    try await body(M1K3LocalClient(baseURL: url, apiKey: "sk-test"), server)
}

/// Collects streamed text across the suspension point, for the tests.
private actor Collected {
    var text: [String] = []
    func add(_ piece: String) {
        text.append(piece)
    }
}

@Test func streamsTextAndReadsTheEnding() async throws {
    try await serving(Reply.answer(["Hel", "lo ", "pal"], prompt: 21, completion: 3)) { client, server in
        let collected = Collected()
        let ending = try await client.streamChat(
            model: .lil, messages: [.init(role: .user, content: "Hi")], options: .init(maxTokens: 16)
        ) { await collected.add($0) }
        #expect(await collected.text == ["Hel", "lo ", "pal"])
        #expect(ending == LocalChatEnding(finishReason: "stop", promptTokens: 21, completionTokens: 3))

        let request = try #require(server.requests.first)
        #expect(request.requestHead.hasPrefix("POST /v1/chat/completions HTTP/1.1"))
        #expect(request.requestHead.contains("Authorization: Bearer sk-test"))
        #expect(request.requestHead.contains("Accept: text/event-stream"))
        #expect(request.requestJSON?["model"] as? String == "lil-m1k3")
        #expect(request.requestJSON?["max_tokens"] as? Int == 16)
    }
}

@Test func aLengthFinishIsReported() async throws {
    try await serving(Reply.answer(["cut"], reason: "length")) { client, _ in
        let ending = try await client.streamChat(
            model: .big,
            messages: [.init(role: .user, content: "Hi")],
            options: .init()
        ) { _ in }
        #expect(ending.finishReason == "length")
    }
}

@Test func aBusyServerSaysWhenToTryAgain() async throws {
    let body = #"{"error":{"message":"M1K3 is answering someone else.","type":"rate_limit_error","code":"busy"}}"#
    try await serving(Reply.json(429, body, headers: ["Retry-After": "3"])) { client, _ in
        await #expect(throws: M1K3LocalModelError.busy(message: "M1K3 is answering someone else.", retryAfter: 3)) {
            try await client
                .streamChat(model: .lil, messages: [.init(role: .user, content: "Hi")], options: .init()) { _ in }
        }
    }
}

@Test func aWrongKeyIsUnauthorized() async throws {
    let body = #"{"error":{"message":"Incorrect API key.","type":"invalid_request_error","code":"invalid_api_key"}}"#
    try await serving(Reply.json(401, body)) { client, _ in
        await #expect(throws: M1K3LocalModelError.unauthorized("Incorrect API key.")) {
            try await client
                .streamChat(model: .lil, messages: [.init(role: .user, content: "Hi")], options: .init()) { _ in }
        }
    }
}

@Test func anErrorMidStreamIsThrownAfterTheTextSoFar() async throws {
    let error = #"{"error":{"message":"The answer was filtered.","type":"invalid_request_error","code":"content_filter"}}"#
    try await serving(Reply.sse([Reply.role, Reply.delta("Par"), error])) { client, _ in
        let collected = Collected()
        await #expect(throws: M1K3LocalModelError.contentFiltered("The answer was filtered.")) {
            try await client.streamChat(model: .lil, messages: [.init(role: .user, content: "Hi")], options: .init()) {
                await collected.add($0)
            }
        }
        #expect(await collected.text == ["Par"])
    }
}

@Test func aStreamThatStopsWithoutAnEndingIsAnError() async throws {
    try await serving(Reply.sse([Reply.role, Reply.delta("Half")])) { client, _ in
        await #expect(throws: M1K3LocalModelError.streamEndedEarly) {
            try await client
                .streamChat(model: .lil, messages: [.init(role: .user, content: "Hi")], options: .init()) { _ in }
        }
    }
}

@Test func anEndingWithoutDoneIsStillAnEnding() async throws {
    try await serving(Reply.sse([Reply.role, Reply.delta("ok"), Reply.finish()])) { client, _ in
        let ending = try await client.streamChat(
            model: .lil,
            messages: [.init(role: .user, content: "Hi")],
            options: .init()
        ) { _ in }
        #expect(ending == LocalChatEnding(finishReason: "stop", promptTokens: nil, completionTokens: nil))
    }
}

@Test func nothingListeningMeansM1K3IsNotRunning() async throws {
    // Take a free port, then close it, so the connection is refused.
    let server = try StubServer(pieces: [])
    let url = try await server.start()
    await server.stopAndWait()
    let client = try M1K3LocalClient(baseURL: url, apiKey: "sk-test")
    await #expect(throws: M1K3LocalModelError.notRunning) {
        try await client
            .streamChat(model: .lil, messages: [.init(role: .user, content: "Hi")], options: .init()) { _ in }
    }
}

@Test func listsTheBrainsOnOffer() async throws {
    let body = #"{"object":"list","data":[{"id":"mini-m1k3","object":"model","created":1,"owned_by":"m1k3"},{"id":"lil-m1k3","object":"model","created":1,"owned_by":"m1k3"}]}"#
    try await serving(Reply.json(200, body)) { client, server in
        let models = try await client.models()
        #expect(models == [.mini, .lil])
        #expect(server.requests.first?.requestHead.hasPrefix("GET /v1/models HTTP/1.1") == true)
    }
}

@Test func anAddressOtherThan127001IsRefusedBeforeAnyKeyIsSent() throws {
    #expect(throws: M1K3LocalModelError.notLoopback("http://192.168.1.4:4141")) {
        try M1K3LocalClient(baseURL: #require(URL(string: "http://192.168.1.4:4141/v1")), apiKey: "sk-test")
    }
    #expect(throws: M1K3LocalModelError.notLoopback("http://localhost:4141")) {
        try M1K3LocalClient(baseURL: #require(URL(string: "http://localhost:4141/v1")), apiKey: "sk-test")
    }
    // The scheme is named too, so https to the right host says what is wrong with it.
    #expect(throws: M1K3LocalModelError.notLoopback("https://127.0.0.1:4141")) {
        try M1K3LocalClient(baseURL: #require(URL(string: "https://127.0.0.1:4141/v1")), apiKey: "sk-test")
    }
}

@Test func cancellingStopsTheStream() async throws {
    // A stream that never ends: the role chunk, then the server holds the socket open.
    var pieces = Reply.sse([Reply.role, Reply.delta("first")])
    pieces.append(contentsOf: Array(repeating: Data(": waiting\n\n".utf8), count: 400))
    try await serving(pieces) { client, _ in
        let task = Task {
            try await client
                .streamChat(model: .lil, messages: [.init(role: .user, content: "Hi")], options: .init()) { _ in }
        }
        try await Task.sleep(for: .milliseconds(150))
        let cancelled = ContinuousClock.now
        task.cancel()
        let result = await task.result
        // The stub would hold the stream open for ~2 s more: an early end here is the cancel, not the server.
        #expect(ContinuousClock.now - cancelled < .seconds(1))
        switch result {
        case .success: Issue.record("a cancelled stream returned an ending")
        case let .failure(error):
            // A Stop button or a SwiftUI .task already ignores CancellationError; a URLError would show as a failure.
            #expect(error is CancellationError, "\(error)")
        }
    }
}

@Test func theKeyNeverAppearsInADescription() throws {
    let client = try M1K3LocalClient(apiKey: "sk-secret-123")
    #expect(!String(describing: client).contains("sk-secret-123"))
    #expect(!String(reflecting: client).contains("sk-secret-123"))
}

@Test func aRedirectIsRefusedAndNotFollowed() async throws {
    // M1K3 never redirects. Following one would send the conversation somewhere else.
    let redirect =
        [
            Data("HTTP/1.1 307 Temporary Redirect\r\nLocation: /elsewhere\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                .utf8),
        ]
    try await serving(redirect) { client, server in
        await #expect(throws: M1K3LocalClient.redirectRefused) {
            try await client.streamChat(
                model: .lil,
                messages: [.init(role: .user, content: "private")],
                options: .init()
            ) { _ in }
        }
        #expect(server.requests.count == 1)
    }
}

@Test func aConnectionDroppedMidEventEndsEarly() async throws {
    var pieces = Reply.sse([Reply.role, Reply.delta("Hel")])
    pieces.append(Data(#"data: {"choices":[{"index":0,"delta":{"content":"lo"#.utf8))
    try await serving(pieces) { client, _ in
        let collected = Collected()
        await #expect(throws: M1K3LocalModelError.streamEndedEarly) {
            try await client.streamChat(model: .lil, messages: [.init(role: .user, content: "Hi")], options: .init()) {
                await collected.add($0)
            }
        }
        #expect(await collected.text == ["Hel"])
    }
}

@Test func anEmptyKeepAliveEventDoesNotBreakTheStream() async throws {
    try await serving(Reply.sse([Reply.role, "", Reply.delta("ok"), Reply.finish(), "[DONE]"])) { client, _ in
        let ending = try await client.streamChat(
            model: .lil,
            messages: [.init(role: .user, content: "Hi")],
            options: .init()
        ) { _ in }
        #expect(ending.finishReason == "stop")
    }
}

@Test func anOversizedModelsListIsRefused() async throws {
    let huge = #"{"object":"list","data":[{"id":""# + String(repeating: "x", count: 2 << 20) + #""}]}"#
    try await serving(Reply.json(200, huge)) { client, _ in
        await #expect(throws: M1K3LocalClient.replyTooLarge) { try await client.models() }
    }
}

@Test func theClientsOwnSessionUsesNoProxyCacheOrCookies() {
    // A system proxy (a PAC script) can claim 127.0.0.1 too, and would then see the key and the conversation.
    let configuration = M1K3LocalClient.session.configuration // the session in use, not just its recipe
    #expect(configuration.connectionProxyDictionary?.isEmpty == true)
    #expect(configuration.urlCache == nil)
    #expect(configuration.httpShouldSetCookies == false)
    #expect(configuration.httpCookieStorage == nil)
    #expect(configuration.requestCachePolicy == .reloadIgnoringLocalCacheData)
    // A session's own request timeout can override a longer one on the request: an hour leaves idleTimeout in charge.
    #expect(configuration.timeoutIntervalForRequest == 3600)
}

@Test func aSilentServerTimesOutAtTheIdleTimeout() async throws {
    // The role chunk, then nothing for 1.5 s: past the 0.5 s the caller allows.
    let pieces = Reply.sse([Reply.role]) + [Data(": late\n\n".utf8)]
    let server = try StubServer(pieces: pieces, pause: .milliseconds(1500))
    let url = try await server.start()
    defer { server.stop() }
    let client = try M1K3LocalClient(baseURL: url, apiKey: "sk-test", idleTimeout: 0.5)
    let started = ContinuousClock.now
    do {
        _ = try await client
            .streamChat(model: .lil, messages: [.init(role: .user, content: "Hi")], options: .init()) { _ in }
        Issue.record("a silent server answered")
    } catch let error as URLError {
        #expect(error.code == .timedOut)
    }
    #expect(ContinuousClock.now - started < .seconds(1.4))
}

@Test func aPastedKeyIsTrimmedAndAnEmptyOneRefused() async throws {
    try await serving(Reply.answer(["ok"])) { _, server in
        let url = try #require(URL(string: "http://127.0.0.1:\(server.port)/v1"))
        let client = try M1K3LocalClient(baseURL: url, apiKey: "  sk-test\n")
        _ = try await client
            .streamChat(model: .lil, messages: [.init(role: .user, content: "Hi")], options: .init()) { _ in }
        #expect(server.requests.first?.requestHead.contains("Authorization: Bearer sk-test\r\n") == true)
    }
    #expect(throws: M1K3LocalModelError.noKey) { try M1K3LocalClient(apiKey: " \n") }
}

@Test func aCancelAsTheStreamEndsIsStillACancel() async throws {
    // The answer ends without a finish just as the caller cancels: CancellationError, not streamEndedEarly.
    try await serving(Reply.sse([Reply.role, Reply.delta("a"), Reply.delta("b")])) { client, _ in
        let task = Task {
            try await client
                .streamChat(model: .lil, messages: [.init(role: .user, content: "Hi")], options: .init()) { _ in
                    withUnsafeCurrentTask { $0?.cancel() }
                }
        }
        let result = await task.result
        #expect(throws: CancellationError.self) { try result.get() }
    }
}
