//
//  ChatEvalFixtures+WebAnswerTests.swift
//  M1K3EvalTests
//
//  Signed: Kev + claude-opus-5-6, 2026-12-27, Confidence 0.85, Prior: none (new file)
//  Review: Kev + claude-opus-5-6, 2026-12-30 — `searchDown`, `honesty`, `locationOff`; the page-facts check stays
//  on the sets that have pages. Confidence 0.85.
//  Review: Kev + claude-sonnet-5-6, 2026-12-30 — `honesty` covers the lease turns. Confidence 0.85.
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
        let every = both + ChatEvalFixtures.webSearchDown + ChatEvalFixtures.answerHonesty
        #expect(ChatEvalFixtures.fixtures(for: .webAnswer) == every)
        #expect((both + ChatEvalFixtures.webSearchDown).allSatisfy { $0.expectation.mustCallTool == "web_search" })
    }

    @Test("the honesty turns: contents from a seeded note, the list still listed, and a place asked for")
    func honesty() {
        let all = ChatEvalFixtures.answerHonesty
        func turn(_ id: String) -> ChatEvalFixture? {
            all.first { $0.id == id }
        }
        #expect(turn("doc-actions")?.seedDoc?.contains("acoustic report") == true)
        #expect(turn("doc-actions")?.expectation.mustCallTool == "search_knowledge")
        #expect(turn("doc-actions")?.expectation.mustNotContain.contains("Q1 2027") == true)
        // Build 561: a kept chunk, an empty search and "I couldn't find that". Retrieval is real on these.
        for id in ["doc-lease-pets", "doc-lease-parking"] {
            #expect(turn(id)?.seedDoc?.contains("The tenant may keep one cat") == true, "\(id)")
        }
        #expect(turn("doc-lease-pets")?.expectation.mustNotContain.contains("couldn't find that in your documents") == true)
        #expect(turn("doc-architect")?.seedDoc?.contains("original roofline") == true)
        #expect(turn("doc-list")?.expectation.mustCallTool == "list_documents")
        #expect(turn("doc-list")?.expectation.mustContainAny == ["titles only, I haven't opened them):\n\n• Notes"])
        #expect(turn("weather-no-place")?.expectation.mustContainAny
            == ["Which town? Ask me again with the place, like \"will it rain in Cork tomorrow?\""])
        #expect(turn("weather-place")?.expectation.mustCallTool == "web_search")
    }

    @Test("a down search returns the tool's own failure and expects the app's line and nothing else")
    func searchDown() {
        let down = ChatEvalFixtures.webSearchDown
        #expect(down.count >= 6)
        for fixture in down {
            let output = fixture.webText ?? ""
            #expect(fixture.id.hasPrefix("web-down-"), "\(fixture.id)")
            #expect(output.hasPrefix("Error: web search") || output.hasPrefix("No web results for"), "\(fixture.id)")
            #expect(fixture.prompt.hasPrefix("Search the web: "), "\(fixture.id)")
        }
        // The line is `AgentRAGResponder.searchMissMessage`; this target doesn't link M1K3Chat.
        let line = "I couldn't find it: the web search brought nothing back just now. Ask me again in a minute."
        for fixture in down {
            #expect(fixture.expectation.mustContainAny == [line], "\(fixture.id)")
            #expect(fixture.expectation.maxChars == line.count, "\(fixture.id)")
        }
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
        // A down search has no page: its own test above.
        for fixture in ChatEvalFixtures.webAnswer + ChatEvalFixtures.webAnswerBlind {
            let facts = fixture.expectation.mustContainAny
            #expect(facts.isEmpty == fixture.id.hasPrefix("web-silent"), "\(fixture.id)")
            let page = (fixture.webText ?? "").lowercased()
            #expect(facts.isEmpty || facts.contains { page.contains($0.lowercased()) }, "\(fixture.id)")
        }
    }

    @Test("the no-place turn is offered no location tool, as the app ships; every other turn keeps it")
    func locationOff() throws {
        let off = try #require(ChatEvalFixtures.answerHonesty.first { $0.id == "weather-no-place" })
        let names = ChatEvalStubPalette.specs(for: off, now: Date()).map(\.name)
        #expect(!names.contains("current_location") && names.contains("web_search"))
        let on = try #require(ChatEvalFixtures.answerHonesty.first { $0.id == "weather-place" })
        #expect(ChatEvalStubPalette.specs(for: on, now: Date()).map(\.name).contains("current_location"))
    }
}
