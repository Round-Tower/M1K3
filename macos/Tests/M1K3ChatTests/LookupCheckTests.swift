//
//  LookupCheckTests.swift
//  M1K3ChatTests
//
//  The check's own words. What it does to a turn is `LookupCheckTurnTests` (DispatchTurnTests.swift).
//
//  Signed: Kev + claude-opus-5-6, 2026-12-27, Confidence 0.9. Prior: none (new file).
//  Review: Kev + claude-opus-5-6, 2026-12-28 — the shared question's exact words. Confidence 0.9.
//

import Foundation
@testable import M1K3Chat
import M1K3Inference
import Testing

struct LookupCheckTests {
    @Test("only a whole first word counts", arguments: [
        ("no", true), (" No.", true), ("**No**", true), ("not sure", false), ("Nothing", false), ("yes, no doubt", false), ("", false),
    ])
    func firstWord(reply: String, miss: Bool) {
        #expect(LookupCheck.saysNotThere(reply) == miss)
        #expect(LookupCheck.firstWord("no", ended: false) == nil, "it could still become \"nothing\"")
        #expect(LookupCheck.firstWord("no.", ended: false) == "no")
    }

    @Test("the question comes with today's date and the text, and no earlier chat when there was none")
    func prompt() throws {
        let noon = try #require(ISO8601DateFormatter().date(from: "2026-12-27T12:00:00Z"))
        #expect(LookupCheck.prompt(question: "who's on?", history: [], text: "Rovers v Town", now: noon) == """
        Today is Sunday 27 December 2026.

        TEXT:
        Rovers v Town

        QUESTION: who's on?

        Is the answer in the text? yes or no:
        """)
    }

    /// The bench's own words (2026-12-28), which `sharedCut` belongs to.
    @Test("asked after the answer's prompt: the question first, the rule last, and the last exchange when there was one")
    func sharedQuestion() {
        #expect(LookupCheck.sharedQuestion("who's on?", history: []) == """
        A CHECK, not the reply.
        QUESTION: who's on?

        \(LookupCheck.instructions)

        Is the answer in the text? yes or no:
        """)
        let history = [ChatTurn(role: .user, text: "who won?"), ChatTurn(role: .assistant, text: "Rovers.")]
        #expect(LookupCheck.sharedQuestion("and Sunday?", history: history).hasPrefix("""
        A CHECK, not the reply.
        Earlier in the chat:
        Person: who won?
        Assistant (may be wrong): Rovers.

        QUESTION: and Sunday?

        You check search results
        """))
    }

    /// Measured wording: a change here needs a new measurement (the file's header).
    @Test("the honest rules never let a miss read as none, and let a seen answer through")
    func missRules() {
        #expect(LookupCheck.missRules.contains("never say there are none"))
        #expect(LookupCheck.missRules.contains("Only if you can point to the exact answer in the text above"))
        #expect(!LookupCheck.missRules.contains("doesn't cover the question"), "the old rule reads as permission to guess")
    }
}
