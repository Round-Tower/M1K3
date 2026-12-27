//
//  AppEnvironment+Readout.swift
//  M1K3
//
//  The speaker button under an answer. It is Stop while that answer is spoken, by the button or by auto-speak, and a
//  tap on another answer moves the reading there: the iPhone's rule (AppCore+VoiceOutput, 2026-12-26), without the
//  audio session a phone needs.
//
//  Signed: claude-opus-5-6, 2026-12-27, Confidence 0.75 (ReadoutState is pinned; the sound is verify-by-launch).
//  Prior: none (new file).
//

import Foundation
import M1K3Voice

extension AppEnvironment {
    /// The answer being spoken now: its button is Stop.
    var spokenMessage: UUID? {
        readout.message ?? autoSpokenMessage
    }

    func readAloud(_ text: String, from message: UUID) {
        if spokenMessage == message {
            // `speech.stop()` alone would skip only an auto-spoken answer's current sentence: the loop speaks the next.
            cancelAutoSpeak()
            readout.clear()
            readoutHalt = Task { await haltSpeech() }
            return
        }
        cancelAutoSpeak()
        // Before any hop, so the button answers the tap: Kokoro takes a moment to begin.
        let token = readout.begin(message)
        let halting = readoutHalt
        Task {
            // A Stop tapped just before this must land first, or it would silence this reading instead.
            await halting?.value
            guard readout.isCurrent(token) else { return }
            await speech.stop()
            guard readout.isCurrent(token) else { return }
            await speak(text)
            // The built-in voice returns at once and talks on. Its end callback gives the button back; this is for a
            // line it never says, which sends none.
            while readout.isCurrent(token), await speech.isSpeaking() {
                try? await Task.sleep(for: .milliseconds(150))
            }
            readout.finish(token)
        }
    }
}
