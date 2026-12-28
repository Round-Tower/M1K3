//
//  PageDaysTests.swift
//  M1K3AgentToolsTests
//
//  The day a passage belongs to, and how near a date is.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-28, Confidence 0.9. Prior: none (new file).

import Foundation
@testable import M1K3AgentTools
import Testing

struct PageDaysTests {
    private let calendar: Calendar = {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(identifier: "Europe/Dublin") ?? .gmt
        return calendar
    }()

    private func marked(_ text: String, on day: String = "2026-12-28") throws -> String {
        let today = try #require(ISO8601DateFormatter().date(from: "\(day)T12:00:00Z"))
        return PageDays.marked(text, today: today, calendar: calendar)
    }

    @Test("a date near today says how near", arguments: [
        ("Tuesday 29th December Hull City", "Tuesday 29th December (tomorrow) Hull City"),
        ("Monday, December 28, 2026", "Monday, December 28, 2026 (today)"),
        ("Sun 27 DecFT", "Sun 27 Dec (yesterday)FT"),
        ("Dec. 8, 2026 Download", "Dec. 8, 2026 (past) Download"),
        ("on 12 August 2026, then 2 August 2027", "on 12 August 2026 (past), then 2 August 2027"),
        ("27 Dec and 29 Dec", "27 Dec (yesterday) and 29 Dec (tomorrow)"),
        ("the 28th of December", "the 28th of December (today)"),
        ("Sat, Jan 2 Liverpool v Coventry", "Sat, Jan 2 (this Saturday) Liverpool v Coventry"),
        ("3 January, 4 January", "3 January (this Sunday), 4 January"),
        ("22 December 2026 and 21 December 2026", "22 December 2026 (last Tuesday) and 21 December 2026 (past)"),
        ("🎄 29 December 🎄", "🎄 29 December (tomorrow) 🎄"),
    ])
    func near(text: String, expected: String) throws {
        #expect(try marked(text) == expected)
    }

    /// The question's "this weekend" is this one, so next week's Saturday can't be "this Saturday".
    @Test("a day in next week is so many days away")
    func nextWeek() throws {
        #expect(try marked("9 January", on: "2027-01-03") == "9 January (in 6 days)")
        #expect(try marked("Tuesday 5 January", on: "2027-01-01") == "Tuesday 5 January (in 4 days)")
        #expect(try marked("Sunday 3 January", on: "2027-01-01") == "Sunday 3 January (this Sunday)")
    }

    @Test("where the clocks change at midnight, tomorrow is still tomorrow")
    func midnightClocks() throws {
        var santiago = Calendar(identifier: .gregorian)
        santiago.timeZone = try #require(TimeZone(identifier: "America/Santiago"))
        let day = try #require(santiago.date(from: DateComponents(year: 2027, month: 9, day: 5, hour: 9)))
        #expect(PageDays.marked("5 September, 6 September", today: day, calendar: santiago) == "5 September (today), 6 September (tomorrow)")
    }

    @Test("everything else is left alone", arguments: [
        "Saturday 5th December", "May 2026 and 14 May", "you may 28 times", "31 February 2026", "2026-12-28", "12/28 Dec", "28 December2",
        "1 Decade", "no dates at all", "",
    ])
    func leftAlone(text: String) throws {
        #expect(try marked(text) == text)
    }

    /// The BBC's page: the day is a heading, the games are under it, and the cut fell between them.
    @Test("a passage cut below its day's heading is given it, on its own page only")
    func headings() {
        func passage(_ page: Int, _ order: Int, _ text: String) -> PagePassages.Passage {
            .init(page: page, order: order, text: text)
        }
        let found = PageDays.headings([
            passage(1, 0, "Scores and fixtures"),
            passage(0, 1, "off 19:30 Hull City plays Leeds United Wednesday 30th December Coventry City versus Brentford"),
            passage(0, 0, "Skip to content Tuesday 29th December Hull City versus Leeds United kick"),
            passage(0, 2, "Fulham versus Arsenal"),
            passage(0, 3, "Thursday 31st December Everton versus Fulham"),
        ])
        #expect(found == [
            .init(page: 0, order: 1): "Tuesday 29th December",
            .init(page: 0, order: 2): "Wednesday 30th December",
        ])
    }

    @Test("asked about a day, passages open with it; asked anything else, they read as they always did")
    func best() throws {
        let today = try #require(ISO8601DateFormatter().date(from: "2026-12-28T12:00:00Z"))
        let passages = [
            PagePassages.Passage(page: 0, order: 0, text: "Tuesday 29th December Hull City versus"),
            PagePassages.Passage(page: 0, order: 1, text: "Leeds United 19:30"),
        ]
        let plain = PagePassages.best(passages, scores: [0, 1], titles: [0: "Fixtures"])
        #expect(plain.map(\.text) == ["Fixtures\nTuesday 29th December Hull City versus … Leeds United 19:30 …"])
        let dated = PagePassages.best(passages, scores: [0, 1], titles: [0: "Fixtures"], today: today)
        #expect(dated.map(\.text) == [
            "Fixtures\nTuesday 29th December (tomorrow) Hull City versus … [Tuesday 29th December (tomorrow)] Leeds United 19:30 …",
        ])
    }

    @Test("the heading counts towards the size, so nothing goes over")
    func budget() throws {
        let today = try #require(ISO8601DateFormatter().date(from: "2026-12-28T12:00:00Z"))
        let games = String(repeating: "x", count: 390)
        let passages = (0 ..< 8).map { PagePassages.Passage(page: 0, order: $0, text: $0 == 0 ? "Tuesday 29th December" : games) }
        let kept = PagePassages.best(passages, scores: (0 ..< 8).map { Float(-$0) }, titles: [:], today: today)
        #expect(kept.first.map { $0.text.components(separatedBy: games).count - 1 } == 5)
    }
}
