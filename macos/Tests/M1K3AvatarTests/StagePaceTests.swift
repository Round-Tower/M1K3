//
//  StagePaceTests.swift
//  M1K3AvatarTests
//
//  Signed: Kev + claude-opus-5-6, 2026-12-29, Confidence 0.8. Prior: none (new file).
//

import Foundation
@testable import M1K3Avatar
import Testing

struct StagePaceTests {
    private func defaults(_ own: Bool? = nil) throws -> UserDefaults {
        let name = "stage-pace-\(UUID().uuidString)"
        let store = try #require(UserDefaults(suiteName: name))
        if let own { store.set(own, forKey: "companionOwnPace") }
        return store
    }

    @Test("a creature behind a chat draws at 30, one being turned at 60")
    func rates() {
        #expect(StagePace.rate(turning: false) == 30)
        #expect(StagePace.rate(turning: true) == 60)
    }

    @Test("only the fox that carries its own light draws at our pace")
    func suitsThePaintedFoxOnly() throws {
        let store = try defaults()
        #expect(StagePace.suits(.phosphorFox, paint: .off, tube: false, defaults: store))
        #expect(StagePace.suits(.phosphorFox, paint: .phosphor, tube: false, defaults: store))
        #expect(!StagePace.suits(.phosphorFox, paint: .cel, tube: false, defaults: store))
        #expect(!StagePace.suits(.phosphorFox, paint: .tube, tube: true, defaults: store))
        #expect(!StagePace.suits(.fox, paint: .off, tube: false, defaults: store))
        #expect(try !StagePace.suits(.phosphorFox, paint: .off, tube: false, defaults: defaults(false)))
        // As a launch argument it is text.
        store.set("NO", forKey: "companionOwnPace")
        #expect(!StagePace.suits(.phosphorFox, paint: .off, tube: false, defaults: store))
    }

    @Test("a parked creature draws long enough for its glow to fade right out, even at the turning rate")
    func settleOutlastsTheGlow() {
        let fade = Double(SpeakingGlow.rampSteps) * (SpeakingGlow.rampInterval / .seconds(1))
        #expect(Double(StagePace.settle) / Double(StagePace.turning) > fade)
    }
}
