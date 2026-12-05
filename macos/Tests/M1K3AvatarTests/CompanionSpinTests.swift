//
//  CompanionSpinTests.swift
//  M1K3AvatarTests
//
//  Signed: Kev + claude-opus-5.5, 2026-12-05
//  Prior: none (new file). The cases are Android's FoxSpinTest, ported (#945).
//  Context: Kev: "We'll need to port the new animations, and rotations over to iOS & Mac also!!"
//  Confidence: 0.8 on the rules; the feel (degrees per point, friction) is a device check.
//

import M1K3Avatar
import Testing

struct CompanionSpinTests {
    private func run(_ spin: CompanionSpin, for seconds: Float, step: Float = 1 / 60) -> CompanionSpin {
        var s = spin
        var t: Float = 0
        while t < seconds {
            s = s.advanced(by: step)
            t += step
        }
        return s
    }

    @Test("a drag turns the companion with the finger")
    func dragTurns() {
        let spun = CompanionSpin().grabbed().dragged(by: 100)
        #expect(abs(spun.degrees - 100 * CompanionSpin.degreesPerPoint) < 1e-3)
    }

    @Test("while held it stays where the finger put it")
    func heldStays() {
        let held = CompanionSpin().grabbed().dragged(by: 50)
        #expect(abs(run(held, for: 1).degrees - held.degrees) < 1e-3)
    }

    @Test("a flick keeps it turning, slowing to a stop")
    func flickCoasts() {
        let flicked = CompanionSpin().grabbed().released(pointsPerSecond: 600)
        let soon = run(flicked, for: 0.2)
        let later = run(soon, for: 1.5)
        #expect(soon.degrees > 0)
        #expect(later.degrees > soon.degrees) // still coasting
        #expect(abs(later.velocity) < abs(soon.velocity)) // slowing
        #expect(run(later, for: 3).velocity == 0) // stops
    }

    @Test("left alone it turns back to face the person")
    func returnsToFront() {
        let turned = CompanionSpin().grabbed().dragged(by: 200).released(pointsPerSecond: 0)
        let back = run(turned, for: CompanionSpin.returnAfterSeconds + 3)
        #expect(back.degrees == 0)
        #expect(!back.moving)
    }

    @Test("it turns back the short way round")
    func shortWayRound() {
        // 350 degrees round is 10 short of facing front: it goes on 10, it does not unwind 350.
        let next = run(CompanionSpin(degrees: 350), for: CompanionSpin.returnAfterSeconds + 0.2)
        #expect(next.degrees > 350 || (0 ... 10).contains(next.degrees), "\(next.degrees)")
    }

    @Test("a front-facing, still companion asks for no frames; a finger resting on it neither")
    func stillAsksForNothing() {
        #expect(!CompanionSpin().moving)
        #expect(!CompanionSpin().grabbed().moving)
        #expect(CompanionSpin().grabbed().isHeld)
        #expect(CompanionSpin(degrees: 30).moving) // it still has to turn back
    }

    @Test("a flick is capped, so a wild one turns fast but never strobes")
    func flickCapped() {
        let cap = CompanionSpin.maxDegreesPerSecond
        #expect(CompanionSpin().grabbed().released(pointsPerSecond: 50000).velocity == cap)
        #expect(CompanionSpin().grabbed().released(pointsPerSecond: -50000).velocity == -cap)
    }

    @Test("a broken reading from the finger is ignored")
    func brokenReadingIgnored() {
        let spin = CompanionSpin().grabbed().dragged(by: .nan).released(pointsPerSecond: .infinity)
        #expect(spin.degrees == 0)
        #expect(spin.velocity == 0)
        #expect(!spin.moving)
        #expect(!run(CompanionSpin(), for: 1, step: .nan).moving) // a broken frame time moves nothing
    }

    @Test("a long drag backwards still turns back the short way")
    func longDragBackwards() {
        let back = CompanionSpin().grabbed()
            .dragged(by: -400 / CompanionSpin.degreesPerPoint)
            .released(pointsPerSecond: 0)
        // -400 degrees is 40 short of the front, the other way round.
        let next = run(back, for: CompanionSpin.returnAfterSeconds + 0.2)
        #expect((320 ... 360).contains(next.degrees), "\(next.degrees)")
        #expect(run(back, for: CompanionSpin.returnAfterSeconds + 5).degrees == 0)
    }

    @Test("only a hard flick is zoomies")
    func zoomies() {
        #expect(CompanionSpin.isZoomies(pointsPerSecond: CompanionSpin.zoomiesPointsPerSecond + 1))
        #expect(CompanionSpin.isZoomies(pointsPerSecond: -CompanionSpin.zoomiesPointsPerSecond - 1))
        #expect(!CompanionSpin.isZoomies(pointsPerSecond: 300))
        #expect(!CompanionSpin.isZoomies(pointsPerSecond: .nan))
    }

    @Test("a long frame (a stall, a return from the background) moves it no more than a tenth of a second")
    func longFrameClamped() {
        let flicked = CompanionSpin().grabbed().released(pointsPerSecond: 600)
        let stalled = flicked.advanced(by: 5)
        #expect(abs(stalled.degrees - flicked.advanced(by: CompanionSpin.maxStepSeconds).degrees) < 1e-3)
    }

    @Test("the turn as radians about the vertical, for the view")
    func radians() {
        #expect(abs(CompanionSpin(degrees: 180).radians - .pi) < 1e-5)
    }
}
