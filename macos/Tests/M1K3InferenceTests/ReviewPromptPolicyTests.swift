//
//  ReviewPromptPolicyTests.swift
//  M1K3InferenceTests
//
//  The App Store rating ask. A listing with no ratings is invisible for
//  every generic search term however good the metadata is, so the ask
//  matters — and it must land at an EARNED moment, never at a hollow one:
//    · earned: one liked answer (the user volunteering "this was good"), or
//      ten completed turns (phone sessions are short)
//    · settled: turns alone wait one whole day; a like may be asked about at once
//    · one ask per marketing version, ever — the system's own three-per-year
//      throttle is a backstop, not the policy
//    · broken state (a first-use date in the future) stays quiet
//
//  Signed: Kev + claude-fable-5.1, 2026-09-15, Confidence 0.9. Prior: none
//  (new file; the shape is Cartogram's ReviewPromptPolicy, ported).
//  Review: Kev + claude-opus-5.5, 2026-10-22 — the bars move to 1 like / 10 turns /
//  1 day (were 2 / 20 / 3): ~150 downloads, 0 ratings in every storefront, and phone
//  sessions rarely reach 20 turns or day 3. Pinned as literals so a drift is a red
//  test, not a silent constant. Challenger-reviewed. Confidence 0.7.
//  Review: Kev + claude-opus-5.5, 2026-10-29 — no ask within three days of a crash (#750, crashes only,
//  Kev's call): ask happy users, not hurt ones. Confidence 0.8.
//  Review: Kev + claude-opus-5-6, 2026-12-28 — a liked answer no longer waits a day. Confidence 0.75.

import Foundation
@testable import M1K3Inference
import Testing

struct ReviewPromptPolicyTests {
    private func shouldPrompt(
        delightCount: Int = 1,
        completedTurns: Int = 0,
        daysSinceFirstUse: Int = 5,
        lastPromptedVersion: String? = nil,
        currentVersion: String = "1.0.1",
        daysSinceLastCrash: Int? = nil
    ) -> Bool {
        ReviewPromptPolicy.shouldPrompt(
            delightCount: delightCount,
            completedTurns: completedTurns,
            daysSinceFirstUse: daysSinceFirstUse,
            lastPromptedVersion: lastPromptedVersion,
            currentVersion: currentVersion,
            daysSinceLastCrash: daysSinceLastCrash
        )
    }

    @Test("engaged, settled, and not yet asked → prompt")
    func promptsWhenEarned() {
        #expect(shouldPrompt())
    }

    @Test("no liked answer and nine turns is not yet an opinion")
    func tooLittleEngagementStaysQuiet() {
        #expect(!shouldPrompt(delightCount: 0, completedTurns: 9))
        #expect(!shouldPrompt(delightCount: 0, completedTurns: 0))
    }

    @Test("one liked answer earns it; so do ten completed turns on their own")
    func eitherSignalEarnsIt() {
        #expect(shouldPrompt(delightCount: 1, completedTurns: 0))
        #expect(shouldPrompt(delightCount: 0, completedTurns: 10))
        #expect(ReviewPromptPolicy.minDelightCount == 1)
        #expect(ReviewPromptPolicy.minCompletedTurns == 10)
    }

    @Test("turns alone wait a day; a liked answer may be asked about the same day")
    func onlyALikeSkipsTheFirstDay() {
        #expect(!shouldPrompt(delightCount: 0, completedTurns: 10, daysSinceFirstUse: 0))
        #expect(!shouldPrompt(delightCount: 0, completedTurns: 500, daysSinceFirstUse: 0))
        #expect(shouldPrompt(delightCount: 0, completedTurns: 10, daysSinceFirstUse: 1))
        #expect(shouldPrompt(delightCount: 1, completedTurns: 0, daysSinceFirstUse: 0))
        #expect(ReviewPromptPolicy.minDaysSinceFirstUse == 1)
    }

    @Test("on day zero a like still answers to the crash window and the one ask per version")
    func sameDayAskKeepsTheOtherRules() {
        #expect(!shouldPrompt(daysSinceFirstUse: 0, daysSinceLastCrash: 0))
        #expect(!shouldPrompt(daysSinceFirstUse: 0, lastPromptedVersion: "1.0.1", currentVersion: "1.0.1"))
    }

    @Test("never twice for the same marketing version")
    func onceMorePerVersionOnly() {
        #expect(!shouldPrompt(lastPromptedVersion: "1.0.1", currentVersion: "1.0.1"))
        #expect(shouldPrompt(lastPromptedVersion: "1.0.0", currentVersion: "1.0.1"))
    }

    @Test("a first-use date in the future is broken state — stay quiet")
    func clockSkewStaysQuiet() {
        #expect(!shouldPrompt(daysSinceFirstUse: -1))
    }

    @Test("a failed or stopped answer is not a win; a clean one is")
    func onlyWinsCount() {
        #expect(ReviewPromptPolicy.isWin(answerFailed: false, interrupted: false))
        #expect(!ReviewPromptPolicy.isWin(answerFailed: true, interrupted: false))
        #expect(!ReviewPromptPolicy.isWin(answerFailed: false, interrupted: true))
    }

    @Test("a crash in the last three days keeps the ask quiet; day three asks again")
    func crashQuietWindow() {
        #expect(!shouldPrompt(daysSinceLastCrash: 0))
        #expect(!shouldPrompt(daysSinceLastCrash: 2))
        #expect(shouldPrompt(daysSinceLastCrash: 3))
        #expect(shouldPrompt(daysSinceLastCrash: nil))
        #expect(ReviewPromptPolicy.crashQuietDays == 3)
    }

    @Test("a crash stamp in the future is broken state — stay quiet")
    func futureCrashStaysQuiet() {
        #expect(!shouldPrompt(daysSinceLastCrash: -1))
    }

    // MARK: - The manual door: "Rate M1K3…"

    @Test("the write-review link opens the store app on the Mac and the listing on iOS")
    func writeReviewLinks() {
        #expect(
            ReviewPromptPolicy.writeReviewURL(storefront: .macAppStore).absoluteString
                == "macappstore://apps.apple.com/app/id6780230835?action=write-review"
        )
        #expect(
            ReviewPromptPolicy.writeReviewURL(storefront: .appStore).absoluteString
                == "https://apps.apple.com/app/id6780230835?action=write-review"
        )
    }
}
