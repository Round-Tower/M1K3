//
//  PageDays.swift
//  M1K3AgentTools
//
//  The day a piece of a page belongs to. A fixture list puts the day in a heading and the games under it, so a passage cut
//  below the heading had games and no day, and Lil gave Tuesday's as today's. For a question about a day (`AskedDay`) a
//  passage opens with the last heading before it, "[Tuesday 29th December (tomorrow)]", and dates near now say how near.
//
//  Only for those questions: with headings on everything, Lil stopped finding a ferry's times (2026-12-28).
//
//  English dates only; a page in another language reads as before.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-28, Confidence 0.8 (the measurements are with `DayWords`, the other half).
//  Prior: none (new file).

import Foundation

enum PageDays {
    private static let months = ["jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec"]
    private static let month = "(?:Jan(?:uary)?|Feb(?:ruary)?|Mar(?:ch)?|Apr(?:il)?|May|June?|July?|Aug(?:ust)?|Sept?(?:ember)?"
        + "|Oct(?:ober)?|Nov(?:ember)?|Dec(?:ember)?)"
    private static let weekday = "(?:Mon|Tues?|Wed(?:nes)?|Thu(?:rs)?|Fri|Sat(?:ur)?|Sun)(?:day)?"
    private static let ordinal = "(?:st|nd|rd|th)?"

    /// "Tuesday 29th December", "Sun 27 Dec 2026", "Monday, December 28".
    private static let heading = expression(
        "\(weekday),? (?:\\d{1,2}\(ordinal) \(month)|\(month)\\.? \\d{1,2}\(ordinal))(?:,? 20\\d\\d)?"
    )
    /// Any date with a month in words: 1 to 3 are day, month, year; 4 to 6 month, day, year.
    private static let date = expression(
        "(?<![\\d/.:-])(?:(\\d{1,2})\(ordinal)(?: of)? (\(month))\\.?(?:,? (20\\d\\d))?"
            + "|(\(month))\\.? (\\d{1,2})\(ordinal)(?:,? (20\\d\\d))?)(?![a-z0-9])"
    )

    private static func expression(_ pattern: String) -> NSRegularExpression? {
        try? NSRegularExpression(pattern: pattern)
    }

    /// A passage's heading this far in is its own: it needs no other.
    private static let ownHeading = 25

    /// For each passage, the day heading it sits under on its page, when it doesn't open with one.
    static func headings(_ passages: [PagePassages.Passage]) -> [PagePassages.Passage.Place: String] {
        guard let heading else { return [:] }
        var under: [PagePassages.Passage.Place: String] = [:]
        var last: [Int: String] = [:]
        for passage in passages.sorted(by: { ($0.page, $0.order) < ($1.page, $1.order) }) {
            let text = passage.text as NSString
            let found = heading.matches(in: passage.text, range: NSRange(location: 0, length: text.length))
            if let day = last[passage.page], (found.first?.range.location ?? .max) >= ownHeading {
                under[passage.place] = day
            }
            if let day = found.last { last[passage.page] = text.substring(with: day.range) }
        }
        return under
    }

    /// `text` with "(today)", "(tomorrow)" or "(yesterday)" after a date that is, "(this Saturday)", "(in 5 days)" or
    /// "(last Saturday)" after one within six days, and "(past)" after an earlier one that gives its year. A date with no year is taken as the nearest one.
    static func marked(_ text: String, today: Date, calendar: Calendar = .current) -> String {
        guard let date else { return text }
        let source = text as NSString
        var marked = text
        for match in date.matches(in: text, range: NSRange(location: 0, length: source.length)).reversed() {
            func group(_ index: Int) -> String? {
                let range = match.range(at: index)
                return range.location == NSNotFound ? nil : source.substring(with: range)
            }
            guard let day = (group(1) ?? group(5)).flatMap({ Int($0) }),
                  let name = (group(2) ?? group(4))?.prefix(3).lowercased(), let month = months.firstIndex(of: name),
                  let label = label(day: day, month: month + 1, year: (group(3) ?? group(6)).flatMap { Int($0) }, today: today, calendar: calendar),
                  let end = Range(match.range, in: marked)?.upperBound
            else { continue }
            marked.insert(contentsOf: " (\(label))", at: end)
        }
        return marked
    }

    private static func label(day: Int, month: Int, year: Int?, today: Date, calendar: Calendar) -> String? {
        var gregorian = Calendar(identifier: .gregorian)
        gregorian.timeZone = calendar.timeZone
        // Noon to noon: where the clocks change at midnight, a day counted from its start can come out as none.
        let start = gregorian.date(bySettingHour: 12, minute: 0, second: 0, of: today) ?? today
        func away(_ year: Int) -> Int? {
            let parts = DateComponents(year: year, month: month, day: day, hour: 12)
            guard let date = gregorian.date(from: parts), gregorian.component(.day, from: date) == day else { return nil }
            return gregorian.dateComponents([.day], from: start, to: date).day
        }
        func weekdayName(_ days: Int) -> String {
            let index = (gregorian.component(.weekday, from: start) - 1 + days + 14) % 7
            return ["Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday"][index]
        }
        let now = gregorian.component(.year, from: today)
        let days = year.map { away($0) } ?? (now - 1 ... now + 1).compactMap(away).min { abs($0) < abs($1) }
        switch days {
        case 0: return "today"
        case 1: return "tomorrow"
        case -1: return "yesterday"
        // "This Saturday" only within the week, Monday to Sunday: on a Sunday, "this weekend" is not next week's.
        case let days? where (2 ... 6).contains(days):
            let left = (8 - gregorian.component(.weekday, from: start)) % 7
            return days <= left ? "this \(weekdayName(days))" : "in \(days) days"
        case let days? where (-6 ... -2).contains(days): return "last \(weekdayName(days))"
        case let days? where days < 0 && year != nil: return "past"
        default: return nil
        }
    }
}
