//
//  SearchYearTests.swift
//  M1K3ChatTests
//
//  The searches in the first test are Apple's own, written on 2026-12-28 for those questions.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-28, Confidence 0.85. Prior: none (new file).

import Foundation
@testable import M1K3Chat
import Testing

struct SearchYearTests {
    static let now = Date(timeIntervalSince1970: 1_798_459_200) // 2026-12-28 12:00 UTC

    private func corrected(_ query: String, _ question: String, before: String? = nil) -> String {
        ToolDispatch.yearCorrected(query, question: question, before: before, now: Self.now)
    }

    @Test("an old year becomes the one the user named", arguments: [
        ("who won the Booker Prize this year?", "Booker Prize winner 2024", "Booker Prize winner 2026"),
        ("what were the best films of the year?", "best films of 2024", "best films of 2026"),
        ("when is Easter next year?", "Easter date 2025", "Easter date 2027"),
        ("who won the Tour de France last year?", "Tour de France winner in 2023", "Tour de France winner in 2025"),
        ("who won the league this year?", "league winner 2023/24 season", "league winner 2026 season"),
        ("best phones this year?", "best phones (2024)", "best phones (2026)"),
        ("Wer hat dieses Jahr den Buchpreis gewonnen?", "Buchpreis Gewinner 2024", "Buchpreis Gewinner 2026"),
        ("¿Cuándo es Semana Santa el próximo año?", "Semana Santa 2025", "Semana Santa 2027"),
        ("Qui a gagné le Tour l'année dernière ?", "vainqueur Tour de France 2024", "vainqueur Tour de France 2025"),
    ])
    func namedInWords(question: String, query: String, expected: String) {
        #expect(corrected(query, question) == expected)
    }

    @Test("asked about now with no year named, an old year is taken out, with the word that led to it", arguments: [
        ("what are they going for these days?", "Steam Deck price 2025", "Steam Deck price"),
        ("what's the latest iPhone?", "latest iPhone in 2024 review", "latest iPhone review"),
    ])
    func aboutNow(question: String, query: String, expected: String) {
        #expect(corrected(query, question) == expected)
    }

    @Test("everything else is left as it was", arguments: [
        // A year the user said.
        ("who won the 2024 Booker?", "2024 Booker winner"), ("who won Euro 24 this year?", "Euro 2024 winner"),
        // Long ago, or ahead: a year the picker knows.
        ("what was the year the Berlin Wall fell?", "Berlin Wall fell 1989"),
        ("how old is Paul McCartney this year?", "Paul McCartney born 1942"),
        ("what was the last year the Leafs won the Stanley Cup?", "Maple Leafs Stanley Cup 1967"),
        ("did the Cyberpunk game get an update this year?", "Cyberpunk 2077 update"),
        ("how far will the sea rise this year?", "sea level rise by 2050"),
        // Recent, with nothing about now.
        ("when was the last UK general election?", "UK general election 2024"),
        ("what was the last year they won it?", "league winners 2024"),
        // Not a year.
        ("best laptops this year under $2,000", "best laptops under $2000"), ("phones this year under $2,024?", "phones under $2024"),
        ("is the xz backdoor fixed this year?", "xz backdoor CVE-2024-3094"), ("any fixtures this year?", "fixtures 2024-12-28"),
        // A comparison.
        ("is inflation down this year compared with last year?", "inflation 2024 vs 2023"),
        ("inflation this year?", "inflation 2025 vs 2024"),
        ("who won the Booker this year?", "Booker Prize winner 2026"), ("rate today?", "euro to dollar rate today"),
    ])
    func leftAlone(question: String, query: String) {
        #expect(corrected(query, question) == query)
    }

    @Test("a follow-up that leans on the last message takes its year; a new subject doesn't")
    func followUp() {
        let before = "who won the Booker this year?"
        #expect(corrected("Mercury Prize winner 2024", "and the Mercury?", before: before) == "Mercury Prize winner 2026")
        #expect(corrected("Booker winner 2024", "and last year?", before: before) == "Booker winner 2025")
        #expect(corrected("Barbie film release 2023", "when did Barbie come out?", before: before) == "Barbie film release 2023")
    }

    @Test("only searches move, in both halves of a chain, and it runs with the other corrections")
    func wiring() {
        let question = "who won the Booker this year?"
        let page = ToolPick(tool: "fetch_page", query: "2024", then: [ToolPick(tool: "web_search", query: "Booker 2024")])
        let got = ToolDispatch.yearCorrected(page, question: question, now: Self.now)
        #expect(got == ToolPick(tool: "fetch_page", query: "2024", then: [ToolPick(tool: "web_search", query: "Booker 2026")]))
        let year = Calendar(identifier: .gregorian).component(.year, from: Date())
        let wired = ToolDispatch.corrected(ToolPick(tool: "web_search", query: "Booker \(year - 2)"), palette: [], question: question)
        #expect(wired.query == "Booker \(year)")
    }

    @Test("the year worked out from the new message may go out mid-chat; one from what was said before may not")
    func keptThroughThePrivacyRule() {
        let year = Calendar(identifier: .gregorian).component(.year, from: Date())
        func sent(_ query: String, _ question: String, said: String) -> String {
            let before = ToolDispatch.SaidBefore(text: said, sent: [])
            let named = ToolDispatch.corrected(ToolPick(tool: "web_search", query: query), palette: [], question: question, before: said)
            return ToolDispatch.keepingPrivate(named, question: question, saidBefore: before).query
        }
        #expect(sent("booker \(year - 2)", "who won the Booker this year?", said: "help me with a letter") == "booker \(year)")
        #expect(!sent("hotels \(year + 1)", "find hotels in Cork", said: "I'm getting married in \(year + 1)").contains(String(year + 1)))
    }
}
