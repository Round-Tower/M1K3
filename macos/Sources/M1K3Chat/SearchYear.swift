//
//  SearchYear.swift
//  M1K3Chat
//
//  An old year in a search that the user never said. Apple's picker writes the search and doesn't know the date: in
//  December 2026, "who won the Booker Prize this year?" became "Booker Prize winner 2024", and 10 of 18 such questions got
//  an old year. The mark of it is a year just behind now, so only those move: put right when the user named the year in
//  words ("this year", "last year", "next year"), taken out when they asked about now ("latest", "these days"), else left.
//
//  Telling the picker the date was tried first, on 121 questions: it fixed the years, but searched New Year's Day as 2026,
//  "tomorrow" as today's date, and sent a code edit to the agent. The first cut of this moved any year at all, and review
//  showed it putting 2026 on the fall of the Berlin Wall and on "under $2000".
//
//  Signed: Kev + claude-opus-5-6, 2026-12-28, Confidence 0.85 (the words beyond English are untried on the picker).
//  Prior: none (new file).

import Foundation

extension ToolDispatch {
    /// How far behind now the picker's clock can be. It wrote 2024 and 2025 in December 2026.
    private static let staleYears = 1 ... 3

    /// The pick with its searches' years put right. `before`: what the picker was told the user said before.
    static func yearCorrected(_ pick: ToolPick, question: String, before: String? = nil, now: Date = Date()) -> ToolPick {
        func corrected(_ one: ToolPick) -> ToolPick {
            guard one.tool == "web_search" || one.tool == "lookup_fact" else { return one }
            return ToolPick(tool: one.tool, query: yearCorrected(one.query, question: question, before: before, now: now))
        }
        return ToolPick(tool: pick.tool, query: corrected(pick).query, then: pick.then.map(corrected))
    }

    static func yearCorrected(_ query: String, question: String, before: String?, now: Date) -> String {
        let current = thisYear(now)
        let said = ToolGroupRouter.words([question, before].compactMap(\.self).joined(separator: "\n")).map(String.init)
        var words = query.split(whereSeparator: \.isWhitespace).map(String.init)
        // Whole words only: a price ($2024), a full date (2024-12-28) and a reference (CVE-2024-3094) are not a year.
        let years = words.indices.compactMap { index in yearWord(words[index]).map { (index: index, year: $0) } }
        // Two years are a comparison, and "Euro 24" says 2024 too.
        guard years.count == 1, let (index, year) = years.first, staleYears.contains(current - year),
              !said.contains(String(year)), !said.contains(String(year % 100))
        else { return query }
        let steps = namedYear(question) ?? (carriesOn(question) ? before.flatMap(namedYear) : nil)
        if let steps {
            words[index].replace(/20\d\d([\/\-–]\d\d(\d\d)?)?/, with: String(current + steps))
        } else if ToolGroupRouter.mentions(question, any: nowCues + ["these days", "now", "at the moment", "current"]) {
            words.remove(at: index)
            if index > 0, ["in", "for", "of", "from"].contains(words[index - 1].lowercased()) { words.remove(at: index - 1) }
        } else {
            return query
        }
        return words.joined(separator: " ")
    }

    /// The year the new message names in words, as digits: a search may carry it though nobody typed it (`keepingPrivate`).
    static func yearInWords(_ question: String, now: Date = Date()) -> String? {
        namedYear(question).map { String(thisYear(now) + $0) }
    }

    private static func thisYear(_ now: Date) -> Int {
        Calendar(identifier: .gregorian).component(.year, from: now)
    }

    /// "2024", "(2024)" or a season, "2024/25": the year it opens with.
    private static func yearWord(_ word: String) -> Int? {
        word.wholeMatch(of: /[("\u{201C}]*(20\d\d)(?:[\/\-–]\d\d(?:\d\d)?)?[)"\u{201D},.?!:;]*/).flatMap { Int($0.output.1) }
    }

    /// "And the Mercury?", "what about last year?": a message that leans on the one before.
    private static func carriesOn(_ question: String) -> Bool {
        let words = ToolGroupRouter.words(question).map(String.init)
        return words.first == "and" || ["what about", "how about"].contains(words.prefix(2).joined(separator: " "))
    }

    /// The year named in words, as steps from this one; nil when there is none, or two.
    private static func namedYear(_ text: String) -> Int? {
        let plain = text.folding(options: [.diacriticInsensitive, .caseInsensitive], locale: nil)
        // "The last year the Leafs won" is some year long ago.
        guard !ToolGroupRouter.mentions(plain, any: ["the last year"]) else { return nil }
        let named = yearCues.filter { ToolGroupRouter.mentions(plain, any: $0.value) }
        return named.count == 1 ? named.first?.key : nil
    }

    /// Accent-folded, in the Latin-script languages the app ships.
    private static let yearCues: [Int: [String]] = [
        0: ["this year", "of the year", "dieses jahr", "dieses jahres", "cette annee", "este ano", "deste ano", "neste ano"],
        -1: ["last year", "letztes jahr", "letzten jahr", "annee derniere", "ano pasado", "ano passado"],
        1: ["next year", "nachstes jahr", "nachsten jahr", "annee prochaine", "proximo ano", "ano que viene", "ano que vem"],
    ]
}
