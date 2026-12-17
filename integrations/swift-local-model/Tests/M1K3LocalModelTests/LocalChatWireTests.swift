//
//  LocalChatWireTests.swift
//  M1K3LocalModelTests
//
//  The bytes the client writes and reads, pinned against the shapes M1K3's
//  Local API serves (macos/Sources/M1K3LocalAPI/LocalAPIWire.swift and
//  LocalAPIPolicies.swift): the request body, server-sent events split
//  anywhere, stream chunks, and every documented error.
//
//  Signed: Kev + claude-opus-5.5, 2026-12-17, Confidence 0.8, Prior: none (new file)
//  Review: Kev + claude-opus-5.5, 2026-12-17 — code-quality fold: the per-event cap resets, a combining mark after
//  `data:`.
//

import Foundation
@testable import M1K3LocalModel
import Testing

// MARK: - Request body

@Test func bodyStreamsAndAsksForUsage() throws {
    let body = try LocalChatWire.body(
        model: "lil-m1k3",
        messages: [.init(role: .system, content: "Be brief."), .init(role: .user, content: "Hi")],
        options: .init()
    )
    let object = try #require(JSONSerialization.jsonObject(with: body) as? [String: Any])
    #expect(object["model"] as? String == "lil-m1k3")
    #expect(object["stream"] as? Bool == true)
    #expect((object["stream_options"] as? [String: Any])?["include_usage"] as? Bool == true)
    let messages = try #require(object["messages"] as? [[String: String]])
    #expect(messages == [["role": "system", "content": "Be brief."], ["role": "user", "content": "Hi"]])
    // Unset options stay off the wire, so the server's own defaults hold.
    #expect(object["max_tokens"] == nil)
    #expect(object["temperature"] == nil)
}

@Test func bodyCarriesTheOptionsTheServerHonours() throws {
    let body = try LocalChatWire.body(
        model: "big-m1k3", messages: [.init(role: .user, content: "Hi")],
        options: .init(maxTokens: 64, temperature: 0)
    )
    let object = try #require(JSONSerialization.jsonObject(with: body) as? [String: Any])
    #expect(object["max_tokens"] as? Int == 64)
    #expect(object["temperature"] as? Double == 0)
}

// MARK: - Server-sent events

private func events(_ text: String, maxBytes: Int = ServerSentEvents.maxBytes) throws -> [String] {
    var parser = ServerSentEvents(maxBytes: maxBytes)
    return try Array(text.utf8).compactMap { try parser.feed($0) }
}

@Test func eventsSurviveAnySplit() throws {
    // Fed one byte at a time, so every possible split is crossed.
    #expect(try events("data: {\"a\":1}\n\ndata: [DONE]\n\n") == ["{\"a\":1}", "[DONE]"])
}

@Test func eventsReadCRLFCommentsOtherFieldsAndMultiLineData() throws {
    #expect(try events(": keep-alive\r\nevent: message\r\nid: 7\r\ndata: one\r\ndata:two\r\n\r\n") == ["one\ntwo"])
}

@Test func aBareCarriageReturnEndsALine() throws {
    #expect(try events("data: a\rdata: b\r\rdata: c\r\n\r\n") == ["a\nb", "c"])
}

@Test func anUnfinishedEventAtTheEndIsNeverDispatched() throws {
    // No blank line closes it, so the stream ended mid-event: the client reads that as an early end.
    #expect(try events("data: [DONE]").isEmpty)
    #expect(try events("data: {\"choices\":[{\"delta\":{\"content\":\"lo").isEmpty)
}

@Test func aBlankLineWithNoDataIsNotAnEvent() throws {
    #expect(try events("\n\n: ping\n\n").isEmpty)
}

@Test func anEmptyDataEventIsSkippedByTheDecoder() throws {
    #expect(try events("data:\n\n") == [""])
    #expect(try LocalChatWire.decode(event: "") == [])
}

@Test func anOversizedLineOrEventIsRefused() {
    #expect(throws: M1K3LocalModelError.self) { try events(String(repeating: "x", count: 64), maxBytes: 32) }
    #expect(throws: M1K3LocalModelError.self) {
        try events(String(repeating: "data: 12345678\n", count: 8), maxBytes: 32)
    }
    #expect(ServerSentEvents.maxBytes == 1 << 20)
}

@Test func theEventCapCountsOneEventNotTheWholeStream() throws {
    // Eight events of 8 bytes each under a 32-byte cap: each is read, because the count restarts per event.
    #expect(try events(String(repeating: "data: 12345678\n\n", count: 8), maxBytes: 32).count == 8)
}

@Test func aDataLineStartingWithACombiningMarkIsStillRead() throws {
    // Matched on bytes: "data:" then U+0301 would be one Character ("data" + ":́") and missed by hasPrefix.
    #expect(try events("data:\u{301}x\n\n") == ["\u{301}x"])
    #expect(try events("data: \u{301}x\n\n") == ["\u{301}x"])
}

// MARK: - Chunks

@Test func chunksDecodeToTextFinishAndUsage() throws {
    let role = #"{"id":"c","object":"chat.completion.chunk","choices":[{"index":0,"delta":{"role":"assistant"},"finish_reason":null}]}"#
    let text = #"{"id":"c","object":"chat.completion.chunk","choices":[{"index":0,"delta":{"content":"Hel"},"finish_reason":null}]}"#
    let finish = #"{"id":"c","object":"chat.completion.chunk","choices":[{"index":0,"delta":{},"finish_reason":"length"}]}"#
    let usage = #"{"id":"c","object":"chat.completion.chunk","choices":[],"usage":{"prompt_tokens":12,"completion_tokens":3,"total_tokens":15}}"#
    #expect(try LocalChatWire.decode(event: role) == [])
    #expect(try LocalChatWire.decode(event: text) == [.text("Hel")])
    #expect(try LocalChatWire.decode(event: finish) == [.finish("length")])
    #expect(try LocalChatWire.decode(event: usage) == [.usage(prompt: 12, completion: 3)])
    #expect(try LocalChatWire.decode(event: "[DONE]") == [.done])
}

@Test func anErrorEventAfterTheStreamBeganIsThrown() {
    let event = #"{"error":{"message":"M1K3 is busy.","type":"rate_limit_error","code":"busy"}}"#
    #expect(throws: M1K3LocalModelError.busy(message: "M1K3 is busy.", retryAfter: nil)) {
        try LocalChatWire.decode(event: event)
    }
}

@Test func anUnreadableEventIsMalformed() {
    #expect(throws: M1K3LocalModelError.self) { try LocalChatWire.decode(event: "not json") }
}

// MARK: - Errors

private func errorBody(_ code: String?, _ message: String = "msg", type: String = "invalid_request_error") -> Data {
    var error: [String: Any] = ["message": message, "type": type]
    if let code { error["code"] = code }
    return try! JSONSerialization.data(withJSONObject: ["error": error])
}

@Test func everyDocumentedErrorMapsToItsCase() {
    let cases: [(Int, Data, String?, M1K3LocalModelError)] = [
        (401, errorBody("invalid_api_key"), nil, .unauthorized("msg")),
        (404, errorBody("model_not_found"), nil, .modelNotFound("msg")),
        (429, errorBody("busy", type: "rate_limit_error"), "5", .busy(message: "msg", retryAfter: 5)),
        (429, errorBody("rate_limit_exceeded", type: "rate_limit_error"), "60", .busy(message: "msg", retryAfter: 60)),
        (429, errorBody("insufficient_quota", type: "insufficient_quota"), nil, .quotaExhausted("msg")),
        (503, errorBody("service_unavailable", type: "server_error"), nil, .unavailable("msg")),
        (400, errorBody("context_length_exceeded"), nil, .contextTooLong("msg")),
        (400, errorBody("content_filter"), nil, .contentFiltered("msg")),
        (413, errorBody(nil), nil, .contextTooLong("msg")),
        (400, errorBody(nil), nil, .rejected(status: 400, message: "msg")),
        (403, errorBody(nil), nil, .rejected(status: 403, message: "msg")),
        (500, errorBody(nil, type: "server_error"), nil, .failed(status: 500, message: "msg")),
    ]
    for (status, body, retryAfter, expected) in cases {
        #expect(
            LocalChatWire.error(status: status, body: body, retryAfter: retryAfter) == expected,
            "\(status) \(expected)"
        )
    }
}

@Test func anErrorWithNoReadableBodyStillSaysWhatHappened() {
    let error = LocalChatWire.error(status: 502, body: Data("<html>".utf8), retryAfter: nil)
    #expect(error == .failed(status: 502, message: "M1K3's Local API answered HTTP 502."))
    #expect(LocalChatWire
        .error(status: 401, body: Data(), retryAfter: nil) == .unauthorized("M1K3's Local API answered HTTP 401."))
}

@Test func aRetryAfterThatIsNotSecondsIsDropped() {
    let error = LocalChatWire.error(status: 429, body: errorBody("busy"), retryAfter: "Wed, 21 Oct 2026 07:28:00 GMT")
    #expect(error == .busy(message: "msg", retryAfter: nil))
}

// MARK: - Brains and the loopback rule

@Test func brainIDsMatchTheLocalAPI() {
    #expect(M1K3Brain.mini.rawValue == "mini-m1k3")
    #expect(M1K3Brain.lil.rawValue == "lil-m1k3")
    #expect(M1K3Brain.big.rawValue == "big-m1k3")
    #expect(M1K3Brain.cloud.rawValue == "cloud-m1k3")
    let named: M1K3Brain = "lil-m1k3"
    #expect(named == .lil)
}

@Test func onlyTheAddressM1K3ListensOnIsAllowed() throws {
    // M1K3 binds IPv4 127.0.0.1 over plain http, nothing else. `localhost` can resolve to ::1 first, where
    // another process could listen and take the key, so it is refused too.
    for allowed in ["http://127.0.0.1:4141/v1", "http://127.0.0.1:9/v1", "HTTP://127.0.0.1:4141/v1"] {
        #expect(try LocalChatWire.isLoopback(#require(URL(string: allowed))), "\(allowed)")
    }
    for refused in ["http://localhost:4141/v1", "http://[::1]:4141/v1", "https://127.0.0.1:4141/v1",
                    "http://192.168.1.4:4141/v1", "http://example.com/v1", "http://127.0.0.1.example.com/v1",
                    "http://127.0.0.2:4141/v1", "http://0.0.0.0:4141/v1", "http://[::ffff:127.0.0.1]:4141/v1",
                    "ftp://127.0.0.1/v1", "file:///tmp/v1", "http://user@evil.com:4141/v1"]
    {
        #expect(try !LocalChatWire.isLoopback(#require(URL(string: refused))), "\(refused)")
    }
}
