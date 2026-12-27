//
//  SpeechHandoverTests.swift
//  M1K3VoiceTests
//
//  Signed: claude-opus-5-6, 2026-12-27, Confidence 0.9. Prior: none (new file).
//

import Foundation
import M1K3Voice
import Testing

struct SpeechHandoverTests {
    private let now = Date(timeIntervalSinceReferenceDate: 1000)

    @Test("a line handed over counts as speaking until the voice takes it up")
    func waiting() {
        var handover = SpeechHandover()
        #expect(!handover.isWaiting(at: now))
        handover.handedOver(at: now)
        #expect(handover.isWaiting(at: now.addingTimeInterval(0.02)))
        handover.settled()
        #expect(!handover.isWaiting(at: now.addingTimeInterval(0.03)))
    }

    @Test("a line the voice never takes up stops counting, so nothing waits on it for ever")
    func lapses() {
        var handover = SpeechHandover()
        handover.handedOver(at: now)
        #expect(!handover.isWaiting(at: now.addingTimeInterval(SpeechHandover.patience + 0.1)))
    }

    @Test("the built-in voice counts a line it was handed: Stop is asked for right after speak")
    func providerAsks() throws {
        let root = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
        let code = try String(
            contentsOf: root.appendingPathComponent("Sources/M1K3Voice/AVSpeechProvider.swift"), encoding: .utf8
        )
        #expect(code.contains("synthesizer.isSpeaking || callbackLock.withLock { handover.isWaiting(at: Date()) }"))
        // Started, finished, cancelled, and stopped before it began (which sends no callback at all).
        #expect(code.components(separatedBy: "handover.settled()").count - 1 == 4)
    }
}
