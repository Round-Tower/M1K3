//
//  LocalBrainCrashBreakerTests.swift
//  M1K3DiagnosticsTests
//
//  If the app died while Lil was loading or answering, the next launch starts on Mini. Everything that is not
//  such a death (a clean close, an idle one, an update) leaves Lil alone.
//
//  Signed: Kev + claude-sonnet-5-6, 2026-12-30, Confidence 0.8. Prior: none (new file).
//

import Foundation
@testable import M1K3Diagnostics
import Testing

@MainActor
struct LocalBrainCrashBreakerTests {
    private final class MemoryStorage: SessionMarkStorage {
        var values: [String: Any] = [:]
        func object(forKey key: String) -> Any? {
            values[key]
        }

        func set(_ value: Any?, forKey key: String) {
            if let value { values[key] = value } else { values.removeValue(forKey: key) }
        }
    }

    private let stamp = "900|27.2"

    private func session(
        _ storage: MemoryStorage, stamp: String? = nil, inert: Bool = false
    ) -> SessionGuard {
        SessionGuard(storage: storage, inert: inert, stamp: stamp ?? self.stamp)
    }

    private func moment(
        tier: String = "lil", loading: Bool = false, answering: Bool = false, voiceLoading: Bool? = nil
    ) -> SessionMoment {
        SessionMoment(
            activity: .idle, inVoiceMode: false, brain: "Lil",
            localBrain: .init(tier: tier, loading: loading, answering: answering, voiceLoading: voiceLoading)
        )
    }

    /// A session that did `moment` and then stopped without closing; what the next launch sees.
    private func died(
        _ moment: SessionMoment, modelRunning: Bool = false, then nextStamp: String? = nil
    ) -> Bool {
        let storage = MemoryStorage()
        let first = session(storage)
        _ = first.begin()
        first.note(moment)
        first.noteModelRunning(modelRunning)
        let next = session(storage, stamp: nextStamp)
        return LocalBrainCrashBreaker.trips(next.unclosedSession(), tier: "lil", stamp: nextStamp ?? stamp)
    }

    @Test("dying while Lil loads, answers or evaluates trips it")
    func trips() {
        #expect(died(moment(loading: true)))
        #expect(died(moment(answering: true)))
        #expect(died(moment(), modelRunning: true))
    }

    @Test("dying while M1K3's voice loads beside an idle Lil trips it, or every launch would do it again")
    func voiceBesideLil() {
        #expect(died(moment(voiceLoading: true)))
        #expect(!died(moment(voiceLoading: false)))
        #expect(!died(moment(tier: "pocket", voiceLoading: true)))
    }

    @Test("dying idle with Lil loaded, or on another brain, does not")
    func idleOrOtherBrain() {
        #expect(!died(moment()))
        #expect(!died(moment(tier: "pocket", loading: true)))
        #expect(!died(SessionMoment(activity: .answering, inVoiceMode: false, brain: "Mini")))
    }

    @Test("an app or OS update between the two launches does not trip it")
    func updates() {
        #expect(!died(moment(loading: true), then: "901|27.2"))
        #expect(!died(moment(loading: true), then: "900|27.3"))
    }

    @Test("a close that was clean (the background, a swipe that reached it, a normal exit) does not trip it")
    func cleanClose() {
        let storage = MemoryStorage()
        let first = session(storage)
        _ = first.begin()
        first.note(moment(loading: true))
        first.end()
        #expect(session(storage).unclosedSession() == nil)
    }

    @Test("the look is read-only, and still answers after this launch has begun its own session")
    func readBeforeAndAfterBegin() {
        let storage = MemoryStorage()
        let first = session(storage)
        _ = first.begin()
        first.note(moment(loading: true))
        let next = session(storage)
        let before = next.unclosedSession()
        #expect(before != nil)
        #expect(next.unclosedSession() == before)
        _ = next.begin()
        #expect(next.unclosedSession() == before)
    }

    @Test("a Debug run (inert, as under Xcode's Stop) sees nothing")
    func inert() {
        let storage = MemoryStorage()
        let first = session(storage)
        _ = first.begin()
        first.note(moment(loading: true))
        #expect(session(storage, inert: true).unclosedSession() == nil)
    }

    @Test("Lil chosen again and dying again trips again: it never loops")
    func again() {
        let storage = MemoryStorage()
        for _ in 0 ..< 3 {
            let run = session(storage)
            _ = run.begin()
            run.note(moment(loading: true))
            #expect(LocalBrainCrashBreaker.trips(session(storage).unclosedSession(), tier: "lil", stamp: stamp))
        }
    }

    @Test("a note written by an earlier version has no brain of its own, and never trips")
    func olderNote() throws {
        let json = #"{"moment":{"activity":"loadingBrain","inVoiceMode":false,"brain":"Lil"},"since":0,"memoryWarnings":0,"modelRunning":true}"#
        let note = try JSONDecoder().decode(SessionNote.self, from: Data(json.utf8))
        #expect(!LocalBrainCrashBreaker.trips(note, tier: "lil", stamp: stamp))
    }
}
