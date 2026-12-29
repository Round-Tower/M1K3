//
//  CRTPlan.swift
//  M1K3Avatar
//
//  The CRT pass's two movements as numbers, for whoever plays them: SwiftUI's clock on a phone, Core Animation on the Mac.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-29, Confidence 0.85 (the constants are `CRTOverlay`'s own, moved). Prior: CRTOverlay in
//  AvatarView.swift (Kev + claude-fable-5, 2026-06-11).
//

import Foundation

public enum CRTPlan {
    public static let bandHeight: Double = 70
    /// Points a second, downward.
    public static let bandSpeed: Double = 26
    /// The scanlines' strength swings this far either side of its middle.
    public static let breathe: Double = 0.08
    public static let breatheRate: Double = 1.7

    /// How far the band's top edge goes: from just above the frame to just below it.
    public static func bandTravel(height: Double) -> Double {
        height + bandHeight * 2
    }

    public static func bandSeconds(height: Double) -> Double {
        bandTravel(height: height) / bandSpeed
    }

    /// The scanline layer at its faintest: a layer can't pass 1, so the lines are drawn at their strongest and fade from there.
    public static let faintest = (1 - breathe) / (1 + breathe)

    /// Seconds from faintest to strongest.
    public static let halfBreath = Double.pi / breatheRate
}
