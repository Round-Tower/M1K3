//
//  SpokenWordClock.swift
//  M1K3Voice
//
//  Where playback is now, worked out from the last time the player was really read. The word highlight used to
//  ask the player 30 times a second, on the main actor, for the whole of every spoken answer: `isPlaying`,
//  `lastRenderTime` and `playerTime(forNodeTime:)` each take an engine lock the render thread holds, the very
//  cross-priority wait `SpeakingState` was written to remove (concurrency audit 2026-07-16, finding 27).
//
//  The player's clock runs on in real time once it starts, through dry gaps too (probe-verified, see
//  `UtteranceTimelineAccumulator`). So one reading and the time it was taken are enough: now = that sample plus
//  the time since, at the sample rate. The session anchors at zero when playback starts and again at each chunk
//  join, where `schedule` already reads the player once. The 30 Hz tick then touches no engine at all.
//
//  Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.7 (the arithmetic is test-pinned; that the highlight
//  still lands on the word by ear is a device listen, not yet done). Prior: none (new file).
//

import Foundation

struct SpokenWordClock {
    private let sampleRate: Double
    private var anchor: (sample: Int64, at: ContinuousClock.Instant)?

    init(sampleRate: Double) {
        self.sampleRate = sampleRate
    }

    /// Playback began: sample zero is `now`. A later call is ignored (`play()` on a playing node is a no-op), so
    /// this can follow every scheduled chunk.
    mutating func playbackStarted(at now: ContinuousClock.Instant) {
        guard anchor == nil else { return }
        anchor = (0, now)
    }

    /// A real reading of the player, taken at `now`: it replaces the extrapolation, so drift cannot build past
    /// one chunk. A reading before playback started is a stale clock from the last utterance and is ignored.
    mutating func reanchor(sample: Int64, at now: ContinuousClock.Instant) {
        guard anchor != nil else { return }
        anchor = (max(sample, 0), now)
    }

    /// The player's sample position at `now`, or `nil` before playback has started.
    func sample(at now: ContinuousClock.Instant) -> Int64? {
        guard let anchor else { return nil }
        let elapsed = anchor.at.duration(to: now)
        let seconds = Double(elapsed.components.seconds) + Double(elapsed.components.attoseconds) / 1e18
        return anchor.sample + Int64((max(seconds, 0) * sampleRate).rounded(.down))
    }
}
