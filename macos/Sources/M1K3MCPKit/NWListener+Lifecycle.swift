//
//  NWListener+Lifecycle.swift
//  M1K3MCPKit
//
//  `NWListener.start` and `cancel` only ask. These two wait for the answer: that
//  the port is bound, and that it has been given back.
//
//  Signed: Kev + claude-sonnet-5-6, 2026-12-31, Confidence 0.85. Prior: `startAwaitingReady`
//  is LocalMCPHTTPServer's `awaitListenerReady` (claude-fable-5, 2026-06-11), moved unchanged.
//

import Network
import os

extension NWListener {
    /// Suspend until the listener binds (`.ready`) or fail fast on a bind error
    /// (`.failed` / `.waiting` — EADDRINUSE surfaces as `.waiting`). Guards against
    /// a double-resume since `stateUpdateHandler` fires repeatedly, and cancels the
    /// listener on failure so a rejected bind can't leak.
    func startAwaitingReady() async throws {
        do {
            try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<Void, Error>) in
                let resumed = OSAllocatedUnfairLock(initialState: false)
                let resumeOnce: @Sendable (Result<Void, Error>) -> Void = { result in
                    let firstTime = resumed.withLock { done -> Bool in
                        if done { return false }
                        done = true
                        return true
                    }
                    if firstTime { continuation.resume(with: result) }
                }
                stateUpdateHandler = { state in
                    switch state {
                    case .ready: resumeOnce(.success(()))
                    case let .failed(error): resumeOnce(.failure(error))
                    case let .waiting(error): resumeOnce(.failure(error))
                    case .cancelled: resumeOnce(.failure(CancellationError()))
                    default: break
                    }
                }
                start(queue: .global(qos: .userInitiated))
            }
        } catch {
            cancel()
            throw error
        }
    }

    /// Cancel now; the returned stream ends when the port has been given back. A bind made
    /// before `.cancelled` can fail with EADDRINUSE. The wait is bounded so that "off" can
    /// never hang. Call it on a listener that has not been cancelled yet.
    func cancelAndRelease() -> AsyncStream<Void> {
        let (released, continuation) = AsyncStream.makeStream(of: Void.self)
        let timeout = Task {
            try await Task.sleep(for: .seconds(2))
            Logger(subsystem: "app.m1k3", category: "mcp").error("MCP listener did not report cancelled within 2s")
            continuation.finish()
        }
        stateUpdateHandler = { state in
            if case .cancelled = state {
                timeout.cancel()
                continuation.finish()
            }
        }
        cancel()
        return released
    }
}
