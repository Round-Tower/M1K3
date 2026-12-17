//
//  M1K3LocalModelError.swift
//  M1K3LocalModel
//
//  Every way a call to M1K3's Local API can fail, one case per documented error
//  (macos/docs/LOCAL_API.md), plus the client's own: M1K3 not running, an address
//  that is not this Mac, and a stream that stopped short. The server's message is
//  kept, because it is written for people.
//
//  Signed: Kev + claude-opus-5.5, 2026-12-17, Confidence 0.8, Prior: none (new file)
//  Review: Kev + claude-opus-5.5, 2026-12-17 — review fold: each case now says what the server means by it
//  (LocalAPIPolicies.swift), not a guess; 413 is a too-long conversation; 127.0.0.1 is the only address.
//  Review: Kev + claude-opus-5.5, 2026-12-17 — code-quality fold: `noKey`; `rejected` always has a status; comments
//  match LOCAL_API.
//

import Foundation

public enum M1K3LocalModelError: Error, Equatable, Sendable {
    /// Nothing answered on the Local API's port: M1K3 is not running, or its Local API is off.
    case notRunning
    /// M1K3 has no brain on this Mac ready to answer (it is still loading one, or none is chosen).
    case noBrainReady
    /// The key is empty. Ask the user to copy it from M1K3 ▸ Settings ▸ Server ▸ Local API.
    case noKey
    /// The base URL is not `http://127.0.0.1:<port>`, the one address M1K3 listens on. Refused before any key is
    /// sent. Carries the scheme, host and port that were given.
    case notLoopback(String)
    /// HTTP 401 `invalid_api_key`: the key is missing or wrong (or the user made a new one). Copy it again from
    /// M1K3 ▸ Settings ▸ Server ▸ Local API.
    case unauthorized(String)
    /// HTTP 404 `model_not_found`: that brain isn't the one M1K3 has loaded (M1K3 never swaps brains for a call),
    /// or the cloud brain isn't offered to other apps.
    case modelNotFound(String)
    /// HTTP 429 `busy`: the person at the Mac is using M1K3 (they go first) or another call holds the brain.
    /// `rate_limit_exceeded`: M1K3's hourly ceiling on cloud calls from other apps. `retryAfter` is in seconds;
    /// it is nil when the call was stopped mid-answer, because that error arrives inside the stream.
    case busy(message: String, retryAfter: Int?)
    /// HTTP 429 `insufficient_quota`: this Mac's Private Cloud Compute allowance is spent. Trying again shortly
    /// won't help; the brains on the Mac still answer.
    case quotaExhausted(String)
    /// HTTP 503 `service_unavailable`: Private Cloud Compute can't be reached right now.
    case unavailable(String)
    /// HTTP 400 `context_length_exceeded` (or 413): the conversation is over 200,000 characters (Mini also checks
    /// its own window). Start a shorter one.
    case contextTooLong(String)
    /// HTTP 400 `content_filter`: the brain declined (its safety filter, or a language it doesn't speak).
    case contentFiltered(String)
    /// Any other 4xx: the request was refused, with the server's reason.
    case rejected(status: Int, message: String)
    /// A 5xx, any other status but 200, or an error event inside the stream with no known code (status nil).
    case failed(status: Int?, message: String)
    /// The reply could not be read.
    case malformedResponse(String)
    /// The stream ended before M1K3 said the answer was finished.
    case streamEndedEarly
}

extension M1K3LocalModelError: LocalizedError {
    public var errorDescription: String? {
        switch self {
        case .notRunning:
            "M1K3 isn't answering on this Mac. Open M1K3 and check that its Local API is on."
        case .noKey:
            "There's no API key. Copy it from M1K3 ▸ Settings ▸ Server ▸ Local API."
        case .noBrainReady:
            "M1K3 has no brain ready on this Mac. Open M1K3 and let it finish loading one."
        case let .notLoopback(host):
            "M1K3's Local API listens only on this Mac, at http://127.0.0.1 and its port, not at \(host)."
        case let .unauthorized(message), let .modelNotFound(message), let .quotaExhausted(message),
             let .unavailable(message), let .contextTooLong(message), let .contentFiltered(message),
             let .malformedResponse(message):
            message
        case let .busy(message, _), let .rejected(_, message), let .failed(_, message):
            message
        case .streamEndedEarly:
            "M1K3's answer stopped before it finished. Try again."
        }
    }
}
