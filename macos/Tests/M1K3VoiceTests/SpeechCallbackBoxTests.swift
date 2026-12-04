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

/// A lock the test closures can share. A bare `Mutex` is noncopyable, and CI's older compiler (Xcode 26)
/// refuses to capture one in a task-group closure; a Sendable class holding it is fine everywhere.
private final class Locked<Value: Sendable>: Sendable {
    private let state: Mutex<Value>
    init(_ value: Value) {
        state = Mutex(value)
    }

    var value: Value {
        state.withLock { $0 }
    }

    func update(_ change: @Sendable (inout Value) -> Void) {
        state.withLock { change(&$0) }
    }
}

struct SpeechCallbackBoxTests {
    @Test("each callback round-trips, and clearing one leaves the others")
    func roundTrip() {
        let box = SpeechCallbackBox()
        let fired = Locked<[String]>([])
        box.onSpeakingStarted = { fired.update { $0.append("started") } }
        box.onSpeakingEnded = { fired.update { $0.append("ended") } }
        box.onTimelineReady = { _ in fired.update { $0.append("timeline") } }
        box.onWordSpoken = { range in fired.update { $0.append("word \(range.lowerBound)") } }

        box.onSpeakingStarted?()
        box.onWordSpoken?(3 ..< 7)
        box.onSpeakingEnded?()
        #expect(fired.value == ["started", "word 3", "ended"])
        #expect(box.onTimelineReady != nil)

        box.onSpeakingStarted = nil
        #expect(box.onSpeakingStarted == nil)
        #expect(box.onSpeakingEnded != nil)
        #expect(box.onWordSpoken != nil)
    }

    @Test("writers swapping the callbacks while readers fire them: every read is a whole closure")
    func concurrentSwapAndFire() async {
        let box = SpeechCallbackBox()
        let fires = Locked(0)
        await withTaskGroup(of: Void.self) { group in
            for writer in 0 ..< 4 {
                group.addTask {
                    for round in 0 ..< 500 {
                        // Alternate a live closure and nil, as a provider swap does.
                        let live: @Sendable () -> Void = { fires.update { $0 += 1 } }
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
        box.onSpeakingStarted = { fires.update { $0 += 1 } }
        let before = fires.value
        box.onSpeakingStarted?()
        #expect(fires.value == before + 1)
    }
}
