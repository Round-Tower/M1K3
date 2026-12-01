//
//  ResumeRetryPolicy.swift
//  M1K3Inference
//
//  The ONE retry policy for a resumable weight download, shared by the Mac and the phone (both reach
//  it through `HubApiDownloader`). It lives INSIDE one download attempt: a transient network error
//  (connection lost, timed out, not connected) resumes the partial file from where it stopped, instead
//  of the caller starting the whole file again.
//
//  Why it is not `withRetry`: that loop counts attempts, and a flaky cellular link can drop a 1 GB
//  shard three times and still be making real headway. Here an attempt that moved the partial forward
//  does not use up the budget; only consecutive attempts that got nowhere do. A hard ceiling bounds the
//  total either way.
//
//  When the budget is spent the caller gets `ResumeRetriesExhausted`. It classifies as OFFLINE for the
//  copy ("check your connection") but is NOT transient to `RetryPolicy.isTransientNetworkError`, so the
//  Mac's two outer `withRetry` loops (MLXBrainProvider's load, the downloads manager) don't run the
//  budget again: 3 x 3 = 9 attempts was the failure mode to avoid. The partial stays on disk, so the
//  person's own "Try again" resumes too.
//
//  Pure: no clock, no sleep, no network. Pinned by ResumeRetryPolicyTests.
//
//  Signed: Kev + claude-opus-5.5, 2026-11-30, Confidence 0.8 (the decision table is pinned; how a real
//  cellular drop behaves is a device check owed). Prior: none (new file).
//

import Foundation

public struct ResumeRetryPolicy: Sendable, Equatable {
    /// Consecutive attempts that moved no bytes before giving up.
    public let maxStalledAttempts: Int
    /// A ceiling on attempts of any kind, so a link that trickles forever still ends.
    public let maxTotalAttempts: Int
    /// Backoff before the retry that follows the Nth consecutive stalled attempt (1-based; the last repeats).
    public let backoff: [Duration]

    public init(maxStalledAttempts: Int = 3, maxTotalAttempts: Int = 12, backoff: [Duration] = [.seconds(3), .seconds(9)]) {
        self.maxStalledAttempts = max(1, maxStalledAttempts)
        self.maxTotalAttempts = max(1, maxTotalAttempts)
        self.backoff = backoff.isEmpty ? [.seconds(3)] : backoff
    }

    public static let standard = ResumeRetryPolicy()

    public enum Decision: Equatable, Sendable {
        case retry(after: Duration)
        case giveUp
    }

    /// What to do after an attempt failed with `error`.
    /// - Parameters:
    ///   - attempt: 1-based count of attempts made so far, this one included.
    ///   - stalledAttempts: consecutive attempts (this one included) that moved no bytes.
    public func decision(after error: Error, attempt: Int, stalledAttempts: Int) -> Decision {
        guard !Self.isCancellation(error), RetryPolicy.isTransientNetworkError(error) else { return .giveUp }
        guard attempt < maxTotalAttempts, stalledAttempts < maxStalledAttempts else { return .giveUp }
        let index = min(max(stalledAttempts, 1), backoff.count) - 1
        // A productive attempt resets the stall count, so its pause is the short one.
        return .retry(after: stalledAttempts == 0 ? .seconds(1) : backoff[index])
    }

    private static func isCancellation(_ error: Error) -> Bool {
        if error is CancellationError { return true }
        let ns = error as NSError
        return ns.domain == NSURLErrorDomain && ns.code == NSURLErrorCancelled
    }
}

/// A download that ran its resume budget out on transient network errors. See the file header for why it
/// is classified offline yet is not itself retryable.
public struct ResumeRetriesExhausted: LocalizedError, DownloadFailureClassifying {
    public let underlying: Error
    public let attempts: Int

    public init(underlying: Error, attempts: Int) {
        self.underlying = underlying
        self.attempts = attempts
    }

    public var downloadFailureKind: DownloadFailureKind? {
        .offline
    }

    public var errorDescription: String? {
        "The download kept dropping after \(attempts) tries (\(underlying.localizedDescription)). What arrived is kept, and the next try picks up from there."
    }
}
