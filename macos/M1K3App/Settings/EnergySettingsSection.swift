//
//  EnergySettingsSection.swift
//  M1K3App
//
//  Settings ▸ M1K3 ▸ Energy (#696 Phase 3): what M1K3's answers cost on this Mac, from the energy
//  ledger. Today and the last 30 days in watt-hours with a strip of the days, the Mac the rates were
//  measured on, what the figure leaves out (it is a floor; Mini never reports), and a line when answers in
//  the window weren't priced (Pocket has no receipt yet).
//  The numbers are EnergyCred's (M1K3Inference, tested). The word is "energy", never "eco" (Kev,
//  2026-11-22, positioning). The ledger keeps token counts per brain per day, never a word of a chat.
//
//  Own file: M1K3SettingsPane's Form is near the type-checker's budget.
//
//  Signed: Kev + claude-opus-5.5, 2026-12-06, Confidence 0.75 (Kev: "Let's continue with the creds next
//  pal, all sounds good"; the layout and copy are verify-by-eye). Prior: none (new file).
//

import Charts
import M1K3Inference
import SwiftUI

struct EnergySettingsSection: View {
    let ledger: EnergyLedger

    var body: some View {
        let window = EnergyCred.window(days: ledger.days, endingOn: Date(), price: ledger.priced)
        Section {
            LabeledContent(String(localized: "Today"), value: Self.wattHoursText(window.series.last ?? 0))
            LabeledContent(String(localized: "Last 30 days"), value: Self.wattHoursText(window.joules))
            if window.joules > 0 {
                strip(window)
            }
            if window.unpricedGenerations > 0 {
                Text(String(
                    localized: "Some answers in the last 30 days aren't counted: there's no measured rate yet for the brain that gave them.",
                    comment: "Settings, Energy section: answers from a brain with no measured energy rate (e.g. Pocket)."
                ))
                .font(.callout)
                .foregroundStyle(.readableSecondary)
            }
        } header: {
            SettingsHeader("Energy", systemImage: "powerplug")
        } footer: {
            Text(footnote)
                .font(.callout)
                .foregroundStyle(.readableSecondary)
        }
    }

    /// "about 0.92 Wh", or "Nothing yet" for an empty day. Two significant figures (EnergyCred).
    static func wattHoursText(_ joules: Double) -> String {
        let wattHours = EnergyCred.wattHours(joules: joules)
        guard wattHours > 0 else {
            return String(localized: "Nothing yet", comment: "Settings, Energy: no answers priced in this period.")
        }
        let number = wattHours.formatted(.number.precision(.significantDigits(1 ... 2)))
        return String(
            localized: "about \(number) Wh",
            comment: "Settings, Energy: an estimate in watt-hours, e.g. 'about 0.92 Wh'. Keep the unit Wh."
        )
    }

    /// What the figure covers and whose rates price it. The ledger is a floor: it counts writing
    /// answers, not reading documents or searching, and Mini (Apple's model) never reports at all.
    private var footnote: String {
        var lines = [String(
            localized: """
            Counts the energy of writing answers with Lil and Big, so the full cost is a little higher. \
            Mini runs Apple's own model, which doesn't report its work, so it isn't counted.
            """,
            comment: "Settings, Energy footer. Lil, Big and Mini are the brains' names; keep them as they are."
        )]
        if let mac = EnergyCred.measuredOn.first {
            lines.append(String(
                localized: "An estimate from rates measured on one Mac (\(mac)), so your Mac's figure may differ.",
                comment: "Settings, Energy footer. The placeholder is a Mac model, e.g. 'Apple M1 Max, 64 GB'."
            ))
        }
        lines.append(String(
            localized: "M1K3 keeps only how much work each brain did, never a word of your chats.",
            comment: "Settings, Energy footer: what the energy record stores."
        ))
        return lines.joined(separator: " ")
    }

    /// One bar a day, oldest on the left: the shape of the month, not a precise chart.
    private func strip(_ window: EnergyCred.Window) -> some View {
        Chart(Array(window.series.enumerated()), id: \.offset) { day in
            BarMark(
                x: .value(String(localized: "Day"), day.offset),
                y: .value(String(localized: "Watt-hours"), day.element / 3600)
            )
            .foregroundStyle(.tint)
        }
        .chartXAxis(.hidden)
        .chartYAxis(.hidden)
        .frame(height: 40)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(String(localized: "Energy each day for the last 30 days"))
        .accessibilityValue(String(
            localized: "Used on \(window.daysUsed) of 30 days. Busiest day: \(Self.wattHoursText(window.peakJoules)).",
            comment: "VoiceOver value for the Energy strip, e.g. 'Used on 12 of 30 days. Busiest day: about 0.4 Wh.'"
        ))
    }
}
