//
//  NotchHUDWindow.swift
//  M1K3App
//
//  The floating narration pill: a borderless, click-through NSWindow hung
//  from the screen's top edge (grown from the notch where there is one),
//  shown only while M1K3 is talking. Promoted from
//  scratch/jam-2026-08-31-2314/notch-hud.swift, where every constant here was
//  proven live against a ground-truth WindowServer probe before landing —
//  see NotchHUDController for the visibility/animation gotchas this carries.
//
//  Signed: Kev + claude-fable-5, 2026-09-01, Confidence 0.85 (window plumbing
//  is byte-for-byte the jam's proven config; the SwiftUI content underneath
//  is new — verify-by-launch per this repo's convention for RealityKit/AppKit
//  glue). Prior: the jam prototype, same session.
//  Review: Kev + claude-fable-5.1, 2026-09-12 — the root tracks window
//  visibility so the content can drop its RealityView while ordered out.
//  Confidence now 0.85.
//  Review: Kev + claude-fable-5.1, 2026-09-12 — `NotchHUDLayout.shape` (flat top, rounded bottom),
//  a zero gap under the menu bar and no hosting safe-area inset, so the panel hugs the notch.
//  Confidence 0.8.
//  Review: Kev + claude-opus-5, 2026-09-14 — the panel grew out of nothing: docked at
//  `visibleFrame.maxY` it hung BELOW the notch (Kev's screenshot). `NotchHUDPlacement` now puts the top
//  at the screen's top on a notched display, taller by the notch, content below it; the frame is
//  sized per screen and `constrainFrameRect` is a pass-through so AppKit can't push it under the
//  menu bar. Confidence 0.8 (verify-by-launch).
//  Review: Kev + claude-opus-5, 2026-09-14 — "needs a close / stop button": a non-activating NSPanel whose
//  hosting view accepts the first mouse; `panelHitRect` is what the controller's hover poll tests, so the
//  panel takes clicks only while the pointer is over it. Confidence 0.75 (verify-by-launch).
//  Review: Kev + claude-opus-5-5, 2026-09-27 — #406: `canHide = false`. The HUD ordering front in a
//  hidden app un-hid the whole app, so an MCP `speak` brought back hidden windows. Confidence 0.85.
//  Review: Kev + claude-opus-5.5, 2026-11-05 — off a notch the panel now hangs from the screen's top edge
//  (`NotchHUDPlacement`); the header, the level note and `targetOrigin`'s doc say so. The docked pill stays
//  click-through for life, so the menu bar under it still takes clicks. Confidence 0.8.
//  Review: Kev + claude-opus-5-6, 2026-12-27 — starts as not visible, so one fox is built when it shows, not three. Confidence 0.75, by eye still.
//

import AppKit
import M1K3Voice
import SwiftUI

/// Fixed layout — the SwiftUI root pins to this exact size (see
/// `NotchHUDContentView`) so `NSHostingView` has nothing to auto-resize the
/// window TO. Deriving from `contentView?.fittingSize` instead collapsed the
/// window to 0×0 in the jam: RealityKit/glassEffect content can report a
/// `.zero`-but-non-nil fitting size before it ever mounts on-screen.
/// Per-screen geometry the SwiftUI root reads: how tall the notch strip at
/// the top of the window is (0 when docked under a plain menu bar).
@MainActor @Observable
final class NotchHUDGeometry {
    var contentTopInset: CGFloat = 0
    var contentHeight: CGFloat = NotchHUDLayout.size.height
    /// The notch's width, so the panel can grow in from exactly the notch.
    var notchWidth: CGFloat = 0
    /// False while the panel is folded into the notch (before the grow-in,
    /// after the fold-out). Docked panels slide instead and stay true.
    var expanded = true
    /// The pointer is over the panel: the window takes clicks and shows the stop button.
    var hovered = false
    var growsFromNotch: Bool {
        contentTopInset > 0
    }
}

enum NotchHUDLayout {
    static let size = NSSize(width: 460, height: 110)
    static let avatarSize: CGFloat = 72
    static let horizontalPadding: CGFloat = 28
    static let interItemSpacing: CGFloat = 16
    static let textAreaWidth: CGFloat = size.width - horizontalPadding * 2 - avatarSize - interItemSpacing
    /// The HUD layout under a notch: a bigger creature centred over the line.
    /// Wide, because the creatures are long, not tall: the aspect-aware fit
    /// makes them bigger in a wide slot without clipping the walk cycle.
    static let hudAvatarSlot = CGSize(width: 200, height: 116)
    static let hudTextWidth: CGFloat = size.width - horizontalPadding * 2
    /// 4 top + 116 creature + 6 + ~17 line + 6 + ~13 caption + 14 bottom = 176, plus 2 pt slack.
    static let hudContentHeight: CGFloat = 178
    /// Flat top (meets the menu bar / notch), rounded bottom corners.
    static let shape = UnevenRoundedRectangle(
        topLeadingRadius: 0, bottomLeadingRadius: 28, bottomTrailingRadius: 28, topTrailingRadius: 0,
        style: .continuous
    )
}

@MainActor
final class NotchHUDWindow: NSPanel {
    let geometry = NotchHUDGeometry()

    init(env: AppEnvironment) {
        super.init(
            contentRect: NSRect(origin: .zero, size: NotchHUDLayout.size),
            // A non-activating panel: clicking the stop button must not pull
            // M1K3's windows to the front.
            styleMask: [.borderless, .nonactivatingPanel],
            backing: .buffered,
            defer: false
        )
        isOpaque = false
        backgroundColor = .clear
        hasShadow = true
        // Ordinary `.statusBar` level reads as BELOW the real system menu bar
        // when the window overlaps its screen rect — the OS paints the menu
        // bar over it (jam finding). The panel's top sits in the menu bar's rect
        // on every screen (grown from a notch, or hung from the top edge off one,
        // 2026-11-05), so `.screenSaver` is what keeps it on top.
        level = .screenSaver
        ignoresMouseEvents = true
        collectionBehavior = [.canJoinAllSpaces, .stationary, .fullScreenAuxiliary, .ignoresCycle]
        // Stays up while M1K3 is hidden (#406). A hideable panel ordered front un-hides its
        // whole app, so one MCP `speak` brought back every window the person had hidden
        // (reproduced with a bare NSPanel: hidden → visible; canHide = false → stays hidden).
        canHide = false
        isReleasedWhenClosed = false
        becomesKeyOnlyIfNeeded = true
        let hosting = FirstMouseHostingView(
            rootView: NotchHUDContentView(env: env, geometry: geometry)
                // Built off screen, sized and grown after: a fox mounted before AppKit calls the window visible is
                // thrown away (three were built in 0.3 s on Kev's Mac, 2026-12-27, and the last took 3 s to load).
                .trackWindowVisibility(initially: false)
        )
        // No safe-area inset: the hosting view must lay the panel out over
        // the WHOLE window or the flat top never meets the menu bar.
        hosting.safeAreaRegions = []
        contentView = hosting
        setContentSize(NotchHUDLayout.size)
        alphaValue = 0
    }

    /// Sizes the window for `screen` and returns where it shows: grown out of
    /// the notch on a notched display, hung from the screen's top edge otherwise
    /// (`NotchHUDPlacement`, unit-pinned).
    func targetOrigin(on screen: NSScreen) -> NSPoint {
        let placement = NotchHUDPlacement.place(
            panel: NotchHUDLayout.size,
            screenFrame: screen.frame,
            visibleFrame: screen.visibleFrame,
            notchHeight: screen.safeAreaInsets.top,
            notchedContentHeight: NotchHUDLayout.hudContentHeight
        )
        geometry.contentTopInset = placement.contentTopInset
        geometry.contentHeight = placement.contentHeight
        let sides = (screen.auxiliaryTopLeftArea?.width ?? 0) + (screen.auxiliaryTopRightArea?.width ?? 0)
        geometry.notchWidth = placement.growsFromNotch ? max(0, screen.frame.width - sides) : 0
        setContentSize(placement.frame.size)
        return placement.frame.origin
    }

    /// AppKit nudges a window that overlaps the menu bar back under it; the
    /// panel's top is meant to sit in the notch, so take the frame as given.
    /// The trade-off: no AppKit clamp at all, so every frame this window gets
    /// must come from `targetOrigin`/`hiddenOrigin` (which read the live screen).
    override func constrainFrameRect(_ frameRect: NSRect, to _: NSScreen?) -> NSRect {
        frameRect
    }

    /// The panel's clickable area in screen coordinates: everything below the
    /// notch strip (the strip itself stays click-through to the menu bar).
    var panelHitRect: NSRect {
        var rect = frame
        rect.size.height -= geometry.contentTopInset
        return rect
    }

    /// Parked just above the shown position — the entrance slides down into place.
    func hiddenOrigin(shownAt shown: NSPoint) -> NSPoint {
        NSPoint(x: shown.x, y: shown.y + frame.height + 24)
    }
}

/// The HUD's first click must land on the stop button, not merely focus the
/// (never-key) panel.
private final class FirstMouseHostingView<Content: View>: NSHostingView<Content> {
    override func acceptsFirstMouse(for _: NSEvent?) -> Bool {
        true
    }
}
