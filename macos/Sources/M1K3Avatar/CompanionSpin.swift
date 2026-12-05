//
//  CompanionSpin.swift
//  M1K3Avatar
//
//  The companion on a turntable: a sideways drag turns it with the finger, a flick
//  keeps it turning and slowing, and once it has been still for `returnAfterSeconds`
//  it turns back to face the person, the short way round. `degrees` is the turn away
//  from its resting three-quarter view. Distances are in points, so the feel is the
//  same on any screen. A value: the view keeps one and steps it a frame at a time.
//
//  Signed: Kev + claude-opus-5.5, 2026-12-05
//  Prior: none (new file). A port of Android's FoxSpin (#945), whose rules it keeps.
//  Context: Kev: "We'll need to port the new animations, and rotations over to iOS & Mac also!!"
//  Confidence: 0.8 on the rules (tested); degrees per point, friction and the return are
//  Android's numbers, and how they feel on an iPhone and a trackpad is a device check.
//

import Foundation

public struct CompanionSpin: Equatable, Sendable {
    public private(set) var degrees: Float
    public private(set) var velocity: Float
    public private(set) var isHeld: Bool
    private var stillFor: Float

    public init(degrees: Float = 0) {
        self.degrees = degrees
        velocity = 0
        isHeld = false
        stillFor = 0
    }

    /// Whether it still has turning to do, so the view keeps stepping it. A finger resting
    /// on it is not motion: each move of the finger turns it directly.
    public var moving: Bool {
        velocity != 0 || degrees != 0
    }

    /// The turn, as radians about the vertical.
    public var radians: Float {
        degrees * .pi / 180
    }

    /// A finger is down on it: it stops where it is.
    public func grabbed() -> CompanionSpin {
        var next = self
        next.isHeld = true
        next.velocity = 0
        next.stillFor = 0
        return next
    }

    /// The finger moved `points` sideways (right is positive).
    public func dragged(by points: Float) -> CompanionSpin {
        guard points.isFinite else { return self }
        var next = self
        next.degrees += points * Self.degreesPerPoint
        next.stillFor = 0
        return next
    }

    /// The finger lifted, moving `pointsPerSecond` sideways.
    public func released(pointsPerSecond: Float) -> CompanionSpin {
        var next = self
        next.isHeld = false
        next.stillFor = 0
        // A broken reading is no flick, and a wild one is capped: past about three turns a
        // second the frames alias and it seems to strobe or turn backwards.
        let cap = Self.maxDegreesPerSecond
        next.velocity = pointsPerSecond.isFinite
            ? Self.coast(min(max(pointsPerSecond * Self.degreesPerPoint, -cap), cap))
            : 0
        return next
    }

    /// One frame on.
    public func advanced(by seconds: Float) -> CompanionSpin {
        guard !isHeld else { return self }
        let dt = seconds.isFinite ? min(max(seconds, 0), Self.maxStepSeconds) : 0
        var next = self
        if velocity != 0 {
            next.degrees = Self.wrap(degrees + velocity * dt)
            next.velocity = Self.coast(velocity * exp(-Self.frictionPerSecond * dt))
            next.stillFor = 0
            return next
        }
        guard degrees != 0 else { return self }
        next.stillFor = stillFor + dt
        guard next.stillFor >= Self.returnAfterSeconds else { return next }
        // Back to the front the short way: from 350 it goes on to 360, it does not unwind.
        let offset = Self.shortest(degrees) * exp(-Self.returnRatePerSecond * dt)
        next.degrees = abs(offset) < Self.snapDegrees ? 0 : Self.wrap(offset)
        return next
    }

    /// How far it turns per point of drag: a thumb's sweep across a phone is about a full turn.
    public static let degreesPerPoint: Float = 1
    /// The fastest turn a flick gives: three turns a second.
    public static let maxDegreesPerSecond: Float = 1080
    /// How quickly a flick dies away (per second, exponential).
    public static let frictionPerSecond: Float = 2.2
    /// Below this a coasting turn stops.
    public static let stopDegreesPerSecond: Float = 6
    /// Left still this long, it turns back to face the person.
    public static let returnAfterSeconds: Float = 4
    /// How quickly it turns back (per second, exponential).
    public static let returnRatePerSecond: Float = 2.5
    /// Close enough to the front to be there.
    public static let snapDegrees: Float = 0.5
    /// The longest step one frame may take: a stall or a return from the background turns it
    /// a tenth of a second's worth, not a leap.
    public static let maxStepSeconds: Float = 0.1
    /// A flick this fast (points a second) gets the zoomies.
    public static let zoomiesPointsPerSecond: Float = 2500

    public static func isZoomies(pointsPerSecond: Float) -> Bool {
        pointsPerSecond.isFinite && abs(pointsPerSecond) > zoomiesPointsPerSecond
    }

    private static func coast(_ v: Float) -> Float {
        abs(v) < stopDegreesPerSecond ? 0 : v
    }

    /// Into [0, 360).
    private static func wrap(_ d: Float) -> Float {
        let r = d.truncatingRemainder(dividingBy: 360)
        return r < 0 ? r + 360 : r
    }

    /// The same turn as an offset in (-180, 180].
    private static func shortest(_ d: Float) -> Float {
        let w = wrap(d)
        return w > 180 ? w - 360 : w
    }
}
