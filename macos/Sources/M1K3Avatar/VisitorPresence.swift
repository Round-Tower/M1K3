//
//  VisitorPresence.swift
//  M1K3Avatar
//
//  Pure state and glyph-swarm geometry for visible MCP / Brain-at-Home visitors
//  beside the companion (#721). Mirrors `InferencePhosphor.ingestVisitor`'s
//  structural privacy boundary: `VisitorSwarm.motes` takes only a `UInt64` seed,
//  elapsed time, and count — never prompt or argument text — and emits marks
//  exclusively from `InferencePhosphor.glyphAlphabet`.
//
//  Signed: Kev + antigravity, 2026-12-27, Confidence 0.9 (pure geometry +
//  structural privacy pinned by unit tests; on-screen feel in QA_2_0.md).
//  Prior: Unknown
//

import Foundation

public struct VisitorMote: Equatable, Sendable {
    public let index: Int
    public let glyph: Character
    /// Normalized offset around the visitor anchor (`-1...1`).
    public let x: Double
    public let y: Double
    public let opacity: Double
    public let scale: Double

    public init(index: Int, glyph: Character, x: Double, y: Double, opacity: Double, scale: Double) {
        self.index = index
        self.glyph = glyph
        self.x = x
        self.y = y
        self.opacity = opacity
        self.scale = scale
    }
}

public struct VisitorVisitState: Equatable, Sendable {
    public static let maxLabelLength = 24

    public let activeCount: Int
    public let seed: UInt64
    /// Optional client label declared by the visitor (e.g. "Claude Code").
    public let clientLabel: String?

    public init(activeCount: Int, seed: UInt64, clientLabel: String?) {
        self.activeCount = activeCount
        self.seed = seed
        self.clientLabel = clientLabel
    }

    public static func sanitizeLabel(_ raw: String?) -> String? {
        guard let raw else { return nil }
        let collapsed = raw.split(whereSeparator: \.isWhitespace).joined(separator: " ")
        guard !collapsed.isEmpty else { return nil }
        guard collapsed.count > maxLabelLength else { return collapsed }
        return String(collapsed.prefix(maxLabelLength - 1)) + "…"
    }
}

public enum VisitorSwarm {
    /// Deterministic FNV-1a seed from an optional client label; leaves no text
    /// inside the swarm geometry.
    public static func seed(from clientName: String?) -> UInt64 {
        var hash: UInt64 = 0xCBF2_9CE4_8422_2325
        let bytes = (clientName ?? "visitor").utf8
        for byte in bytes {
            hash ^= UInt64(byte)
            hash &*= 0x0000_0100_0000_01B3
        }
        return hash == 0 ? 1 : hash
    }

    /// Deterministic orbiting glyph motes derived purely from `seed`, `time`,
    /// and `count`. Output glyphs are guaranteed to belong to
    /// `InferencePhosphor.glyphAlphabet`.
    public static func motes(seed: UInt64, time: Double, count: Int = 8) -> [VisitorMote] {
        guard count > 0 else { return [] }
        let alphabet = InferencePhosphor.glyphAlphabet
        var state = seed == 0 ? 0x9E37_79B9_7F4A_7C15 : seed
        var result: [VisitorMote] = []
        result.reserveCapacity(count)

        for index in 0 ..< count {
            let r1 = nextUnit(&state)
            let r2 = nextUnit(&state)
            let r3 = nextUnit(&state)
            let glyphIndex = Int(nextRaw(&state) % UInt64(alphabet.count))

            let baseAngle = Double(index) / Double(count) * (.pi * 2) + r1 * 0.6
            let speed = 0.55 + r2 * 0.45
            let angle = baseAngle + time * speed
            let radius = 0.42 + r3 * 0.42
            let x = cos(angle) * radius
            let y = sin(angle) * radius * 0.72 + 0.14 * sin(time * (1.2 + r1) + Double(index))
            let shimmer = 0.5 + 0.5 * sin(time * 2.4 + Double(index) * 0.9 + r2 * 3.0)
            let opacity = 0.30 + 0.45 * shimmer
            let scale = 0.80 + 0.35 * shimmer

            result.append(
                VisitorMote(
                    index: index,
                    glyph: alphabet[glyphIndex],
                    x: min(max(x, -1), 1),
                    y: min(max(y, -1), 1),
                    opacity: opacity,
                    scale: scale
                )
            )
        }
        return result
    }

    private static func nextRaw(_ state: inout UInt64) -> UInt64 {
        state &+= 0x9E37_79B9_7F4A_7C15
        var z = state
        z = (z ^ (z >> 30)) &* 0xBF58_476D_1CE4_E5B9
        z = (z ^ (z >> 27)) &* 0x94D0_49BB_1331_11EB
        return z ^ (z >> 31)
    }

    private static func nextUnit(_ state: inout UInt64) -> Double {
        Double(nextRaw(&state) >> 11) / Double(1 << 53)
    }
}
