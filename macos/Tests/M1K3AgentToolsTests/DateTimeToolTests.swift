//
//  DateTimeToolTests.swift
//  M1K3AgentToolsTests
//
//  DateTimeDescriber is pure under injected Date/TimeZone/Locale, so the
//  expected strings are exact. The tool itself just wraps the describer with
//  an injectable clock — local models have no clock without this.
//
//  Signed: Kev + claude-fable-5, 2026-06-09, Confidence 0.9, Prior: Unknown
//  Review: Kev + claude-opus-5-5, 2026-09-27 — the reading carries derived values (#429):
//  until-midnight on a normal, a spring-forward and a fall-back day, the minute truncation, the
//  singular forms. Confidence 0.9.
//  Review: Kev + claude-opus-5-5, 2026-11-29 — the reading's new wording (the 12-hour time beside the 24-hour one,
//  the derived values fenced "Only if asked"), from the iPhone soak's misreads. Confidence 0.85.

import Foundation
@testable import M1K3AgentTools
import Testing

struct DateTimeDescriberTests {
    private let dublin = TimeZone(identifier: "Europe/Dublin")!
    private let irishEnglish = Locale(identifier: "en_IE")

    @Test("describes a known instant with weekday, date, time and zone")
    func describesKnownInstant() {
        // 2026-06-09 14:32:00 UTC == 15:32 IST (Dublin is UTC+1 in June).
        let date = Date(timeIntervalSince1970: 1_781_015_520)
        let described = DateTimeDescriber.describe(date, timeZone: dublin, locale: irishEnglish)
        #expect(described == "Tuesday, 9 June 2026, 15:32 (Europe/Dublin)")
    }

    @Test("respects the injected time zone")
    func respectsTimeZone() throws {
        let date = Date(timeIntervalSince1970: 1_781_015_520)
        let tokyo = try #require(TimeZone(identifier: "Asia/Tokyo"))
        let described = DateTimeDescriber.describe(date, timeZone: tokyo, locale: irishEnglish)
        #expect(described == "Tuesday, 9 June 2026, 23:32 (Asia/Tokyo)")
    }

    // #429: 375 read 13:55 and told the user "3 hours and 15 minutes until midnight".
    // The model quotes the arithmetic; it never does it.
    @Test("the reading carries time until midnight and tomorrow's date")
    func readingCarriesDerivedValues() {
        let date = Date(timeIntervalSince1970: 1_781_015_520) // 15:32 IST
        let reading = DateTimeDescriber.reading(date, timeZone: dublin, locale: irishEnglish)
        #expect(reading == """
        Tuesday, 9 June 2026, 15:32 (3:32 pm, Europe/Dublin)
        Only if asked: midnight is 8 hours and 28 minutes away, and tomorrow is Wednesday, 10 June.
        """)
    }

    @Test("until-midnight counts from the minute shown, not the seconds past it")
    func untilMidnightTruncatesSeconds() {
        let date = Date(timeIntervalSince1970: 1_781_015_520 + 45) // 15:32:45 IST
        let reading = DateTimeDescriber.reading(date, timeZone: dublin, locale: irishEnglish)
        #expect(reading.contains("midnight is 8 hours and 28 minutes away"))
    }

    @Test("a spring-forward day is 23 hours long")
    func untilMidnightOnDSTDay() {
        // 2026-03-29 00:30 GMT; Dublin jumps 01:00 → 02:00 later that night.
        let date = Date(timeIntervalSince1970: 1_774_744_200)
        let reading = DateTimeDescriber.reading(date, timeZone: dublin, locale: irishEnglish)
        #expect(reading.contains("midnight is 22 hours and 30 minutes away"))
        #expect(reading.contains("tomorrow is Monday, 30 March."))
    }

    @Test("a fall-back day is 25 hours long")
    func untilMidnightOnFallBackDay() {
        // 2026-10-25 00:30 IST (24 Oct 23:30 UTC); Dublin falls back 02:00 → 01:00 later that night.
        let date = Date(timeIntervalSince1970: 1_792_884_600)
        let reading = DateTimeDescriber.reading(date, timeZone: dublin, locale: irishEnglish)
        #expect(reading.hasPrefix("Sunday, 25 October 2026, 00:30 (12:30 am, Europe/Dublin)"))
        #expect(reading.contains("midnight is 24 hours and 30 minutes away"))
        #expect(reading.contains("tomorrow is Monday, 26 October."))
    }

    /// Kev's iPhone soak, 2026-11-29 (LFM3 as Pocket): handed "19:56" and "Until midnight: 4 hours and 4 minutes.",
    /// it said "just past seven-thirty" and "the feed runs until midnight", and recited midnight on every time ask.
    /// The reading now says the 12-hour time outright and fences the derived values as on-request.
    @Test("the reading names the 12-hour time beside the 24-hour one, and offers the derived values only if asked")
    func readingSaysTheTwelveHourTime() throws {
        let evening = Date(timeIntervalSince1970: 1_795_982_160) // 2026-11-29 19:56 GMT
        let reading = DateTimeDescriber.reading(evening, timeZone: dublin, locale: irishEnglish)
        #expect(reading.hasPrefix("Sunday, 29 November 2026, 19:56 (7:56 pm, Europe/Dublin)\n"))
        #expect(reading.contains("Only if asked: midnight is 4 hours and 4 minutes away"))
        #expect(!reading.contains("Until midnight"))
        // The 12-hour form is English whatever the locale, like the labels; the 24-hour line follows it.
        let german = DateTimeDescriber.reading(evening, timeZone: dublin, locale: Locale(identifier: "de_DE"))
        #expect(german.hasPrefix("Sonntag, 29 November 2026, 19:56 (7:56 pm, Europe/Dublin)"))
        let noon = try #require(Calendar(identifier: .gregorian).date(byAdding: .minute, value: -476, to: evening))
        #expect(DateTimeDescriber.reading(noon, timeZone: dublin, locale: irishEnglish).contains("12:00 pm"))
    }

    @Test("durations drop zero parts and use singulars")
    func durationWording() {
        #expect(DateTimeDescriber.duration(minutes: 1) == "1 minute")
        #expect(DateTimeDescriber.duration(minutes: 59) == "59 minutes")
        #expect(DateTimeDescriber.duration(minutes: 60) == "1 hour")
        #expect(DateTimeDescriber.duration(minutes: 61) == "1 hour and 1 minute")
        #expect(DateTimeDescriber.duration(minutes: 1440) == "24 hours")
    }
}

struct DateTimeToolTests {
    @Test("returns the described injected now and ignores the argument")
    func returnsDescribedNow() async throws {
        let fixedNow = Date(timeIntervalSince1970: 1_781_015_520)
        let tool = try DateTimeTool(
            now: { fixedNow },
            timeZone: #require(TimeZone(identifier: "Europe/Dublin")),
            locale: Locale(identifier: "en_IE")
        )
        let result = try await tool.execute(input: ["query": "whatever"])
        #expect(result.output.hasPrefix("Tuesday, 9 June 2026, 15:32 (3:32 pm, Europe/Dublin)\n"))
        #expect(result.output.contains("midnight is 8 hours and 28 minutes away"))
    }

    @Test("declares the agent-facing contract")
    func declaresContract() {
        let tool = DateTimeTool()
        #expect(tool.name == "datetime")
        #expect(!tool.description.isEmpty)
        #expect(tool.parameters.count == 1)
    }
}
