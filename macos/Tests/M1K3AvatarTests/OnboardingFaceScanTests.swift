//
//  OnboardingFaceScanTests.swift
//  M1K3AvatarTests
//
//  "Pick a face." at the largest text size: three fixed columns with one line each showed "Ph…", "Ink…",
//  "Sp…" and four more (seen on an iPhone 17e simulator, 2026-12-30). The view has no pure seam, so this
//  reads the shell file from disk, the ChatChromeScanTests idiom.
//
//  Signed: Kev + claude-sonnet-5-6, 2026-12-30, Confidence 0.6 (a coarse tripwire; the look is
//  verify-by-launch). Prior: none (new file).
//

import Foundation
import Testing

struct OnboardingFaceScanTests {
    @Test("the face picker gives a name room at the accessibility text sizes")
    func facesAreReadableAtLargeText() throws {
        let root = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
        let shell = root.appendingPathComponent("M1K3iOSApp/OnboardingScreen.swift")
        let source = try String(contentsOf: shell, encoding: .utf8)
        let step = try #require(source.components(separatedBy: "private var faceStep: some View {").dropFirst().first)
        #expect(step.contains("typeSize.isAccessibilitySize ? 300 : 110"), "one narrow column for every text size")
        #expect(step.contains(".lineLimit(typeSize.isAccessibilitySize ? nil : 1)"), "a long name is cut at one line")
    }
}
