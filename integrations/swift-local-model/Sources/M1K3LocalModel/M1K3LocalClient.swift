//
//  M1K3LocalClient.swift
//  M1K3LocalModel
//
//  A client for M1K3's Local API on this Mac: it lists the brains on offer and
//  streams a chat answer. It sends the user's key only to 127.0.0.1, the one
//  address M1K3 listens on, over its own session: no proxy, no cache, no cookies,
//  no redirects. It turns every documented error into an M1K3LocalModelError.
//  Cancelling the task that called it closes the connection, which stops M1K3's
//  answer, and throws CancellationError.
//
//  Signed: Kev + claude-opus-5.5, 2026-12-17, Confidence 0.75, Prior: none (new file)
//  Review: Kev + claude-opus-5.5, 2026-12-17 — review fold: 127.0.0.1 only (localhost can resolve to ::1,
//  where another process could take the key); the client's own session ignores the system proxy (a PAC
//  script can claim 127.0.0.1) and refuses redirects; reads are capped; an unfinished event is an early
//  end; a cancel throws CancellationError. Confidence 0.8.
//  Review: Kev + claude-opus-5.5, 2026-12-17 — code-quality fold: an hour session ceiling so idleTimeout binds (60 s
//  default could cut a cold brain), a trimmed key (empty refused), scheme/host/port in notLoopback, a cancel racing
//  the end stays a cancel.
//

import Foundation

public struct M1K3LocalClient: Sendable {
    /// Where M1K3's Local API listens by default (M1K3 ▸ Settings ▸ Server ▸ Local API).
    public static let defaultBaseURL = URL(string: "http://127.0.0.1:4141/v1")!

    /// The client's own session settings. A shared or app session could route 127.0.0.1 through a proxy,
    /// keep answers in a disk cache, or send cookies; this one does none of that.
    static var sessionConfiguration: URLSessionConfiguration {
        let configuration = URLSessionConfiguration.ephemeral
        configuration.connectionProxyDictionary = [:] // empty, not nil: no proxy at all, PAC included
        configuration.urlCache = nil
        configuration.requestCachePolicy = .reloadIgnoringLocalCacheData
        configuration.httpShouldSetCookies = false
        configuration.httpCookieStorage = nil
        // The session's own request timeout can override a longer one on the request (60 s by default, less
        // than a cold brain may need): an hour leaves each request's idleTimeout in charge.
        configuration.timeoutIntervalForRequest = 3600
        return configuration
    }

    static let session = URLSession(
        configuration: sessionConfiguration, delegate: RefuseRedirects(), delegateQueue: nil
    )

    /// The most an error body or the list of brains may be. M1K3's are a few hundred bytes.
    private static let maxBodyBytes = 1 << 20

    static let redirectRefused = M1K3LocalModelError
        .malformedResponse("M1K3's Local API never redirects, so a reply that did was refused.")
    static let replyTooLarge = M1K3LocalModelError.malformedResponse("M1K3's reply was larger than any it sends.")

    public let baseURL: URL
    private let apiKey: String
    /// How long to wait for the next byte. A cold brain can take a while to load before its first word.
    private let idleTimeout: TimeInterval

    /// - Parameters:
    ///   - baseURL: the Local API's base, `http://127.0.0.1:<port>/v1`. The address is checked (http to
    ///     127.0.0.1, the one M1K3 listens on; `localhost` is refused, since it can resolve to an address M1K3
    ///     does not hold). The `/v1` path is not: without it, every call is a 404.
    ///   - apiKey: the key from M1K3 ▸ Settings ▸ Server ▸ Local API. Ask the user for it; never ship one.
    ///   - idleTimeout: seconds to wait for the next byte of a chat reply (the list of brains waits 30).
    public init(baseURL: URL = defaultBaseURL, apiKey: String, idleTimeout: TimeInterval = 300) throws {
        guard LocalChatWire.isLoopback(baseURL) else {
            // Scheme, host and port, never a path or user info: enough to see what is wrong, nothing more.
            let port = baseURL.port.map { ":\($0)" } ?? ""
            throw M1K3LocalModelError
                .notLoopback("\(baseURL.scheme ?? "")://\(baseURL.host(percentEncoded: false) ?? "")\(port)")
        }
        // A key pasted with a stray newline or space would fail as a wrong key: M1K3 compares exactly.
        let key = apiKey.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !key.isEmpty else { throw M1K3LocalModelError.noKey }
        self.baseURL = baseURL
        self.apiKey = key
        self.idleTimeout = idleTimeout
    }

    /// The brains M1K3 offers right now: the brain it has loaded, then `cloud-m1k3` if the user offers it.
    public func models() async throws -> [M1K3Brain] {
        struct List: Decodable {
            struct Model: Decodable { let id: String }
            let data: [Model]
        }
        var request = URLRequest(url: baseURL.appending(path: "models"), timeoutInterval: 30)
        request.setValue("Bearer \(apiKey)", forHTTPHeaderField: "Authorization")
        return try await Self.cancellable {
            let (bytes, response) = try await reach { try await Self.session.bytes(for: request) }
            let status = try Self.status(of: response)
            let body = try await Self.read(bytes, upTo: Self.maxBodyBytes)
            guard status == 200 else {
                throw LocalChatWire.error(status: status, body: body, retryAfter: retryAfter(response))
            }
            guard let list = try? JSONDecoder().decode(List.self, from: body) else {
                throw M1K3LocalModelError.malformedResponse("M1K3's list of brains could not be read.")
            }
            return list.data.map { M1K3Brain(rawValue: $0.id) }
        }
    }

    /// Streams one answer. Each piece of text goes to `onText` as it arrives; the ending says why it stopped.
    ///
    /// Text already passed to `onText` stays delivered when a later error is thrown. It runs on the caller's
    /// executor, so `onText` can touch the caller's state; from the main actor, reading the stream runs there too.
    public nonisolated(nonsending) func streamChat(
        model: M1K3Brain, messages: [LocalChatMessage], options: LocalChatOptions,
        onText: (String) async throws -> Void
    ) async throws -> LocalChatEnding {
        var request = URLRequest(url: baseURL.appending(path: "chat/completions"), timeoutInterval: idleTimeout)
        request.httpMethod = "POST"
        request.setValue("Bearer \(apiKey)", forHTTPHeaderField: "Authorization")
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.setValue("text/event-stream", forHTTPHeaderField: "Accept")
        request.httpBody = try LocalChatWire.body(model: model.rawValue, messages: messages, options: options)

        return try await Self.cancellable {
            let (bytes, response) = try await reach { try await Self.session.bytes(for: request) }
            let status = try Self.status(of: response)
            guard status == 200 else {
                let body = try await Self.read(bytes, upTo: Self.maxBodyBytes)
                throw LocalChatWire.error(status: status, body: body, retryAfter: retryAfter(response))
            }
            var parser = ServerSentEvents()
            var ending = LocalChatEnding(finishReason: nil, promptTokens: nil, completionTokens: nil)
            do {
                for try await byte in bytes {
                    if let event = try parser.feed(byte), try await Self.read(event, into: &ending, onText: onText) {
                        return ending
                    }
                }
            } catch let error as URLError where error.code == .networkConnectionLost {
                // The server closed mid-stream: judged below, like any other early end.
            }
            // No [DONE]. An event left open is dropped (the connection ended inside it); a finish already
            // read is still an ending. A cancel that raced the end is still a cancel.
            try Task.checkCancellation()
            guard ending.finishReason != nil else { throw M1K3LocalModelError.streamEndedEarly }
            return ending
        }
    }

    /// Applies one event. True once the server has said `[DONE]`.
    private nonisolated(nonsending) static func read(
        _ event: String, into ending: inout LocalChatEnding, onText: (String) async throws -> Void
    ) async throws -> Bool {
        for item in try LocalChatWire.decode(event: event) {
            switch item {
            case let .text(text): try await onText(text)
            case let .finish(reason): ending.finishReason = reason
            case let .usage(prompt, completion):
                ending.promptTokens = prompt
                ending.completionTokens = completion
            case .done: return true
            }
        }
        return false
    }

    /// A reply's status. A redirect is refused here: M1K3 never sends one, and following it would send the
    /// conversation somewhere else.
    private static func status(of response: URLResponse) throws -> Int {
        let status = (response as? HTTPURLResponse)?.statusCode ?? 0
        if (300 ..< 400).contains(status) { throw redirectRefused }
        return status
    }

    /// A whole body, up to a cap. Over the cap, the reply is refused rather than held in memory.
    private nonisolated(nonsending) static func read(_ bytes: URLSession.AsyncBytes,
                                                     upTo limit: Int) async throws -> Data
    {
        var body = Data()
        for try await byte in bytes {
            body.append(byte)
            guard body.count <= limit else { throw replyTooLarge }
        }
        return body
    }

    private func retryAfter(_ response: URLResponse) -> String? {
        (response as? HTTPURLResponse)?.value(forHTTPHeaderField: "Retry-After")
    }

    /// Runs the connecting step, turning "nothing is listening" into `.notRunning`.
    private nonisolated(nonsending) func reach<T>(_ connect: nonisolated(nonsending)() async throws -> T) async throws
        -> T
    {
        do {
            return try await connect()
        } catch let error as URLError where [.cannotConnectToHost, .cannotFindHost].contains(error.code) {
            throw M1K3LocalModelError.notRunning
        }
    }

    /// Runs a call so that a cancel reads as `CancellationError`, which a Stop button or a SwiftUI `.task`
    /// already ignores, not as `URLError(.cancelled)`.
    private nonisolated(nonsending) static func cancellable<T>(_ call: nonisolated(nonsending)() async throws
        -> T) async throws -> T
    {
        do {
            return try await call()
        } catch let error as URLError where error.code == .cancelled && Task.isCancelled {
            throw CancellationError()
        }
    }
}

/// Answers every redirect with "don't follow".
private final class RefuseRedirects: NSObject, URLSessionTaskDelegate, Sendable {
    func urlSession(
        _: URLSession, task _: URLSessionTask, willPerformHTTPRedirection _: HTTPURLResponse, newRequest _: URLRequest
    ) async -> URLRequest? {
        nil
    }
}

extension M1K3LocalClient: CustomStringConvertible, CustomDebugStringConvertible {
    /// Never shows the key.
    public var description: String {
        "M1K3LocalClient(\(baseURL.absoluteString))"
    }

    public var debugDescription: String {
        description
    }
}

extension M1K3LocalClient: CustomReflectable {
    /// Mirrors without the key, so `dump()` and `po` don't show it. The debugger's variables view reads
    /// stored properties directly and still can, as with any stored value.
    public var customMirror: Mirror {
        Mirror(self, children: ["baseURL": baseURL], displayStyle: .struct)
    }
}
