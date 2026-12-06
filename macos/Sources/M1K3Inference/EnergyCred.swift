//
//  EnergyCred.swift
//  M1K3Inference
//
//  What the energy row in Settings may say (#696 Phase 3, the surface): the ledger's priced days as
//  watt-hours, a 30-day series, and the Mac the rates were measured on. Rule zero of #696 holds:
//  measure, never quote. Every figure here is the ledger's own estimate from rates measured on one
//  named Mac, rounded to what a ±10 % rate can carry, and no surface passes it off as the user's own.
//
//  Signed: Kev + claude-opus-5.5, 2026-12-06, Confidence 0.85 (Kev: "Let's continue with the creds next
//  pal, all sounds good"; the receipt, not cloud credit, was his pick of my two options). Prior: none (new file).
//

import Foundation

public enum EnergyCred {
    /// Joules as watt-hours to two significant figures: the rates are good to about ±10 %, so a third
    /// figure would claim a precision the receipts don't have. Nothing, or a broken number, is 0.
    public static func wattHours(joules: Double) -> Double {
        let value = joules / 3600
        // `isNormal` also turns away an underflow, whose scale would be infinite and the result NaN.
        guard value.isNormal, value > 0 else { return 0 }
        let scale = pow(10, 1 - floor(log10(value)))
        return (value * scale).rounded() / scale
    }

    /// The priced joules of each of the `count` days ending on `today`, oldest first. A day the ledger
    /// holds nothing for is 0, and a day older than the window is left out.
    public static func dailyJoules(
        days: [DailyEnergyRollup],
        endingOn today: Date,
        count: Int = 30, // EnergyLedger.historyCap, which is main-actor isolated
        calendar: Calendar = .current,
        price: (DailyEnergyRollup) -> PricedEnergy
    ) -> [Double] {
        let last = calendar.startOfDay(for: today)
        return (0 ..< max(0, count)).reversed().map { back in
            guard let date = calendar.date(byAdding: .day, value: -back, to: last) else { return 0 }
            // Every rollup on that date: after a time-zone change the ledger can hold two for one date.
            return days.filter { calendar.isDate($0.day, inSameDayAs: date) }.reduce(0) { $0 + price($1).joules }
        }
    }

    /// The last `count` days at a glance, for the Settings row.
    public struct Window: Sendable, Equatable {
        /// Priced joules a day, oldest first.
        public let series: [Double]
        public let joules: Double
        /// Generations in the window that no rate prices (Pocket, an audition). Mini never reports at all.
        public let unpricedGenerations: Int
        /// Days with any priced work.
        public let daysUsed: Int
        public let peakJoules: Double
    }

    public static func window(
        days: [DailyEnergyRollup],
        endingOn today: Date,
        count: Int = 30,
        calendar: Calendar = .current,
        price: (DailyEnergyRollup) -> PricedEnergy
    ) -> Window {
        let series = dailyJoules(days: days, endingOn: today, count: count, calendar: calendar, price: price)
        let last = calendar.startOfDay(for: today)
        let first = calendar.date(byAdding: .day, value: -(max(1, count) - 1), to: last) ?? last
        let unpriced = days.filter { (first ... last).contains(calendar.startOfDay(for: $0.day)) }
            .reduce(0) { $0 + price($1).unpricedGenerations }
        return Window(
            series: series,
            joules: series.reduce(0, +),
            unpricedGenerations: unpriced,
            daysUsed: series.filter { $0 > 0 }.count,
            peakJoules: series.max() ?? 0
        )
    }

    /// The Macs the shipped rates were measured on, for the footnote that says whose figures they are.
    public static var measuredOn: [String] {
        Array(Set(BrainTier.allCases.compactMap { EnergyCoefficients.rate(for: $0)?.measuredOn })).sorted()
    }
}
