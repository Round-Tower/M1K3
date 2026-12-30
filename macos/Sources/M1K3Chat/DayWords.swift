//
//  DayWords.swift
//  M1K3Chat
//
//  What the day words in a question mean, worked out in code. Lil is told today's date and still can't count from it: on
//  Monday 28 December it wrote "tomorrow (Wednesday, 28th December)" and took "on Thursday" for the one gone by. So a web
//  answer's question is followed by a line: "(Tomorrow is Tuesday 29 December.)"
//
//  Measured on Lil with `PageDays` (the page's half): 34 questions over saved real pages, asked as if on other days, two
//  answers each, marked blind among the old ones: 30 of 68 right before, 56 after; 17 questions better, 2 worse. Some of
//  what they missed on the way was then fixed (the weekday names, last season's dates), so they are no longer unseen; the
//  first tries, unseen, were 31 of 44 and 20 of 24. Still failing: a week's result among several, "when was the last
//  eclipse?", and scores made up for games the page only lists.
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
        return words.has(["today", "tonight", "tomorrow", "yesterday", "last night", "next", "last", "the weekend"])
            || words.has(["morning", "afternoon", "evening", "week", "weekend"].map { "this \($0)" })
            || days.contains { words.names($0) }
    }

    /// The line under the question, or nil.
    static func note(_ question: String, now: Date = Date(), calendar: Calendar = .current) -> String? {
        read(question, now: now, calendar: calendar).line
    }

    /// The days it names, counted from today, for finding them on a page; none for a week or for "next".
    static func days(_ question: String, now: Date = Date(), calendar: Calendar = .current) -> [Int: String?] {
        read(question, now: now, calendar: calendar).days
    }

    /// The next one (1) or the last one (-1), when that is all it says about when.
    static func towards(_ question: String, now: Date = Date(), calendar: Calendar = .current) -> Int? {
        read(question, now: now, calendar: calendar).towards
    }

    private static func read(
        _ question: String, now: Date, calendar: Calendar
    ) -> (line: String?, days: [Int: String?], towards: Int?) {
        guard areIn(question) else { return (nil, [:], nil) }
        var towards: Int?
        var named: [Int: String?] = [:]
        func name(_ days: Int..., as word: String? = nil) {
            for day in days {
                // A day named twice ("this weekend, on Saturday") keeps the name the page lacks; today stays today.
                let usual = [0: "today", 1: "tomorrow", -1: "yesterday"][day]
                if let word, named.keys.contains(day), let usual { named.updateValue("\(usual), \(word)", forKey: day) }
                else if word != nil || !named.keys.contains(day) { named.updateValue(word, forKey: day) }
            }
        }
        let words = Words(question)
        var gregorian = Calendar(identifier: .gregorian)
        gregorian.timeZone = calendar.timeZone
        // Noon: where the clocks change at midnight, a day counted from its start can come out as none.
        let today = gregorian.date(bySettingHour: 12, minute: 0, second: 0, of: now) ?? now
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
        if words.has(["today", "tonight", "this morning", "this afternoon", "this evening"]) {
            lines.append("Today is \(written(0)).")
            name(0)
        }
        if words.has(["tomorrow"]) {
            lines.append("Tomorrow is \(written(1)).")
            name(1)
        }
        if words.has(["last night"]) {
            lines.append("Last night was \(written(-1)).")
            name(-1)
        } else if words.has(["yesterday"]) {
            lines.append("Yesterday was \(written(-1)).")
            name(-1)
        }
        if words.has(["last weekend"]) || words.has(["the weekend"]) && words.tense == .past {
            lines.append("Last weekend was \(span(-2, "and", -1)).")
            name(monday - 2, monday - 1, as: "last weekend")
        } else if words.has(["next weekend"]) {
            lines.append("Next weekend is \(span(12, "and", 13)).")
            name(monday + 12, monday + 13, as: "next weekend")
        } else if words.has(["this weekend", "the weekend"]) {
            lines.append("This weekend is \(span(5, "and", 6)).")
            name(monday + 5, monday + 6, as: "this weekend")
        }
        if words.has(["next week"]) { lines.append("Next week is \(span(7, "to", 13)).") }
        if words.has(["last week"]) { lines.append("Last week was \(span(-7, "to", -1)).") }
        for (index, weekdayName) in days.enumerated() where words.names(weekdayName) && !words.has(["next \(weekdayName)"]) {
            let ahead = (index - weekday(today, gregorian) + 7) % 7
            let day = weekdayName.capitalized
            // "Was it moved to Saturday?" looks forward from the past, so its tense says nothing.
            let tense = words.has(["to \(weekdayName)", "until \(weekdayName)", "for \(weekdayName)"]) && words.tense == .past ? .unclear : words.tense
            if words.has(["last \(weekdayName)"]) || ahead > 0 && tense == .past {
                lines.append("\(day) was \(short(ahead - 7)).")
                name(ahead - 7)
            } else if tense == .unclear || tense == .past {
                lines.append("The last \(day) was \(short(ahead - 7)), and \(ahead == 0 ? "today is one" : "the next is"), \(short(ahead)).")
                name(ahead - 7, ahead)
            } else {
                lines.append("\(day) is \(short(ahead)).")
                name(ahead)
            }
        }
        let vague = !words.has(["this week"]) && !days.contains { words.has(["next \($0)"]) }
        if lines.isEmpty, vague, words.has(["next", "last"]) {
            towards = words.has(["next"]) ? 1 : -1
            lines.append("Today is \(written(0)) \(gregorian.component(.year, from: today)).")
            lines.append(words.has(["next"])
                ? "The next one is the first after today: anything dated earlier has already happened."
                : "The last one is the most recent before today.")
        }
        return (lines.isEmpty ? nil : lines.joined(separator: " "), named, towards)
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

    private enum Tense {
        case past, notPast, unclear
    }

    private struct Words {
        let text: String

        /// "Who's" is "who is"; "today's" is "today".
        private static let contracted: Set<String> = ["who", "what", "when", "where", "how", "there", "it", "that", "he", "she"]

        init(_ question: String) {
            let words = question.lowercased().replacingOccurrences(of: "’", with: "'")
                .split { !$0.isLetter && !$0.isNumber && $0 != "'" }
                .map { word -> String in
                    guard word.hasSuffix("'s") else { return String(word) }
                    let stem = String(word.dropLast(2))
                    return Self.contracted.contains(stem) ? "\(stem) is" : stem
                }
            text = " \(words.joined(separator: " ")) "
        }

        func has(_ phrases: [String]) -> Bool {
            phrases.contains { text.contains(" \($0) ") }
        }

        /// The day itself, not a name with a day in it. "On Sundays" is a habit, and isn't matched.
        func names(_ day: String) -> Bool {
            has([day]) && !has(["good", "black", "bloody", "ash", "shrove", "super", "cyber", "palm", "easter"].map { "\($0) \(day)" })
        }

        /// With neither kind of word ("any games on Wednesday?") people mean the one to come.
        var tense: Tense {
            let past = has([
                "did", "was", "were", "had", "won", "lost", "happened", "scored", "played", "beat", "finished", "went", "ended",
                "result", "results", "score", "scores",
            ])
            let ahead = has(["is", "are", "will", "can", "going to", "playing"])
            return past ? (ahead ? .unclear : .past) : .notPast
        }

        /// "How long does it last", "next to", "last name": the words, not the days.
        var isAboutLasting: Bool {
            has(["how long", "next to", "next door", "last name", "last names", "at last", "last minute", "the last of"])
                && !has(["today", "tonight", "tomorrow", "yesterday", "last night"])
        }
    }
}
