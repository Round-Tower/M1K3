//
//  BrainReadyNudge.swift
//  M1K3iOS
//
//  "Nudge me when it's ready": the opt-in and the one local notification behind it (#919). Someone waiting on a
//  630 to 975 MB brain download can leave the app; if they asked, one notice tells them it landed. The decisions
//  (when the button shows, when a notice may post) are `ReadyNudgePolicy`; this is the effect: the system
//  permission and the notification itself.
//
//  The opt-in is for THIS download only (AppCore resets it when a download starts) and lives in memory: a
//  download iOS carries in the background finishes inside the same process. Generic words (the brain's name and
//  "Say hello."), nothing about what was typed. Never posts under the screengrab harness. Where there is no
//  UserNotifications (visionOS) the nudge is inert and the button never shows.
//
//  Signed: Kev + claude-opus-5.5, 2026-11-30, Confidence 0.7 (verify-on-device: the prompt, the banner with the
//  app backgrounded and with the screen locked). Prior: Unknown (new file).
//  Review: claude-opus-5-6, 2026-12-26 — the late take-back goes through `NoticeClearing`, off the main thread.
//  Confidence 0.8.
//

import Foundation
import M1K3Inference
import M1K3Screengrab
import Observation
#if os(iOS)
    import UIKit
    import UserNotifications
#endif

@MainActor
@Observable
final class BrainReadyNudge {
    /// One identifier: a second notice replaces the first rather than stacking.
    nonisolated static let identifier = "brain.ready"

    private(set) var authorization: ReadyNudgePolicy.Authorization = .notDetermined
    private var optIn = ReadyNudgePolicy.OptIn()
    var optedIn: Bool {
        optIn.isSet
    }

    /// A new download starts: the last one's opt-in does not carry over.
    func resetOptIn() {
        optIn.reset()
    }

    /// Read the live permission (the person may change it in Settings between looks).
    func refreshAuthorization() async {
        #if os(iOS)
            authorization = Self.map(await UNUserNotificationCenter.current().notificationSettings().authorizationStatus)
        #else
            authorization = .denied
        #endif
    }

    /// The tap. Undecided: ask once. Already allowed: just opt in. Denied: nothing (the button is hidden then).
    func optInTapped() async {
        #if os(iOS)
            let center = UNUserNotificationCenter.current()
            await refreshAuthorization()
            if authorization == .notDetermined, !ScreengrabHarness.current.isActive {
                _ = try? await center.requestAuthorization(options: [.alert, .sound])
                await refreshAuthorization()
            }
            if authorization == .allowed { optIn.optIn() }
        #endif
    }

    /// Consume the opt-in: true when this call is the one that may post. Called wherever a download ends.
    func takeOptIn() -> Bool {
        optIn.take()
    }

    func postReady(brainName: String) async {
        #if os(iOS)
            guard !ScreengrabHarness.current.isActive else { return }
            let center = UNUserNotificationCenter.current()
            await refreshAuthorization()
            guard authorization == .allowed else { return }
            let content = UNMutableNotificationContent()
            content.title = String(localized: "\(brainName)'s ready", comment: "Notification title. %@ is a brain's name (Mini, Lil): keep it untranslated. Followed by “Say hello.”")
            content.body = String(localized: "Say hello.", comment: "Notification body, after “Mini's ready”: the brain finished downloading.")
            content.sound = .default
            content.interruptionLevel = .active
            // The awaits above can span a suspension: if the app came back to the front meanwhile, say nothing.
            guard UIApplication.shared.applicationState != .active else { return }
            let request = UNNotificationRequest(identifier: Self.identifier, content: content, trigger: nil)
            try? await center.add(request)
            if UIApplication.shared.applicationState == .active {
                await NoticeClearing.clear(Self.identifier)
            }
        #endif
    }

    #if os(iOS)
        private static func map(_ status: UNAuthorizationStatus) -> ReadyNudgePolicy.Authorization {
            switch status {
            case .notDetermined: .notDetermined
            case .denied: .denied
            case .authorized, .provisional, .ephemeral: .allowed
            @unknown default: .denied
            }
        }
    #endif
}
