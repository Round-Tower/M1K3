//
//  PageDays.swift
//  M1K3AgentTools
//
//  The day a piece of a page belongs to. A fixture list puts the day in a heading and the games under it, so a passage cut
//  below the heading had games and no day, and Lil gave Tuesday's as today's. For a question about a day (`AskedDay`) a
//  passage opens with the last heading before it, "[Tuesday 29th December (tomorrow)]", and dates near now say how near.
//
//  A list with the month in a heading and only "Saturday 2nd" under it has the month put to each date, when the weekday
//  agrees. Without it Lil told Kev there was no Liverpool game that weekend, from the club's own list (2026-12-28). Asked
//  again on that page, "who do Liverpool play on Saturday?" is right (8 of 8), but "do Liverpool play this weekend?" only
//  about half the time (4 of 10, and 5 of 10 on ESPN's), with "(this weekend)" beside the game: Lil's own slip, still open.
//
//  Only for those questions: with headings on everything, Lil stopped finding a ferry's times (2026-12-28).
//
//  English dates only; a page in another language reads as before.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-28, Confidence 0.8 (the measurements are with `DayWords`, the other half).
//  Prior: none (new file).
//  Review: Kev + claude-opus-5-6, 2026-12-29 — "30 August 1905" is no longer last Monday. Confidence 0.9.

import Foundation

enum PageDays {
    private static let months = ["jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec"]
    private static let month = "(?:Jan(?:uary)?|Feb(?:ruary)?|Mar(?:ch)?|Apr(?:il)?|May|June?|July?|Aug(?:ust)?|Sept?(?:ember)?"
        + "|Oct(?:ober)?|Nov(?:ember)?|Dec(?:ember)?)"
    /// Listings shout: "JAN 10 2027".
    private static let anyMonth = "(?:\(month)|\(month.uppercased()))"
    private static let weekday = "(?:Mon|Tues?|Wed(?:nes)?|Thu(?:rs)?|Fri|Sat(?:ur)?|Sun)(?:day)?"
    private static let ordinal = "(?:st|nd|rd|th)?"

    /// "Tuesday 29th December", "Sun 27 Dec 2026", "Monday, December 28".
    private static let heading = expression(
        "\(weekday),? (?:\\d{1,2}\(ordinal) \(month)|\(month)\\.? \\d{1,2}\(ordinal))(?:,? 20\\d\\d)?"
    )
    /// Any date with a month in words: 1 to 3 are day, month, year; 4 to 6 month, day, year.
    private static let date = expression(
        "(?<![\\d/.:-])(?:(\\d{1,2})\(ordinal)(?: of)? (\(anyMonth))\\.?(?:(?:, ?| )(20\\d\\d))?"
            + "|(\(anyMonth))\\.? (\\d{1,2})\(ordinal)(?:(?:, ?| )(20\\d\\d))?)(?![a-z0-9])"
    )

    /// A list that puts the month in a heading and only "Saturday 2nd" under it. Read left to right: 1 is the month of a full
    /// date, 2 a month on its own, 3 to 5 a weekday, its day and where the day ends.
    private static let listed = expression(
        "\\d{1,2}\(ordinal)(?: of)? (\(month))\\b|(?<![A-Za-z])((?:January|February|March|April|May|June|July|August|September"
            + "|October|November|December))\\b(?!\\.? \\d{1,2}(?!\\d))|(?<![A-Za-z])(Mon|Tue|Wed|Thu|Fri|Sat|Sun)(?:s|nes|rs|ur)?(?:day)?,? (\\d{1,2})(st|nd|rd|th)\\b"
            + "(?!(?: of)? \(month)\\b)"
    )

    /// The weekday a date is written after: "Sat 27 Dec", "Monday, 28 December".
    private static let weekdayBefore = expression("(Mon|Tue|Wed|Thu|Fri|Sat|Sun)(?:s|nes|rs|ur)?(?:day)?,? $")

    /// A year outside this century, after a date.
    private static let longAgo = expression("^,? ?\\d{4}(?!\\d)")

    private static func expression(_ pattern: String) -> NSRegularExpression? {
        try? NSRegularExpression(pattern: pattern)
    }

    /// A passage's heading this far in is its own: it needs no other.
    private static let ownHeading = 25

    /// Each passage with the day heading it sits under on its page, when it doesn't open with one. Give it a page's passages
    /// all together: with some left out, a later one would get a heading from long before it.
    static func headed(_ passages: [PagePassages.Passage]) -> [PagePassages.Passage] {
        guard let heading else { return passages }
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
        return passages.map { .init(page: $0.page, order: $0.order, text: $0.text, day: under[$0.place]) }
    }

    /// The passages with a month put to each "Saturday 2nd" that has only a heading for one. The weekday has to agree with the
    /// date, so a month that was only a word in a sentence isn't used.
    static func withMonths(
        _ passages: [PagePassages.Passage], today: Date, calendar: Calendar = .current
    ) -> [PagePassages.Passage] {
        guard let listed else { return passages }
        var gregorian = Calendar(identifier: .gregorian)
        gregorian.timeZone = calendar.timeZone
        let now = gregorian.component(.year, from: today)
        /// The nearest such date only, as `dates` reads it: May 2026 and January 2027 have the same weekdays.
        func agrees(_ day: Int, _ month: Int, _ weekday: Int) -> Bool {
            let nearest = (now - 1 ... now + 1)
                .compactMap { gregorian.date(from: DateComponents(year: $0, month: month, day: day, hour: 12)) }
                .min { abs($0.timeIntervalSince(today)) < abs($1.timeIntervalSince(today)) }
            return nearest.map {
                gregorian.component(.day, from: $0) == day && gregorian.component(.weekday, from: $0) == weekday
            } ?? false
        }
        var under: [Int: Int] = [:]
        var written: [PagePassages.Passage.Place: String] = [:]
        for passage in passages.sorted(by: { ($0.page, $0.order) < ($1.page, $1.order) }) {
            let source = passage.text as NSString
            var added: [(at: Int, month: Int)] = []
            for match in listed.matches(in: passage.text, range: NSRange(location: 0, length: source.length)) {
                func group(_ index: Int) -> String? {
                    let range = match.range(at: index)
                    return range.location == NSNotFound ? nil : source.substring(with: range)
                }
                if let name = group(1) ?? group(2) {
                    under[passage.page] = months.firstIndex(of: String(name.prefix(3)).lowercased())
                } else if let month = under[passage.page], let day = group(4).flatMap({ Int($0) }),
                          let weekday = group(3).flatMap({ weekdays.firstIndex(of: $0) }), agrees(day, month + 1, weekday + 1)
                {
                    added.append((match.range.location + match.range.length, month))
                }
            }
            guard !added.isEmpty else { continue }
            let text = NSMutableString(string: passage.text)
            for one in added.reversed() {
                text.insert(" " + monthNames[one.month], at: one.at)
            }
            written[passage.place] = text as String
        }
        return passages.map { passage in
            written[passage.place].map { .init(page: passage.page, order: passage.order, text: $0) } ?? passage
        }
    }

    private static let weekdays = ["Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"]
    private static let monthNames = [
        "January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December",
    ]

    /// Whether `text` has a date that many days from now in it.
    static func mentions(_ days: [Int: String?], in text: String, today: Date, calendar: Calendar = .current) -> Bool {
        guard !days.isEmpty else { return false }
        return dates(in: text, today: today, calendar: calendar).contains { days.keys.contains($0.days) }
    }

    /// `text` with "(today)", "(tomorrow)" or "(yesterday)" after a date that is, "(this Saturday)", "(in 5 days)" or
    /// "(last Saturday)" after one within six days, and "(past)" after an earlier one that gives its year. A date with no year is taken as the nearest one.
    /// `days`: a name the question gives a day, used instead ("(this weekend)").
    static func marked(
        _ text: String, today: Date, days: [Int: String?] = [:], calendar: Calendar = .current
    ) -> String {
        var marked = text
        for found in dates(in: text, today: today, calendar: calendar).reversed() {
            guard let label = (days[found.days] ?? nil) ?? label(found.days, hasYear: found.hasYear, today: today, calendar: calendar),
                  let end = Range(found.range, in: marked)?.upperBound
            else { continue }
            marked.insert(contentsOf: " (\(label))", at: end)
        }
        return marked
    }

    /// Every date in `text` with its month in words, and how many days from now it is.
    static func dates(
        in text: String, today: Date, calendar: Calendar = .current
    ) -> [(range: NSRange, days: Int, hasYear: Bool)] {
        guard let date else { return [] }
        let source = text as NSString
        // Most lines have none, and a page has thousands: the calendar waits until one does.
        let found = date.matches(in: text, range: NSRange(location: 0, length: source.length))
        guard !found.isEmpty else { return [] }
        var gregorian = Calendar(identifier: .gregorian)
        gregorian.timeZone = calendar.timeZone
        // Noon to noon: where the clocks change at midnight, a day counted from its start can come out as none.
        let start = gregorian.date(bySettingHour: 12, minute: 0, second: 0, of: today) ?? today
        let now = gregorian.component(.year, from: today)
        let todaysWeekday = gregorian.component(.weekday, from: start) - 1
        return found.compactMap { match in
            func group(_ index: Int) -> String? {
                let range = match.range(at: index)
                return range.location == NSNotFound ? nil : source.substring(with: range)
            }
            guard let day = (group(1) ?? group(5)).flatMap({ Int($0) }),
                  let name = (group(2) ?? group(4))?.prefix(3).lowercased(), let month = months.firstIndex(of: name)
            else { return nil }
            func away(_ year: Int) -> Int? {
                let parts = DateComponents(year: year, month: month + 1, day: day, hour: 12)
                guard let date = gregorian.date(from: parts), gregorian.component(.day, from: date) == day else { return nil }
                return gregorian.dateComponents([.day], from: start, to: date).day
            }
            if let year = (group(3) ?? group(6)).flatMap({ Int($0) }) {
                return away(year).map { (match.range, $0, true) }
            }
            // A weekday settles the year: "Sat 27 Dec", read on Monday 28 December 2026, is last season's.
            let before = NSRange(location: max(0, match.range.location - 12), length: min(12, match.range.location))
            let named = weekdayBefore?.firstMatch(in: text, range: before)
                .flatMap { weekdays.firstIndex(of: source.substring(with: $0.range(at: 1))) }
            // "30 August 1905" is not the nearest one. After a weekday, four digits are the time: "Sun 27 Dec 1945 Munster v Leinster".
            let after = NSRange(location: NSMaxRange(match.range), length: min(7, source.length - NSMaxRange(match.range)))
            guard named != nil || longAgo?.firstMatch(in: source.substring(with: after), range: NSRange(location: 0, length: after.length)) == nil
            else { return nil }
            let near = (now - 1 ... now + 1).compactMap(away).filter { days in
                named.map { (todaysWeekday + days + 7000) % 7 == $0 } ?? true
            }
            return near.min { abs($0) < abs($1) }.map { (match.range, $0, false) }
        }
    }

    private static func label(_ days: Int, hasYear: Bool, today: Date, calendar: Calendar) -> String? {
        var gregorian = Calendar(identifier: .gregorian)
        gregorian.timeZone = calendar.timeZone
        let weekday = gregorian.component(.weekday, from: today)
        func name(_ days: Int) -> String {
            ["Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday"][(weekday - 1 + days + 14) % 7]
        }
        switch days {
        case 0: return "today"
        case 1: return "tomorrow"
        case -1: return "yesterday"
        // "This Saturday" only within the week, Monday to Sunday: on a Sunday, "this weekend" is not next week's.
        case 2 ... 6: return days <= (8 - weekday) % 7 ? "this \(name(days))" : "in \(days) days"
        case -6 ... -2: return "last \(name(days))"
        case ..<0 where hasYear: return "past"
        default: return nil
        }
    }
}
