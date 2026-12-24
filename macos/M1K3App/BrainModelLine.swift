//
//  BrainModelLine.swift
//  M1K3App (Mac, iOS and visionOS)
//
//  The model behind each brain, on the brain rows: "Lil", then "Qwen3.5 4B · Alibaba". Hidden while store art is
//  captured. The names are `BrainModel` (M1K3Inference, tested).
//
//  Signed: Kev + claude-opus-5.5, 2026-12-06, Confidence 0.85 (the gate is the app targets' DEBUG flag; seen by
//  launching a Debug build). Prior: none (new file).
//  Review: Kev + claude-opus-5.6, 2026-12-24 — for everyone, not Debug builds only (Kev: "leaning in on the models we
//  support"): the readable name and maker replace the repo name. Confidence 0.85.
//  Review: Kev + claude-opus-5.6, 2026-12-24 (later) — `BrainCardWords`, one card's words for both shells, with the model
//  as the headline (Kev: "happy for you to overhaul the UI here"). Confidence 0.8.
//

import M1K3Inference
import M1K3Screengrab
import SwiftUI

/// The words on a brain card, the same on the Mac and the phone: the brain's name in the pixel face, the model as
/// the headline with its maker beside it, then what the brain is for.
struct BrainCardWords: View {
    let tier: BrainTier
    var quiet: Color = .readableSecondary

    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(tier.displayName).font(.custom(BundledFonts.pixelFamily, size: 15, relativeTo: .subheadline))
            if let model = tier.shownModel {
                // Side by side while they fit; the maker drops below at the large text sizes.
                ViewThatFits(in: .horizontal) {
                    HStack(alignment: .firstTextBaseline, spacing: 8) { names(model) }
                    VStack(alignment: .leading, spacing: 2) { names(model) }
                }
            }
            Text(tier.pitch)
                .font(.callout)
                .foregroundStyle(quiet)
                .multilineTextAlignment(.leading)
                .fixedSize(horizontal: false, vertical: true)
        }
    }

    @ViewBuilder
    private func names(_ model: BrainModel) -> some View {
        Text(verbatim: model.name).font(.title3.weight(.semibold))
        if let maker = model.maker {
            Text(verbatim: maker).font(.callout).foregroundStyle(quiet)
        }
    }
}

extension BrainTier {
    /// The model to show beside this brain, nil while store art is captured.
    var shownModel: BrainModel? {
        shownModel(capturingStoreArt: ScreengrabHarness.current.isActive)
    }

    /// The model and its maker on a line of their own, then `text`: a Settings row's second and third lines.
    func modelLine(above text: String) -> String {
        shownModel.map { $0.byline + "\n" + text } ?? text
    }

    /// A menu title with the model's name straight after the brain's own (`BrainTier.title(_:withModel:)`).
    func withModel(inTitle title: String) -> String {
        Self.title(title, withModel: shownModel?.name)
    }
}
