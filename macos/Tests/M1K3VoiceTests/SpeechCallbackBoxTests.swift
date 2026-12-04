//
//  SpeechCallbackBoxTests.swift
//  M1K3VoiceTests
//
//  The lock behind EffectfulSpeechProvider's four callbacks. A provider swap writes them from
//  whatever context called the façade while the main actor and the streaming session read them;
//  the box makes that a locked read instead of a bare `var` on an `@unchecked Sendable` class.
//
//  Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.8, Prior: none (new file).
//  The stress test proves the box survives concurrent writers and readers; it cannot prove the
//  absence of a race (that is the Mutex's job, and the compiler's: the box is checked Sendable).

import Foundation
@testable import M1K3Voice
import Synchronization
import Testing

struct SpeechCallbackBoxTests {
    @Test("each callback round-trips, and clearing one leaves the others")
    func roundTrip() {
        let box = SpeechCallbackBox()
        let fired = Mutex<[String]>([])
        box.onSpeakingStarted = { fired.withLock { $0.append("started") } }
        box.onSpeakingEnded = { fired.withLock { $0.append("ended") } }
        box.onTimelineReady = { _ in fired.withLock { $0.append("timeline") } }
        box.onWordSpoken = { range in fired.withLock { $0.append("word \(range.lowerBound)") } }

        box.onSpeakingStarted?()
        box.onWordSpoken?(3 ..< 7)
        box.onSpeakingEnded?()
        #expect(fired.withLock { $0 } == ["started", "word 3", "ended"])
        #expect(box.onTimelineReady != nil)

        box.onSpeakingStarted = nil
        #expect(box.onSpeakingStarted == nil)
        #expect(box.onSpeakingEnded != nil)
        #expect(box.onWordSpoken != nil)
    }

    @Test("writers swapping the callbacks while readers fire them: every read is a whole closure")
    func concurrentSwapAndFire() async {
        let box = SpeechCallbackBox()
        let fires = Mutex(0)
        await withTaskGroup(of: Void.self) { group in
            for writer in 0 ..< 4 {
                group.addTask {
                    for round in 0 ..< 500 {
                        // Alternate a live closure and nil, as a provider swap does.
                        let live: @Sendable () -> Void = { fires.withLock { $0 += 1 } }
                        if (round + writer).isMultiple(of: 2) {
                            box.onSpeakingStarted = live
                        } else {
                            box.onSpeakingStarted = nil
                        }
                        box.onWordSpoken = { _ in live() }
                    }
                }
            }
            for _ in 0 ..< 4 {
                group.addTask {
                    for index in 0 ..< 500 {
                        box.onSpeakingStarted?()
                        box.onWordSpoken?(index ..< index + 1)
                    }
                }
            }
        }
        box.onSpeakingStarted = { fires.withLock { $0 += 1 } }
        let before = fires.withLock { $0 }
        box.onSpeakingStarted?()
        #expect(fires.withLock { $0 } == before + 1)
    }
}
