//
//  FeedbackNoteTests.swift
//  M1K3DiagnosticsTests
//
//  "Tell us what's wrong" in Settings: an email the person writes, with only the facts that say
//  which M1K3 they have. It carries no chat, no log and no crash line.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-28, Confidence 0.85 (pure). Prior: none (new file).

import M1K3Diagnostics
import Testing

struct FeedbackNoteTests {
    private let note = FeedbackNote(
        brain: "Lil", appVersion: "2.0", build: "570", system: "iOS 27.2", device: "iPhone18,1"
    )

    @Test("the question comes first with room to answer, then the one line of facts")
    func bodyAsksFirst() {
        let lines = FeedbackNoteFormatter.body(note).components(separatedBy: "\n")
        #expect(lines == [
            FeedbackNoteFormatter.question, "", "", "",
            "Brain: Lil · App: 2.0 (570) · iOS 27.2 · iPhone18,1",
        ])
    }

    @Test("the note holds these five facts and nothing else")
    func contractIsFiveFacts() {
        let fields = Mirror(reflecting: note).children.compactMap(\.label)
        #expect(fields == ["brain", "appVersion", "build", "system", "device"])
    }

    @Test("the subject is Round Tower's support format")
    func subjectNamesPlatformAndVersion() {
        #expect(FeedbackNoteFormatter.subject(note) == "M1K3 | iOS Support | v2.0")
    }
}
