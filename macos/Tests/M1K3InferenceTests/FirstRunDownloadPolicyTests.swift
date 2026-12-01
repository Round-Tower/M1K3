//
//  FirstRunDownloadPolicyTests.swift
//  M1K3InferenceTests
//
//  #919: the first-run download wall. Synthetic clocks only (no real time, no sleeps).
//
//  Signed: Kev + claude-opus-5.5, 2026-11-30, Confidence 0.85. Prior: Unknown (new file).
//

import Foundation
@testable import M1K3Inference
import Testing

struct BrainRetryPolicyTests {
    @Test("a failed download offers Try again for Pocket and Lil")
    func failedOffersRetry() {
        for tier in [BrainTier.pocket, .lil] {
            #expect(BrainRetryPolicy.offersRetry(tier: tier, load: .failed(message: "x")))
        }
    }

    @Test("nothing else offers it: working, idle, ready, or Apple's Mini")
    func otherStatesDoNot() {
        let loads: [ModelLoadState] = [.idle, .downloading(fraction: 0.3), .preparing, .ready]
        for load in loads {
            #expect(!BrainRetryPolicy.offersRetry(tier: .pocket, load: load))
        }
        #expect(!BrainRetryPolicy.offersRetry(tier: .mini, load: .failed(message: "x")))
    }

    @Test("the Settings row shows the failure on the chosen brain only")
    func rowStatus() {
        let failed = ModelLoadState.failed(message: "x")
        #expect(BrainRetryPolicy.rowStatus(tier: .pocket, selected: .pocket, load: failed) == .failedTryAgain)
        #expect(BrainRetryPolicy.rowStatus(tier: .lil, selected: .pocket, load: failed) == .normal)
        #expect(BrainRetryPolicy.rowStatus(tier: .pocket, selected: .pocket, load: .ready) == .normal)
    }
}

struct ReadyNudgePolicyTests {
    @Test("the button shows while downloading, unless notifications are refused or already chosen")
    func affordance() {
        typealias P = ReadyNudgePolicy
        #expect(P.affordance(downloading: true, authorization: .notDetermined, optedIn: false) == .button)
        #expect(P.affordance(downloading: true, authorization: .allowed, optedIn: false) == .button)
        #expect(P.affordance(downloading: true, authorization: .denied, optedIn: false) == .none)
        #expect(P.affordance(downloading: true, authorization: .allowed, optedIn: true) == .confirmed)
        #expect(P.affordance(downloading: true, authorization: .denied, optedIn: true) == .none)
        #expect(P.affordance(downloading: false, authorization: .allowed, optedIn: false) == .none)
        #expect(P.affordance(downloading: false, authorization: .allowed, optedIn: true) == .none)
    }

    @Test("it posts only for an opt-in, and never while the app is in front")
    func posting() {
        #expect(ReadyNudgePolicy.shouldPostNow(optedIn: true, appActive: false))
        #expect(!ReadyNudgePolicy.shouldPostNow(optedIn: true, appActive: true))
        #expect(!ReadyNudgePolicy.shouldPostNow(optedIn: false, appActive: false))
    }
}

struct ReadyNudgeOptInTests {
    @Test("the opt-in is spent by the first take")
    func consumedOnce() {
        var optIn = ReadyNudgePolicy.OptIn()
        let beforeTap = optIn.take()
        optIn.optIn()
        let first = optIn.take()
        let second = optIn.take()
        #expect(!beforeTap)
        #expect(first)
        #expect(!second)
    }

    @Test("a failure, a cancel, a brain switch or a new download (reset) clears it")
    func resetClears() {
        var optIn = ReadyNudgePolicy.OptIn()
        optIn.optIn()
        optIn.reset()
        let taken = optIn.take()
        #expect(!optIn.isSet)
        #expect(!taken)
    }
}

struct DownloadPathNoteTests {
    @Test("mobile data wins; Low Data Mode alone has its own line; a plain path says nothing")
    func notes() {
        #expect(DownloadPathNote(isExpensive: true, isConstrained: false) == .mobileData)
        #expect(DownloadPathNote(isExpensive: true, isConstrained: true) == .mobileData)
        #expect(DownloadPathNote(isExpensive: false, isConstrained: true) == .lowDataMode)
        #expect(DownloadPathNote(isExpensive: false, isConstrained: false) == .none)
    }
}

struct MiniCardNoteTests {
    @Test("Apple Intelligence still getting ready never reads as instant")
    func notReady() {
        #expect(MiniCardNote(availability: .notReady) == .gettingReady)
        #expect(MiniCardNote(availability: .available) == .noDownload)
        #expect(MiniCardNote(availability: .blocked(userFixable: true)) == .noDownload)
    }
}

struct DownloadETAEstimatorTests {
    private func at(_ seconds: Double) -> Date {
        Date(timeIntervalSinceReferenceDate: 1000 + seconds)
    }

    /// A steady transfer: `percentPerSecond` for `seconds`, one report a second.
    private func steady(_ percentPerSecond: Double, for seconds: Int) -> DownloadETAEstimator {
        var estimator = DownloadETAEstimator()
        for second in 0 ... seconds {
            estimator.observe(Double(second) * percentPerSecond / 100, at: at(Double(second)))
        }
        return estimator
    }

    @Test("a steady 1% a second, 10 s in: about 90 s left")
    func steadyRate() throws {
        let estimator = steady(1, for: 10)
        let left = try #require(estimator.secondsRemaining(at: at(10)))
        #expect(abs(left - 90) < 1)
    }

    @Test("nothing shows before a few seconds of data")
    func tooEarly() {
        #expect(steady(1, for: 3).secondsRemaining(at: at(3)) == nil)
        #expect(DownloadETAEstimator().secondsRemaining(at: at(0)) == nil)
    }

    @Test("nothing shows with too few readings, however long ago the first came")
    func tooFewReadings() {
        var estimator = DownloadETAEstimator()
        estimator.observe(0.0, at: at(0))
        estimator.observe(0.1, at: at(10))
        #expect(estimator.secondsRemaining(at: at(10)) == nil)
    }

    @Test("a stalled transfer hides the estimate (the 20 s stall copy takes over)")
    func stalled() {
        var estimator = steady(1, for: 10)
        for second in 11 ... 40 {
            estimator.observe(0.10, at: at(Double(second)))
        } // heartbeats repeat the fraction
        #expect(estimator.secondsRemaining(at: at(25)) != nil) // 15 s quiet is not yet a stall
        #expect(estimator.secondsRemaining(at: at(30)) == nil) // 20 s is
        #expect(estimator.secondsRemaining(at: at(40)) == nil)
    }

    @Test("heartbeats do not distort the rate")
    func heartbeatsIgnored() throws {
        var estimator = DownloadETAEstimator()
        for second in 0 ... 10 {
            estimator.observe(Double(second) / 100, at: at(Double(second)))
            estimator.observe(Double(second) / 100, at: at(Double(second) + 0.5))
        }
        let left = try #require(estimator.secondsRemaining(at: at(10.5)))
        #expect(abs(left - 90) < 2)
    }

    @Test("smoothing: a slowdown moves the estimate part of the way, not all of it")
    func smoothing() throws {
        var estimator = steady(1, for: 20) // 1%/s, 20% done
        for second in 21 ... 25 {
            estimator.observe(0.2 + Double(second - 20) * 0.001, at: at(Double(second)))
        } // 0.1%/s
        let left = try #require(estimator.secondsRemaining(at: at(25)))
        let fast = 0.795 / 0.01
        let slow = 0.795 / 0.001
        #expect(left > fast)
        #expect(left < slow)
    }

    @Test("a fraction that drops is a restart: the estimate starts over")
    func restart() {
        var estimator = steady(1, for: 10)
        estimator.observe(0.0, at: at(11))
        #expect(estimator.secondsRemaining(at: at(11)) == nil)
    }

    @Test("a small step back is reordered reports, not a restart; a big drop is")
    func smallDropIgnored() throws {
        var estimator = steady(1, for: 10) // 10%
        estimator.observe(0.095, at: at(10.1)) // 0.5% back: ignored
        let left = try #require(estimator.secondsRemaining(at: at(10.1)))
        #expect(abs(left - 90) < 2)
        estimator.observe(0.02, at: at(11)) // 8% back: restart
        #expect(estimator.secondsRemaining(at: at(11)) == nil)
    }

    @Test("a finished download has no time left to show")
    func finished() {
        var estimator = steady(1, for: 10)
        estimator.observe(1.0, at: at(11))
        #expect(estimator.secondsRemaining(at: at(11)) == nil)
    }

    @Test("an absurdly slow rate shows nothing rather than days")
    func notCredible() {
        #expect(steady(0.001, for: 10).secondsRemaining(at: at(10)) == nil)
    }

    @Test("a burst of reports closer than a quarter second never reads as a huge rate")
    func burst() throws {
        var estimator = DownloadETAEstimator()
        for step in 0 ... 100 { // 100 reports in 10 s, in tight pairs
            let time = Double(step) / 10
            estimator.observe(Double(step) / 1000, at: at(time))
            estimator.observe(Double(step) / 1000 + 0.0001, at: at(time + 0.01))
        }
        let left = try #require(estimator.secondsRemaining(at: at(10)))
        #expect(left > 60)
    }
}

struct ETAPhraseTests {
    @Test("rounded phrases", arguments: [
        (10.0, ETAPhrase.underAMinute),
        (45.0, .underAMinute),
        (50.0, .minutes(1)),
        (240.0, .minutes(4)),
        (3000.0, .minutes(50)),
        (5400.0, .hours(2)),
        (7200.0, .hours(2)),
        (36000.0, .hours(10)),
    ])
    func phrases(seconds: Double, expected: ETAPhrase) {
        #expect(ETAPhrase(seconds: seconds) == expected)
    }
}
