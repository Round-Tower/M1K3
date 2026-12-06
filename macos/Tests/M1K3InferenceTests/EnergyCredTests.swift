//
//  EnergyCredTests.swift
//  M1K3InferenceTests
//
//  Pins what the Settings energy row may say (#696 Phase 3): watt-hours to two significant
//  figures, the 30-day series with empty days as zero, and whose Mac the rates came from.
//
//  Signed: Kev + claude-opus-5.5, 2026-12-06, Confidence 0.85 (Kev: "Let's continue with the creds
//  next pal, all sounds good"). Prior: none (new file).
//

import Foundation
@testable import M1K3Inference
import Testing

struct EnergyCredTests {
    private var calendar: Calendar {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(identifier: "UTC")!
        return calendar
    }

    private func day(_ offset: Int, from base: Date) -> Date {
        calendar.date(byAdding: .day, value: offset, to: calendar.startOfDay(for: base))!
    }

    @Test("watt-hours keep two significant figures, as far as a ±10 % rate can be trusted")
    func wattHours() {
        #expect(EnergyCred.wattHours(joules: 3600) == 1)
        #expect(EnergyCred.wattHours(joules: 3312) == 0.92) // 0.92 Wh
        #expect(EnergyCred.wattHours(joules: 115) == 0.032) // one Lil answer
        #expect(EnergyCred.wattHours(joules: 45000) == 13) // 12.5 rounds to 13
        #expect(EnergyCred.wattHours(joules: 0) == 0)
        #expect(EnergyCred.wattHours(joules: -5) == 0)
        #expect(EnergyCred.wattHours(joules: .nan) == 0)
        // So small it underflows: still 0, never NaN.
        #expect(EnergyCred.wattHours(joules: .leastNonzeroMagnitude) == 0)
    }

    @Test("the window sums the series, counts unpriced generations across all its days, and finds the busiest day")
    func window() {
        let today = Date(timeIntervalSince1970: 1_796_000_000)
        var yesterday = DailyEnergyRollup(day: day(-1, from: today))
        yesterday.add(tier: .lil, prefillTokens: 1000, decodeTokens: 100)
        yesterday.add(tier: .pocket, prefillTokens: 10, decodeTokens: 10) // no receipt: unpriced
        var tenAgo = DailyEnergyRollup(day: day(-10, from: today))
        tenAgo.addUnattributed() // an audition: unpriced
        let price: (DailyEnergyRollup) -> PricedEnergy = { $0.priced(by: EnergyCoefficients.rate(for:)) }
        let window = EnergyCred.window(days: [tenAgo, yesterday], endingOn: today, calendar: calendar, price: price)
        #expect(window.series.count == 30)
        #expect(window.joules == price(yesterday).joules)
        #expect(window.unpricedGenerations == 2)
        #expect(window.daysUsed == 1) // a day with only unpriced work adds no bar
        #expect(window.peakJoules == price(yesterday).joules)
    }

    @Test("a time-zone change can leave two rollups on one date: the day adds both")
    func twoRollupsOneDate() throws {
        var dublin = Calendar(identifier: .gregorian)
        dublin.timeZone = try #require(TimeZone(identifier: "Europe/Dublin"))
        let today = Date(timeIntervalSince1970: 1_796_000_000)
        let start = dublin.startOfDay(for: today)
        var before = DailyEnergyRollup(day: start)
        before.add(tier: .lil, prefillTokens: 100, decodeTokens: 10)
        // Recorded before the Mac moved an hour east: that zone's midnight reads 01:00 here, the same date.
        var after = DailyEnergyRollup(day: start.addingTimeInterval(3600))
        after.add(tier: .lil, prefillTokens: 100, decodeTokens: 10)
        let price: (DailyEnergyRollup) -> PricedEnergy = { $0.priced(by: EnergyCoefficients.rate(for:)) }
        let series = EnergyCred.dailyJoules(days: [after, before], endingOn: today, count: 1, calendar: dublin, price: price)
        #expect(series == [price(before).joules + price(after).joules])
    }

    @Test("the series steps back by calendar days across a clock change")
    func acrossClockChange() throws {
        var dublin = Calendar(identifier: .gregorian)
        dublin.timeZone = try #require(TimeZone(identifier: "Europe/Dublin"))
        // 2027-03-29, the day after the clocks go forward.
        let today = try #require(dublin.date(from: DateComponents(year: 2027, month: 3, day: 29, hour: 12)))
        var beforeChange = try DailyEnergyRollup(day: #require(dublin.date(from: DateComponents(year: 2027, month: 3, day: 27))))
        beforeChange.add(tier: .lil, prefillTokens: 100, decodeTokens: 10)
        let price: (DailyEnergyRollup) -> PricedEnergy = { $0.priced(by: EnergyCoefficients.rate(for:)) }
        let series = EnergyCred.dailyJoules(days: [beforeChange], endingOn: today, count: 3, calendar: dublin, price: price)
        #expect(series == [price(beforeChange).joules, 0, 0])
    }

    @Test("the series covers the last N days oldest first, a day with nothing recorded as zero")
    func dailySeries() {
        let today = Date(timeIntervalSince1970: 1_796_000_000)
        var yesterday = DailyEnergyRollup(day: day(-1, from: today))
        yesterday.add(tier: .lil, prefillTokens: 1000, decodeTokens: 100)
        var fourAgo = DailyEnergyRollup(day: day(-4, from: today))
        fourAgo.add(tier: .big, prefillTokens: 100, decodeTokens: 10)
        let series = EnergyCred.dailyJoules(
            days: [fourAgo, yesterday], endingOn: today, count: 5, calendar: calendar,
            price: { $0.priced(by: EnergyCoefficients.rate(for:)) }
        )
        #expect(series.count == 5)
        #expect(series[0] == fourAgo.priced(by: EnergyCoefficients.rate(for:)).joules)
        #expect(series[1] == 0 && series[2] == 0)
        #expect(series[3] == yesterday.priced(by: EnergyCoefficients.rate(for:)).joules)
        #expect(series[4] == 0) // today, nothing yet
        // A day older than the window is left out.
        let short = EnergyCred.dailyJoules(
            days: [fourAgo, yesterday], endingOn: today, count: 2, calendar: calendar,
            price: { $0.priced(by: EnergyCoefficients.rate(for:)) }
        )
        #expect(short == [series[3], 0])
    }

    @Test("the rates name the one Mac they were measured on, so no surface passes them off as the user's")
    func measuredOn() {
        #expect(EnergyCred.measuredOn == ["Apple M1 Max, 64 GB"])
    }
}
