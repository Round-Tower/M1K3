//
//  PagePassagesTests.swift
//  M1K3AgentToolsTests
//
//  Signed: Kev + claude-opus-5-6, 2026-12-28, Confidence 0.85. Prior: none (new file).
//  Review: Kev + claude-opus-5-6, 2026-12-28 — `aboutADay`. Confidence 0.9.

import Foundation
import M1K3Agent
@testable import M1K3AgentTools
import M1K3Preview
import Testing

private struct AnyDNS: HostResolving {
    func addresses(for _: String) async -> [String]? {
        ["93.184.216.34"]
    }
}

/// Four results, one page each. A page is its text; nil is a page that can't be read; `slow` ones wait to be cancelled.
private struct Web: HTTPFetching {
    let pages: [String?]
    var slow: Set<Int> = []
    /// Milliseconds a page takes, by its place.
    var delays: [Int: Int] = [:]
    var snippet = ""

    func fetch(_ request: URLRequest) async throws -> (data: Data, response: HTTPURLResponse) {
        let url = request.url!
        func reply(_ text: String, _ status: Int = 200) -> (data: Data, response: HTTPURLResponse) {
            (Data(text.utf8), HTTPURLResponse(url: url, statusCode: status, httpVersion: nil, headerFields: nil)!)
        }
        switch url.host() ?? "" {
        case "api.duckduckgo.com":
            return reply(#"{"Answer":"","AbstractText":"","AbstractURL":"","Heading":"","RelatedTopics":[]}"#)
        case "lite.duckduckgo.com":
            let rows = pages.indices.map {
                "<tr><td><a rel=\"nofollow\" href=\"https://site\($0).example/a?x=1&amp;y=2\" class='result-link'>Hit \($0)</a></td></tr>"
                    + "<tr><td class='result-snippet'>Snippet \($0). \(snippet)</td></tr>"
            }
            return reply("<html><body><table>\(rows.joined())</table></body></html>")
        case let host:
            let index = Int(host.dropFirst(4).prefix(1))!
            if slow.contains(index) { try await Task.sleep(for: .seconds(600)) }
            if let delay = delays[index] { try await Task.sleep(for: .milliseconds(delay)) }
            guard let page = pages[index] else { return reply("", 404) }
            return reply("<html><head><title>Site \(index)</title></head><body><p>\(page)</p></body></html>")
        }
    }
}

struct PagePassagesTests {
    private static let filler = String(repeating: "menu about contact cookies ", count: 40)

    /// A passage with the word scores 1, any other 0.
    private static func ranker(for word: String, isOn: Bool = true) -> PassageRanker {
        PassageRanker(isOn: { isOn }, scores: { _, passages in passages.map { $0.contains(word) ? 1 : 0 } })
    }

    private func search(_ web: Web, _ ranker: PassageRanker?, patience: Duration = .seconds(600)) async throws -> (output: String, budget: Int?) {
        let tool = WebSearchTool(
            fetcher: web, deepReader: FetchPageTool(fetcher: web, resolver: AnyDNS()), ranker: ranker, patience: patience
        )
        let result = try await tool.execute(input: ["query": "kick-off"])
        return (result.output, result.promptBudget)
    }

    @Test("asked about a day, the pages and the list say how near a date is; the source keeps its own name")
    func aboutADay() async throws {
        let today = try #require(ISO8601DateFormatter().date(from: "2026-12-28T12:00:00Z"))
        let page = "Tuesday 29th December Rovers kick-off 19:30 " + Self.filler
        let web = Web(pages: [page], snippet: "Next up 29 December")
        let plain = try await search(web, Self.ranker(for: "kick-off")).output
        #expect(!plain.contains("(tomorrow)"))
        let dated = try await AskedDay.$today.withValue(today) { try await search(web, Self.ranker(for: "kick-off")).output }
        #expect(dated.contains("Next up 29 December (tomorrow)") && dated.contains("Tuesday 29th December (tomorrow) Rovers"))
        #expect(dated.contains("1. Hit 0 — https://site0.example/a?x=1&y=2"))
    }

    @Test("the asked day's lines are read last, whole, whatever the passages were")
    func theDaysLinesComeLast() async throws {
        let today = try #require(ISO8601DateFormatter().date(from: "2026-12-28T12:00:00Z"))
        let page = "kick-off \(Self.filler)</p><p>Sun 27 Dec</p><p>Rovers 24 Wanderers 7 full time</p><p>Sat 19 Dec</p><p>Rovers 39 United 14 full time"
        let read = try await AskedDay.$today.withValue(today) {
            try await AskedDay.$days.withValue([-1: nil]) { try await search(Web(pages: [page]), Self.ranker(for: "kick-off")) }
        }
        #expect(read.output.hasSuffix("the pages above have:\nsite0.example:\nSun 27 Dec (yesterday)\nRovers 24 Wanderers 7 full time"))
        #expect(try #require(read.budget) >= read.output.count)
    }

    @Test("a page's opening is cut on whole words, ten passages at most")
    func splits() {
        let passages = PagePassages.split(String(repeating: "word ", count: 2000), page: 3)
        #expect(passages.count == PagePassages.perPage)
        #expect(passages.allSatisfy { $0.page == 3 && $0.text.count <= PagePassages.passageLength && $0.text.hasSuffix("word") })
        #expect(passages.map(\.order) == Array(0 ..< PagePassages.perPage))
        #expect(PagePassages.split(" \n ", page: 0).isEmpty)
    }

    @Test("a paragraph with no spaces is carried on from passage to passage, not cut short")
    func scriptsWithoutSpaces() {
        let text = String(repeating: "天", count: 600) + "答案是八点" + String(repeating: "地", count: 295)
        let passages = PagePassages.split("开始 " + text + " 结束", page: 0).map(\.text)
        #expect(passages.count == 4)
        #expect(passages.joined().filter { !$0.isWhitespace } == "开始" + text + "结束")
        #expect(passages.contains { $0.contains("答案是八点") })
        #expect(PagePassages.split(String(repeating: "x", count: 9000), page: 0).count == PagePassages.perPage)
    }

    @Test("a character stacked with thousands of accents never reaches the model")
    func stackedAccents() {
        let bomb = "a" + String(repeating: "\u{0301}", count: 10000)
        #expect(PagePassages.split("before \(bomb) after 👨‍👩‍👧‍👦", page: 0).map(\.text) == ["before after 👨‍👩‍👧‍👦"])
        #expect(PagePassages.title("Site \(bomb) one") == "Site one")
        let heavy = PagePassages.split(String(repeating: "👨‍👩‍👧‍👦", count: 900), page: 0)
        #expect(heavy.count > 1 && heavy.allSatisfy { $0.text.utf8.count <= PagePassages.passageBytes })
    }

    @Test("the best passages go under their page's title in reading order, within the budget")
    func picks() {
        let passages = (0 ..< 2).flatMap { page in
            (0 ..< 10).map { PagePassages.Passage(page: page, order: $0, text: "p\(page)n\($0) " + String(repeating: "a", count: 380)) }
        }
        var scores = [Float](repeating: 0, count: 20)
        scores[17] = 0.9
        scores[12] = 0.8
        scores[4] = 0.7
        let best = PagePassages.best(passages, scores: scores, titles: [0: "First", 1: "Second"])
        #expect(best.map(\.page) == [0, 1])
        #expect(best[0].text.hasPrefix("First\np0n") && best[0].text.contains("p0n4 "))
        let second = best[1].text
        #expect(second.hasPrefix("Second\np1n2 ") && second.contains("p1n7 "))
        #expect(best.map(\.text.count).reduce(0, +) <= PagePassages.budget)
        #expect(PagePassages.best(passages, scores: [1], titles: [:]).isEmpty, "a short score list is no scores")
    }

    @Test("the answer is found down a later page, and every page read is in the list")
    func readsTheRightPart() async throws {
        let answer = Self.filler + " Kick-off is at 19:30 on Tuesday. " + Self.filler
        let (output, budget) = try await search(Web(pages: [Self.filler, Self.filler, Self.filler, answer]), Self.ranker(for: "19:30"))
        #expect(output.contains("Kick-off is at 19:30"))
        #expect(output.contains("4. Hit 3 — https://site3.example/a?x=1&y=2"))
        #expect(output.contains("Page content from https://site3.example/a?x=1&y=2:\nPage: Site 3\n"))
        #expect(budget == output.count)
    }

    @Test("with long snippets and the answer on the fourth page, nothing is cut from the prompt")
    func lastPageIsNotCut() async throws {
        let long = String(repeating: "about the match ", count: 30)
        let answer = Self.filler + String(repeating: "team news ", count: 60) + " Kick-off is at 19:30."
        let web = Web(pages: Array(repeating: Self.filler, count: 3) + [answer], snippet: long)
        let (output, budget) = try await search(web, PassageRanker(isOn: { true }, scores: { _, passages in
            passages.enumerated().map { $0.element.contains("19:30") ? 2 : Float($0.offset % 3) / 3 }
        }))
        #expect(output.contains("19:30") && output.count > 3300)
        #expect(try #require(budget) >= output.count)
    }

    @Test("switched off, or without a ranker, the usual read runs")
    func off() async throws {
        let web = Web(pages: [Self.filler, Self.filler, Self.filler, "19:30 " + Self.filler])
        for ranker in [nil, Self.ranker(for: "19:30", isOn: false)] {
            let (output, budget) = try await search(web, ranker)
            #expect(!output.contains("19:30") && budget == nil)
            #expect(output.contains("Page content from https://site0.example"))
        }
    }

    @Test("a model that can't score leaves the first readable page's top; no page at all leaves the snippets")
    func fallsBack() async throws {
        let broken = PassageRanker(isOn: { true }, scores: { _, _ in nil })
        let (output, _) = try await search(Web(pages: [nil, "The gates open at noon. " + Self.filler]), broken)
        #expect(output.contains("Page content from https://site1.example/a?x=1&y=2:\nPage: Site 1\nThe gates open at noon."))
        let (bare, budget) = try await search(Web(pages: [nil, nil]), Self.ranker(for: "x"))
        #expect(bare.contains("Snippet 1.") && !bare.contains("Page content from") && budget == nil)
        let (thin, _) = try await search(Web(pages: [nil, "Skip to main content"]), Self.ranker(for: "x"))
        #expect(thin.contains("Skip to main content"), "a few words are better than none, as in the usual read")
    }

    @Test("a skip link that arrives first doesn't start the clock on the real pages")
    func thinPageStartsNoClock() async throws {
        let web = Web(pages: ["Skip to main content", "The answer. " + Self.filler], delays: [1: 300])
        let (output, _) = try await search(web, Self.ranker(for: "The answer."), patience: .milliseconds(1))
        #expect(output.contains("The answer."))
    }

    @Test("Stop ends the reading: no passages, and nothing scored")
    func stopped() async throws {
        let web = Web(pages: [Self.filler, Self.filler], slow: [0, 1])
        let task = Task { try await search(web, PassageRanker(isOn: { true }, scores: { _, _ in
            Issue.record("scored after Stop")
            return nil
        })) }
        try await Task.sleep(for: .milliseconds(50))
        task.cancel()
        #expect(try await !task.value.output.contains("Page content from"))
    }

    @Test("a page of a few words is passed over for a real one")
    func thinPages() async throws {
        let (output, _) = try await search(Web(pages: ["Skip to main content 19:30", "The answer. " + Self.filler]), Self.ranker(for: "19:30"))
        #expect(!output.contains("Skip to main content") && output.contains("The answer."))
    }

    @Test("one page that never arrives doesn't hold up the rest")
    func slowPage() async throws {
        let web = Web(pages: [Self.filler, "The answer. " + Self.filler], slow: [0])
        let (output, _) = try await search(web, Self.ranker(for: "The answer."), patience: .milliseconds(20))
        #expect(output.contains("The answer."))
        #expect(!output.contains("Page content from https://site0.example"))
    }
}
