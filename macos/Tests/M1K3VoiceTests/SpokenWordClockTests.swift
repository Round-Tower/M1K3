//
//  SpokenWordClockTests.swift
//  M1K3VoiceTests
//
//  The word highlight's clock no longer asks the audio engine where it is 30 times a second (concurrency audit
//  2026-07-16, finding 27). These pin the arithmetic that replaced the asking.
//
//  The session tests drive `StreamingPlaybackSession` with an unattached player node: a tick that still asked the
//  engine would find it not playing and fire no word at all.
//
//  Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.85 (pure, and the session headless; whether the
//  highlight lands on the word by ear is a device listen). Prior: none (new file).
//

import AVFoundation
@testable import M1K3Voice
import Testing

struct SpokenWordClockTests {
    private let start = ContinuousClock.now

    @Test("before playback starts there is no position")
    func silentBeforeStart() {
        let clock = SpokenWordClock(sampleRate: 24000)
        #expect(clock.sample(at: start + .seconds(1)) == nil)
    }

    @Test("after the start, position is elapsed time at the sample rate")
    func extrapolatesFromStart() {
        var clock = SpokenWordClock(sampleRate: 24000)
        clock.playbackStarted(at: start)
        #expect(clock.sample(at: start) == 0)
        #expect(clock.sample(at: start + .milliseconds(500)) == 12000)
        #expect(clock.sample(at: start + .seconds(90)) == 2_160_000)
    }

    @Test("a second start is ignored: play() on a playing node changes nothing")
    func startIsOnce() {
        var clock = SpokenWordClock(sampleRate: 24000)
        clock.playbackStarted(at: start)
        clock.playbackStarted(at: start + .seconds(2))
        #expect(clock.sample(at: start + .seconds(3)) == 72000)
    }

    @Test("a real reading replaces the extrapolation from then on")
    func reanchors() {
        var clock = SpokenWordClock(sampleRate: 24000)
        clock.playbackStarted(at: start)
        // One second in, the player says it is 480 samples behind where the wall clock put it.
        clock.reanchor(sample: 23520, at: start + .seconds(1))
        #expect(clock.sample(at: start + .seconds(1)) == 23520)
        #expect(clock.sample(at: start + .seconds(2)) == 47520)
    }

    @Test("a reading from before the start is a stale clock and is ignored")
    func staleReadingIgnored() {
        var clock = SpokenWordClock(sampleRate: 24000)
        clock.reanchor(sample: 999_999, at: start)
        #expect(clock.sample(at: start + .seconds(1)) == nil)
        clock.playbackStarted(at: start + .seconds(1))
        #expect(clock.sample(at: start + .seconds(2)) == 24000)
    }

    @Test("a negative reading clamps to zero, and time never runs backwards")
    func clamps() {
        var clock = SpokenWordClock(sampleRate: 24000)
        clock.playbackStarted(at: start + .seconds(1))
        clock.reanchor(sample: -64, at: start + .seconds(1))
        #expect(clock.sample(at: start + .seconds(1)) == 0)
        #expect(clock.sample(at: start) == 0) // asked about a moment before the anchor
    }
}

@MainActor
struct StreamingWordClockTests {
    private let start = ContinuousClock.now

    /// Three words, one second each, at 24 kHz.
    private let chunk = SpokenWordTimeline(
        text: "one two three",
        words: [
            SpokenWord(textRange: 0 ..< 3, start: 0, duration: 1),
            SpokenWord(textRange: 4 ..< 7, start: 1, duration: 1),
            SpokenWord(textRange: 8 ..< 13, start: 2, duration: 1),
        ],
        totalDuration: 3
    )

    /// What the session said was spoken. Main-actor only, like the session that writes it.
    private final class Heard {
        var ranges: [Range<Int>] = []
    }

    private func makeSession(spoken: Heard, readPlayerSample: (() -> Int64?)? = nil) -> StreamingPlaybackSession {
        // The node is attached to no engine: `isPlaying` is false and there is no render time to read.
        StreamingPlaybackSession(
            player: AVAudioPlayerNode(), sampleRate: 24000, onTimeline: { _ in },
            onWord: { spoken.ranges.append($0) }, readPlayerSample: readPlayerSample
        )
    }

    /// Counts how often the session asks the player where it is.
    private final class PlayerReads {
        var count = 0
        var answer: Int64?
    }

    @Test("words fire from elapsed time alone, with a player that is not playing")
    func wordsFireWithoutTheEngine() {
        let spoken = Heard()
        let session = makeSession(spoken: spoken)
        session.anchor(chunk, sampleCount: 72000, playerSample: nil, now: start)

        session.tick(now: start + .milliseconds(500)) // scheduled, not started: nothing yet
        #expect(spoken.ranges.isEmpty)

        session.playbackStarted(at: start + .seconds(1))
        session.tick(now: start + .milliseconds(1500))
        session.tick(now: start + .milliseconds(1800)) // the same word: fired once
        session.tick(now: start + .milliseconds(2500))
        session.tick(now: start + .milliseconds(3500))
        #expect(spoken.ranges == [0 ..< 3, 4 ..< 7, 8 ..< 13])

        session.tick(now: start + .seconds(9)) // past the end of the audio
        #expect(spoken.ranges.count == 3)
    }

    @Test("a second chunk's player reading re-anchors the clock; the first chunk's is ignored as stale")
    func chunkJoinReanchors() {
        let spoken = Heard()
        let session = makeSession(spoken: spoken)
        // A stale reading on the first chunk (the last utterance's clock) must not move anything.
        session.anchor(chunk, sampleCount: 72000, playerSample: 999_999, now: start)
        session.playbackStarted(at: start)
        session.tick(now: start + .milliseconds(500))
        #expect(spoken.ranges == [0 ..< 3])

        // Wall time says 2.5 s in; the player says it has only played 1.5 s (it started late). Trust the player.
        session.anchor(chunk, sampleCount: 72000, playerSample: 36000, now: start + .milliseconds(2500))
        session.tick(now: start + .milliseconds(2500))
        #expect(spoken.ranges == [0 ..< 3, 4 ..< 7])
    }

    /// play() returns before the first sample renders, so a clock started there leads the audio. A real reading
    /// then lands BEHIND the extrapolation. Without the forward-only rule the word before would fire again.
    @Test("a reading that puts the clock back never re-fires a word")
    func wordsOnlyMoveForward() {
        let spoken = Heard()
        let session = makeSession(spoken: spoken)
        session.anchor(chunk, sampleCount: 72000, playerSample: nil, now: start)
        session.playbackStarted(at: start)
        session.tick(now: start + .milliseconds(1050)) // just into "two"
        #expect(spoken.ranges == [4 ..< 7])

        // The next chunk's reading: the player is 100 ms behind the wall clock, so it is still inside "one".
        session.anchor(chunk, sampleCount: 72000, playerSample: 22800, now: start + .milliseconds(1050))
        session.tick(now: start + .milliseconds(1060))
        #expect(spoken.ranges == [4 ..< 7], "the highlight flicked back to a word already spoken")
        session.tick(now: start + .milliseconds(2200)) // 2.1 s by the player: "three"
        #expect(spoken.ranges == [4 ..< 7, 8 ..< 13])
    }

    @Test("one calibrating read per utterance, a moment after the start, and never on the ticks after it")
    func calibratesOnce() {
        let spoken = Heard()
        let reads = PlayerReads()
        let session = makeSession(spoken: spoken) {
            reads.count += 1
            return reads.answer
        }
        session.anchor(chunk, sampleCount: 72000, playerSample: nil, now: start)
        session.playbackStarted(at: start)
        session.tick(now: start + .milliseconds(100)) // too early: the first audio may not have rendered
        #expect(reads.count == 0)

        // 300 ms by the wall clock, but the player has rendered only 180 ms of audio.
        reads.answer = 4320
        session.tick(now: start + .milliseconds(300))
        #expect(reads.count == 1)
        // The clock now follows the player: at 1.1 s of wall time it is 0.98 s in, still on "one".
        session.tick(now: start + .milliseconds(1100))
        #expect(spoken.ranges == [0 ..< 3])
        for step in 0 ..< 60 {
            session.tick(now: start + .milliseconds(1200 + step * 33))
        }
        #expect(reads.count == 1, "the tick went back to polling the player")
    }

    /// The player was not stopped after the utterance before (its deferred stop lost a race), so the reading
    /// is that utterance's position, seconds ahead. Believing it would run the highlight to the last word.
    @Test("a calibrating read far from the clock's own estimate is another clock, and is ignored")
    func staleCalibrationIsIgnored() {
        let spoken = Heard()
        let session = makeSession(spoken: spoken) { 60000 } // 2.5 s in, 300 ms after the start
        session.anchor(chunk, sampleCount: 72000, playerSample: nil, now: start)
        session.playbackStarted(at: start)
        session.tick(now: start + .milliseconds(300))
        #expect(spoken.ranges == [0 ..< 3], "the stale reading moved the highlight to the last word")
        session.tick(now: start + .milliseconds(1100))
        #expect(spoken.ranges == [0 ..< 3, 4 ..< 7])
    }

    @Test("a cancelled session fires no more words")
    func cancelledSessionIsSilent() {
        let spoken = Heard()
        let session = makeSession(spoken: spoken)
        session.anchor(chunk, sampleCount: 72000, playerSample: nil, now: start)
        session.playbackStarted(at: start)
        session.cancel()
        session.tick(now: start + .milliseconds(500))
        #expect(spoken.ranges.isEmpty)
    }
}
