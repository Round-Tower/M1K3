//
//  AsyncTimeoutTests.swift
//  M1K3MCPKitTests
//
//  The deadline behind ask_m1k3's single-flight lock (test-report F1): a slow
//  operation is cancelled and surfaces TimeoutError; a quick one passes
//  through; an operation's own error wins over the clock.
//
//  Signed: Kev + claude-fable-5.2, 2026-12-03, Confidence 0.9 — my part only: the two losing
//  sleeps are an hour, and the cancel test lost its poll. Reproduced outside the suite with the
//  pool blocked for 3 s: a 2 s loser gave TimeoutError with the handler never run, an hour-long
//  one gave it run every time. Prior: Unknown
//

import Foundation
@testable import M1K3MCPKit
import Synchronization
import Testing

struct AsyncTimeoutTests {
    @Test("an operation that finishes in time returns its value")
    func completesInTime() async throws {
        let value = try await withTimeout(seconds: 5) {
            try await Task.sleep(for: .milliseconds(10))
            return 42
        }
        #expect(value == 42)
    }

    /// ⚠️ THE OPERATION'S SLEEP IS A CLOCK BOUND TOO. A fake that sleeps N seconds bets the pool
    /// never stalls for N: when it does, the sleep ends by itself, nothing is left to cancel, and
    /// the test fails with the code correct. This suite measured 66 s on a starved runner
    /// (2026-12-03), past the 10 s and 60 s these sleeps used to be. An hour means the only way
    /// out of the operation is cancellation.
    private static let neverByItself: Duration = .seconds(3600)

    @Test("an operation that outlives the deadline throws TimeoutError and never finishes")
    func timesOut() async {
        let finished = Mutex(false)
        await #expect(throws: TimeoutError.self) {
            _ = try await withTimeout(seconds: 0.1) {
                try await Task.sleep(for: Self.neverByItself) // cancelled, so the next line is never reached
                finished.withLock { $0 = true }
                return "should never arrive"
            }
        }
        // TimeoutError proves the deadline branch won the race, and the
        // operation never ran to its end: it was cancelled, not waited out.
        // No clock bound: 5 s measured 9.5 s and 30 s measured 43 s on
        // starved CI runners (#556); the runner stalled, not the code.
        #expect(finished.withLock { $0 } == false)
    }

    @Test("timing out cancels the operation")
    func cancelsTheLoser() async {
        let cancelled = Mutex(false)
        await #expect(throws: TimeoutError.self) {
            _ = try await withTimeout(seconds: 0.1) {
                await withTaskCancellationHandler {
                    try? await Task.sleep(for: Self.neverByItself)
                } onCancel: {
                    cancelled.withLock { $0 = true }
                }
                return "done"
            }
        }
        // No wait and no clock: the task group does not return until the operation has ended,
        // the operation can only end by being cancelled, and the handler runs as part of that
        // cancel (or at once, if the cancel landed before the operation started). The 30 s poll
        // that stood here waited for a handler that would never come: with a 10 s sleep and a
        // stall longer than that, the operation had already finished uncancelled.
        #expect(cancelled.withLock { $0 } == true)
    }

    @Test("the operation's own error wins over the clock")
    func operationErrorPropagates() async {
        struct Boom: Error {}
        await #expect(throws: Boom.self) {
            _ = try await withTimeout(seconds: 5) {
                throw Boom()
            }
        }
    }
}
