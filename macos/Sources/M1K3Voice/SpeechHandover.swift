//
//  SpeechHandover.swift
//  M1K3Voice
//
//  AVSpeechSynthesizer says it isn't speaking for a moment after it is handed a line (about 20 ms, measured on a Mac,
//  2026-12-27). Whoever asked right after `speak` was told the reading was over, so an answer's Stop button turned
//  back into a speaker while the voice talked on. A line handed over counts as speaking until the voice takes it up.
//
//  Signed: claude-opus-5-6, 2026-12-27, Confidence 0.85 (pure, pinned; `patience` is a safety net, not measured).
//  Prior: none (new file).
//

import Foundation

public struct SpeechHandover: Equatable, Sendable {
    /// How long a line may wait before it is taken for one the voice will never say.
    public static let patience: TimeInterval = 5

    private var since: Date?

    public init() {}

    public mutating func handedOver(at now: Date) {
        since = now
    }

    /// The voice took the line up, or it was stopped first.
    public mutating func settled() {
        since = nil
    }

    public func isWaiting(at now: Date) -> Bool {
        since.map { now.timeIntervalSince($0) < Self.patience } ?? false
    }
}
