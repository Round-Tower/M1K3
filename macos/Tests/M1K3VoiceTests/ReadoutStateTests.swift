//
//  ReadoutStateTests.swift
//  M1K3VoiceTests
//
//  The speaker button under an answer is a stop button while that answer is read (Kev, 2026-12-26).
//
//  Signed: claude-opus-5-6, 2026-12-26, Confidence 0.9. Prior: none (new file).
//

import Foundation
@testable import M1K3Voice
import Testing

struct ReadoutStateTests {
    private let first = UUID()
    private let second = UUID()

    @Test("the button is Stop from the tap, before the voice has warmed up, until the speech ends")
    func oneReading() {
        var state = ReadoutState()
        #expect(state.message == nil)
        _ = state.begin(first)
        #expect(state.message == first)
        state.speechStarted()
        #expect(state.message == first)
        state.speechEnded()
        #expect(state.message == nil)
    }

    @Test("moving to another answer: the first one's late end does not put the second's button back")
    func switching() {
        var state = ReadoutState()
        let old = state.begin(first)
        state.speechStarted()
        let new = state.begin(second)
        state.speechEnded() // the first, stopped to make way
        #expect(state.message == second)
        #expect(!state.isCurrent(old) && state.isCurrent(new))
        state.finish(old)
        #expect(state.message == second)
        state.speechStarted()
        state.speechEnded()
        #expect(state.message == nil)
    }

    @Test("stopped before the voice began: the reading is no longer current, so it never speaks")
    func stoppedWhileWarming() {
        var state = ReadoutState()
        let token = state.begin(first)
        state.clear()
        #expect(state.message == nil && !state.isCurrent(token))
    }

    @Test("a reading that never spoke still gives the button back")
    func neverSpoke() {
        var state = ReadoutState()
        let token = state.begin(first)
        state.finish(token)
        #expect(state.message == nil)
    }

    @Test("other speech (the voice sample, voice mode) belongs to no answer")
    func otherSpeech() {
        var state = ReadoutState()
        state.speechStarted()
        #expect(state.message == nil)
        _ = state.begin(first)
        state.speechEnded()
        #expect(state.message == first)
    }
}
