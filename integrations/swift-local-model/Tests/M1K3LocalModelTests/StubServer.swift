//
//  StubServer.swift
//  M1K3LocalModelTests
//
//  A one-shot HTTP server on 127.0.0.1 and a free port, so the client is tested
//  over a real socket and URLSession's real streaming, the way an app meets
//  M1K3. It reads each request (head and Content-Length body), records it,
//  writes the canned reply in pieces, and closes, as the Local API does.
//
//  Signed: Kev + claude-opus-5.5, 2026-12-17, Confidence 0.75, Prior: none (new file)
//  Review: Kev + claude-opus-5.5, 2026-12-17 — code-quality fold: stopAndWait and the port; the unused status
//  parameter is gone.
//

import Foundation
import Network

final class StubServer: @unchecked Sendable {
    /// The raw replies, one per request in arrival order (the last repeats). Each piece of a reply is
    /// written separately, with a short pause between, to split the stream.
    let replies: [[Data]]
    private let listener: NWListener
    private let queue = DispatchQueue(label: "stub-server")
    private let lock = NSLock()
    private var recorded: [Data] = []

    /// The pause between pieces: long enough, in a streaming test, to tell one arrival from the next.
    let pause: DispatchTimeInterval

    convenience init(pieces: [Data], pause: DispatchTimeInterval = .milliseconds(5)) throws {
        try self.init(replies: [pieces], pause: pause)
    }

    init(replies: [[Data]], pause: DispatchTimeInterval = .milliseconds(5)) throws {
        self.replies = replies
        self.pause = pause
        let parameters = NWParameters.tcp
        parameters.requiredLocalEndpoint = .hostPort(host: "127.0.0.1", port: .any)
        listener = try NWListener(using: parameters)
    }

    /// Starts listening and returns the base URL, `http://127.0.0.1:<port>/v1`.
    func start() async throws -> URL {
        listener.newConnectionHandler = { [weak self] connection in self?.serve(connection) }
        let port: UInt16 = try await withCheckedThrowingContinuation { continuation in
            let once = Once()
            listener.stateUpdateHandler = { [listener] state in
                switch state {
                case .ready: once.run { continuation.resume(returning: listener.port?.rawValue ?? 0) }
                case let .failed(error): once.run { continuation.resume(throwing: error) }
                default: break
                }
            }
            listener.start(queue: queue)
        }
        return URL(string: "http://127.0.0.1:\(port)/v1")!
    }

    func stop() {
        listener.cancel()
    }

    /// Stops and waits until the port is closed, for a test that needs nothing listening there.
    func stopAndWait() async {
        await withCheckedContinuation { (continuation: CheckedContinuation<Void, Never>) in
            let once = Once()
            listener.stateUpdateHandler = { state in
                if case .cancelled = state { once.run { continuation.resume() } }
            }
            listener.cancel()
        }
    }

    /// The port it listens on, once started.
    var port: UInt16 {
        listener.port?.rawValue ?? 0
    }

    /// Every request received so far, head and body.
    var requests: [Data] {
        lock.withLock { recorded }
    }

    private func serve(_ connection: NWConnection) {
        connection.start(queue: queue)
        receive(connection, buffer: Data())
    }

    private func receive(_ connection: NWConnection, buffer: Data) {
        connection.receive(minimumIncompleteLength: 1, maximumLength: 65536) { [weak self] data, _, isComplete, error in
            guard let self else { return }
            var buffer = buffer
            if let data { buffer.append(data) }
            if Self.isComplete(buffer) {
                let index = lock.withLock { () -> Int in
                    recorded.append(buffer)
                    return recorded.count - 1
                }
                write(connection, (replies.isEmpty ? [] : replies[min(index, replies.count - 1)])[...])
            } else if isComplete || error != nil {
                connection.cancel()
            } else {
                receive(connection, buffer: buffer)
            }
        }
    }

    private func write(_ connection: NWConnection, _ rest: ArraySlice<Data>) {
        guard let piece = rest.first else {
            connection.send(
                content: nil,
                contentContext: .finalMessage,
                isComplete: true,
                completion: .contentProcessed { _ in
                    connection.cancel()
                }
            )
            return
        }
        connection.send(content: piece, completion: .contentProcessed { [weak self] _ in
            guard let self else { return }
            queue.asyncAfter(deadline: .now() + pause) { [weak self] in
                self?.write(connection, rest.dropFirst())
            }
        })
    }

    private static func isComplete(_ buffer: Data) -> Bool {
        guard let end = buffer.range(of: Data("\r\n\r\n".utf8)) else { return false }
        let head = String(decoding: buffer[..<end.lowerBound], as: UTF8.self)
        let length = head.split(separator: "\r\n").lazy
            .compactMap { line -> Int? in
                let parts = line.split(separator: ":", maxSplits: 1)
                guard parts.count == 2, parts[0].lowercased() == "content-length" else { return nil }
                return Int(parts[1].trimmingCharacters(in: .whitespaces))
            }.first ?? 0
        return buffer.count - end.upperBound >= length
    }
}

/// Runs a closure at most once, across threads.
private final class Once: @unchecked Sendable {
    private let lock = NSLock()
    private var done = false
    func run(_ body: () -> Void) {
        let first = lock.withLock { () -> Bool in
            defer { done = true }
            return !done
        }
        if first { body() }
    }
}

// MARK: - Canned replies

enum Reply {
    static func sse(_ events: [String]) -> [Data] {
        var pieces =
            [Data("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nConnection: close\r\n\r\n".utf8)]
        for event in events {
            // Split each event mid-way so the parser sees partial frames.
            let frame = Array("data: \(event)\n\n".utf8)
            let cut = frame.count / 2
            pieces.append(Data(frame[..<cut]))
            pieces.append(Data(frame[cut...]))
        }
        return pieces
    }

    static func json(_ status: Int, _ body: String, headers: [String: String] = [:]) -> [Data] {
        let bytes = Data(body.utf8)
        var head = "HTTP/1.1 \(status) Status\r\nContent-Type: application/json\r\nContent-Length: \(bytes.count)\r\n"
        for (name, value) in headers {
            head += "\(name): \(value)\r\n"
        }
        head += "Connection: close\r\n\r\n"
        return [Data(head.utf8) + bytes]
    }

    static func delta(_ text: String) -> String {
        let escaped = String(data: try! JSONEncoder().encode(text), encoding: .utf8)!
        return #"{"id":"c","object":"chat.completion.chunk","choices":[{"index":0,"delta":{"content":"# + escaped + #"},"finish_reason":null}]}"#
    }

    static let role = #"{"id":"c","object":"chat.completion.chunk","choices":[{"index":0,"delta":{"role":"assistant"},"finish_reason":null}]}"#
    static func finish(_ reason: String = "stop") -> String {
        #"{"id":"c","object":"chat.completion.chunk","choices":[{"index":0,"delta":{},"finish_reason":""# + reason + #""}]}"#
    }

    static func usage(_ prompt: Int, _ completion: Int) -> String {
        #"{"id":"c","object":"chat.completion.chunk","choices":[],"usage":{"prompt_tokens":\#(prompt),"completion_tokens":\#(completion),"total_tokens":\#(prompt + completion)}}"#
    }

    /// The whole stream M1K3 writes for one answer.
    static func answer(_ deltas: [String], prompt: Int = 9, completion: Int = 4, reason: String = "stop") -> [Data] {
        sse([role] + deltas.map(delta) + [finish(reason), usage(prompt, completion), "[DONE]"])
    }
}

extension Data {
    /// The JSON body of a recorded request.
    var requestJSON: [String: Any]? {
        guard let end = range(of: Data("\r\n\r\n".utf8)) else { return nil }
        return try? JSONSerialization.jsonObject(with: self[end.upperBound...]) as? [String: Any]
    }

    var requestHead: String {
        guard let end = range(of: Data("\r\n\r\n".utf8)) else { return "" }
        return String(decoding: self[..<end.lowerBound], as: UTF8.self)
    }
}
