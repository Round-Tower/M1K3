//
//  PagePassages.swift
//  M1K3AgentTools
//
//  Which parts of the pages a search found go to the brain. The top page's first 1,500 characters are often its menus and
//  cookie notice, and the answer is further down or on the next page: on 35 saved searches it was on one of the first four
//  pages every time, and in what Lil was given 26 times. So the opening of four pages is cut into passages, each is scored
//  against the search by meaning, and the best go in, under the page they came from.
//
//  Measured 2026-12-28 on those 35, Lil answering each twice: 52 right, 9 wrong, 9 "couldn't find it" reading one page;
//  60, 9 and 1 this way (61, 8 and 1 for the script this code was written from). The openings of three pages, unscored, put the answer in front of Lil as often and gave 56 right
//  and 13 wrong: it mixed the pages up. Matching words instead of meaning did no better than one page.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-28, Confidence 0.75 (one brain, 35 questions, one day's web). Prior: none (new file).
//  Review: Kev + claude-opus-5-6, 2026-12-28 — `best(today:)`: a passage says its day when the question is about one (`PageDays`). Confidence 0.8.

import Foundation

/// Scores passages against a search. The app supplies it: the embedding model lives in a module this one can't link.
public struct PassageRanker: Sendable {
    let isOn: @Sendable () -> Bool
    let scores: @Sendable (_ search: String, _ passages: [String]) async -> [Float]?

    /// `isOn` is read before any page is fetched. `scores`: one per passage, higher is closer; nil when the model can't.
    public init(
        isOn: @escaping @Sendable () -> Bool,
        scores: @escaping @Sendable (_ search: String, _ passages: [String]) async -> [Float]?
    ) {
        self.isOn = isOn
        self.scores = scores
    }
}

enum PagePassages {
    struct Passage: Equatable {
        let page: Int
        let order: Int
        let text: String
        /// The day heading it sits under, when it doesn't open with one (`PageDays.headed`).
        var day: String?

        /// As it is read: its day, then its words.
        var dated: String {
            (day.map { "[\($0)] " } ?? "") + text
        }

        struct Place: Hashable {
            let page, order: Int
        }

        var place: Place {
            Place(page: page, order: order)
        }
    }

    /// Characters in a passage, and how many are taken from a page's start: 4,000 characters of each, so a long page
    /// costs no more to score than a short one.
    static let passageLength = 400
    static let perPage = 10
    /// Characters of passages the brain is given, titles included.
    static let budget = 2400
    static let titleLength = 110

    /// UTF-8 bytes in a passage: 400 characters of any script fit, and no page can hand the model more than this at once.
    static let passageBytes = 1600
    /// A character is a few bytes, a family emoji 25. One carrying dozens of accents is an attack on the model, not text.
    private static let characterBytes = 32

    /// A page's opening in passages, cut between words. A run longer than a passage (a paragraph of Chinese or Thai has no
    /// spaces) is cut where it fills one, and carries on in the next.
    ///
    /// `most`: how many are read. A question about a day looks further down (`forADay`).
    static func split(_ text: String, page: Int, most: Int = perPage) -> [Passage] {
        var passages: [String] = []
        var current = ""
        var length = 0
        var bytes = 0
        func close() {
            if !current.isEmpty { passages.append(current) }
            current = ""
            length = 0
            bytes = 0
        }
        func add(_ piece: [Character]) {
            let size = piece.reduce(0) { $0 + $1.utf8.count }
            if length > 0, length + piece.count + 1 > passageLength || bytes + size + 1 > passageBytes { close() }
            if length > 0 {
                current += " "
                length += 1
                bytes += 1
            }
            current += String(piece)
            length += piece.count
            bytes += size
        }
        for word in text.split(whereSeparator: \.isWhitespace) {
            var piece: [Character] = []
            var size = 0
            for character in word where character.utf8.count <= characterBytes {
                if piece.count == passageLength || size + character.utf8.count > passageBytes {
                    add(piece)
                    close()
                    if passages.count >= most { break }
                    piece = []
                    size = 0
                }
                piece.append(character)
                size += character.utf8.count
            }
            if passages.count >= most { break }
            if !piece.isEmpty { add(piece) }
            if passages.count >= most { break }
        }
        close()
        return passages.prefix(most).enumerated().map { Passage(page: page, order: $0.offset, text: $0.element) }
    }

    /// The pieces to score for a question about a day: each page's opening as ever, and from further down it only the first
    /// few that have the asked day in them. A season's fixtures run past the opening before they reach the winter.
    static func forADay(_ text: String, page: Int, today: Date, days: [Int: String?]) -> [Passage] {
        let all = PageDays.headed(PageDays.withMonths(split(text, page: page, most: deepest), today: today))
        let further = all.dropFirst(perPage).lazy.filter { PageDays.mentions(days, in: $0.dated, today: today) }
        return Array(all.prefix(perPage)) + further.prefix(furtherDown)
    }

    static let deepest = 100
    /// The most of a page's pieces that are looked for further down, and that are favoured, for having the asked day.
    static let furtherDown = 3
    /// What the asked day is worth beside a likeness of 0 to 1: enough to bring a middling piece among the five or six that are
    /// read, not to put it first. Over 14 saved searches the sixth piece stood 0.01 to 0.08 above the middle one, and the
    /// fixture list Kev's answer missed needed 0.03. At 0.15 it outweighed meaning.
    static let dayBonus: Float = 0.05

    /// The best passages that fit, as one text per page: its title, then its passages in reading order. `today`: the
    /// question is about a day, so each passage says which one it belongs to (`PageDays`).
    static func best(
        _ passages: [Passage], scores: [Float], titles: [Int: String], today: Date? = nil, days: [Int: String?] = [:]
    ) -> [(page: Int, text: String)] {
        guard passages.count == scores.count else { return [] }
        if let today {
            // Marked first, so what the marks add counts towards the size.
            let dated = passages.map {
                Passage(page: $0.page, order: $0.order, text: PageDays.marked($0.dated, today: today, days: days))
            }
            // Only a page's likeliest few: one that stamps today's date on everything mustn't crowd out the rest.
            var favoured: [Int: Int] = [:]
            var worth = scores
            for index in scores.indices.sorted(by: { scores[$0] > scores[$1] })
                where favoured[passages[index].page, default: 0] < furtherDown
                && PageDays.mentions(days, in: passages[index].dated, today: today)
            {
                favoured[passages[index].page, default: 0] += 1
                worth[index] += dayBonus
            }
            return best(dated, scores: worth, titles: titles.mapValues { PageDays.marked($0, today: today, days: days) })
        }
        var kept: [Passage] = []
        var pages = Set<Int>()
        var used = 0
        for (passage, _) in zip(passages, scores).sorted(by: { $0.1 > $1.1 }) {
            let title = pages.contains(passage.page) ? 0 : (titles[passage.page]?.count ?? 0) + 1
            let cost = passage.text.count + 2 + title
            if used + cost > budget { break }
            used += cost
            pages.insert(passage.page)
            kept.append(passage)
        }
        return pages.sorted().map { page in
            let texts = kept.filter { $0.page == page }.sorted { $0.order < $1.order }.map { $0.text + " …" }
            return (page, ([titles[page]].compactMap(\.self) + [texts.joined(separator: " ")]).joined(separator: "\n"))
        }
    }

    static func title(_ header: String) -> String {
        String(header.filter { $0.utf8.count <= characterBytes }.split(whereSeparator: \.isWhitespace).joined(separator: " ").prefix(titleLength))
    }
}
