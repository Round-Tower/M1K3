//
//  BrainModelLine.swift
//  M1K3App (Mac, iOS and visionOS)
//
//  The model behind each brain, on the brain rows of a Debug build: "Lil · Qwen3.5-4B-MLX-4bit". Kev: "name
//  the models on each brain tier - at least in Debug so it's easy for me to see". A release build shows the
//  tier's own words only. The name itself is `BrainTier.modelName` (M1K3Inference, tested).
//
//  Signed: Kev + claude-opus-5.5, 2026-12-06, Confidence 0.85 (the gate is the app targets' DEBUG flag; seen by
//  launching a Debug build). Prior: none (new file).
//

import M1K3Inference
import M1K3Screengrab

extension BrainTier {
    /// The model's name in a Debug build, nil in a release and while store art is captured
    /// (`debugModelLine`, tested).
    var debugModelName: String? {
        #if DEBUG
            let debugBuild = true
        #else
            let debugBuild = false
        #endif
        return debugModelLine(debugBuild: debugBuild, capturingStoreArt: ScreengrabHarness.current.isActive)
    }

    /// `text` with the model's name after it in a Debug build; `text` alone in a release.
    func withDebugModel(_ text: String, separator: String = " · ") -> String {
        debugModelName.map { text + separator + $0 } ?? text
    }

    /// A menu title with the model's name straight after the brain's own (`BrainTier.title(_:withModel:)`).
    func withDebugModel(inTitle title: String) -> String {
        Self.title(title, withModel: debugModelName)
    }
}
