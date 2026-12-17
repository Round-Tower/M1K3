//
//  LocalChatWire.swift
//  M1K3LocalModel
//
//  The bytes the client writes and reads, kept pure so tests pin them: the chat
//  request body, a server-sent-event reader that takes one byte at a time, the
//  stream chunks M1K3 writes, and its error bodies. The shapes mirror the
//  server's (macos/Sources/M1K3LocalAPI/LocalAPIWire.swift, LocalAPIPolicies.swift)
//  and the contract in macos/docs/LOCAL_API.md.
//
//  Signed: Kev + claude-opus-5.5, 2026-12-17, Confidence 0.75, Prior: none (new file)
//  Review: Kev + claude-opus-5.5, 2026-12-17 — code-quality fold: data lines matched on bytes, 413 is too long, the
//  force unwrap gone.
//

import Foundation

/// One of M1K3's brains, by its Local API model id. The Local API lists the brain M1K3 has loaded, then the cloud
/// brain if the user offers it to other apps.
public struct M1K3Brain: RawRepresentable, Hashable, Sendable, ExpressibleByStringLiteral, CustomStringConvertible {
    public let rawValue: String

    public init(rawValue: String) {
        self.rawValue = rawValue
    }

    public init(stringLiteral value: String) {
        rawValue = value
    }

    public static let mini = M1K3Brain(rawValue: "mini-m1k3")
    public static let lil = M1K3Brain(rawValue: "lil-m1k3")
    public static let big = M1K3Brain(rawValue: "big-m1k3")
    /// Apple's Private Cloud Compute, lent through M1K3 only when the user has switched it on for other apps (ADR
    /// 0011).
    public static let cloud = M1K3Brain(rawValue: "cloud-m1k3")

    public var description: String {
        rawValue
    }
}

/// One turn of the conversation sent to M1K3. The Local API reads the whole conversation on every call.
public struct LocalChatMessage: Sendable, Equatable {
    public enum Role: String, Sendable { case system, user, assistant }

    public var role: Role
    public var content: String

    public init(role: Role, content: String) {
        self.role = role
        self.content = content
    }
}

/// The generation options M1K3 honours. Anything else a caller sets is not sent.
public struct LocalChatOptions: Sendable, Equatable {
    public var maxTokens: Int?
    public var temperature: Double?

    public init(maxTokens: Int? = nil, temperature: Double? = nil) {
        self.maxTokens = maxTokens
        self.temperature = temperature
    }
}

/// How a streamed answer ended: the finish reason ("stop" or "length") and the token counts, when M1K3 reports them.
public struct LocalChatEnding: Sendable, Equatable {
    public var finishReason: String?
    public var promptTokens: Int?
    public var completionTokens: Int?

    public init(finishReason: String?, promptTokens: Int?, completionTokens: Int?) {
        self.finishReason = finishReason
        self.promptTokens = promptTokens
        self.completionTokens = completionTokens
    }
}

/// What one server-sent event carries.
enum LocalChatEvent: Equatable {
    case text(String)
    case finish(String)
    case usage(prompt: Int, completion: Int)
    case done
}

enum LocalChatWire {
    // MARK: Request

    private struct Body: Encodable {
        struct Message: Encodable {
            let role: String
            let content: String
        }

        struct StreamOptions: Encodable {
            let include_usage = true
        }

        let model: String
        let messages: [Message]
        let stream = true
        let stream_options = StreamOptions()
        let max_tokens: Int?
        let temperature: Double?
    }

    static func body(model: String, messages: [LocalChatMessage], options: LocalChatOptions) throws -> Data {
        try JSONEncoder().encode(Body(
            model: model,
            messages: messages.map { .init(role: $0.role.rawValue, content: $0.content) },
            max_tokens: options.maxTokens,
            temperature: options.temperature
        ))
    }

    // MARK: Chunks

    private struct Chunk: Decodable {
        struct Choice: Decodable {
            struct Delta: Decodable { let content: String? }
            let delta: Delta?
            let finish_reason: String?
        }

        struct Usage: Decodable {
            let prompt_tokens: Int
            let completion_tokens: Int
        }

        let choices: [Choice]?
        let usage: Usage?
        let error: ErrorBody?
    }

    /// What one event's data says. Throws the server's error when the stream carries one.
    static func decode(event: String) throws -> [LocalChatEvent] {
        if event.isEmpty { return [] } // an empty `data:` keep-alive
        if event == "[DONE]" { return [.done] }
        let chunk: Chunk
        do {
            chunk = try JSONDecoder().decode(Chunk.self, from: Data(event.utf8))
        } catch {
            throw M1K3LocalModelError.malformedResponse("An event in M1K3's stream could not be read.")
        }
        if let failure = chunk.error { throw failure.error(status: nil, retryAfter: nil) }
        var events: [LocalChatEvent] = []
        if let choice = chunk.choices?.first {
            if let text = choice.delta?.content, !text.isEmpty { events.append(.text(text)) }
            if let reason = choice.finish_reason { events.append(.finish(reason)) }
        }
        if let usage = chunk.usage {
            events.append(.usage(prompt: usage.prompt_tokens, completion: usage.completion_tokens))
        }
        return events
    }

    // MARK: Errors

    struct ErrorBody: Decodable {
        let message: String?
        let code: String?

        func error(status: Int?, retryAfter: String?) -> M1K3LocalModelError {
            let fallback = status.map { "M1K3's Local API answered HTTP \($0)." }
                ?? "M1K3's Local API reported an error."
            let message = if let message, !message.isEmpty { message } else { fallback }
            switch code {
            case "invalid_api_key": return .unauthorized(message)
            case "model_not_found": return .modelNotFound(message)
            case "busy", "rate_limit_exceeded": return .busy(
                    message: message,
                    retryAfter: retryAfter.flatMap(Self.seconds)
                )
            case "insufficient_quota": return .quotaExhausted(message)
            case "service_unavailable": return .unavailable(message)
            case "context_length_exceeded": return .contextTooLong(message)
            case "content_filter": return .contentFiltered(message)
            default: break
            }
            switch status {
            case 401: return .unauthorized(message)
            case 413: return .contextTooLong(message) // the body is over the server's cap: the conversation is too long
            case 503: return .unavailable(message)
            case let status? where (400 ..< 500).contains(status): return .rejected(status: status, message: message)
            default: return .failed(status: status, message: message)
            }
        }

        /// Retry-After in whole seconds. An HTTP date is dropped: M1K3 writes seconds.
        private static func seconds(_ value: String) -> Int? {
            Int(value.trimmingCharacters(in: .whitespaces)).flatMap { $0 >= 0 ? $0 : nil }
        }
    }

    private struct ErrorEnvelope: Decodable { let error: ErrorBody }

    /// The error a non-200 reply means, read from its `{"error": {...}}` body (or its status alone when the body is
    /// unreadable).
    static func error(status: Int, body: Data, retryAfter: String?) -> M1K3LocalModelError {
        let parsed = (try? JSONDecoder().decode(ErrorEnvelope.self, from: body))?.error
        return (parsed ?? ErrorBody(message: nil, code: nil)).error(status: status, retryAfter: retryAfter)
    }

    // MARK: Loopback

    /// Whether a base URL is the one address M1K3's Local API listens on: plain http to IPv4 127.0.0.1.
    /// `localhost` is refused: it can resolve to ::1 first, where M1K3 does not listen and another process could,
    /// and would then be handed the key. 127.0.0.1 is only as safe as M1K3's hold on the port: while the Local API
    /// is off, any process on this Mac could listen there, as with any loopback API.
    static func isLoopback(_ url: URL) -> Bool {
        url.scheme?.lowercased() == "http" && url.host(percentEncoded: false) == "127.0.0.1" && url.user == nil
    }
}

/// Reads server-sent events one byte at a time, so a frame split anywhere in the stream is joined.
/// Lines end in LF, CRLF or CR; `data:` lines join with newlines; comments and other fields are skipped.
/// An event the stream never closes with a blank line is never dispatched, so a dropped connection reads
/// as an early end. A line or an event over `maxBytes` is refused, so a broken server cannot exhaust memory.
struct ServerSentEvents {
    /// M1K3 writes one token's worth of text per event, so 1 MiB is far past anything it sends.
    static let maxBytes = 1 << 20

    private let maxBytes: Int
    private var line: [UInt8] = []
    private var data: [String] = []
    private var dataBytes = 0
    private var afterCR = false

    init(maxBytes: Int = ServerSentEvents.maxBytes) {
        self.maxBytes = maxBytes
    }

    /// Feeds one byte. Returns an event's data when a blank line ends it.
    mutating func feed(_ byte: UInt8) throws -> String? {
        let wasCR = afterCR
        afterCR = byte == UInt8(ascii: "\r")
        switch byte {
        case UInt8(ascii: "\n") where wasCR:
            return nil // the LF of a CRLF: the CR already ended the line
        case UInt8(ascii: "\r"), UInt8(ascii: "\n"):
            defer { line.removeAll(keepingCapacity: true) }
            if line.isEmpty { return dispatch() }
            try take(line)
            return nil
        default:
            line.append(byte)
            guard line.count <= maxBytes else { throw Self.tooLarge }
            return nil
        }
    }

    private static let tooLarge = M1K3LocalModelError
        .malformedResponse("M1K3's stream sent more than one event can hold.")

    private static let dataField = Array("data:".utf8)

    /// A `data:` line's value, matched on bytes (a combining mark after the colon would fool a Character match).
    private mutating func take(_ bytes: [UInt8]) throws {
        guard bytes.starts(with: Self.dataField) else { return }
        var value = bytes.dropFirst(Self.dataField.count)
        if value.first == UInt8(ascii: " ") { value = value.dropFirst() }
        dataBytes += value.count
        guard dataBytes <= maxBytes else { throw Self.tooLarge }
        data.append(String(decoding: value, as: UTF8.self))
    }

    private mutating func dispatch() -> String? {
        guard !data.isEmpty else { return nil }
        defer {
            data.removeAll()
            dataBytes = 0
        }
        return data.joined(separator: "\n")
    }
}
