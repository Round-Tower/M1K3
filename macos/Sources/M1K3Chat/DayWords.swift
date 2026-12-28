//
//  DayWords.swift
//  M1K3Chat
//
//  What the day words in a question mean, worked out in code. Lil is told today's date and still can't count from it: on
//  Monday 28 December it wrote "tomorrow (Wednesday, 28th December)" and took "on Thursday" for the one gone by. So a web
//  answer's question is followed by a line: "(Tomorrow is Tuesday 29 December.)"
//
//  Measured on Lil with `PageDays` (the page's half), over saved real pages, two or three answers a question. Tuned on 16
//  questions the day decides: 8 of 48 right before, about 28 after. Then new questions over the same pages, asked as if on
//  other days, marked blind: 23 of 44 before and 31 after; "(this Saturday)" was added for the ones it missed, and 12 more
//  new ones went from 7 of 24 to 20. "Who's playing in the Premier League today?", with no games on: 0 of 3, then 3 of 3.
//  14 other day questions held up. "When was the last eclipse?" still fails.
//
//  "This week" gets no line: given the dates, Lil dropped a strike on the Thursday as outside them.
//  "Next Friday" gets none either: people mean different days by it.
//
//  English only: a question in another language has no line and reads as before.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-28, Confidence 0.8 (one brain, one day's pages). Prior: none (new file).

import Foundation

enum DayWords {
    /// Whether the question turns on a day.
    static func areIn(_ question: String) -> Bool {
        let words = Words(question)
        guard !words.isAboutLasting else { return false }
        return words.has(["today", "tonight", "tomorrow", "yesterday", "last night", "next", "last"])
            || words.has(["morning", "afternoon", "evening", "week", "weekend"].map { "this \($0)" })
            || days.contains { words.names($0) }
    }

    /// The line under the question, or nil.
    static func note(_ question: String, now: Date = Date(), calendar: Calendar = .current) -> String? {
        guard areIn(question) else { return nil }
        let words = Words(question)
        var gregorian = Calendar(identifier: .gregorian)
        gregorian.timeZone = calendar.timeZone
        let today = gregorian.startOfDay(for: now)
        func day(_ away: Int) -> Date {
            gregorian.date(byAdding: .day, value: away, to: today) ?? today
        }
        func written(_ away: Int) -> String {
            "\(days[weekday(day(away), gregorian)].capitalized) \(short(away))"
        }
        func short(_ away: Int) -> String {
            let parts = gregorian.dateComponents([.day, .month], from: day(away))
            return "\(parts.day ?? 0) \(months[(parts.month ?? 1) - 1])"
        }
        let monday = -weekday(today, gregorian)
        func span(_ from: Int, _ joined: String, _ to: Int) -> String {
            "\(written(monday + from)) \(joined) \(written(monday + to))"
        }

        var lines: [String] = []
        if words.has(["today", "tonight", "this morning", "this afternoon", "this evening"]) { lines.append("Today is \(written(0)).") }
        if words.has(["tomorrow"]) { lines.append("Tomorrow is \(written(1)).") }
        if words.has(["last night"]) {
            lines.append("Last night was \(written(-1)).")
        } else if words.has(["yesterday"]) {
            lines.append("Yesterday was \(written(-1)).")
        }
        if words.has(["last weekend"]) {
            lines.append("Last weekend was \(span(-2, "and", -1)).")
        } else if words.has(["next weekend"]) {
            lines.append("Next weekend is \(span(12, "and", 13)).")
        } else if words.has(["this weekend"]) {
            lines.append("This weekend is \(span(5, "and", 6)).")
        }
        if words.has(["next week"]) { lines.append("Next week is \(span(7, "to", 13)).") }
        if words.has(["last week"]) { lines.append("Last week was \(span(-7, "to", -1)).") }
        for (index, name) in days.enumerated() where words.names(name) && !words.has(["next \(name)"]) {
            let ahead = (index - weekday(today, gregorian) + 7) % 7
            let back = words.has(["last \(name)"]) || ahead > 0 && words.isPast
            lines.append(back ? "\(name.capitalized) was \(short(ahead - 7))." : "\(name.capitalized) is \(short(ahead)).")
        }
        let vague = !words.has(["this week"]) && !days.contains { words.has(["next \($0)"]) }
        if lines.isEmpty, vague, words.has(["next", "last"]) {
            lines.append("Today is \(written(0)) \(gregorian.component(.year, from: today)).")
            lines.append(words.has(["next"])
                ? "The next one is the first after today: anything dated earlier has already happened."
                : "The last one is the most recent before today.")
        }
        return lines.isEmpty ? nil : lines.joined(separator: " ")
    }

    /// The question with its line under it.
    static func explained(_ question: String, now: Date = Date()) -> String {
        note(question, now: now).map { "\(question)\n(\($0))" } ?? question
    }

    private static let days = ["monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday"]
    private static let months = [
        "January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December",
    ]

    /// Monday is 0.
    private static func weekday(_ date: Date, _ calendar: Calendar) -> Int {
        (calendar.component(.weekday, from: date) + 5) % 7
    }

    private struct Words {
        let text: String

        init(_ question: String) {
            let words = question.lowercased().split { !$0.isLetter && !$0.isNumber && $0 != "'" && $0 != "’" }
            text = " \(words.joined(separator: " ")) "
        }

        func has(_ phrases: [String]) -> Bool {
            phrases.contains { text.contains(" \($0) ") }
        }

        /// The day itself, not a name with a day in it. "On Sundays" is a habit, and isn't matched.
        func names(_ day: String) -> Bool {
            has([day]) && !has(["good", "black", "bloody", "ash", "shrove", "super", "cyber", "palm", "easter"].map { "\($0) \(day)" })
        }

        var isPast: Bool {
            has(["did", "was", "were", "had", "won", "lost", "happened", "scored"])
        }

        /// "How long does it last", "next to", "last name": the words, not the days.
        var isAboutLasting: Bool {
            has(["how long", "next to", "next door", "last name", "last names", "at last", "last minute", "the last of"])
                && !has(["today", "tonight", "tomorrow", "yesterday", "last night"])
        }
    }
}
