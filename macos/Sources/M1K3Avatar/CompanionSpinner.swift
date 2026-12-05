//
//  CompanionSpinner.swift
//  M1K3Avatar
//
//  The finger's side of the companion's turntable (`CompanionSpin`): a drag writes it, the
//  view that shows the creature turns it by it a frame at a time. One surface's spinner may
//  be shown by two views in turn (the iPhone chat's hero and its backdrop), so a view
//  `attach`es on appear and `detach`es on leaving, and only the view that holds it can let it
//  go. Main-actor only, so it needs no locking.
//
//  Signed: Kev + claude-opus-5.5, 2026-12-05
//  Prior: none (new file). A port of Android's FoxSteer (#945); it began in the app target and
//  moved here in the pre-push review fold so its rules could be tested.
//  Context: the review found a touch could be saved up while no creature was shown and play
//  out later, and that the view's nudge closure kept the spinner and its scene alive.
//  Confidence: 0.85 (rules tested; the gesture that drives it is a device check).
//

@MainActor
public final class CompanionSpinner {
    public private(set) var spin = CompanionSpin()
    private var zoomPending = false
    private var owner: ObjectIdentifier?
    /// The holding view's nudge on a grab or a let-go: run its `update`, so the per-frame step starts.
    private var onChange: (() -> Void)?

    public init() {}

    /// Set by the holding view: a creature is loaded, shown and moving (not parked, not Reduce
    /// Motion). Otherwise a touch changes nothing, so it can't be saved up and play out later.
    public var accepting = false {
        didSet {
            guard !accepting, oldValue else { return }
            spin = CompanionSpin(degrees: spin.degrees)
            zoomPending = false
        }
    }

    /// Held, or still turning: the view keeps stepping.
    public var wantsFrames: Bool {
        spin.moving || spin.isHeld
    }

    /// A view showing the creature takes the spinner (the newest view wins), and is nudged
    /// once so it picks up any turn already in hand.
    public func attach(owner: ObjectIdentifier, onChange: @escaping () -> Void) {
        self.owner = owner
        self.onChange = onChange
        onChange()
    }

    /// The view is going: if it still holds the spinner, it lets go, stops accepting, and drops
    /// its nudge (which would keep it alive). A view that already handed over changes nothing.
    public func detach(owner: ObjectIdentifier) {
        guard owner == self.owner else { return }
        self.owner = nil
        onChange = nil
        if spin.isHeld { spin = spin.released(pointsPerSecond: 0) }
        accepting = false
    }

    public func grab() {
        guard accepting else { return }
        spin = spin.grabbed()
        onChange?()
    }

    public func drag(points: Float) {
        guard accepting else { return }
        spin = spin.dragged(by: points)
    }

    public func release(pointsPerSecond: Float) {
        guard accepting else { return }
        if CompanionSpin.isZoomies(pointsPerSecond: pointsPerSecond) { zoomPending = true }
        spin = spin.released(pointsPerSecond: pointsPerSecond)
        onChange?()
    }

    /// The gesture ended without an end (cancelled, the view went away): let go where it is.
    public func letGo() {
        guard spin.isHeld else { return }
        spin = spin.released(pointsPerSecond: 0)
        onChange?()
    }

    /// Straight back to the front, no turn (Reduce Motion came on with it turned away).
    public func faceFront() {
        spin = CompanionSpin()
        zoomPending = false
    }

    public func advance(seconds: Float) {
        spin = spin.advanced(by: seconds)
    }

    /// Whether a hard flick asked for zoomies since the last frame; asking clears it.
    public func takeZoom() -> Bool {
        defer { zoomPending = false }
        return zoomPending
    }
}
