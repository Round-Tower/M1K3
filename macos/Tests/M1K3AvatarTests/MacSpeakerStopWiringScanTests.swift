//
//  MacSpeakerStopWiringScanTests.swift
//  M1K3AvatarTests
//
//  The Mac's half of IOSAutoSpeakWiringScanTests.speakerButtonIsStop: the speaker under an answer is Stop while that
//  answer is spoken. The rule itself is ReadoutStateTests; the sound is verify-by-launch.
//
//  Signed: claude-opus-5-6, 2026-12-27, Confidence 0.6 (text tripwires). Prior: none (new file).
//  Review: Kev + claude-opus-5-6, 2026-12-27 — the avatar's hold across sentences, both apps. Confidence 0.85.
//

import Foundation
import Testing

struct MacSpeakerStopWiringScanTests {
    private static func code(_ relative: String) throws -> String {
        let root = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
        return try String(contentsOf: root.appendingPathComponent(relative), encoding: .utf8)
    }

    @Test("the button draws Stop for the answer being spoken, and says so")
    func button() throws {
        let bubble = try Self.code("M1K3App/MessageView.swift")
        #expect(bubble.contains(#"isSpoken ? "stop.fill" : "speaker.wave.2""#))
        #expect(bubble.contains(#"isSpoken ? "Stop speaking" : "Speak this answer""#))
        let screen = try Self.code("M1K3App/ContentView.swift")
        #expect(screen.contains("isSpoken: env.spokenMessage == message.id"))
        #expect(screen.contains("env.readAloud(text, from: message.id)"))
    }

    @Test("Stop ends the whole answer, auto-spoken too, and the next reading waits for that stop to land")
    func stop() throws {
        let output = try Self.code("M1K3App/AppEnvironment+Readout.swift")
        #expect(output.contains("readout.message ?? autoSpokenMessage"))
        let read = try #require(output.components(separatedBy: "func readAloud(").dropFirst().first)
        let stopAt = try #require(read.range(of: "if spokenMessage == message {"))
        let beginAt = try #require(read.range(of: "readout.begin(message)"))
        #expect(stopAt.lowerBound < beginAt.lowerBound)
        let branch = read[stopAt.lowerBound ..< beginAt.lowerBound]
        for step in ["cancelAutoSpeak()", "readout.clear()", "readoutHalt = Task", "return"] {
            #expect(branch.contains(step), "Stop is missing \(step)")
        }
        let waitAt = try #require(read.range(of: "await halting?.value"))
        let speakAt = try #require(read.range(of: "await speak(text)"))
        #expect(waitAt.lowerBound < speakAt.lowerBound)
    }

    @Test("every other way to stop the voice, and its natural end, gives the speaker back")
    func givenBack() throws {
        let voice = try Self.code("M1K3App/AppEnvironment+VoiceMode.swift")
        #expect(voice.contains("readout.speechStarted()") && voice.contains("readout.speechEnded()"))
        let stop = try #require(voice.components(separatedBy: "func stopSpeaking() async {").dropFirst().first)
        #expect(stop.prefix(120).contains("readout.clear()"))
        let auto = try Self.code("M1K3App/AppEnvironment+AutoSpeak.swift")
        let cancel = try #require(auto.components(separatedBy: "func cancelAutoSpeak()").dropFirst().first)
        #expect(cancel.contains("autoSpokenMessage = nil"))
    }

    /// Kev, 2026-12-27: the fox went red to gold and back at every full stop of an auto-spoken answer.
    @Test("the avatar stays speaking across an answer's sentences, and rests when the answer ends, on both apps")
    func avatarHoldsAcrossSentences() throws {
        for (callbacks, session) in [
            ("M1K3App/AppEnvironment+VoiceMode.swift", "M1K3App/AppEnvironment+AutoSpeak.swift"),
            ("M1K3iOSApp/AppCore+Voice.swift", "M1K3iOSApp/AppCore+AutoSpeak.swift"),
        ] {
            #expect(try Self.code(callbacks)
                .contains("AvatarSpeechRest.whenUtteranceEnds(answerStillSpoken: autoSpokenMessage != nil)"))
            let auto = try Self.code(session)
            #expect(auto.contains("AvatarSpeechRest.whenAnswerEnds("))
            let cancel = try #require(auto.components(separatedBy: "func cancelAutoSpeak()").dropFirst().first)
            #expect(cancel.prefix(260).contains("restAfterAnswer()"), "cancelled in a gap: no utterance is left to end it")
        }
        // Stopped before a sentence made a sound, nothing "ends": the halt itself puts the look down, on both.
        for halt in ["M1K3App/AppEnvironment+VoiceMode.swift", "M1K3iOSApp/AppCore+AutoSpeak.swift"] {
            let body = try #require(try Self.code(halt).components(separatedBy: "func haltSpeech() async {").dropFirst().first)
            #expect(try #require(body.components(separatedBy: "\n    }").first).contains("avatar.resetToIdle()"), "\(halt)")
        }
        // The text finishing is not the reading finishing.
        let settle = try #require(try Self.code("M1K3iOSApp/AppCore.swift")
            .components(separatedBy: "func settleTypedTurn() {").dropFirst().first)
        #expect(settle.prefix(1100).contains("if case .speaking = avatar.state.activity {} else { avatar.resetToIdle() }"))
        let hud = try Self.code("M1K3App/NotchHUDController.swift")
        #expect(hud.contains("NotchHUDDemand.isSpeaking(") && hud.contains("_ = env.autoSpokenMessage"))
        // Built off screen: until AppKit says it is visible, no fox is built for it.
        #expect(try Self.code("M1K3App/NotchHUDWindow.swift").contains(".trackWindowVisibility(initially: false)"))
    }

    @Test("a visiting agent's line waits for an answer that was asked for, even before its voice begins")
    func visitorsWait() throws {
        let env = try Self.code("M1K3App/AppEnvironment.swift")
        let busy = try #require(env.components(separatedBy: "func isVoiceBusy()").dropFirst().first)
        #expect(busy.prefix(300).contains("readout.message != nil"))
        // So a reading must always end by itself: a voice that never says it began or ended can't hold visitors off.
        let output = try Self.code("M1K3App/AppEnvironment+Readout.swift")
        #expect(output.contains("while readout.isCurrent(token), await speech.isSpeaking()"))
    }
}
