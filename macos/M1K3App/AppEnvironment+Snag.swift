//
//  AppEnvironment+Snag.swift
//  M1K3
//
//  #750, the Mac half: the last session didn't close cleanly. M1K3App's delegate owns the
//  `SessionGuard` (marked on the UI launch path, cleared on a clean quit) and hands a standing
//  mark here once the environment exists. A snag always holds the rating ask for three days
//  (`ReviewPromptLedger.recordCrash`), whatever the age band; the one-time offer to send Round
//  Tower a short report (`snag`, ContentView's SnagBanner) is shown only to the bands #708's
//  offer is shown to. The note lives for this session only: the guard has already consumed the
//  mark, so "Not now", or ignoring it, means it never comes back.
//
//  App glue, committed with TDD_SKIP for the view half: the rule is SessionGuard's and
//  SnagReport's, unit-pinned in M1K3Diagnostics; SnagNoteScanTests pins this wiring.
//
//  Signed: Kev + claude-opus-5.5, 2026-10-29, Confidence 0.75 (verify-by-launch owed: a kill -9
//  then a relaunch shows the banner; a ⌘Q, or a log out or restart, then a relaunch does not).
//  Prior: none (new file).
//  Review: claude-opus-5-6, 2026-12-26 — `sessionMoment` feeds the note beside the mark. Confidence 0.8.
//  Known gap (after the freeze): if AppEnvironment() throws at the launch that found the mark, the
//  snag is consumed and never offered; the ledger and the banner both live on the environment.
//

import Foundation
import M1K3Diagnostics
import M1K3Inference
import M1K3LanguageModel
import M1K3LogCore
import M1K3Screengrab

extension AppEnvironment {
    /// The guard reads and writes nothing under the screengrab harness (a plate never shows the
    /// note) or in a Debug build, which shares the live defaults: Xcode's Stop is not a snag, and
    /// a Debug run must not consume a Release session's mark. `-armSessionGuard YES` arms a Debug
    /// build for a local verify.
    nonisolated static var sessionGuardInert: Bool {
        if ScreengrabHarness.current.isActive { return true }
        #if DEBUG
            return !UserDefaults.standard.bool(forKey: "armSessionGuard")
        #else
            return false
        #endif
    }

    /// What this Mac is doing now, for the note beside the session's mark. The brain's name is read when the rest
    /// changes: Mini stands in for a downloading Lil, and Private Cloud may be the pick.
    var sessionMoment: SessionMoment {
        let downloading = if case .downloading = modelLoad { true } else { false }
        // The background upgrade never touches `modelLoad`.
        let upgrading = if case .fetching = brainUpgrade { true } else { false }
        return SessionMoment(
            activity: .init(
                answering: chat.isResponding, longTask: deepDelegationTaskLabel != nil,
                downloading: downloading || upgrading, loading: modelLoad.isActive
            ),
            inVoiceMode: isVoiceModeActive,
            brain: SessionMoment.brainLabel(
                Self.answeringBrainName(persisted: selectedBrain.displayName),
                privateCloudPicked: UserDefaults.standard.bool(forKey: PrivateCloudArming.selectedDefaultsKey)
            )
        )
    }

    /// The previous session began at `openedAt` and never closed: hold the rating ask, and raise
    /// the offer for the chat surface (ContentView decides whether this band may see it).
    func noteUncleanExit(openedAt: Date, last: SessionNote?, now: Date = Date()) {
        reviewLedger.recordCrash(at: now)
        snag = SnagNote(openedAt: openedAt, noticedAt: now, last: last)
        M1K3Log.logger(.launch)
            .notice("session: the last one didn't close cleanly (began \(openedAt, privacy: .public))")
    }
}
