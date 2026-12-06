//
//  EnergyReceiptSection.swift
//  M1K3iOSApp
//
//  Settings ▸ Energy on the iPhone and iPad (#696 Phase 3). The Mac shows a measured estimate; a
//  phone can't: iOS gives an app no reading of its own energy, and the Mac's rates (one M1 Max) are not
//  a phone's. Rule zero of #696 is "measure, never quote", so this section shows no number. It says
//  where the work happens instead, and points answers the paired Mac gave (Brain at Home) to the Mac's
//  own Energy section, which records them (the serving Mac's ledger, ENERGY_MEASUREMENT.md).
//  The word is "energy", never "eco" (Kev, 2026-11-22). Pocket shows as Mini here, so Mini and Lil.
//
//  Signed: Kev + claude-opus-5.5, 2026-12-06, Confidence 0.8 (Kev: "Let's continue with the creds next
//  pal, all sounds good"; the copy is verify-by-eye). Prior: none (new file).
//

import SwiftUI

struct EnergyReceiptSection: View {
    @Environment(AppCore.self) private var core

    var body: some View {
        Section {
            Label {
                Text(String(
                    localized: "Mini and Lil write their answers on this device's own chip, not in a data centre.",
                    comment: "Settings, Energy. Mini and Lil are the brains' names; keep them as they are."
                ))
            } icon: {
                Image(systemName: "powerplug")
            }
        } header: {
            Text("Energy")
        } footer: {
            VStack(alignment: .leading, spacing: 6) {
                // "This device", not "iOS": visionOS builds this file too (the MobileShell sweep).
                Text(String(
                    localized: "This device doesn't let an app measure its own energy use, so M1K3 shows no figure here rather than a guess.",
                    comment: "Settings, Energy footer: why the phone shows no energy number."
                ))
                if core.homeBrain != nil {
                    // Only Lil and Big are priced on the Mac: Mini never reports, Pocket has no rate.
                    Text(String(
                        localized: "Answers your Mac gives this device with Lil or Big are counted on the Mac, in Settings ▸ M1K3 ▸ Energy.",
                        comment: "Settings, Energy footer, with a Mac paired. Lil, Big and M1K3 are names; keep them."
                    ))
                }
            }
        }
    }
}
