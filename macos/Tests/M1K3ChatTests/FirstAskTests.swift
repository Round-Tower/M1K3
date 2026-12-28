//
//  FirstAskTests.swift
//  M1K3ChatTests
//
//  The one question a blank first chat offers (#919: most people leave in the first minute, and an empty
//  chat gave them nothing to try). Pinned here: it is the measured capability question, the self-query gate
//  routes it to the persona, and it is offered only on a first run's blank chat with a brain that can answer.
//
//  Signed: Kev + claude-fable-5.2, 2026-12-28, Confidence 0.8. Prior: none (new file).
//

import Foundation
@testable import M1K3Chat
import Testing

struct FirstAskTests {
    @Test("the first ask is the measured capability question, word for word")
    func isTheMeasuredQuestion() {
        // `ChatEvalFixtures` scores this exact prompt (chat-capabilities), and `ChatCurve` times it.
        #expect(FirstAsk.english == "What can you do?")
    }

    @Test("the self-query gate routes it to the persona, never to the person's documents")
    func gatedAsASelfQuery() {
        #expect(SelfQueryGate.isSelfQuery(FirstAsk.english))
    }

    @Test("offered on a first run's blank chat, with nothing typed and a brain that can answer")
    func offeredOnTheBlankFirstChat() {
        #expect(FirstAsk.isOffered(pending: true, hasMessages: false, draftIsEmpty: true, canAnswer: true))
    }

    @Test("never offered to someone who was not just onboarded")
    func notOfferedWithoutAFirstRun() {
        #expect(!FirstAsk.isOffered(pending: false, hasMessages: false, draftIsEmpty: true, canAnswer: true))
    }

    @Test("gone once the chat has a message, or the person has started typing their own")
    func goneOnceTheyStart() {
        #expect(!FirstAsk.isOffered(pending: true, hasMessages: true, draftIsEmpty: true, canAnswer: true))
        #expect(!FirstAsk.isOffered(pending: true, hasMessages: false, draftIsEmpty: false, canAnswer: true))
    }

    @Test("not offered while no brain can answer: a tap that does nothing is worse than no button")
    func notOfferedBeforeTheBrainIsReady() {
        #expect(!FirstAsk.isOffered(pending: true, hasMessages: false, draftIsEmpty: true, canAnswer: false))
    }
}

/// What the screen ships, read from its source: the tests above would stay green if the button's words drifted.
struct FirstAskScreenTests {
    private static var chatScreen: String {
        get throws {
            let macos = URL(fileURLWithPath: #filePath)
                .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            return try String(contentsOf: macos.appendingPathComponent("M1K3iOSApp/ChatScreen.swift"), encoding: .utf8)
        }
    }

    @Test("the iPhone's button is the measured question, word for word")
    func theScreenAsksTheMeasuredQuestion() throws {
        #expect(try Self.chatScreen.contains("localized: \"\(FirstAsk.english)\""))
    }

    @Test("the iPhone clears the offer through the shared flag, for a restored chat too")
    func theScreenClearsTheFlag() throws {
        let source = try Self.chatScreen
        #expect(source.contains("@AppStorage(FirstAsk.pendingKey)"))
        #expect(source.contains(".onChange(of: chatting, initial: true)"))
    }
}
