//
//  FeedbackNote.swift
//  M1K3Diagnostics
//
//  "Tell us what's wrong" in Settings: an empty email the person fills in, sent from their own mail app
//  through the same sheet and link as the other reports. The stored properties are the whole of what
//  M1K3 adds: which brain, version and device. Never a chat, a log or a crash line, so there is nothing
//  to redact.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-28, Confidence 0.85 (pure; the mail hand-off is
//  verify-by-launch). Prior: none (new file).

import Foundation

public struct FeedbackNote: Sendable, Equatable {
    /// The brain's display name ("Lil", "Mini").
    public var brain: String
    public var appVersion: String
    public var build: String
    /// "iOS 27.2".
    public var system: String
    /// "iPhone18,1" (`DeviceModel`).
    public var device: String

    public init(brain: String, appVersion: String, build: String, system: String, device: String) {
        self.brain = brain
        self.appVersion = appVersion
        self.build = build
        self.system = system
        self.device = device
    }
}

public enum FeedbackNoteFormatter {
    /// First, with room under it, as in the snag report: people answer a question they meet at the top.
    public static let question = "What went wrong, or what would make M1K3 better for you?"

    /// The email body. Plain text: mail clients render mailto bodies verbatim.
    public static func body(_ note: FeedbackNote) -> String {
        [
            question, "", "", "",
            "Brain: \(note.brain) · App: \(note.appVersion) (\(note.build)) · \(note.system) · \(note.device)",
        ].joined(separator: "\n")
    }

    public static func subject(_ note: FeedbackNote) -> String {
        RoundTowerReports.subject(system: note.system, version: note.appVersion)
    }
}
