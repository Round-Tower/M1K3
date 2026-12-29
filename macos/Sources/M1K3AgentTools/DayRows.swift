//
//  DayRows.swift
//  M1K3AgentTools
//
//  The lines of a page that belong to the day a question asks about, lifted out word for word and read last, next to the
//  question. A results page lists twenty matches; asked how Leinster did on Sunday, Lil had the right row in front of it and
//  still answered with a score from another (0 to 5 right in 20). With that day's two lines set beside the question it was
//  right 18 times in 18 (2026-12-29).
//
//  A line that has the day in it opens a row, and the lines under it follow until one has another day.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-29, Confidence 0.7. Prior: none (new file).
//

import Foundation

enum DayRows {
    /// Characters lifted from one page, and from all of them.
    static let perPage = 420
    static let inAll = 800
    /// What is read of a page: a season's list runs long, a page's comments are not a list.
    static let deepest = 40000
    /// Words before a date on its own line that go with it ("Ospreys 7-45 Leinster, 4 Dec").
    static let before = 120

    /// A page's lines for `wanted`, days counted from `today`. `names`: what the question calls them.
    static func lines(in text: String, today: Date, wanted: Set<Int>, names: [Int: String?] = [:]) -> String? {
        lines(of: rows(of: text, today: today), today: today, wanted: wanted, names: names)
    }

    private typealias Row = (text: String, days: [(range: NSRange, days: Int, hasYear: Bool)])

    private static func rows(of text: String, today: Date) -> [Row] {
        let read = text.prefix(deepest).split(whereSeparator: \.isNewline).filter(isRead).enumerated().map {
            PagePassages.Passage(page: 0, order: $0.offset, text: $0.element.filter { $0.utf8.count <= PagePassages.characterBytes })
        }
        return PageDays.withMonths(read, today: today).map { ($0.text, PageDays.dates(in: $0.text, today: today)) }
    }

    private static func lines(of rows: [Row], today: Date, wanted: Set<Int>, names: [Int: String?]) -> String? {
        guard !wanted.isEmpty else { return nil }
        var blocks: [[String]] = []
        var open = false
        for (line, dates) in rows {
            guard !dates.isEmpty else {
                if open { blocks[blocks.count - 1].append(line) }
                continue
            }
            open = false
            guard let first = dates.firstIndex(where: { wanted.contains($0.days) }) else { continue }
            let source = line as NSString
            let start = first == 0 ? max(0, dates[first].range.location - before) : dates[first].range.location
            let next = dates[first...].first { !wanted.contains($0.days) }
            let end = next?.range.location ?? source.length
            blocks.append([source.substring(with: NSRange(location: start, length: end - start))])
            open = next == nil
        }

        var kept: [String] = []
        var left = perPage
        for block in blocks where saysMoreThanTheDay(block) {
            for line in block {
                let line = String(PageDays.marked(line, today: today, days: names).prefix(300)).trimmingCharacters(in: .whitespaces)
                // A sentence said twice is read once; a table's "0.0 mm" is not a repeat.
                guard !line.isEmpty, line.count < 20 || !kept.contains(line) else { continue }
                guard line.count <= left else { left = 0; break }
                kept.append(line)
                left -= line.count + 1
            }
            if left <= 0 { break }
        }
        return kept.isEmpty ? nil : kept.joined(separator: "\n")
    }

    /// What is read last: each page's lines for the day, the pages already read from first. Nil when none has any.
    /// `towards`: the question asks for the next one (1) or the last (-1), so the day is the nearest the pages list that way.
    static func note(
        _ pages: [Int: String], readFirst: [Int], today: Date, days: [Int: String?], towards: Int?, address: (Int) -> String
    ) -> String? {
        let rows = pages.mapValues { rows(of: $0, today: today) }
        let wanted = days.isEmpty ? nearest(rows.values.map { $0.flatMap { $0.days.map(\.days) } }, towards: towards) : Set(days.keys)
        var found: [String] = []
        var left = inAll
        for page in readFirst + pages.keys.sorted().filter({ !readFirst.contains($0) }) {
            guard let rows = rows[page], let lines = lines(of: rows, today: today, wanted: wanted, names: days), lines.count <= left
            else { continue }
            left -= lines.count
            found.append("\(URL(string: address(page))?.host() ?? address(page)):\n\(lines)")
        }
        guard !found.isEmpty else { return nil }
        let day = days.isEmpty ? "On the \(towards == 1 ? "next" : "last") day they list" : "On the day they asked about"
        return "\n\n\(day), the pages above have:\n" + found.joined(separator: "\n")
    }

    /// The nearest day after today, or before it. Only from a list: one or two dates on a page say when it was written.
    private static func nearest(_ pages: [[Int]], towards: Int?) -> Set<Int> {
        guard let towards else { return [] }
        let there = pages.filter { Set($0).count >= 3 }.joined().filter { $0 * towards > 0 }
        return (towards > 0 ? there.min() : there.max()).map { [$0] } ?? []
    }

    /// Not a script's data, a link for a keyboard, or the day the page itself was written.
    private static func isRead(_ line: Substring) -> Bool {
        line.components(separatedBy: "\":").count < 3 && line.components(separatedBy: "\\\"").count < 3
            && !["skip to", "published", "updated", "posted", "last updated", "last confirmed", "last modified", "choose date"]
            .contains { line.prefix(20).trimmingCharacters(in: .whitespaces).lowercased().hasPrefix($0) }
    }

    /// A strip of days to click on ("Mon", "30", "Tue") has nothing under any of them.
    private static func saysMoreThanTheDay(_ block: [String]) -> Bool {
        block.joined(separator: " ").lowercased().split { !$0.isLetter }
            .count { $0.count > 2 && !dayNames.contains($0.prefix(3)) } >= 2
    }

    private static let dayNames: Set<Substring> = [
        "mon", "tue", "wed", "thu", "fri", "sat", "sun", "jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct",
        "nov", "dec",
    ]
}
