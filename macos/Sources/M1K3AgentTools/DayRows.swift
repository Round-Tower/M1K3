//
//  DayRows.swift
//  M1K3AgentTools
//
//  The lines of a page that belong to the day a question asks about, lifted out word for word and read last, next to the
//  question. A results page lists twenty matches; asked how Leinster did on Sunday, Lil had the right row in front of it and
//  still answered with a score from another (0 to 5 right in 20). Handed that day's lines it reads them right.
//
//  What goes with a date is read off the page's boxes (`PageOutline`), because the text can't say: a results page puts the day
//  above its matches, a gig listing below its act, and there the words after a date are the next night's.
//    1. The card: the largest box round the asked date with no other day in it, its title included.
//    2. Then the boxes after it, until one has a date: the matches under a heading.
//
//  Measured on Lil, four answers a question, marked blind. 24 unseen questions on list pages: 58 of 96 right without, 89 with the
//  first version, which had no boxes. That one paired 14 of 48 unseen pages wrong, most of them listings; the boxes, 1 of the
//  same 48, and on 12 unseen questions about listings 35 of 48 right became 46. The everyday questions then found two ways to do
//  harm, a season-long event and a caption with two years in it (`longestRun`, `isMixed`).
//
//  English dates only (`PageDays`). A page's own "last updated" is not its last match.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-29, Confidence 0.8. The boxes, ranges and whole sentences are a challenger's finds.
//  Prior: none (new file).
//

import Foundation
import M1K3Inference

enum DayRows {
    /// Characters lifted from one page, and from all of them.
    static let perPage = 420
    static let inAll = 800
    /// What is read of a page: a season's list runs long, a page's comments are not a list.
    static let deepest = 40000
    /// Words before a date on its own line that go with it ("Ospreys 7-45 Leinster, 4 Dec"), and all that a sentence keeps.
    private static let before = 120
    private static let sentence = 300
    /// Days a run may last and still say something about one of them. The zoo's lights are on from 12 November to 5 January; handed
    /// that for "is it open today?", Lil said it was closed.
    private static let longestRun = 7
    /// A line longer than this has its date in passing: it is not over a list.
    private static let headingLength = 100
    /// Characters of a card read above its date.
    private static let above = 240

    typealias Found = (range: NSRange, days: Int, hasYear: Bool)

    struct Row {
        let text: String
        let shared: Int
        var dates: [Found]
    }

    // MARK: - What is read last

    /// Each page's lines for the day, the pages already read from first. Nil when none has any.
    /// `towards`: the question asks for the next one (1) or the last (-1), so the day is the nearest that way in the pages
    /// that were read: a birthday on a page nobody chose doesn't get to name it.
    static func note(
        _ pages: [Int: [PageOutline.Line]], readFirst: [Int], today: Date, days: [Int: String?], towards: Int?,
        address: (Int) -> String
    ) -> String? {
        let read = pages.mapValues { rows(of: $0, today: today) }
        let wanted = days.isEmpty ? nearest(readFirst.compactMap { read[$0]?.flatMap { ends($0) } }, towards: towards) : Set(days.keys)
        guard !wanted.isEmpty else { return nil }
        let order = readFirst + pages.keys.sorted().filter { !readFirst.contains($0) }
        let lifted: [(page: Int, blocks: [Block])] = order.map { ($0, blocks(in: read[$0] ?? [], for: wanted)) }
        // A page that lists the day before one that mentions it in passing.
        let listing = lifted.filter { page in page.blocks.contains { $0.isList } }
        let mentioning = lifted.filter { page in !page.blocks.contains { $0.isList } }
        var found: [String] = []
        var left = inAll
        for one in listing + mentioning {
            guard let lines = packed(one.blocks.map { $0.lines }, today: today, names: days), lines.count <= left else { continue }
            left -= lines.count
            found.append("\(URL(string: address(one.page))?.host() ?? address(one.page)):\n\(lines)")
        }
        guard !found.isEmpty else { return nil }
        let way = towards == 1 ? "next" : "last" // l10n-ok: read by the model
        let day = days.isEmpty ? "On the \(way) day they list" : "On the day they asked about"
        return "\n\n\(day), the pages above have:\n" + found.joined(separator: "\n")
    }

    private static func packed(_ blocks: [[String]], today: Date, names: [Int: String?]) -> String? {
        var kept: [String] = []
        var left = perPage
        for block in blocks where saysMoreThanTheDay(block) {
            for line in block {
                let line = String(PageDays.marked(line, today: today, days: names).prefix(sentence)).trimmingCharacters(in: .whitespaces)
                // A sentence said twice is read once; a table's "0.0 mm" is not a repeat.
                guard !line.isEmpty, line.count < 20 || !kept.contains(line) else { continue }
                guard line.count <= left else { left = 0; break }
                kept.append(readsAsALabel(line) ? String(line.dropLast()) : line)
                left -= line.count + 1
            }
            if left <= 0 { break }
        }
        return kept.isEmpty ? nil : kept.joined(separator: "\n")
    }

    /// "bbc.co.uk:" on a line of its own would read as another site's lines starting.
    private static func readsAsALabel(_ line: String) -> Bool {
        line.hasSuffix(":") && line.contains(".") && !line.contains(" ")
    }

    // MARK: - A page's rows

    private static func rows(of page: [PageOutline.Line], today: Date) -> [Row] {
        var read: [PagePassages.Passage] = []
        var shared: [Int] = []
        var fewest = Int.max
        var size = 0
        for line in page {
            size += line.text.count + 1
            if size > deepest { break }
            // A line that is left out still counts as distance.
            fewest = min(fewest, line.shared)
            // Windows line endings leave lines of nothing.
            let text = line.text.filter { $0.utf8.count <= PagePassages.characterBytes }.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !text.isEmpty, isRead(text) else { continue }
            read.append(.init(page: 0, order: read.count, text: text))
            shared.append(fewest)
            fewest = .max
        }
        return zip(PageDays.withMonths(read, today: today), shared).map { passage, shared in
            Row(text: passage.text, shared: shared, dates: withYears(PageDays.dates(in: passage.text, today: today), in: passage.text, today: today))
        }
    }

    /// Not a script's data, a link for a keyboard, or the day the page itself was written.
    private static func isRead(_ line: String) -> Bool {
        line.components(separatedBy: "\":").count < 3 && line.components(separatedBy: "\\\"").count < 3
            && !["skip to", "published", "updated", "posted", "last updated", "last confirmed", "last modified", "choose date"]
            .contains { line.prefix(20).lowercased().hasPrefix($0) }
    }

    /// A strip of days to click on ("Mon", "30", "Tue") has nothing under any of them. A forecast's degrees are something.
    private static func saysMoreThanTheDay(_ block: [String]) -> Bool {
        block.contains { $0.contains("°") } || block.joined(separator: " ").lowercased().split { !$0.isLetter }
            .count { $0.count > 2 && !dayNames.contains($0) } >= 2
    }

    /// Whole words: a market is not a month, nor a marathon.
    private static let dayNames = Set([
        "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday", "january", "february", "march", "april", "june",
        "july", "august", "september", "october", "november", "december",
    ].flatMap { [Substring($0), $0.prefix(3), $0.prefix(4)] } + ["may", "weds", "thurs"])

    // MARK: - What goes with a date

    /// Lines that go together. `isList`: they are under or round a date, not a sentence with one in it.
    private struct Block {
        let lines: [String]
        let isList: Bool
        /// It names other days too, and could be read as about any of them.
        let isMixed: Bool
    }

    /// The lines for a day: those that have it written, or where none does, those whose run of days it falls inside.
    private static func blocks(in rows: [Row], for wanted: Set<Int>) -> [Block] {
        let written = cards(in: rows, for: wanted).filter { saysMoreThanTheDay($0.lines) }
        // "Paths of the eclipses of 12 August 2026 and 2 August 2027": Lil ran the two together. Only when nothing is about the day alone.
        guard written.isEmpty else { return written.contains { !$0.isMixed } ? written.filter { !$0.isMixed } : written }
        return cards(in: rows.map { row in
            guard let run = runs(in: row).first(where: { $0.over.count <= longestRun && wanted.contains(where: $0.over.contains) }),
                  let day = wanted.first(where: run.over.contains)
            else { return row }
            return Row(text: row.text, shared: row.shared, dates: [(run.range, day, false)])
        }, for: wanted)
    }

    private static func cards(in rows: [Row], for wanted: Set<Int>) -> [Block] {
        func isAnotherDays(_ row: Int) -> Bool {
            !rows[row].dates.isEmpty && !rows[row].dates.contains { wanted.contains($0.days) }
        }
        func shared(_ row: Int) -> Int {
            row <= 0 || row >= rows.count ? -1 : rows[row].shared
        }
        /// The box one size up from these rows, as far as could matter: more rows than `perPage` has characters are too many.
        func wider(_ box: Range<Int>) -> Range<Int> {
            let around = max(shared(box.lowerBound), shared(box.upperBound))
            guard around >= 0 else { return box }
            var first = box.lowerBound, end = box.upperBound
            while shared(first) >= around, box.lowerBound - first < perPage {
                first -= 1
            }
            while shared(end) >= around, end - box.upperBound < perPage {
                end += 1
            }
            return first ..< end
        }
        func fits(_ box: Range<Int>) -> Bool {
            var size = 0
            for row in box {
                size += rows[row].text.count + 1
                if size > perPage { return false }
            }
            return true
        }

        var found: [Block] = []
        var done = 0
        for row in rows.indices where row >= done {
            guard let line = piece(of: rows[row], for: wanted) else { continue }
            var card = row ..< row + 1
            var around = wider(card)
            while around != card, around.lowerBound >= done, fits(around), !around.contains(where: isAnotherDays) {
                card = around
                around = wider(card)
            }
            // A day over several boxes: each one after it, as long as none has a date of its own. A sentence heads nothing.
            var end = card.upperBound
            while end < around.upperBound, line.isOpen, rows[row].text.count <= headingLength {
                var next = end + 1
                while next < around.upperBound, shared(next) > shared(end) {
                    next += 1
                }
                if (end ..< next).contains(where: { !rows[$0].dates.isEmpty }) { break }
                end = next
            }
            var top = row
            var room = above
            while top > card.lowerBound, rows[top - 1].text.count < room {
                top -= 1
                room -= rows[top].text.count + 1
            }
            found.append(Block(
                lines: (top ..< end).map { piece(of: rows[$0], for: wanted)?.text ?? rows[$0].text }, isList: rows[row].text.count <= headingLength,
                isMixed: !line.isOpen && line.isSentence
            ))
            done = end
        }
        return found
    }

    /// The part of a row that is about the day. `isOpen`: nothing on it is about another, so what follows may be the day's too.
    private static func piece(of row: Row, for wanted: Set<Int>) -> (text: String, isOpen: Bool, isSentence: Bool)? {
        let dates = row.dates
        guard let first = dates.firstIndex(where: { wanted.contains($0.days) }) else { return nil }
        let source = row.text as NSString
        // A sentence says what happens before it says when ("we re-open on Sun 27 Dec. We close early on Thu 31 Dec"): cut
        // between two dates, each would get the other's verb. Only a row that opens with its date is cut.
        if saysMoreThanTheDay([source.substring(to: dates[0].range.location)]) {
            let start = max(0, dates[first].range.location - sentence / 2)
            let length = min(source.length - start, sentence)
            return (source.substring(with: NSRange(location: start, length: length)), dates.allSatisfy { wanted.contains($0.days) }, true)
        }
        // "Closed 24 to 26 December and 1 January": the word that matters is before the first of them.
        var from = first
        while from > 0, isJoined(dates[from - 1].range, dates[from].range, in: source) {
            from -= 1
        }
        let start = from == 0 ? max(0, dates[0].range.location - before) : dates[from].range.location
        var last = first
        while last + 1 < dates.count,
              wanted.contains(dates[last + 1].days) || isJoined(dates[last].range, dates[last + 1].range, in: source)
        {
            last += 1
        }
        let end = last + 1 < dates.count ? dates[last + 1].range.location : source.length
        return (source.substring(with: NSRange(location: start, length: end - start)), last + 1 == dates.count, false)
    }

    // MARK: - Runs of days

    private static let joining = expression(
        "^[\\s,.]*(?:-|–|—|\u{2011}|to|until|till|and|&|through)?\\s*(?:(?:Mon|Tue|Wed|Thu|Fri|Sat|Sun)[a-z]*,? )?$"
    )
    private static let through = expression("-|–|—|\u{2011}|to|until|till|through")
    /// "26 to" in front of "29 December".
    private static let runStart = expression("(?:^|[^\\d:.])(\\d{1,2})(?:st|nd|rd|th)? ?(?:-|–|—|\u{2011}|to|until|till) ?$")

    private static func expression(_ pattern: String) -> NSRegularExpression? {
        try? NSRegularExpression(pattern: pattern)
    }

    private static func between(_ one: NSRange, _ two: NSRange) -> NSRange {
        NSRange(location: NSMaxRange(one), length: max(0, two.location - NSMaxRange(one)))
    }

    private static func matches(_ expression: NSRegularExpression?, _ text: String) -> Bool {
        expression?.firstMatch(in: text, range: NSRange(location: 0, length: (text as NSString).length)) != nil
    }

    /// Two dates with only a dash, a comma or a small word between them.
    private static func isJoined(_ one: NSRange, _ two: NSRange, in source: NSString) -> Bool {
        let gap = between(one, two)
        return gap.length < 24 && matches(joining, source.substring(with: gap))
    }

    /// "15 December - 29 December 2027": the first is in the second's year, or the one before if that would put it later.
    /// Without this it is the nearest December, and last winter's market is on again.
    private static func withYears(_ dates: [Found], in text: String, today: Date) -> [Found] {
        var dates = dates
        let source = text as NSString
        for index in dates.indices.dropLast().reversed() where !dates[index].hasYear && dates[index + 1].hasYear
            && isJoined(dates[index].range, dates[index + 1].range, in: source)
        {
            guard let year = Int(source.substring(with: dates[index + 1].range).suffix(4)) else { continue }
            let day = source.substring(with: dates[index].range)
            let read = [year, year - 1].lazy.compactMap { PageDays.dates(in: "\(day) \($0)", today: today).first?.days }
                .first { $0 <= dates[index + 1].days }
            if let read { dates[index] = (dates[index].range, read, true) }
        }
        return dates
    }

    /// The days a row runs over: "26 to 29 December", "20 Dec until 4 Jan".
    private static func runs(in row: Row) -> [(range: NSRange, over: ClosedRange<Int>)] {
        let source = row.text as NSString
        return row.dates.indices.compactMap { index in
            let (range, day, _) = row.dates[index]
            if index + 1 < row.dates.count {
                let next = row.dates[index + 1]
                if next.days > day, isJoined(range, next.range, in: source), matches(through, source.substring(with: between(range, next.range))) {
                    return (NSUnionRange(range, next.range), day ... next.days)
                }
            }
            // The first of the two with no month: as many days back as the numbers say.
            let lead = source.substring(with: NSRange(location: max(0, range.location - 12), length: min(12, range.location)))
            guard let match = runStart?.firstMatch(in: lead, range: NSRange(location: 0, length: (lead as NSString).length)),
                  let from = Int((lead as NSString).substring(with: match.range(at: 1))),
                  let to = Int(source.substring(with: range).prefix(while: \.isNumber)), from < to
            else { return nil }
            return (range, day - (to - from) ... day)
        }
    }

    // MARK: - Next and last

    /// The days that can be the next or the last: a run's start is neither while it is still on.
    private static func ends(_ row: Row) -> [Int] {
        let begun = runs(in: row).filter { $0.over.lowerBound < 0 && $0.over.upperBound >= 0 }.map(\.over.lowerBound)
        return row.dates.map(\.days).filter { !begun.contains($0) }
    }

    /// The nearest day after today, or before it. Only from a list: one or two dates on a page say when it was written.
    private static func nearest(_ pages: [[Int]], towards: Int?) -> Set<Int> {
        guard let towards else { return [] }
        let there = pages.filter { Set($0).count >= 3 }.joined().filter { $0 * towards > 0 }
        return (towards > 0 ? there.min() : there.max()).map { [$0] } ?? []
    }
}
