//
//  TubeLookTests.swift
//  M1K3AvatarTests
//
//  Pins the Tube screen pass's pure numbers: the power-on ramp, the flicker's bounds, the
//  still look Reduce Motion gets, and the launch-argument overrides used to tune it by eye.
//  The glow itself is Metal and verify-by-launch.
//
//  Signed: Kev + claude-opus-5.5, 2026-12-06, Confidence 0.85 (pure maths; the on-screen look is
//  judged on the devices). Prior: none (new file).
//

import Foundation
import M1K3Avatar
import Testing

struct TubeLookTests {
    @Test("the house look glows, greys and flickers a little")
    func houseLook() {
        let look = TubeLook.house
        #expect(look.bloomStrength > 0)
        #expect(look.bloomThreshold >= 0 && look.bloomThreshold < 1)
        #expect(look.bloomRadius > 0)
        #expect(look.monochrome)
        #expect(look.flickerDepth > 0 && look.flickerDepth < 0.1)
        #expect(look.powerOnSeconds > 0)
        // The tube's scanlines are stronger than the house CRT pass (BackdropInk dark: 0.20).
        #expect(look.scanlineOpacity > 0.20 && look.scanlineOpacity < 1)
        // The lit glass is off: on the Mac it banded into rings, on the iPhone it greyed the screen.
        #expect(look.glassGlow == 0)
    }

    @Test("the wire fox glows hard; a solid creature glows softly, or its painted body blows out to a white blob")
    func lookPerCreature() {
        // The Gecko under the wire's numbers lost its shape on the Mac (2026-12-06).
        #expect(TubeLook.base(for: .phosphorFox) == .house)
        for spec in CompanionSpec.all where spec != .phosphorFox {
            #expect(TubeLook.base(for: spec) == .solid, "\(spec.id)")
        }
        #expect(TubeLook.solid.bloomStrength < TubeLook.house.bloomStrength)
        #expect(TubeLook.solid.bloomThreshold > TubeLook.house.bloomThreshold)
        // The rest of the tube is the same set.
        #expect(TubeLook.solid.scanlineOpacity == TubeLook.house.scanlineOpacity)
        #expect(TubeLook.solid.monochrome == TubeLook.house.monochrome)
    }

    @Test("overrides apply over whichever base the creature has")
    func overridesOverABase() {
        let tuned = TubeLook(overrides: { $0 == "tube.scan" ? 0.5 : nil }, base: .solid)
        #expect(tuned.scanlineOpacity == 0.5)
        #expect(tuned.bloomStrength == TubeLook.solid.bloomStrength)
    }

    @Test("power-on runs 0 → 1 over its duration, then holds")
    func powerOnRamp() {
        let look = TubeLook.house
        #expect(look.powerOn(elapsed: 0) == 0)
        #expect(look.powerOn(elapsed: -1) == 0)
        #expect(look.powerOn(elapsed: look.powerOnSeconds) == 1)
        #expect(look.powerOn(elapsed: 60) == 1)
        // Eased out: past halfway in value by half time, like a tube warming.
        #expect(look.powerOn(elapsed: look.powerOnSeconds / 2) > 0.5)
        var last: Float = 0
        for step in 1 ... 20 {
            let value = look.powerOn(elapsed: look.powerOnSeconds * Double(step) / 20)
            #expect(value >= last)
            last = value
        }
    }

    @Test("the flicker only ever dims, by at most its depth, and repeats for the same moment")
    func flickerBounds() {
        let look = TubeLook.house
        for tick in 0 ..< 600 {
            let time = Double(tick) / 60
            let value = look.flicker(at: time)
            #expect(value <= 1)
            #expect(value >= 1 - look.flickerDepth)
            #expect(value == look.flicker(at: time))
        }
        // It does flicker (not stuck at 1), and holds still within one 1/30 s step.
        let values = Set((0 ..< 600).map { look.flicker(at: Double($0) / 60) })
        #expect(values.count > 1)
        #expect(look.flicker(at: 1.0 / 30 + 0.001) == look.flicker(at: 2.0 / 30 - 0.001))
        // A clock that isn't a number never traps the render thread.
        #expect(look.flicker(at: .infinity) == 1)
        #expect(look.flicker(at: .nan) == 1)
    }

    @Test("the power-on clock restarts if scene time runs backwards, instead of holding the picture shut")
    func powerOnClock() {
        var clock = TubePowerOnClock()
        #expect(clock.elapsed(at: 1000) == 0)
        #expect(clock.elapsed(at: 1000.5) == 0.5)
        // The scene's time restarted: the sweep starts again from here, never a negative age.
        #expect(clock.elapsed(at: 2) == 0)
        #expect(clock.elapsed(at: 2.25) == 0.25)
    }

    @Test("Reduce Motion gets a still tube: the glow and scanlines stay, the flicker and power-on go")
    func stillLook() {
        let still = TubeLook.house.still
        #expect(still.flickerDepth == 0)
        #expect(still.powerOn(elapsed: 0) == 1)
        #expect(still.flicker(at: 1.234) == 1)
        #expect(still.bloomStrength == TubeLook.house.bloomStrength)
        #expect(still.scanlineOpacity == TubeLook.house.scanlineOpacity)
    }

    @Test("launch-argument overrides tune the look; unset or bad values keep the house numbers")
    func overrides() {
        let set: [String: String] = [
            "tube.bloom": "1.6", "tube.threshold": "0.1", "tube.radius": "9",
            "tube.mono": "0", "tube.flicker": "0.02", "tube.scan": "0.5", "tube.glass": "0.1",
        ]
        let tuned = TubeLook(overrides: { set[$0].flatMap(Double.init) })
        #expect(tuned.bloomStrength == 1.6)
        #expect(tuned.bloomThreshold == 0.1)
        #expect(tuned.bloomRadius == 9)
        #expect(tuned.monochrome == false)
        #expect(tuned.flickerDepth == 0.02)
        #expect(tuned.scanlineOpacity == 0.5)
        #expect(tuned.glassGlow == 0.1)

        #expect(TubeLook(overrides: { _ in nil }) == .house)
        // Out-of-range numbers are clamped, never trusted: a negative glow or a solid-black scanline.
        let wild = TubeLook(overrides: { key in key == "tube.bloom" ? -3 : key == "tube.scan" ? 7 : nil })
        #expect(wild.bloomStrength == 0)
        #expect(wild.scanlineOpacity == 1)
        // NaN slips through min/max, so it is refused outright.
        #expect(TubeLook(overrides: { $0 == "tube.bloom" ? .nan : nil }) == .house)
        #expect(TubeLook(overrides: { $0 == "tube.radius" ? .infinity : nil }) == .house)
    }

    @Test("the launch-argument reader: numbers are read, words and unset keys keep the house look")
    func defaultsAdapter() throws {
        let suite = "TubeLookTests.\(UUID().uuidString)"
        let defaults = try #require(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }
        #expect(TubeLook(defaults: defaults) == .house)
        // The argument domain hands a launch argument over as a String.
        defaults.set("2.5", forKey: "tube.bloom")
        defaults.set("abc", forKey: "tube.scan")
        defaults.set(0.02, forKey: "tube.flicker")
        defaults.set("nan", forKey: "tube.radius")
        let look = TubeLook(defaults: defaults)
        #expect(look.bloomStrength == 2.5)
        #expect(look.scanlineOpacity == TubeLook.house.scanlineOpacity)
        #expect(look.flickerDepth == 0.02)
        #expect(look.bloomRadius == TubeLook.house.bloomRadius)
    }
}
