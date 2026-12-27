//
//  ChatEvalFixtures+WebAnswerTests.swift
//  M1K3EvalTests
//
//  Signed: Kev + claude-opus-5-6, 2026-12-27, Confidence 0.85, Prior: none (new file)
//

import Foundation
@testable import M1K3Eval
import Testing

struct ChatEvalFixturesWebAnswerTests {
    @Test("only this kind brings its own web text, it comes last, and each turn must search")
    func registered() {
        #expect(ChatEvalFixtures.all.last?.kind == .webAnswer)
        for fixture in ChatEvalFixtures.all {
            #expect((fixture.webText != nil) == (fixture.kind == .webAnswer), "\(fixture.id)")
        }
        let both = ChatEvalFixtures.webAnswer + ChatEvalFixtures.webAnswerBlind
        #expect(ChatEvalFixtures.fixtures(for: .webAnswer) == both)
        #expect(both.allSatisfy { $0.expectation.mustCallTool == "web_search" })
    }

    @Test("the search returns the fixture's text with today's date in it; every other tool is the Mac's stub")
    func paletteCarriesTheText() throws {
        let noon = try #require(ISO8601DateFormatter().date(from: "2026-12-27T12:00:00Z"))
        let specs = ChatEvalStubPalette.specs(webText: "On {today}, a {weekday}.", now: noon)
        let search = try #require(specs.first { $0.name == "web_search" })
        #expect(search.output(for: "x", hard: false) == "On Sunday 27 December 2026, a Sunday.")
        #expect(specs.map(\.name) == ChatEvalStubPalette.secondMessageSpecs.map(\.name))
    }

    @Test("a right answer's facts are in the page, and a silent page holds none")
    func factsComeFromThePage() {
        for fixture in ChatEvalFixtures.fixtures(for: .webAnswer) {
            let facts = fixture.expectation.mustContainAny
            #expect(facts.isEmpty == fixture.id.hasPrefix("web-silent"), "\(fixture.id)")
            let page = (fixture.webText ?? "").lowercased()
            #expect(facts.isEmpty || facts.contains { page.contains($0.lowercased()) }, "\(fixture.id)")
        }
    }
}
