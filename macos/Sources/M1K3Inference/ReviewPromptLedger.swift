//
//  ReviewPromptLedger.swift
//  M1K3Inference
//
//  The facts behind the rating ask — first-use stamp, the two engagement
//  counters, the once-per-version mark — persisted through a two-method
//  storage seam that UserDefaults satisfies as-is and a dictionary satisfies
//  in tests. Both shells (Mac AppEnvironment, iOS AppCore) own one ledger;
//  the views observe its counters and, when a prompt is due, call SwiftUI's
//  `requestReview` themselves — the ask must only ever be CONSUMED where a
//  window can show it (a headless MCP turn or the menu-bar popover must not
//  spend the version's one chance on a dialog nobody sees).
//
//  `suppressed` is the screengrab harness (App Store plates): under it the
//  ledger stamps, counts and prompts NOTHING. The harness reroutes every
//  store to a sibling root but not UserDefaults.standard, so a demo run
//  would otherwise inflate the real user's counters — the guard is on every
//  write, not just the prompt.
//
//  Signed: Kev + claude-fable-5.1, 2026-09-15, Confidence 0.9. Prior: none
//  (new file; Cartogram's ReviewPrompter, with the storage seam and the
//  suppression added).
//  Review: Kev + claude-opus-5.5, 2026-10-22 — comments only: the honeymoon is one day now
//  (ReviewPromptPolicy), and daysSinceFirstUse counts whole elapsed days, not calendar dates —
//  the old comment said the opposite of what the code does. Confidence 0.85.
//  Review: Kev + claude-opus-5.5, 2026-10-29 — the crash stamp (#750): the shells record when the next launch
//  noticed a session that didn't close cleanly (SessionGuard). The newest wins, a date past now is held at now,
//  and a stored stamp past now (the clock was ahead, then fixed) is no crash on record and is replaced by the
//  next one, so a bad clock never buys a year of silence. Confidence 0.8.
//  Review: Kev + claude-opus-5-6, 2026-12-29 — `turnsKey` is readable off the main actor. Confidence unchanged.

import Foundation
import Observation

/// What the ledger needs from its store. `UserDefaults` conforms unchanged.
public protocol ReviewPromptStorage: AnyObject {
    func object(forKey key: String) -> Any?
    func set(_ value: Any?, forKey key: String)
}

extension UserDefaults: ReviewPromptStorage {}

@MainActor
@Observable
public final class ReviewPromptLedger {
    public static let firstUseKey = "review.firstUse"
    public static let delightKey = "review.delightCount"
    /// Also how the first-words rule tells a newcomer (`OpeningReply.Facts.newcomer`), read off the main actor.
    public nonisolated static let turnsKey = "review.completedTurns"
    public static let promptedVersionKey = "review.promptedVersion"
    public static let lastCrashKey = "review.lastCrash"

    /// Liked answers so far (mirrors storage; views observe this).
    public private(set) var delightCount: Int
    /// Successful answers so far (mirrors storage; views observe this).
    public private(set) var completedTurns: Int
    /// The marketing version this ledger asks for.
    public let currentVersion: String

    private let storage: ReviewPromptStorage
    private let suppressed: () -> Bool
    private let now: () -> Date
    private let calendar: Calendar

    /// Stamps first use on the first construction that is not suppressed;
    /// a returning user's stamp is never overwritten. The stamp is the
    /// LEDGER's first run, not the app's install date (there is none to
    /// read): a 1.0 user upgrading to the first build with the ledger starts
    /// the one-day honeymoon over. Accepted — one late ask beats a wrong
    /// early one, and it happens once.
    public init(
        storage: ReviewPromptStorage,
        version: String,
        suppressed: @escaping () -> Bool = { false },
        now: @escaping () -> Date = { Date() },
        calendar: Calendar = .current
    ) {
        self.storage = storage
        currentVersion = version
        self.suppressed = suppressed
        self.now = now
        self.calendar = calendar
        delightCount = storage.object(forKey: Self.delightKey) as? Int ?? 0
        completedTurns = storage.object(forKey: Self.turnsKey) as? Int ?? 0
        if !suppressed(), storage.object(forKey: Self.firstUseKey) == nil {
            storage.set(now().timeIntervalSince1970, forKey: Self.firstUseKey)
        }
    }

    /// A liked answer — the strongest signal the user has an opinion.
    public func recordDelight() {
        guard !suppressed() else { return }
        delightCount += 1
        storage.set(delightCount, forKey: Self.delightKey)
    }

    /// A successful answer.
    public func recordCompletedTurn() {
        guard !suppressed() else { return }
        completedTurns += 1
        storage.set(completedTurns, forKey: Self.turnsKey)
    }

    /// A session that didn't close cleanly, dated when the next launch noticed it
    /// (#750). Keeps the newest date, held at now; a stored stamp past now is
    /// clock damage and is replaced.
    public func recordCrash(at date: Date) {
        guard !suppressed() else { return }
        let current = now().timeIntervalSince1970
        let stamp = min(date.timeIntervalSince1970, current)
        if let stored = storage.object(forKey: Self.lastCrashKey) as? Double, stored >= stamp, stored <= current {
            return
        }
        storage.set(stamp, forKey: Self.lastCrashKey)
    }

    /// Whole days since the newest recorded crash; nil when there is none, or
    /// when the stamp is past now (the clock was ahead when it was written).
    public var daysSinceLastCrash: Int? {
        guard let stamp = storage.object(forKey: Self.lastCrashKey) as? Double,
              stamp <= now().timeIntervalSince1970 else { return nil }
        return calendar.dateComponents([.day], from: Date(timeIntervalSince1970: stamp), to: now()).day
    }

    /// Whole days elapsed since the first recorded use; 0 when there is no
    /// stamp; negative when the stamp is in the future (broken state).
    /// `dateComponents([.day])` counts complete days, so "day 1" is at least a
    /// day after the stamp: an install at 23:59 is still day 0 at 00:01. A DST
    /// or time-zone change can shift the boundary by about an hour — harmless.
    public var daysSinceFirstUse: Int {
        guard let stamp = storage.object(forKey: Self.firstUseKey) as? Double else { return 0 }
        let firstUse = Date(timeIntervalSince1970: stamp)
        return calendar.dateComponents([.day], from: firstUse, to: now()).day ?? 0
    }

    /// True when the policy says a prompt is due NOW. Marks this version as
    /// asked as a side effect, so the one call site can pass the result
    /// straight to `requestReview` — the system may still decline to show
    /// the dialog, and that quota-limited chance is spent either way.
    public func consumePromptIfDue() -> Bool {
        guard !suppressed() else { return false }
        let due = ReviewPromptPolicy.shouldPrompt(
            delightCount: delightCount,
            completedTurns: completedTurns,
            daysSinceFirstUse: daysSinceFirstUse,
            lastPromptedVersion: storage.object(forKey: Self.promptedVersionKey) as? String,
            currentVersion: currentVersion,
            daysSinceLastCrash: daysSinceLastCrash
        )
        if due { storage.set(currentVersion, forKey: Self.promptedVersionKey) }
        return due
    }

    /// The bundle's marketing version, "0" when the bundle carries none —
    /// the shells' four inline reads of this key predate the ledger; this is
    /// the one they can share.
    public nonisolated static func marketingVersion(from bundle: Bundle = .main) -> String {
        bundle.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "0"
    }
}
