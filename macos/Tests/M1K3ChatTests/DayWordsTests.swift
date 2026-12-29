//
//  DayWordsTests.swift
//  M1K3ChatTests
//
//  What a day word means, on a given day. How a turn uses it is `DayWordTurnTests` (DispatchTurnTests.swift).
//
//  Signed: Kev + claude-opus-5-6, 2026-12-28, Confidence 0.9. Prior: none (new file).

import Foundation
@testable import M1K3Chat
import Testing

struct DayWordsTests {
    private static let dublin: Calendar = {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(identifier: "Europe/Dublin") ?? .gmt
        return calendar
    }()

    /// Noon that day, in Dublin.
    private func note(_ question: String, on day: String = "2026-12-28") throws -> String? {
        let noon = try #require(ISO8601DateFormatter().date(from: "\(day)T12:00:00Z"))
        return DayWords.note(question, now: noon, calendar: Self.dublin)
    }

    /// Monday 28 December 2026: the day it was measured on.
    @Test("each day word becomes a date", arguments: [
        ("who's playing in the Premier League today?", "Today is Monday 28 December."),
        ("What's on RTÉ One TONIGHT", "Today is Monday 28 December."),
        ("is the zoo open tomorrow?", "Tomorrow is Tuesday 29 December."),
        ("who won last night?", "Last night was Sunday 27 December."),
        ("how did Leinster get on yesterday", "Yesterday was Sunday 27 December."),
        ("do Liverpool play this weekend?", "This weekend is Saturday 2 January and Sunday 3 January."),
        ("anything on next weekend?", "Next weekend is Saturday 9 January and Sunday 10 January."),
        ("who won last weekend?", "Last weekend was Saturday 26 December and Sunday 27 December."),
        ("do schools go back next week?", "Next week is Monday 4 January to Sunday 10 January."),
        ("what happened last week?", "Last week was Monday 21 December to Sunday 27 December."),
        ("are there strikes on Thursday?", "Thursday is 31 December."),
        ("any games Monday?", "Monday is 28 December."),
        ("how did they do on Saturday?", "Saturday was 26 December."),
        ("who won last Monday?", "Monday was 21 December."),
        ("what have they got on Thursday?", "Thursday is 31 December."),
        ("is it open today and tomorrow?", "Today is Monday 28 December. Tomorrow is Tuesday 29 December."),
        ("who played on Saturday?", "Saturday was 26 December."),
        ("who beat Liverpool on Saturday?", "Saturday was 26 December."),
        ("Saturday's results", "Saturday was 26 December."),
        ("what are today's fixtures?", "Today is Monday 28 December."),
        ("what’s on tonight’s telly?", "Today is Monday 28 December."),
        ("who's playing on Wednesday?", "Wednesday is 30 December."),
        ("was the match moved to Saturday?", "The last Saturday was 26 December, and the next is, 2 January."),
        ("can they beat Villa on Saturday?", "The last Saturday was 26 December, and the next is, 2 January."),
        ("how did they do on Monday?", "The last Monday was 21 December, and today is one, 28 December."),
        ("anything on at the weekend?", "This weekend is Saturday 2 January and Sunday 3 January."),
        ("how did they do at the weekend?", "Last weekend was Saturday 26 December and Sunday 27 December."),
    ])
    func dates(question: String, expected: String) throws {
        #expect(try note(question) == expected)
    }

    @Test("\"next\" and \"last\" alone say where today falls")
    func nextAndLast() throws {
        #expect(try note("when do Leinster play next?")
            == "Today is Monday 28 December 2026. The next one is the first after today: anything dated earlier has already happened.")
        #expect(try note("did Leinster win their last match?")
            == "Today is Monday 28 December 2026. The last one is the most recent before today.")
    }

    @Test("no line, but still about a day: a week's dates made Lil too strict, and \"next Friday\" is two days to two people", arguments: [
        "are there any train strikes this week?", "what's on next Friday?",
    ])
    func aboutADayWithoutALine(question: String) throws {
        #expect(DayWords.areIn(question))
        #expect(try note(question) == nil)
    }

    @Test("not about a day", arguments: [
        "what time is the ferry from Rosslare to Fishguard?", "how long does the battery last?", "is there a café next to the zoo?",
        "what's Hozier's last name?", "is it open on Sundays?", "when is Good Friday?", "what happened on Bloody Sunday?",
        "what's the latest version of Python?", "wer spielt heute in der Bundesliga?", "",
    ])
    func notADay(question: String) throws {
        #expect(!DayWords.areIn(question))
        #expect(try note(question) == nil)
        #expect(DayWords.explained(question) == question)
    }

    @Test("over a weekend, a year's end and the clocks changing")
    func edges() throws {
        #expect(try note("anything on this weekend?", on: "2027-01-02") == "This weekend is Saturday 2 January and Sunday 3 January.")
        #expect(try note("is it open tomorrow?", on: "2026-12-31") == "Tomorrow is Friday 1 January.")
        #expect(try note("who won yesterday?", on: "2027-03-29") == "Yesterday was Sunday 28 March.")
        #expect(try note("is it open on Monday?", on: "2027-03-26") == "Monday is 29 March.")
    }

    /// Santiago puts its clocks forward at midnight, so 5 September 2027 starts at one.
    @Test("where the clocks change at midnight")
    func midnightClocks() throws {
        var santiago = Calendar(identifier: .gregorian)
        santiago.timeZone = try #require(TimeZone(identifier: "America/Santiago"))
        let day = try #require(santiago.date(from: DateComponents(year: 2027, month: 9, day: 5, hour: 9)))
        #expect(DayWords.note("open tomorrow?", now: day, calendar: santiago) == "Tomorrow is Monday 6 September.")
        #expect(DayWords.note("who won yesterday?", now: day, calendar: santiago) == "Yesterday was Saturday 4 September.")
    }

    @Test("the days a question names, to look for on a page, by the question's own word for a weekend", arguments: [
        ("do Liverpool play this weekend?", [5: "this weekend", 6: "this weekend"]), ("who's playing today?", [0: nil]),
        ("how did they do at the weekend?", [-2: "last weekend", -1: "last weekend"]), ("who won last night?", [-1: nil]),
        ("are there strikes on Thursday?", [3: nil]), ("who won on Saturday?", [-2: nil]), ("was it moved to Saturday?", [-2: nil, 5: nil]),
        ("playing this weekend, on Saturday?", [5: "this weekend", 6: "this weekend"]),
        ("when do Leinster play next?", [:]), ("anything on this week?", [:]), ("how much is a bus?", [:]),
    ] as [(String, [Int: String?])])
    func days(question: String, expected: [Int: String?]) throws {
        let noon = try #require(ISO8601DateFormatter().date(from: "2026-12-28T12:00:00Z"))
        #expect(DayWords.days(question, now: noon, calendar: Self.dublin) == expected)
    }

    @Test("on a Saturday, today is still today when the weekend is named too")
    func todayAndTheWeekend() throws {
        let noon = try #require(ISO8601DateFormatter().date(from: "2027-01-02T12:00:00Z"))
        #expect(DayWords.days("anything on today or this weekend?", now: noon, calendar: Self.dublin)
            == [0: "today, this weekend", 1: "this weekend"])
    }

    @Test("the line goes under the question, in brackets")
    func explained() throws {
        let noon = try #require(ISO8601DateFormatter().date(from: "2026-12-28T12:00:00Z"))
        #expect(DayWords.explained("open tomorrow?", now: noon) == "open tomorrow?\n(Tomorrow is Tuesday 29 December.)")
    }

    @Test("\"next\" and \"last\" point a way only when they name no day", arguments: [
        ("when do Liverpool play next?", 1), ("did Leinster win their last match?", -1), ("when's the next bank holiday?", 1),
        ("who won last night?", nil), ("are there trains next week?", nil), ("is it on next Friday?", nil),
        ("how long does the battery last?", nil), ("who are you?", nil),
    ] as [(String, Int?)])
    func towards(_ question: String, _ way: Int?) {
        #expect(DayWords.towards(question) == way)
    }
}
