//
//  PrivateCloudFilesStayTests.swift
//  M1K3ChatTests
//
//  ADR 0010: images and files never ride a Private Cloud Compute turn. Files are not a
//  parameter of the request: the composers prepend their text to the words, so they can
//  arrive inside an earlier turn of the conversation (stripped) or inside the question (the
//  composers build it from the typed words alone, read off source: the shells have no test target).
//
//  Signed: Kev + claude-opus-5.5, 2026-11-22, Confidence 0.8 (the request is tested; the shells
//  are a source scan, so a device try is owed). Prior: none (new file).
//

import Foundation
@testable import M1K3Chat
import M1K3Inference
import Testing

struct PrivateCloudFilesStayTests {
    private let now = Date(timeIntervalSince1970: 1_789_000_000)
    private let file = FileAttachment(filename: "CANARY-NAME.swift", extractedText: "let secret = \"CANARY-BODY\"")

    @Test("typed words are never rewritten, even shaped like a file block")
    func typedWordsAreVerbatim() {
        let pasted = "FILE: notes\n---\nWhat does this header mean?"
        let consent = PrivateCloudTurn.consent(question: pasted, history: [])
        #expect(consent.question == pasted)
    }

    @Test("a file in an earlier turn never rides 'also send this conversation'")
    func fileInTheConversation() throws {
        let history = [
            ChatTurn(role: .user, text: file.contextBlock + "\n\nTidy this up"),
            ChatTurn(role: .assistant, text: "Done."),
        ]
        let consent = PrivateCloudTurn.consent(question: "And now?", history: history)
        let shown = try #require(consent.conversation)
        let request = PrivateCloudTurn.request(consent, includeConversation: true, now: now)
        #expect(!shown.contains("CANARY"))
        #expect(!request.prompt.contains("CANARY"))
        #expect(shown.contains("Tidy this up"))
    }

    /// Kev's phone, 2026-11-22: the file's turn was stripped, and the YAML answer under it was the file.
    @Test("answers made after a file don't ride either: they can be the file")
    func answersAfterTheFile() throws {
        let history = [
            ChatTurn(role: .user, text: "Hello"),
            ChatTurn(role: .assistant, text: "Hello back."),
            ChatTurn(role: .user, text: file.contextBlock + "\n\nConvert this to YAML"),
            ChatTurn(role: .assistant, text: "name: CANARY-NAME\nbody: CANARY-BODY"),
            ChatTurn(role: .user, text: "And again"),
            ChatTurn(role: .assistant, text: "body: CANARY-BODY"),
        ]
        let shown = try #require(PrivateCloudTurn.consent(question: "Thanks", history: history).conversation)
        #expect(!shown.contains("CANARY"))
        #expect(shown.contains("Hello back."))
        #expect(shown.contains("And again"))
    }

    /// Kev's phone, 2026-11-22: two memories held the file's name and contents. A memory follows the person
    /// into new chats, where the web is on. A file becomes lasting only when kept (DistillationTaint's rule).
    @Test("nothing from a file's turn onward becomes a memory, whichever slice distillation reads")
    func filesDontBecomeMemories() {
        let messages = [
            ChatMessage(role: .user, text: "I live in Cork", status: .complete),
            ChatMessage(role: .assistant, text: "Noted: Cork.", status: .complete),
            ChatMessage(role: .user, text: file.contextBlock + "\n\nConvert this", status: .complete),
            ChatMessage(role: .assistant, text: "body: CANARY-BODY", status: .complete),
            ChatMessage(role: .user, text: "Thanks", status: .complete),
            ChatMessage(role: .assistant, text: "CANARY-BODY, any time.", status: .complete),
        ]
        let whole = ChatSession.distillableTurns(in: messages, from: 0).map(\.text)
        #expect(whole == ["I live in Cork", "Noted: Cork."])
        let afterWatermark = ChatSession.distillableTurns(in: messages, from: 4).map(\.text)
        #expect(afterWatermark == [])
    }

    @Test("a line break in a file's name doesn't carry its text past the strip")
    func lineBreakInTheName() throws {
        let odd = FileAttachment(filename: "CANARY\nNAME.txt", extractedText: "CANARY-BODY")
        let history = [ChatTurn(role: .user, text: odd.contextBlock + "\n\nTidy this up")]
        let shown = try #require(PrivateCloudTurn.consent(question: "And now?", history: history).conversation)
        #expect(!shown.contains("CANARY"))
    }

    @Test("both composers: files keep the turn here, and the cloud question is the typed words", arguments: [
        "M1K3App/ContentView.swift", "M1K3iOSApp/ChatScreen.swift",
    ])
    func composersKeepFilesHere(path: String) throws {
        let code = try composerCode(path)
        let guardBody = "!pendingAttachments.isEmpty || !pendingFiles.isEmpty"
        #expect(code.contains(guardBody))

        let gates = arguments(after: "hasAttachments: ", in: code)
        let wrongGates = gates.filter { !$0.hasPrefix("hasStagedAttachments") }
        #expect(!gates.isEmpty)
        #expect(wrongGates == [])

        let questions = arguments(after: "privateCloudConsent(for: ", in: code)
        let wrongQuestions = questions.filter { !$0.hasPrefix("composer.text)") }
        #expect(questions.count == 2)
        #expect(wrongQuestions == [])

        // A file staged while the sheet was up.
        let sheetGuard = "!hasStagedAttachments"
        #expect(code.contains(sheetGuard))
    }

    /// 2026-11-22, on Kev's phone: "It's not even capturing my message". The question became `draft`
    /// with `clearDraft()` a line above it, so every consented send was empty and vanished. One
    /// function clears now, as on the Mac: after its guards, with the words kept for a refused send.
    @Test("only the cloud sender clears the words: after its guards, and it hands them back")
    func onlyTheSenderClears() throws {
        let code = try composerCode("M1K3iOSApp/ChatScreen.swift")
        let branch = try slice(code, from: "case let .sendDirect(includeConversation) where", to: "case .sendDirect, .local")
        let sheet = try slice(code, from: "onSend: { includeConversation in", to: "onCancel:")
        let clears = "clearDraft()"
        #expect(!branch.contains(clears))
        #expect(!sheet.contains(clears))

        let sender = try slice(code, from: "private func sendToPrivateCloud(", to: "await core.sendPrivateCloud(")
        let sameChat = try #require(sender.range(of: "consent.conversationID == core.chat.activeConversationID")).lowerBound
        let free = try #require(sender.range(of: "!core.chat.isResponding")).lowerBound
        let kept = try #require(sender.range(of: "let words = composer.text")).lowerBound
        let cleared = try #require(sender.range(of: clears)).lowerBound
        #expect(sameChat < kept)
        #expect(free < kept)
        #expect(kept < cleared)
        // `giveBack` is the "never over new words" half (ComposerDraftTests).
        let restores = "if !sent { composer.giveBack(words) }"
        #expect(code.contains(restores))
    }

    private func slice(_ code: String, from: String, to: String) throws -> String {
        let start = try #require(code.range(of: from))
        let rest = code[start.upperBound...]
        let end = try #require(rest.range(of: to))
        return String(rest[..<end.lowerBound])
    }

    private func composerCode(_ path: String) throws -> String {
        let root = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
        let source = try String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)
        return source.split(separator: "\n")
            .filter { !$0.trimmingCharacters(in: .whitespaces).hasPrefix("//") }
            .joined(separator: "\n")
    }

    private func arguments(after label: String, in code: String) -> [String] {
        code.components(separatedBy: label).dropFirst().map { String($0.prefix(40)) }
    }
}
