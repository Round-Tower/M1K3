//
//  ReadoutState.swift
//  M1K3Voice
//
//  Which answer the person asked to hear, so its speaker button can be a stop button until the voice is done. The
//  phone's button always drew the speaker, though a second tap did stop the voice (Kev, 2026-12-26, on an iPhone).
//
//  Moving from one answer to another is why this is more than an id: stopping the first fires its "ended" after the
//  second has been asked for, and that must not put the second's button back. So an end counts only once the
//  current reading has started.
//
//  Signed: claude-opus-5-6, 2026-12-26, Confidence 0.85 (pure, pinned in ReadoutStateTests; the sound is
//  verify-by-ear on the phone). Prior: none (new file).
//

import Foundation

public struct ReadoutState: Equatable, Sendable {
    /// The answer being read aloud, from the tap (before the voice has warmed up) to the end of the speech.
    public private(set) var message: UUID?
    private var started = false
    private var generation = 0

    public init() {}

    /// A speaker button was tapped. The returned token names this reading in `isCurrent` and `finish`.
    public mutating func begin(_ message: UUID) -> Int {
        generation += 1
        self.message = message
        started = false
        return generation
    }

    /// The voice began.
    public mutating func speechStarted() {
        started = message != nil
    }

    /// The voice ended. Ignored before the current reading has started: that end belongs to the one it replaced.
    public mutating func speechEnded() {
        if started { clear() }
    }

    /// Stopped, whether or not the voice had begun.
    public mutating func clear() {
        message = nil
        started = false
    }

    /// Still the reading that was asked for last, and not stopped since.
    public func isCurrent(_ token: Int) -> Bool {
        message != nil && token == generation
    }

    /// This reading is over, or never spoke. A later reading is left alone.
    public mutating func finish(_ token: Int) {
        if isCurrent(token) { clear() }
    }
}
