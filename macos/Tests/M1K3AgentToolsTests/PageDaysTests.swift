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

    /// liverpoolfc.com, as Kev's answer missed it (2026-12-28).
    @Test("a list with the month in a heading: each date is given its month, and then says how near it is")
    func months() throws {
        let today = try #require(ISO8601DateFormatter().date(from: "2026-12-28T12:00:00Z"))
        let list = [
            "December Saturday 26th (3pm) – Hull City (A) Wednesday 30th (8pm) – Aston Villa (A) with our eCalendar January",
            "Saturday 2nd (3pm) – Coventry City (H) Wednesday 6th (8pm) – Sunderland (A) February Saturday 6th – Arsenal (A)",
        ].enumerated().map { PagePassages.Passage(page: 0, order: $0.offset, text: $0.element) }
        let named = PageDays.withMonths(list, today: today, calendar: calendar).map(\.text)
        #expect(named == [
            "December Saturday 26th December (3pm) – Hull City (A) Wednesday 30th December (8pm) – Aston Villa (A) with our eCalendar January",
            "Saturday 2nd January (3pm) – Coventry City (H) Wednesday 6th January (8pm) – Sunderland (A) February Saturday 6th February – Arsenal (A)",
        ])
        #expect(PageDays.marked(named[1], today: today, calendar: calendar).hasPrefix("Saturday 2nd January (this Saturday) (3pm)"))
        #expect(PageDays.mentions([5: nil, 6: nil], in: named[1], today: today, calendar: calendar))
        #expect(!PageDays.mentions([5: nil, 6: nil], in: named[0], today: today, calendar: calendar))
    }

    @Test("no month is put where the weekday disagrees, where there is one, or where none was seen", arguments: [
        "In January we met. Monday 2nd was cold", "January Saturday 2nd of January", "January Saturday 2nd January", "Saturday 2nd (3pm)",
        "January Saturday the 2nd", "January Sunderland 3rd", "Jan Apr May Saturday 2nd (3pm)", "May Saturday 2nd (3pm)",
    ])
    func noMonth(text: String) throws {
        let today = try #require(ISO8601DateFormatter().date(from: "2026-12-28T12:00:00Z"))
        let passage = PagePassages.Passage(page: 0, order: 0, text: text)
        #expect(PageDays.withMonths([passage], today: today, calendar: calendar) == [passage])
    }

    @Test("a heading with its year counts, and a club that starts like a month doesn't take its place", arguments: [
        ("January 2027 Saturday 2nd (3pm)", "January 2027 Saturday 2nd January (3pm)"),
        ("January Saturday 2nd Mayo v Galway", "January Saturday 2nd January Mayo v Galway"),
        ("January Weds 6th, Thurs 7th", "January Weds 6th January, Thurs 7th January"),
    ])
    func monthEdges(text: String, expected: String) throws {
        let today = try #require(ISO8601DateFormatter().date(from: "2026-12-28T12:00:00Z"))
        let passage = PagePassages.Passage(page: 0, order: 0, text: text)
        #expect(PageDays.withMonths([passage], today: today, calendar: calendar).map(\.text) == [expected])
    }

    /// The pieces between are left out, but the day they carried is not.
    @Test("a piece from further down says the day it is under there, not the last one from the page's opening")
    func headingFurtherDown() throws {
        let today = try #require(ISO8601DateFormatter().date(from: "2026-12-28T12:00:00Z"))
        let filler = String(repeating: "Rovers fixture list words ", count: 300)
        let page = "Monday 28th December news " + filler + "Friday 1st January Hull v Derby " + String(repeating: "x ", count: 170)
            + "Leeds v Burnley 19:30 Saturday 2nd January Fulham " + filler
        let pieces = PagePassages.forADay(page, page: 0, today: today, days: [5: nil])
        let asked = try #require(pieces.dropFirst(PagePassages.perPage).first { $0.text.contains("Saturday 2nd January") })
        #expect(asked.day == "Friday 1st January")
    }

    @Test("a page with today's date on everything can't crowd out the piece with the answer")
    func stamped() throws {
        let today = try #require(ISO8601DateFormatter().date(from: "2026-12-28T12:00:00Z"))
        let stamped = (0 ..< 8).map {
            PagePassages.Passage(page: 0, order: $0, text: "Published 28 December " + String(repeating: "s", count: 370))
        }
        let answer = PagePassages.Passage(page: 1, order: 0, text: "Rovers kick off at 19:30")
        let read = PagePassages.best(
            stamped + [answer], scores: Array(repeating: 0.5, count: 8) + [0.55], titles: [:], today: today, days: [0: nil]
        )
        #expect(read.contains { $0.page == 1 })
    }

    @Test("a piece far less like the question isn't read just for having the day")
    func meaningStillLeads() throws {
        let today = try #require(ISO8601DateFormatter().date(from: "2026-12-28T12:00:00Z"))
        let likely = (0 ..< 8).map { PagePassages.Passage(page: 1, order: $0, text: String(repeating: "y", count: 390)) }
        let read = PagePassages.best(
            [.init(page: 0, order: 0, text: "Offer ends 29 December")] + likely, scores: [0.4] + Array(repeating: 0.5, count: 8),
            titles: [:], today: today, days: [1: nil]
        )
        #expect(!read.contains { $0.page == 0 })
    }

    @Test("a game under the asked day's heading is favoured though its own words have no date")
    func underTheHeading() throws {
        let today = try #require(ISO8601DateFormatter().date(from: "2026-12-28T12:00:00Z"))
        let filler = String(repeating: "y", count: 390)
        let pieces = PageDays.headed([
            .init(page: 0, order: 0, text: "Tuesday 29th December"), .init(page: 0, order: 1, text: "Hull v Leeds 19:30"),
        ] + (0 ..< 8).map { .init(page: 1, order: $0, text: filler) })
        let read = PagePassages.best(pieces, scores: [0.47, 0.47] + Array(repeating: 0.5, count: 8), titles: [:], today: today, days: [1: nil])
        #expect(read.first { $0.page == 0 }?.text.contains("Hull v Leeds") == true)
    }

    @Test("the asked day is found further down a page, and read before a likelier piece without it")
    func furtherDown() throws {
        let today = try #require(ISO8601DateFormatter().date(from: "2026-12-28T12:00:00Z"))
        let filler = String(repeating: "Rovers fixture list words ", count: 300)
        let page = filler + "January Saturday 2nd (3pm) – Coventry City " + filler
        let pieces = PagePassages.forADay(page, page: 0, today: today, days: [5: "this weekend", 6: "this weekend"])
        // The one with the date, then what follows under it, and no more than a few.
        #expect(pieces.count == PagePassages.perPage + PagePassages.furtherDown)
        #expect(pieces[PagePassages.perPage].text.contains("Saturday 2nd January (3pm)"))
        #expect(PagePassages.forADay(page, page: 0, today: today, days: [:]).count == PagePassages.perPage)
        let scores = pieces.indices.map { $0 < PagePassages.perPage ? Float(0.5) : 0.47 }
        let read = PagePassages.best(pieces, scores: scores, titles: [:], today: today, days: [5: "this weekend", 6: "this weekend"]).first?.text
        #expect(read?.contains("Saturday 2nd January (this weekend)") == true)
        #expect(PagePassages.best(pieces, scores: scores, titles: [:], today: today).first?.text.contains("Saturday 2nd") == false)
    }

    /// wetalkrugby.com lists last season under this one: its "Sat 27 Dec" was marked as this Sunday's game (2026-12-28).
    @Test("a date whose weekday is another year's isn't near today", arguments: [
        ("Sat 27 Dec Munster 8 Leinster 13", "Sat 27 Dec Munster 8 Leinster 13"),
        ("FTSun 27 Dec Munster 24 Leinster 7", "FTSun 27 Dec (yesterday) Munster 24 Leinster 7"),
        ("Sunday, December 28", "Sunday, December 28"), ("Monday, December 28", "Monday, December 28 (today)"),
        ("Tuesday 29th December", "Tuesday 29th December (tomorrow)"),
    ])
    func weekdaySettlesTheYear(text: String, expected: String) throws {
        #expect(try marked(text) == expected)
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
        let found = PageDays.headed([
            passage(1, 0, "Scores and fixtures"),
            passage(0, 1, "off 19:30 Hull City plays Leeds United Wednesday 30th December Coventry City versus Brentford"),
            passage(0, 0, "Skip to content Tuesday 29th December Hull City versus Leeds United kick"),
            passage(0, 2, "Fulham versus Arsenal"),
            passage(0, 3, "Thursday 31st December Everton versus Fulham"),
        ])
        #expect(found.map(\.day) == [nil, "Tuesday 29th December", nil, "Wednesday 30th December", nil])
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
        let dated = PagePassages.best(PageDays.headed(passages), scores: [0, 1], titles: [0: "Fixtures"], today: today)
        #expect(dated.map(\.text) == [
            "Fixtures\nTuesday 29th December (tomorrow) Hull City versus … [Tuesday 29th December (tomorrow)] Leeds United 19:30 …",
        ])
    }

    @Test("the heading counts towards the size, so nothing goes over")
    func budget() throws {
        let today = try #require(ISO8601DateFormatter().date(from: "2026-12-28T12:00:00Z"))
        let games = String(repeating: "x", count: 390)
        let passages = (0 ..< 8).map { PagePassages.Passage(page: 0, order: $0, text: $0 == 0 ? "Tuesday 29th December" : games) }
        let kept = PagePassages.best(PageDays.headed(passages), scores: (0 ..< 8).map { Float(-$0) }, titles: [:], today: today)
        #expect(kept.first.map { $0.text.components(separatedBy: games).count - 1 } == 5)
    }

    /// skyatnightmagazine.com, 2026-12-28: an eclipse of 1905 read as "last Monday".
    @Test("a date in another century is left alone")
    func longAgo() throws {
        let now = try #require(ISO8601DateFormatter().date(from: "2027-09-01T12:00:00Z"))
        #expect(PageDays.marked("totality swept through Spain on 30 August 1905", today: now) == "totality swept through Spain on 30 August 1905")
        // Four digits after a weekday's date are a kick-off.
        #expect(PageDays.marked("Mon 30 Aug 1945 Munster v Leinster", today: now) == "Mon 30 Aug (last Monday) 1945 Munster v Leinster")
        #expect(PageDays.marked("on 30 August 2027 at noon", today: now) == "on 30 August 2027 (last Monday) at noon")
    }
}
