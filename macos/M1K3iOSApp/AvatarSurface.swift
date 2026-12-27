//
//  AvatarSurface.swift
//  M1K3iOS / M1K3visionOS
//
//  Resolves the user's avatar choice to a concrete face — the procedural pixel
//  face or an opt-in 3D creature — so EVERY roomy avatar surface on the phone /
//  Vision Pro (the chat hero, the reactive backdrop, onboarding, the Settings
//  live preview) renders the SAME chosen companion. The iOS sibling of the Mac's
//  AvatarSurface: one place decides what the avatar is, every caller renders it.
//
//  The constellation renders on the iPad (2026-09-08) via the shell's own
//  MemoryConstellationCanvas; on a phone its sentinel still falls through to
//  the pixel face rather than showing an illegible scatter.
//
//  Signed: Kev + claude-opus-4-8, 2026-07-28, Confidence 0.8 (DRY selection +
//  compiles; the on-device creature render is verify-by-launch, same posture as
//  the rest of the shell — the simulator has no Metal). Prior: none (new file,
//  patterned on the Mac's AvatarSurface.swift).
//  Review: Kev + claude-fable-5.1, 2026-09-08 — the memory constellation renders here on the iPad (hit list
//  item 6); phones keep the pixel-face fallback. Confidence now 0.75 (device-owed).
//  Review: Kev + claude-fable-5.1, 2026-09-12 — the creature takes `CompanionAvatarView`'s `.fit` framing:
//  the camera is placed for the view's aspect (`CameraFit.distance`), so a portrait phone shows the whole
//  fox instead of clipping its head at both sides under the Mac window's fixed shot. Verify-by-launch (device).
//  Review: Kev + claude-opus-5, 2026-09-15 — `.fitWhole` (#312): the fit also backs off by half the creature's
//  depth, so the turned fox's nose and head stay in the chat hero and the companion tiles. Verify-by-launch.
//  Review: Kev + claude-opus-5.5, 2026-11-03 — iPhone Duo: the constellation is offered by SPACE, not idiom
//  (regular width AND height: the iPad, and the Duo opened). Folded, the same Duo is compact and falls back to
//  the pixel face, as a phone always did. Apple's resizability guidance; verify on the Duo simulator.
//  The same rule covers an iPad window gone compact (Slide Over, narrow Split View or Stage Manager): it shows
//  the pixel face like a phone, where the old idiom check kept the field, and the saved pick returns when the
//  window widens (pre-push review).
//  Review: Kev + claude-opus-5.5, 2026-11-03 — the constellation renders as a backdrop: an empty store is an
//  empty sky, not a placeholder over the starter chips.
//  Review: Kev + claude-opus-5.5, 2026-12-05 — the creature takes `paused` at last (the Mac's 09-12 follow-up, never done here: the voice
//  hero's Low Power / Reduce Motion stop and the backdrop's recede now park it), and `spinner` for the turntable.
//  Confidence 0.75 (the parked creature on the backdrop is a QA_2_0.md check).
//  Review: Kev + antigravity, 2026-12-27 — #721 overlays `AvatarPresenceOverlay` (with
//  `showsPocketCaption` opt-out for ChatBackdrop) and wakes on active beat/visit. Confidence 0.8.
//

import M1K3Avatar
import SwiftUI

struct AvatarSurface: View {
    let controller: AvatarController
    /// Freeze idle motion: the pixel face and the creature both park in place.
    var paused = false
    /// The turntable (`CompanionSpinner`), for a surface the person can turn. Nil: it doesn't turn.
    var spinner: CompanionSpinner? = nil
    /// Optional: mirrors a creature's mesh load (true while loading). The pixel
    /// face is instant and never sets it.
    var loading: Binding<Bool>? = nil
    /// Own-memory caption pills sit cleanly over heroes/cards and off blurred chat backdrops.
    var showsPocketCaption = true

    @AppStorage(CompanionDefaults.companionKey) private var companion = CompanionDefaults.houseCompanion.id
    @Environment(\.horizontalSizeClass) private var horizontalSizeClass
    @Environment(\.verticalSizeClass) private var verticalSizeClass

    /// The constellation is a full-canvas field — legible on the iPad, a grey
    /// scatter on a phone (the Mac's notch-HUD lesson at 72px). Offered where the
    /// canvas is big both ways (the iPad, an opened iPhone Duo); elsewhere the
    /// sentinel keeps falling through to the pixel face.
    static func offersConstellation(
        horizontal: UserInterfaceSizeClass?, vertical: UserInterfaceSizeClass?
    ) -> Bool {
        #if os(iOS)
            horizontal == .regular && vertical == .regular
        #else
            false
        #endif
    }

    var body: some View {
        let showsConstellation = companion == CompanionDefaults.constellationID && Self.offersConstellation(
            horizontal: horizontalSizeClass, vertical: verticalSizeClass
        )
        ZStack {
            if showsConstellation {
                MemoryConstellationCanvas(backdrop: true)
            } else if let spec = CompanionSpec.named(companion), CompanionAssets.isInstalled(spec) {
                // Deliberately NO .id(spec.id): on iOS, recreating the RealityView on a
                // switch left the new one BLACK (the iOS RealityView "swap → black"
                // lifecycle trap). CompanionAvatarView now reloads the creature IN PLACE
                // in its update closure (a persistent root, one RealityView), so we keep
                // the same view identity and let it swap the mesh itself. (The Mac's
                // AvatarSurface keeps .id — recreation renders fine there.)
                // `.fitWhole`: a phone is portrait and the perspective field of view is
                // vertical, so the fixed Mac-window shot clipped a broadside fox's
                // head at both sides (Kev, 2026-09-12); the plane-only fit still let a
                // turned fox's nose run off a wide hero, so the near face is framed (#312).
                CompanionAvatarView(
                    controller: controller, companion: spec, framing: .fitWhole, loading: loading, paused: paused,
                    spinner: spinner
                )
            } else {
                AvatarView(controller: controller, paused: paused)
            }
            AvatarPresenceOverlay(
                controller: controller,
                accent: controller.state.emotion.accentColor,
                paused: paused,
                showsPocketCaption: showsPocketCaption
            )
        }
    }
}
