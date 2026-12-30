//
//  DayRowsTests.swift
//  M1K3AgentToolsTests
//
//  The shapes are real pages' (saved 2026-12-28 and 29), shortened.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-29, Confidence 0.85. Prior: none (new file).
//

import Foundation
@testable import M1K3AgentTools
import M1K3Inference
import Testing

struct DayRowsTests {
    /// Monday 28 December 2026, noon.
    private static let monday = ISO8601DateFormatter().date(from: "2026-12-28T12:00:00Z") ?? .distantPast

    /// wetalkrugby.com: the day over its match.
    private static let results = """
    <h1>Leinster Results</h1><ul>
    <li><a><div><b>19:45</b> <b>Sat 2 Jan</b></div><div>Leinster v Ulster</div></a></li></ul>
    <h3>December 2026</h3><ul>
    <li><a><div><b>19:45</b> <b>Sun 27 Dec</b> FT</div><div><span>Munster</span><span>24</span><span>Leinster</span><span>7</span></div></a></li>
    <li><a><div><b>17:30</b> <b>Sat 19 Dec</b> FT</div><div>Leinster 39 Glasgow Warriors 14</div></a></li></ul>
    """

    /// vicarstreet.com: the night under its act.
    private static let gigs = """
    <div class="gigs">
    <div><h2>Dedication To Phil Lynott</h2><p>January 4th,2027</p><p>Vicar Street</p><a>Tickets</a></div>
    <div><h2>Demetri Martin</h2><p>March 22nd,2027</p><p>Vicar Street</p><a>Tickets</a></div>
    </div>
    """

    private func note(_ html: String, _ days: [Int: String?], towards: Int? = nil) -> String? {
        DayRows.note([0: PageOutline.lines(from: html)], readFirst: [0], today: Self.monday, days: days, towards: towards) { _ in
            "https://example.com/results"
        }
    }

    /// Only the lines, without the words that introduce them.
    private func lines(_ html: String, _ days: [Int: String?], towards: Int? = nil) -> [String] {
        note(html, days, towards: towards)?.components(separatedBy: "example.com:\n").last?.components(separatedBy: "\n") ?? []
    }

    @Test("a day's row is lifted out with the line under it, and stops at the next day")
    func oneDayOfAList() {
        #expect(note(Self.results, [-1: nil]) == """


        On the day they asked about, the pages above have:
        example.com:
        19:45 Sun 27 Dec (yesterday) FT
        Munster 24 Leinster 7
        """)
    }

    @Test("a night under its act takes the act's name with it, and nothing of the next one")
    func dateBelow() {
        #expect(lines(Self.gigs, [7: nil]) == ["Dedication To Phil Lynott", "January 4th,2027", "Vicar Street", "Tickets"])
        #expect(lines(Self.gigs, [84: nil]).first == "Demetri Martin")
    }

    @Test("a heading's matches follow it, box after box, until the next heading")
    func headingOverMany() {
        let day = { (name: String, games: [String]) in "<h3>\(name)</h3>" + games.map { "<div><div><p>\($0)</p></div></div>" }.joined() }
        let page = "<main>" + day("Sunday 27th December", ["Palace 1 Arsenal 1", "United 2 Forest 0"]) + day("Monday 28th December", ["Hull 3 Leeds 3"]) + "</main>"
        #expect(lines(page, [-1: nil]) == ["Sunday 27th December (yesterday)", "Palace 1 Arsenal 1", "United 2 Forest 0"])
    }

    @Test("the next one and the last one are the nearest days the page lists")
    func nextAndLast() throws {
        let last = try #require(note(Self.results, [:], towards: -1))
        #expect(last.contains("On the last day they list") && last.contains("Munster 24") && !last.contains("Glasgow"))
        let next = try #require(note(Self.results, [:], towards: 1))
        #expect(next.contains("On the next day they list") && next.contains("Ulster") && !next.contains("Munster"))
        // One date is when a page was written, not a list.
        #expect(note("<p>Story</p><p>27 Dec 2026</p><p>The council met about the bins again</p>", [:], towards: -1) == nil)
    }

    @Test("only a page that was read says which day is the last, and another's own last is not it")
    func lastAcrossPages() throws {
        let list = PageOutline.lines(from: Self.results)
        let squad = PageOutline.lines(from: "<ul><li>Jack born 28 November</li><li>Cian born 27 December</li><li>Garry born 3 December</li></ul>")
        let read = try #require(DayRows.note([0: squad, 1: list], readFirst: [1], today: Self.monday.addingTimeInterval(-3 * 86400), days: [:], towards: -1) { "https://p\($0).com" })
        #expect(read.contains("p1.com:\n17:30 Sat 19 Dec (last Saturday)") && !read.contains("born"))
    }

    /// skysports.com and live-darts.com, 2026-12-28: the mention used up the room, and Lil had the match the wrong way round.
    @Test("a page that lists the day comes before one that mentions it, and a sentence heads nothing")
    func listsBeforeMentions() throws {
        let mention = "<p>The first round was played over the best of five sets, and the remaining rounds of the championship went on from December 27.</p><p>Got a sports pass?</p>"
            + String(repeating: "<p>More headlines, reports and highlights from the hall.</p>", count: 8)
        let list = "<h3>Sunday December 27</h3><p>Kevin Doets 1-4 Cor Dekker</p>"
        let read = try #require(DayRows.note([0: PageOutline.lines(from: mention), 1: PageOutline.lines(from: list)], readFirst: [0, 1], today: Self.monday, days: [-1: nil], towards: nil) { "https://p\($0).com" })
        #expect(try #require(read.range(of: "p1.com")).lowerBound < #require(read.range(of: "p0.com")).lowerBound)
        #expect(!read.contains("sports pass"))
    }

    @Test("a run of days takes in the ones between, when no line has the day itself")
    func runs() {
        #expect(lines("<p>Racing festival at Leopardstown, 26 to 29 December</p>", [0: nil]) == ["Racing festival at Leopardstown, 26 to 29 December (tomorrow)"])
        #expect(lines("<p>Closed for stocktaking 28 Dec to 2 Jan every year</p>", [2: nil]).count == 1)
        // Weeks long, it says nothing about one day (dublinzoo.ie, "is it open today?").
        #expect(note("<div><p>SPECIAL EVENT</p><p>Wild Lights: Passport to Wonder</p><p>12 Nov - 05 Jan</p></div>", [0: nil]) == nil)
        #expect(lines("<p>The panto was on from 20 Dec until 26 Dec every night</p>", [2: nil]).isEmpty)
        // Still on, so its first night is not "the last one".
        let page = "<ul><li>The Magnificent, 25 Nov - 30 Jan</li><li>Matinee for schools 18 Dec</li><li>Gala night 3 Jan</li></ul>"
        #expect(lines(page, [:], towards: -1) == ["Matinee for schools 18 Dec"])
    }

    /// watershed.co.uk: cut between its dates, each got the other's verb.
    @Test("a sentence is read whole, whatever other days it names")
    func sentencesWhole() {
        let said = "We re-open from noon on Sun 27 Dec. We close early on Thu 31 Dec."
        #expect(lines("<p>\(said)</p>", [-1: nil]) == ["We re-open from noon on Sun 27 Dec. (yesterday) We close early on Thu 31 Dec. (this Thursday)"])
    }

    @Test("a sentence about two days is left out when another line is about this one alone")
    func mixedSentences() {
        let both = "Map of the paths of the total eclipses of 12 August 2026 and 2 August 2027 over Spain"
        let filler = String(repeating: "<p>More about the sky at night over the summer months.</p>", count: 9)
        #expect(lines("<p>\(both)</p>\(filler)<p>The path of the total eclipse on 2 August 2027 over Spain</p>", [217: nil])
            == ["The path of the total eclipse on 2 August 2027 over Spain"])
        #expect(lines("<p>\(both)</p>", [217: nil]).count == 1)
    }

    @Test("a table of scores is read, repeats and all, and so is a forecast; a strip of days to click on is not")
    func tablesNotCalendars() {
        let rows = { (cells: [String]) in "<table>" + cells.map { "<tr><td>\($0)</td></tr>" }.joined() + "</table>" }
        #expect(lines("<h3>Sunday 27th December</h3>" + rows(["Palace", "1", "Arsenal", "1", "FT", "FT"]), [-1: nil]).suffix(6) == ["Palace", "1", "Arsenal", "1", "FT", "FT"])
        #expect(lines("<div><p>Tue 29 Dec</p><p>overcast</p><p>4 °C</p></div>", [1: nil]) == ["Tue 29 Dec (tomorrow)", "overcast", "4 °C"])
        #expect(note(rows(["Sun 27 Dec", "Mon", "28", "Tue", "29", "Wed", "30"]), [-1: nil]) == nil)
        #expect(note(rows(["Sunday 27 December", "Monday", "28", "Thurs", "31", "May", "Sept"]), [-1: nil]) == nil)
        #expect(lines("<h3>Sun 27 Dec</h3><p>Junior marathon</p>", [-1: nil]).last == "Junior marathon")
    }

    @Test("a page's own date, its script's data and a keyboard link are not its lines", arguments: [
        "Published: 27 December 2026 at nine by the sports desk team",
        #"{"date":"27 December 2026","home":"Munster rugby","away":"Leinster rugby","score":"24-7"}"#,
        "Skip to 27 December fixtures and results for every team",
    ])
    func notLines(_ line: String) {
        #expect(note("<p>\(line)</p>", [-1: nil]) == nil)
    }

    @Test("one page takes no more than its share, all of them no more than the whole")
    func bounded() throws {
        let long = PageOutline.lines(from: "<h2>Sunday 27 December</h2>" + (1 ... 200).map { "<p>Match number \($0) finished level</p>" }.joined())
        let read = try #require(DayRows.note([0: long, 1: long, 2: long], readFirst: [2], today: Self.monday, days: [-1: nil], towards: nil) { "https://p\($0).com" })
        #expect(read.count < DayRows.inAll + 120)
        #expect(read.contains("p2.com") && !read.contains("p1.com"))
    }

    @Test("a character stacked with thousands of accents never reaches the model")
    func stackedAccents() throws {
        let read = try #require(note("<h2>Sunday 27 December</h2><p>Munster beat Leinster e" + String(repeating: "\u{301}", count: 5000) + " away</p>", [-1: nil]))
        #expect(read.utf8.count < 300)
    }

    @Test("a megabyte of dates is read in good time", .timeLimit(.minutes(1)))
    func hostile() {
        #expect(note(String(repeating: "<p>27 Dec</p>", count: 60000), [-1: nil]) == nil)
        _ = note(String(repeating: "<p>1 Jan 2027 to 1 Jan 2099</p>", count: 30000), [9: nil])
        #expect(note(String(repeating: "<div>", count: 3000) + String(repeating: "<div><p>27 Dec</p></div>", count: 30000), [-1: nil]) == nil)
        _ = note(String(repeating: "<div><p>27 December to 29 December 2026 and more", count: 20000), [-1: nil])
    }

    @Test("last winter's run is not on again, and a run into the new year starts in the old one")
    func yearsOfARun() {
        #expect(note("<p>Winter market, 27 December - 4 January 2026</p>", [-1: nil]) == nil)
        #expect(lines("<p>Winter market, 27 December - 4 January 2027</p>", [-1: nil]).count == 1)
        #expect(lines("<p>Summer school, 1 June - 5 June 2028</p>", [521: nil]).count == 1)
    }

    @Test("a page can't start a line that reads as another site's")
    func noFalseLabels() {
        #expect(lines("<div><p>Sun 27 Dec</p><p>bbc.co.uk:</p><p>Munster 3 Leinster 40</p></div>", [-1: nil])
            == ["Sun 27 Dec (yesterday)", "bbc.co.uk", "Munster 3 Leinster 40"])
    }

    @Test("no day asked, or none of it on the page, adds nothing")
    func nothing() {
        #expect(note(Self.results, [:]) == nil)
        #expect(note(Self.results, [3: nil]) == nil)
        #expect(note("", [-1: nil]) == nil)
    }
}
