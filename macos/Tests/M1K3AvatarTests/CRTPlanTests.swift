//
//  CRTPlanTests.swift
//  M1K3AvatarTests
//
//  Signed: Kev + claude-opus-5-6, 2026-12-29, Confidence 0.85. Prior: none (new file).
//

import Foundation
import M1K3Avatar
import Testing

struct CRTPlanTests {
    @Test("the band crosses the whole surface and leaves it, at 26 points a second")
    func band() {
        #expect(CRTPlan.bandTravel(height: 800) == 940)
        #expect(abs(CRTPlan.bandSeconds(height: 800) - 36.15) < 0.01)
    }

    @Test("the lines breathe 8% either side of the middle, on the old beat")
    func breath() {
        #expect(abs(CRTPlan.faintest - 0.92 / 1.08) < 0.0001)
        #expect(abs(CRTPlan.halfBreath * 2 - 2 * Double.pi / 1.7) < 0.0001)
    }
}
