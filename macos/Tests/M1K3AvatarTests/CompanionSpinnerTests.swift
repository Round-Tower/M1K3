//
//  CompanionSpinnerTests.swift
//  M1K3AvatarTests
//
//  Signed: Kev + claude-opus-5.5, 2026-12-05
//  Prior: none (new file).
//  Context: the pre-push review of the Apple turntable found a touch could be saved up while no
//  creature was shown and play out (zoomies included) when one came back, and that the view's
//  nudge closure kept the spinner and its scene alive after voice mode closed. These pin the rules.
//  Confidence: 0.85.
//

import M1K3Avatar
import Testing

@MainActor
struct CompanionSpinnerTests {
    private func live() -> (CompanionSpinner, ObjectIdentifier) {
        let spinner = CompanionSpinner()
        let owner = ObjectIdentifier(Owner())
        spinner.attach(owner: owner) {}
        spinner.accepting = true
        return (spinner, owner)
    }

    private final class Owner {}

    @Test("a touch while not accepting stores nothing and nudges nothing")
    func notAcceptingStoresNothing() {
        let spinner = CompanionSpinner()
        var nudges = 0
        spinner.attach(owner: ObjectIdentifier(Owner())) { nudges += 1 }
        spinner.grab()
        spinner.drag(points: 300)
        spinner.release(pointsPerSecond: 9000)
        #expect(!spinner.wantsFrames)
        #expect(!spinner.takeZoom())
        #expect(nudges == 1) // the attach's own nudge only
    }

    @Test("a grab and a let-go nudge the view; a move does not")
    func nudges() {
        let spinner = CompanionSpinner()
        var nudges = 0
        spinner.attach(owner: ObjectIdentifier(Owner())) { nudges += 1 }
        spinner.accepting = true
        nudges = 0
        spinner.grab()
        spinner.drag(points: 10)
        spinner.drag(points: 10)
        spinner.release(pointsPerSecond: 0)
        #expect(nudges == 2)
        #expect(spinner.spin.degrees == 20 * CompanionSpin.degreesPerPoint)
    }

    @Test("a hard flick asks for zoomies once")
    func zoomOnce() {
        let (spinner, _) = live()
        spinner.grab()
        spinner.release(pointsPerSecond: CompanionSpin.zoomiesPointsPerSecond + 1)
        #expect(spinner.takeZoom())
        #expect(!spinner.takeZoom())
    }

    @Test("no longer accepting: the flick and any zoomies are dropped, the angle is kept")
    func stopAccepting() {
        let (spinner, _) = live()
        spinner.grab()
        spinner.drag(points: 90)
        spinner.release(pointsPerSecond: 9000)
        spinner.accepting = false
        #expect(spinner.spin.velocity == 0)
        #expect(spinner.spin.degrees == 90 * CompanionSpin.degreesPerPoint)
        #expect(!spinner.takeZoom())
    }

    @Test("facing front: no angle, no turn, nothing to step")
    func faceFront() {
        let (spinner, _) = live()
        spinner.grab()
        spinner.drag(points: 90)
        spinner.faceFront()
        #expect(spinner.spin == CompanionSpin())
        #expect(!spinner.wantsFrames)
    }

    @Test("the view that leaves lets go of the spinner; a view that left after another took it changes nothing")
    func detachOnlyByOwner() {
        let spinner = CompanionSpinner()
        // Held alive, as a view's scene is: a freed object's identifier can be reused.
        let views = (Owner(), Owner())
        let backdrop = ObjectIdentifier(views.0)
        let hero = ObjectIdentifier(views.1)
        var heroNudges = 0
        spinner.attach(owner: backdrop) {}
        spinner.accepting = true
        spinner.attach(owner: hero) { heroNudges += 1 } // the hero appears before the backdrop goes
        spinner.detach(owner: backdrop)
        #expect(spinner.accepting) // still the hero's
        spinner.grab()
        #expect(heroNudges == 2) // its attach, then the grab
        spinner.detach(owner: hero)
        #expect(!spinner.accepting)
        #expect(!spinner.spin.isHeld) // let go where it is
        spinner.grab()
        #expect(heroNudges == 2) // nobody listening, nothing stored
        withExtendedLifetime(views) {}
    }
}
