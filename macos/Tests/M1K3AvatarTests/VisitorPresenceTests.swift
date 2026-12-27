//
//  VisitorPresenceTests.swift
//  M1K3AvatarTests
//
//  Contract and structural-privacy tests for `VisitorSwarm` and
//  `VisitorVisitState` (#721).
//
//  Signed: Kev + antigravity, 2026-12-27, Confidence 0.9, Prior: Unknown
//

import M1K3Avatar
import Testing

struct VisitorPresenceTests {
    @Test("motes are deterministic, bounded, and drawn exclusively from glyphAlphabet")
    func swarmDeterminismAndGlyphPrivacy() {
        let allowed = Set(InferencePhosphor.glyphAlphabet)
        let seedA = VisitorSwarm.seed(from: "Claude Code")
        let seedB = VisitorSwarm.seed(from: "Other Agent")

        let first = VisitorSwarm.motes(seed: seedA, time: 1.5, count: 8)
        let repeatCall = VisitorSwarm.motes(seed: seedA, time: 1.5, count: 8)
        let moved = VisitorSwarm.motes(seed: seedA, time: 2.5, count: 8)
        let distinctClient = VisitorSwarm.motes(seed: seedB, time: 1.5, count: 8)

        #expect(first == repeatCall)
        #expect(first.count == 8)
        #expect(first != moved)
        #expect(first != distinctClient)
        #expect(VisitorSwarm.motes(seed: seedA, time: 0, count: 0).isEmpty)

        for mote in first + moved + distinctClient {
            #expect(allowed.contains(mote.glyph), "visitor mote glyph \(mote.glyph) left glyphAlphabet")
            #expect(mote.x >= -1 && mote.x <= 1)
            #expect(mote.y >= -1 && mote.y <= 1)
            #expect(mote.opacity > 0 && mote.opacity <= 1)
            #expect(mote.scale > 0)
        }
    }

    @Test("visitor client labels trim and cap cleanly without carrying arbitrary blanks")
    func labelSanitization() {
        #expect(VisitorVisitState.sanitizeLabel("  \n ") == nil)
        #expect(VisitorVisitState.sanitizeLabel("  Claude   Code ") == "Claude Code")
        let long = String(repeating: "x", count: VisitorVisitState.maxLabelLength + 10)
        let capped = VisitorVisitState.sanitizeLabel(long)
        #expect(capped?.count == VisitorVisitState.maxLabelLength)
        #expect(capped?.hasSuffix("…") == true)
    }
}
