//
//  ResumeRetryPolicyTests.swift
//  M1K3InferenceTests
//
//  The shared retry policy for a resumable weight download (#919): which errors it retries, how many
//  attempts it allows, and that a spent budget is not retried again by an outer loop.
//
//  Signed: Kev + claude-opus-5.5, 2026-11-30, Confidence 0.85 (pure). Prior: none (new file).
//

import Foundation
@testable import M1K3Inference
import Testing

struct ResumeRetryPolicyTests {
    private let lost = URLError(.networkConnectionLost)

    @Test("an error that moved no bytes retries until the stalled budget is spent, then gives up", arguments: [
        (1, 1), (2, 2),
    ])
    func stalledBudget(attempt: Int, stalled: Int) {
        let policy = ResumeRetryPolicy.standard
        if case .retry = policy.decision(after: lost, attempt: attempt, stalledAttempts: stalled) {} else {
            Issue.record("expected a retry at stalled=\(stalled)")
        }
        #expect(policy.decision(after: lost, attempt: 3, stalledAttempts: 3) == .giveUp)
    }

    @Test("three stalled attempts is the default budget")
    func threeStalled() {
        #expect(ResumeRetryPolicy.standard.maxStalledAttempts == 3)
    }

    @Test("an attempt that made headway does not use up the budget, but the total ceiling still ends it")
    func headwayResetsButCeilingHolds() {
        let policy = ResumeRetryPolicy(maxStalledAttempts: 1, maxTotalAttempts: 5)
        #expect(policy.decision(after: lost, attempt: 4, stalledAttempts: 0) == .retry(after: .seconds(1)))
        #expect(policy.decision(after: lost, attempt: 5, stalledAttempts: 0) == .giveUp)
    }

    @Test("backoff steps up with consecutive stalls and holds at the last step")
    func backoffSteps() {
        let policy = ResumeRetryPolicy(maxStalledAttempts: 9, maxTotalAttempts: 20, backoff: [.seconds(3), .seconds(9)])
        #expect(policy.decision(after: lost, attempt: 1, stalledAttempts: 1) == .retry(after: .seconds(3)))
        #expect(policy.decision(after: lost, attempt: 2, stalledAttempts: 2) == .retry(after: .seconds(9)))
        #expect(policy.decision(after: lost, attempt: 3, stalledAttempts: 3) == .retry(after: .seconds(9)))
    }

    @Test("connection lost, timed out and not connected are retried", arguments: [
        URLError.Code.networkConnectionLost, .timedOut, .notConnectedToInternet, .cannotConnectToHost, .dnsLookupFailed,
    ])
    func transientRetried(code: URLError.Code) {
        #expect(ResumeRetryPolicy.standard.decision(after: URLError(code), attempt: 1, stalledAttempts: 1) != .giveUp)
    }

    @Test("a bad URL, a cancel and a non-network error are not retried", arguments: [
        URLError(.badURL), URLError(.cancelled), URLError(.fileDoesNotExist),
    ])
    func nonTransientNotRetried(error: URLError) {
        #expect(ResumeRetryPolicy.standard.decision(after: error, attempt: 1, stalledAttempts: 1) == .giveUp)
    }

    @Test("a CancellationError is never retried")
    func cancellationNotRetried() {
        #expect(ResumeRetryPolicy.standard.decision(after: CancellationError(), attempt: 1, stalledAttempts: 1) == .giveUp)
    }

    @Test("an integrity refusal is not retried")
    func integrityNotRetried() {
        struct Refused: DownloadFailureClassifying { var downloadFailureKind: DownloadFailureKind? {
            .integrity(message: "no")
        } }
        #expect(ResumeRetryPolicy.standard.decision(after: Refused(), attempt: 1, stalledAttempts: 1) == .giveUp)
    }

    @Test("a spent budget reads as offline for copy yet is not transient, so the Mac's outer withRetry loops don't multiply it")
    func exhaustedIsNotRetriedAgain() {
        let spent = ResumeRetriesExhausted(underlying: lost, attempts: 3)
        #expect(RetryPolicy.isTransientNetworkError(spent) == false)
        #expect(DownloadFailureCopy.kind(of: spent) == .offline)
        #expect(DownloadFailureCopy.message(for: spent).contains("Check your connection"))
    }

    @Test("withRetry makes ONE attempt on an exhausted resume, not three")
    func outerLoopDoesNotMultiply() async {
        let calls = CallCounter()
        _ = try? await withRetry(policy: RetryPolicy(maxAttempts: 3, baseDelay: .milliseconds(1))) {
            calls.bump()
            throw ResumeRetriesExhausted(underlying: URLError(.timedOut), attempts: 3)
        } as Int
        #expect(calls.count == 1)
    }
}

private final class CallCounter: @unchecked Sendable {
    private let lock = NSLock()
    private var value = 0
    var count: Int {
        lock.withLock { value }
    }

    func bump() {
        lock.withLock { value += 1 }
    }
}
