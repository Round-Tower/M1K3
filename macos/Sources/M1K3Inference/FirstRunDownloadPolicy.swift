//
//  FirstRunDownloadPolicy.swift
//  M1K3Inference
//
//  The first-run download wall (#919), as pure decisions. On an iPhone without Apple Intelligence "Mini"
//  is a 630 to 975 MB download and nothing answers until it lands; 36% of first-time installs deleted the
//  app the same day. These are the small honest things around that wait, each unit-tested away from the
//  shell (which owns the words, the notification centre and the path monitor):
//    - BrainRetryPolicy: a failed download offers Try again, and the Settings row says it failed.
//    - ReadyNudgePolicy: the "nudge me when it's ready" button, and when its notification may post.
//    - DownloadPathNote: the one line on mobile data / Low Data Mode.
//    - MiniCardNote: the Mini card never says "instant" while Apple Intelligence is still getting ready.
//
//  Notification gating by age band: TurnNoticePolicy (the phone's turn notice) has none today, so this
//  has none either: a local, generic "it's ready" line on the device, no data leaving. If a band is ever
//  gated for turn notices, gate `ReadyNudgePolicy` in the same commit.
//
//  Signed: Kev + claude-opus-5.5, 2026-11-30, Confidence 0.8 (decisions pinned in
//  FirstRunDownloadPolicyTests; the banner, the retry and the path line are verify-on-device).
//  Prior: Unknown (new file).
//

import Foundation

// MARK: - Try again

public enum BrainRetryPolicy {
    /// A downloadable brain (Pocket, Lil) whose download or load failed: chat offers Try again beside the hint.
    public static func offersRetry(tier: BrainTier, load: ModelLoadState) -> Bool {
        guard tier.requiresDownload, case .failed = load else { return false }
        return true
    }

    /// What the Settings row for `tier` says about its own state.
    public enum RowStatus: Equatable, Sendable {
        case normal
        case failedTryAgain
    }

    /// Only the chosen brain can have failed: the load state belongs to it.
    public static func rowStatus(tier: BrainTier, selected: BrainTier, load: ModelLoadState) -> RowStatus {
        tier == selected && offersRetry(tier: tier, load: load) ? .failedTryAgain : .normal
    }
}

// MARK: - Nudge me when it's ready

public enum ReadyNudgePolicy {
    /// The notification permission, reduced to what the nudge needs.
    public enum Authorization: Sendable, Equatable {
        case notDetermined
        case denied
        case allowed
    }

    public enum Affordance: Sendable, Equatable {
        /// Nothing to show: not downloading, or notifications are refused (the button could never work).
        case none
        case button
        /// Opted in: a quiet confirmation instead of the button.
        case confirmed
    }

    public static func affordance(downloading: Bool, authorization: Authorization, optedIn: Bool) -> Affordance {
        guard downloading else { return .none }
        if optedIn { return authorization == .denied ? .none : .confirmed }
        return authorization == .denied ? .none : .button
    }

    /// The opt-in for ONE download: set by the tap, spent by the first thing that ends the download (a notice or
    /// not), cleared when a download starts, fails, is cancelled or the brain is switched, so it never leaks into
    /// the next download.
    public struct OptIn: Sendable, Equatable {
        public private(set) var isSet = false

        public init() {}

        public mutating func optIn() {
            isSet = true
        }

        public mutating func reset() {
            isSet = false
        }

        /// True once: the call that gets it may post.
        public mutating func take() -> Bool {
            defer { isSet = false }
            return isSet
        }
    }

    /// The notice goes out only for a download the person asked to hear about, and never over the app.
    public static func shouldPostNow(optedIn: Bool, appActive: Bool) -> Bool {
        optedIn && !appActive
    }
}

// MARK: - Path note

public enum DownloadPathNote: Sendable, Equatable {
    case none
    /// A cellular or hotspot path: "On mobile data. Wi-Fi is faster."
    case mobileData
    /// Low Data Mode on a path that is not otherwise expensive.
    case lowDataMode

    public init(isExpensive: Bool, isConstrained: Bool) {
        self = isExpensive ? .mobileData : isConstrained ? .lowDataMode : .none
    }
}

// MARK: - The Mini card

public enum MiniCardNote: Sendable, Equatable {
    /// Apple's model is ready: "No download — instant".
    case noDownload
    /// Apple Intelligence is still getting ready on this device: no promise of "instant".
    case gettingReady

    public init(availability: AFMAvailability) {
        self = availability == .notReady ? .gettingReady : .noDownload
    }
}

// MARK: - Download ETA

/// How long the rest of a download will take, from progress over time. Time-weighted smoothing so a burst
/// and a pause don't swing it. Silent (nil) until it has real data, and again while the transfer is stalled:
/// a wrong number is worse than none. Feed it every progress report; heartbeats (the same fraction again) are
/// ignored. A fraction that drops is a restart and begins again.
public struct DownloadETAEstimator: Sendable, Equatable {
    /// Seconds of data before any estimate shows.
    public static let minimumObservation: TimeInterval = 5
    /// Rate readings before any estimate shows.
    public static let minimumReadings = 3
    /// The smoothing time constant: a reading's weight decays over about this long.
    public static let smoothingTime: TimeInterval = 10
    /// Readings closer than this are folded into the next one (a burst would read as a huge rate).
    static let minimumInterval: TimeInterval = 0.25
    /// A fall of at least this much (2%) in the fraction is an interrupted file starting over.
    static let restartDrop = 0.02
    /// Beyond this an estimate is not credible; show nothing rather than "about 40 h left".
    public static let longestShown: TimeInterval = 12 * 3600

    private var firstAt: Date?
    private var anchorFraction: Double?
    private var anchorAt: Date?
    private var latestFraction: Double?
    private var latestAdvanceAt: Date?
    private var smoothedRate: Double?
    private var readings = 0

    public init() {}

    public mutating func reset() {
        self = DownloadETAEstimator()
    }

    public mutating func observe(_ fraction: Double, at now: Date) {
        guard let anchorFraction, let anchorAt, let latestFraction else {
            seed(fraction, at: now)
            return
        }
        if fraction < latestFraction {
            // A small step back is progress reports hopping the main actor out of order, not a restart.
            if latestFraction - fraction >= Self.restartDrop { seed(fraction, at: now) }
            return
        }
        guard fraction > latestFraction else { return } // a heartbeat: nothing moved
        self.latestFraction = fraction
        latestAdvanceAt = now
        let elapsed = now.timeIntervalSince(anchorAt)
        guard elapsed >= Self.minimumInterval else { return }
        let instant = (fraction - anchorFraction) / elapsed
        if let current = smoothedRate {
            let weight = 1 - exp(-elapsed / Self.smoothingTime)
            smoothedRate = current + weight * (instant - current)
        } else {
            smoothedRate = instant
        }
        readings += 1
        self.anchorFraction = fraction
        self.anchorAt = now
    }

    private mutating func seed(_ fraction: Double, at now: Date) {
        self = DownloadETAEstimator()
        firstAt = now
        anchorFraction = fraction
        anchorAt = now
        latestFraction = fraction
        latestAdvanceAt = now
    }

    /// Seconds left, or nil when the rate is unknown, the data is thin, the transfer has stalled or the
    /// number is not credible.
    public func secondsRemaining(at now: Date) -> TimeInterval? {
        guard let firstAt, let latestFraction, let latestAdvanceAt, let smoothedRate,
              smoothedRate > 0, readings >= Self.minimumReadings, latestFraction < 1,
              latestAdvanceAt.timeIntervalSince(firstAt) >= Self.minimumObservation,
              now.timeIntervalSince(latestAdvanceAt) < DownloadStallWatch.threshold
        else { return nil }
        let seconds = (1 - latestFraction) / smoothedRate
        return seconds.isFinite && seconds <= Self.longestShown ? seconds : nil
    }
}

/// The estimate in words' terms (the shell localises): rounded so it never claims a precision it lacks.
public enum ETAPhrase: Sendable, Equatable {
    case underAMinute
    case minutes(Int)
    case hours(Int)

    public init(seconds: TimeInterval) {
        if seconds <= 45 {
            self = .underAMinute
        } else if seconds < 90 * 60 {
            self = .minutes(max(1, Int((seconds / 60).rounded())))
        } else {
            self = .hours(max(2, Int((seconds / 3600).rounded())))
        }
    }
}
