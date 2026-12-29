//
//  StagePace.swift
//  M1K3Avatar
//
//  How often M1K3 draws its own companion (`CompanionStage` in the Mac app), and which companions it draws that way.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-29, Confidence 0.7 (30 is by eye on one Mac). Prior: none (new file).
//

import Foundation

public enum StagePace {
    /// Frames a second behind a chat.
    public static let resting: Float = 30
    /// While a hand turns the creature: it has to follow the pointer.
    public static let turning: Float = 60
    /// Frames drawn after a change to a parked creature, enough for a glow to fade out; then none.
    public static let settle = 20
    /// Frames handed to the GPU and not yet back, before one is skipped.
    public static let framesInFlight = 2
    /// Frames in a row that may fail before the creature goes back to a RealityView.
    public static let missesAllowed = 5
    /// The most one frame moves the clip on: a window hidden for an hour does not come back an hour later.
    public static let longestStep: Double = 0.1

    public static func rate(turning: Bool) -> Float {
        turning ? self.turning : resting
    }

    /// Only the Phosphor Fox, in the paints that carry their own light (its lattice, the phosphor), so it looks the same without
    /// Apple's room light. Cel is lit, and the Tube has its own pass. `-companionOwnPace NO` goes back to a RealityView.
    public static func suits(
        _ companion: CompanionSpec, paint: CompanionShadingStyle, tube: Bool, defaults: UserDefaults = .standard
    ) -> Bool {
        guard companion.id == CompanionSpec.phosphorFox.id, paint != .cel, !tube else { return false }
        // A launch argument arrives as the text "NO", which `bool(forKey:)` reads and a cast does not.
        return defaults.object(forKey: "companionOwnPace") == nil || defaults.bool(forKey: "companionOwnPace")
    }
}
