//
//  DayRowsTests.swift
//  M1K3AgentToolsTests
//
//  The shapes are real pages' (saved 2026-12-28), shortened.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-29, Confidence 0.85. Prior: none (new file).
//

import Foundation
@testable import M1K3AgentTools
import Testing

struct DayRowsTests {
    /// Monday 28 December 2026, noon.
    private static let monday = ISO8601DateFormatter().date(from: "2026-12-28T12:00:00Z") ?? .distantPast

    private static let results = """
    Leinster Results
    19:45 Sat 2 Jan Sat 19:45 UTC URC
    LE Leinster UL Ulster
    December 2026
    19:45 Sun 27 Dec FT Sun 27 Dec URC · R8
    MU Munster 24 LE Leinster 7
    17:30 Sat 19 Dec FT Sat 19 Dec URC · R7
    LE Leinster 39 GL Glasgow Warriors 14
    """

    private func note(_ page: String, _ days: [Int: String?], towards: Int? = nil) -> String? {
        DayRows.note([0: page], readFirst: [0], today: Self.monday, days: days, towards: towards) { _ in "https://example.com/results" }
    }

    @Test("a day's row is lifted out with the line under it, and stops at the next day")
    func oneDayOfAList() {
        #expect(note(Self.results, [-1: nil]) == """


        On the day they asked about, the pages above have:
        example.com:
        19:45 Sun 27 Dec (yesterday) FT Sun 27 Dec (yesterday) URC · R8
        MU Munster 24 LE Leinster 7
        """)
    }

    @Test("the next one and the last one are the nearest days the page lists")
    func nextAndLast() throws {
        let last = try #require(note(Self.results, [:], towards: -1))
        #expect(last.contains("On the last day they list") && last.contains("Munster 24") && !last.contains("Glasgow"))
        let next = try #require(note(Self.results, [:], towards: 1))
        #expect(next.contains("On the next day they list") && next.contains("Ulster") && !next.contains("Munster"))
        // One date is when a page was written, not a list.
        #expect(note("Story\n27 Dec 2026\nThe council met to talk about bins again", [:], towards: -1) == nil)
    }

    @Test("the last one is the latest across the pages, not each page's own")
    func lastAcrossPages() throws {
        let older = "Match report\nFri 4 Dec\nLeinster beat Ospreys away\nSat 28 Nov\nRound five report\nSat 21 Nov\nRound four report"
        let read = try #require(DayRows.note([0: older, 1: Self.results], readFirst: [0, 1], today: Self.monday, days: [:], towards: -1) { "https://p\($0).com" })
        #expect(read.contains("p1.com") && !read.contains("p0.com"))
    }

    @Test("a table of scores is read, repeats and all; a strip of days to click on is not")
    func tablesNotCalendars() throws {
        let sky = "Sunday 27th December\nPalace, 1. Arsenal, 1. Full time\nPalace\n1\nArsenal\n1\nFT\nFT\nMonday 28th December\nHull"
        #expect(try #require(note(sky, [-1: nil])).hasSuffix("Palace\n1\nArsenal\n1\nFT\nFT"))
        #expect(note("Sun 27 Dec\nMon\n28\nTue\n29\nWed\n30", [-1: nil]) == nil)
    }

    @Test("a page's own date, its script's data and a keyboard link are not its lines", arguments: [
        "Published: 27 December 2026 at nine by the sports desk team",
        #"{"date":"27 December 2026","home":"Munster rugby","away":"Leinster rugby","score":"24-7"}"#,
        "Skip to 27 December fixtures and results for every team",
    ])
    func notLines(_ line: String) {
        #expect(note(line, [-1: nil]) == nil)
    }

    @Test("words before the date go with it, and another day's on the same line do not")
    func withinALine() {
        #expect(note("Munster 24-7 Leinster, full report, 27 Dec 2026, then Ulster away on 2 Jan 2027 in the cup", [-1: nil])?
            .hasSuffix("Munster 24-7 Leinster, full report, 27 Dec 2026 (yesterday), then Ulster away on") == true)
    }

    @Test("one page takes no more than its share, all of them no more than the whole")
    func bounded() throws {
        let long = "Sunday 27 December\n" + (1 ... 200).map { "Match number \($0) finished level" }.joined(separator: "\n")
        let read = try #require(DayRows.note([0: long, 1: long, 2: long], readFirst: [2], today: Self.monday, days: [-1: nil], towards: nil) { "https://p\($0).com" })
        #expect(read.count < DayRows.inAll + 120)
        #expect(read.contains("p2.com") && !read.contains("p1.com"))
    }

    @Test("a character stacked with thousands of accents never reaches the model")
    func stackedAccents() throws {
        let read = try #require(note("Sunday 27 December\nMunster beat Leinster e" + String(repeating: "\u{301}", count: 5000) + " away", [-1: nil]))
        #expect(read.utf8.count < 300)
    }

    @Test("no day asked, or none of it on the page, adds nothing")
    func nothing() {
        #expect(note(Self.results, [:]) == nil)
        #expect(note(Self.results, [3: nil]) == nil)
        #expect(note("", [-1: nil]) == nil)
    }
}
