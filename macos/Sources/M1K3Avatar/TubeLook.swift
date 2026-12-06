//
//  TubeLook.swift
//  M1K3Avatar
//
//  The numbers behind the Tube skin (`CompanionShadingStyle.tube`): an old telly's glow over the
//  creature, as M1K3 for Android draws it (Filament bloom over the lattice, CrtOverlay on top).
//  The app runs it as a RealityKit post-process pass (TubeEffect.swift + Tube.metal): the bright
//  lattice bleeds into a solid glow, the picture greys to one phosphor, it flickers a little and
//  sweeps on when it first shows. The scanlines come from the house CRTOverlay, drawn stronger.
//  This file holds the maths a test can reach; the glow itself is verify-by-launch.
//
//  Every number can be overridden by a launch argument (`-tube.bloom 1.6`, read from
//  UserDefaults' argument domain), so the look is tuned on the device without a rebuild.
//
//  Signed: Kev + claude-opus-5.5, 2026-12-06, Confidence 0.7 (Kev: "C for sure! Both, and port it to
//  Mac also - and love the idea of Tube"). The house numbers are first guesses for the eye to
//  judge on the iPhone and Mac. Prior: none (new file).
//

import Foundation

public struct TubeLook: Equatable, Sendable {
    /// How much of the blurred bright pass is added back (Android: Filament bloom strength 0.55 over a hot
    /// exposure). The lattice is one-pixel wire, so a quarter-resolution average of it is dim: it takes
    /// a strong add and no threshold to glow (1.2 over 0.2 showed nothing on the iPhone, 2026-12-06).
    public var bloomStrength: Float
    /// The luminance a pixel must pass to glow; a soft knee above it.
    public var bloomThreshold: Float
    /// The blur's sigma, in quarter-resolution pixels.
    public var bloomRadius: Float
    /// Grey the picture to one white phosphor (Android's luminance channel mixer).
    public var monochrome: Bool
    /// The most the flicker dims a frame (0 = steady).
    public var flickerDepth: Float
    /// The power-on sweep's length (0 = the picture is simply there).
    public var powerOnSeconds: Double
    /// The CRT overlay's scanline strength over the tube (the house pass uses `BackdropInk`).
    public var scanlineOpacity: Double
    /// The rolling band's brightness over the tube (the house band is 0.05).
    public var bandOpacity: Double
    /// A faint light in the middle of the glass, so the black screen reads as a lit tube and the
    /// scanlines show on it. LINEAR light: Android's 8% is display-space, about 0.01 here; 0.06
    /// greyed the whole iPhone screen, and on the Mac even a faint one bands into rings on an
    /// 8-bit target (2026-12-06). Off by default; `-tube.glass 0.01` brings it back to judge.
    public var glassGlow: Float

    public init(
        bloomStrength: Float = 3.5,
        bloomThreshold: Float = 0,
        bloomRadius: Float = 4,
        monochrome: Bool = true,
        flickerDepth: Float = 0.035,
        powerOnSeconds: Double = 0.75,
        scanlineOpacity: Double = 0.38,
        bandOpacity: Double = 0.09,
        glassGlow: Float = 0
    ) {
        self.bloomStrength = bloomStrength
        self.bloomThreshold = bloomThreshold
        self.bloomRadius = bloomRadius
        self.monochrome = monochrome
        self.flickerDepth = flickerDepth
        self.powerOnSeconds = powerOnSeconds
        self.scanlineOpacity = scanlineOpacity
        self.bandOpacity = bandOpacity
        self.glassGlow = glassGlow
    }

    /// The wire fox's look: one-pixel lattice, so a strong add from no threshold.
    public static let house = TubeLook()

    /// A solid, painted creature's look (the Gecko, the Inkfish, the plain Fox): under the wire's
    /// numbers its whole body blew out into a white blob (the Gecko on the Mac, 2026-12-06), so only
    /// its bright parts glow, and gently. The scanlines, flicker and sweep are the same.
    public static let solid = TubeLook(bloomStrength: 1.0, bloomThreshold: 0.45, bloomRadius: 5)

    /// The base look for a creature: the wire fox glows hard, everything with a body glows softly.
    public static func base(for companion: CompanionSpec) -> TubeLook {
        companion == .phosphorFox ? .house : .solid
    }

    /// `base` with any `tube.*` overrides `value(for:)` supplies, clamped to sane ranges.
    /// Keys: tube.bloom, tube.threshold, tube.radius, tube.mono (0/1), tube.flicker, tube.poweron,
    /// tube.scan, tube.band, tube.glass.
    public init(overrides value: (String) -> Double?, base: TubeLook = .house) {
        var look = base
        /// NaN passes straight through min/max, so a non-finite number is no override at all.
        func read(_ key: String, _ range: ClosedRange<Double>) -> Double? {
            guard let raw = value(key), raw.isFinite else { return nil }
            return min(max(raw, range.lowerBound), range.upperBound)
        }
        if let v = read("tube.bloom", 0 ... 4) { look.bloomStrength = Float(v) }
        if let v = read("tube.threshold", 0 ... 0.95) { look.bloomThreshold = Float(v) }
        if let v = read("tube.radius", 0.5 ... 24) { look.bloomRadius = Float(v) }
        if let v = value("tube.mono"), v.isFinite { look.monochrome = v != 0 }
        if let v = read("tube.flicker", 0 ... 0.3) { look.flickerDepth = Float(v) }
        if let v = read("tube.poweron", 0 ... 5) { look.powerOnSeconds = v }
        if let v = read("tube.scan", 0 ... 1) { look.scanlineOpacity = v }
        if let v = read("tube.band", 0 ... 1) { look.bandOpacity = v }
        if let v = read("tube.glass", 0 ... 0.5) { look.glassGlow = Float(v) }
        self = look
    }

    /// The house look with the `tube.*` launch arguments in `defaults` (the argument domain hands
    /// them over as strings). A word, NaN or an unset key keeps the house number.
    public init(defaults: UserDefaults, base: TubeLook = .house) {
        self.init(overrides: { key in
            switch defaults.object(forKey: key) {
            case let number as NSNumber: number.doubleValue
            case let text as String: Double(text)
            default: nil
            }
        }, base: base)
    }

    /// Reduce Motion: the glow and the scanlines stay, nothing moves on its own.
    public var still: TubeLook {
        var look = self
        look.flickerDepth = 0
        look.powerOnSeconds = 0
        return look
    }

    /// How far the picture has swept on, 0 → 1, `elapsed` seconds after the tube first showed.
    /// Eased out: fast open, soft landing, like a tube warming.
    public func powerOn(elapsed: Double) -> Float {
        guard powerOnSeconds > 0 else { return 1 }
        let t = min(max(elapsed / powerOnSeconds, 0), 1)
        return Float(1 - (1 - t) * (1 - t) * (1 - t))
    }

    /// The frame's brightness under the flicker, in [1 − depth, 1]. Stepped at 30 Hz and hashed,
    /// so it reads as mains hum rather than a smooth pulse, and the same moment gives the same value.
    public func flicker(at time: Double) -> Float {
        guard flickerDepth > 0, let step = UInt64(exactly: max(0, time * 30).rounded(.down)) else { return 1 }
        var x = step &* 0x9E37_79B9_7F4A_7C15
        x ^= x >> 31
        x = x &* 0xBF58_476D_1CE4_E5B9
        x ^= x >> 29
        let unit = Float(x & 0xFFFF) / Float(0xFFFF)
        return 1 - flickerDepth * unit
    }
}

/// When the tube first showed, for the power-on sweep, in the scene's own time. If that time runs
/// backwards (the scene restarted), the sweep starts again rather than holding the picture shut.
public struct TubePowerOnClock: Sendable {
    private var start: Double?

    public init() {}

    /// Seconds since the first frame, never negative.
    public mutating func elapsed(at time: Double) -> Double {
        if let start, time >= start { return time - start }
        start = time
        return 0
    }
}
