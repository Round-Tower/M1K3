//
//  CompanionAvatarView.swift
//  M1K3App
//
//  The opt-in 3D companion creature — an alternative to the pixel face for voice
//  mode. Extracted from AvatarView.swift to keep that file under SwiftLint's
//  file_length ceiling. References CRTOverlay (same module, stays in AvatarView)
//  and the M1K3Avatar companion cores. RealityKit render is verify-by-launch; the
//  state→clip maths is unit-tested in M1K3Avatar (ClipMapper / CompanionSpec).
//
//  Signed: Kev + claude-opus-4-8, 2026-06-14, Confidence 0.85, Prior: Kev +
//  claude-opus-4-8 (CompanionScene/CompanionAvatarView originate in AvatarView.swift,
//  2026-06-11; moved here verbatim).
//  Review: Kev + claude-opus-4-8, 2026-07-28 — cross-platform for the iOS/visionOS
//  shell (#if AppKit/UIKit; visionOS camera + CustomMaterial shading gated off) and
//  reworked to a SINGLE stable RealityView: a persistent root + lights + camera built
//  once, the creature swapped in place with a monotonic loadToken, so an iOS companion
//  switch can't recreate the RealityView (the "swap → black" lifecycle trap). Plus a
//  process-level clip cache and render-the-static-mesh-not-nothing on a missing idle.
//  Review: claude-fable-5, 2026-07-31 — applied AvatarView's #60 camera-less visionOS
//  framing here too: a fit-owned `frame` node (parent of the persistent `root`) is
//  scale-fit to the window's real scene-space bounds via `WindowFit.scale` (M1K3Avatar,
//  test-pinned, shared with AvatarView so the two surfaces can't drift), replacing the
//  fixed 0.45 m guess this file's own comment flagged as "Phase-D verify-owed." No
//  position write on the frame — same double-offset lesson AvatarView's fit documents.
//  A new `loadTick` @State nudge forces a render right when a creature finishes loading,
//  since (unlike AvatarView) this view has no continuous TimelineView clock to carry the
//  fit forward on its own. macOS/iOS PerspectiveCamera path is byte-for-byte unchanged.
//  Prior: Kev + claude-opus-4-8 (this file).
//  Review: Kev + claude-fable-5.1, 2026-09-12 — `paused:` parks the running clip in place
//  (`AnimationPlaybackController.pause()`/`resume()` — no snap) and freezes the CRT pass; the
//  AvatarPresence contract for a creature that is on screen but shouldn't move (recede/still/Low
//  Power). A creature nobody can see is UNMOUNTED by AvatarSurface instead — pausing a clip does
//  not stop RealityKit's render loop. Confidence now 0.85 (park/resume verify-by-launch).
//  Review: Kev + claude-fable-5.1, 2026-09-12 (#293 pass 1) — `reload(to:)` syncs `scene.parked` from the
//  view's `paused` before it plays the idle clip, so a creature mounted already-paused starts parked
//  (the first `update` hadn't run yet; one live frame slipped through). Confidence now 0.85.
//  Review: Kev + claude-fable-5.1, 2026-09-12 (#293 pass 3) — `update`'s switch `Task` is held on
//  `scene.loadTask`, cancelled by the next switch and on disappear, so the mesh-failed log's
//  `!Task.isCancelled` guard can actually observe an unmount mid-load (it was dead code on that path).
//  Review: Kev + claude-fable-5.1, 2026-09-12 — `framing: CompanionFraming`: `.window` (default, the fixed
//  z 2.4 shot, byte-identical) or `.fit(headroom:)`, which places the camera at `CameraFit.distance` for the
//  view's aspect and the creature's posed extents in RealityView's update tick (a GeometryReader carries the
//  size; the write is guarded on the distance changing). A perspective field of view is vertical, so the
//  fixed shot clipped a broadside fox's head in the 72px notch slot and on a portrait phone — a first pass
//  at a closer fixed `.badge` shot (z 1.45) clipped it worse. visionOS ignores framing (window-fit path).
//  Confidence 0.8 (trig pinned in CameraFitTests; the felt framing per surface is verify-by-launch).
//  Review: Kev + claude-opus-5, 2026-09-14 — `tile: Bool` (default true, every surface unchanged): the notch
//  HUD draws one CRT over its whole Liquid Glass panel, so it turns off the creature's own CRT + clip, whose
//  vignette read as a dark box on glass. Confidence 0.8.
//  Review: Kev + claude-fable-5.1, 2026-09-12 — the Phosphor Fox's baked lattice is tinted
//  phosphor green before the material snapshot, so shader-off shows the proper wireframe.
//  Confidence 0.75 (verify-by-launch on the tile and the voice plates).
//  Review: Kev + claude-opus-5, 2026-09-15 — `.fit(headroom:includesDepth:)` + `.fitWhole` (#312): the camera
//  can frame the posed box's near face (`CameraFit` contentDepth). Only the iOS surface opts in; the
//  notch HUD and `.window` are byte-identical. Confidence 0.8 (verify-by-launch on the phone plates).
//  Review: Kev + claude-fable-5.1, 2026-09-15 (later) — the lattice tint call is GONE: the green wire,
//  once it finally landed, was too distracting on the plates (Kev: "the white / original was better"). The
//  Phosphor Fox shows its baked neutral lattice under every style's baseline again. Confidence 0.9.
//  Review: Kev + claude-opus-5-5, 2026-10-01 — companion choreography. `sync` no longer maps state → one looping
//  clip; it executes `CompanionChoreographer` commands (M1K3Avatar, unit-tested): loops follow the activity, the
//  react clip is a one-shot beat, idle fidgets + Sit run off ONE sleeping Task (nil while paused/unmounted/busy —
//  never a per-frame clock), one-shot end = a duration-based watchdog Task, clip starts log at
//  `.notice` ("companion clip <name> loop|once"). Confidence 0.65 — playback feel is verify-by-launch.
//  Review: Kev + claude-opus-5-5, 2026-10-01 (#469 fold) — a one-shot with no host ends at once (it stranded
//  the brain: no fidgets ever again); unmount returns the creature to its loop clip and marks the brain
//  `.unmounted`, onAppear resumes it from now. Confidence now 0.7.
//  Review: Kev + claude-opus-5.5, 2026-10-11 — seasonal looks: the phosphor treatment takes the resolved
//  `SeasonalLook` (Halloween pumpkin/ember/violet); a live skin repaints when the season flips (`lastSeason`).
//  Matters only under the Phosphor skin (the baked lattice stays neutral). Confidence 0.8 (verify-by-launch).
//  Review: Kev + claude-opus-5.5, 2026-10-11 — OnboardingTrace breadcrumbs around the creature load (start /
//  ready, once per Re-run tap, silent otherwise) so the "re-run was slow" log shows what the backdrop costs.
//  Confidence 0.85.
//  Review: Kev + claude-opus-5.5, 2026-10-11 — the Phosphor Fox (white lattice) is the house default via CompanionDefaults.registeredDefaults / houseCompanion (Kev, TestFlight 499). Confidence 0.85.
//  Review: Kev + claude-sonnet-5.5, 2026-10-22 — Offline AI Flight Club: `season` also reads
//  `NetworkPathWatch.shared.isOffline` (Observation drives the repaint through the same `lastSeason` diff, no
//  polling). Confidence 0.8 (verify-by-launch with `-seasonalLook flightclub`; real Airplane Mode on device).
//  Review: Kev + claude-opus-5-5, 2026-10-22 — the site Fox: docs name SiteFoxPaint (black triangles, white lattice;
//  seasons colour the lattice). No behaviour change in this file. Confidence 0.9.
//  Review: Kev + claude-opus-5.5, 2026-10-30 — Kev's iPhone round: only a complete clip harvest is cached (a cut-off
//  one left a creature looping idle for the life of the process), a cancelled load gives its claim back, and
//  `.onChange`/`.onAppear` claim a switch so a hero covered by Settings follows the picker. Confidence 0.65: from
//  code; whether `Entity(contentsOf:)` throws on cancel and whether a covered RealityView updates are device facts.
//  Review: Kev + claude-opus-5.5, 2026-10-30 (bot pass on #754) — a claim is released only while it's still this load's:
//  a newer switch claims before its load bumps the token. Kev's hand test passed on the phone. Confidence 0.8.
//  Review: Kev + claude-opus-5.5, 2026-11-02 — a load into a hidden view leaves the choreographer `.unmounted`
//  (`scene.mounted`), so views the pixel face replaced stop playing clips nobody sees; `.notice` load lines carry
//  a per-view tag. Confidence 0.75 (read off Kev's phone log).
//  Review: Kev + claude-fable-5.2, 2026-11-12 — the speaking glow: halo shells built at load, on screen only while glowing (`PhosphorMaterial.addHalo` / `showHalo` / `hideHalo`),
//  resolved in `sync` (`SpeakingGlow`) and eased by one short task (`easeGlow`); the pulse runs in the shader, so this
//  view still has no per-frame clock. Off under the Settings switch; steady under Reduce Motion or when parked.
//  Confidence 0.6 (tried by launch on the Mac; the iPhone is owed).
//  Review: Kev + claude-opus-5.5, 2026-12-05 — the turntable, from Android (Kev: "port the new animations, and
//  rotations over to iOS & Mac"): a host that passes a `CompanionSpinner` and puts `.companionSpinning` on its
//  surface lets a sideways drag turn the creature (`root` turns about the vertical, so the fit, measured on `host`
//  before parenting, is untouched), a flick coast, and a hard flick run zoomies (`CompanionChoreographer.zoom`).
//  The per-frame step is a `SceneEvents.Update` subscription that exists only while it is held or turning, and
//  goes away when parked or under Reduce Motion: the creature stays where it is. Confidence 0.6 (compile- and
//  package-tested; the feel, and a side-on creature in frame, are QA_2_0.md checks).
//  Review: same day (pre-push review fold) — the nudge captures the tick's binding, not the view (the view held
//  the spinner, the spinner the closure: a leak per voice-mode session); a leaving view `detach`es, so a touch
//  can't be saved up for a later creature (the spinner moved to M1K3Avatar, where that is tested); a hidden view
//  never steps; Reduce Motion faces it front at once. Confidence 0.65.
//  Review: Kev + claude-opus-5.5, 2026-12-06 — the Tube skin (Kev: "C for sure! Both, and port it to Mac also"):
//  a picked `.tube` sets RealityKit's custom post-process to `TubeEffect` (glow, one phosphor, flicker, power-on),
//  set only when the look changes since each set re-prepares the pass; the wire fox gets the strong look and a
//  solid creature the soft one (`TubeLook.base`); Reduce Motion gets the still look; the CRTOverlay draws its
//  scanlines and band at the tube's strength. Setting the effect with our camera active traps in RealityKit
//  (iOS 27.3), so `runTube` steps the camera out for the set. Confidence 0.6 (the look and its cost are
//  QA_2_0.md checks on the iPhone and Mac).
//  Review: Kev + antigravity, 2026-12-27 — #721 `sync` triggers `choreographer.pocket(at:)` when
//  `controller.pocketBeat` advances so companions play the affection/react wake beat on pocketing.
//  Confidence 0.85 (choreographer rules unit-tested; RealityKit clip playback verify-by-launch).
//  Review: Kev + claude-opus-5-6, 2026-12-29 — the scaffold and the per-update step no longer know what draws them (`build`, `refresh`): on
//  the Mac the Phosphor Fox draws at its own pace (`CompanionStage`), everything else on a RealityView as before. Confidence 0.6.

// AppKit on macOS, UIKit on iOS/visionOS — the companion render path is now
// cross-platform (shared into the M1K3iOSApp mobile shell). Only the emotion-fill
// colour extraction is platform-specific; RealityKit + the shading glue are not.
#if canImport(AppKit)
    import AppKit
#elseif canImport(UIKit)
    import UIKit
#endif
import M1K3Avatar
import M1K3LogCore
import os
import RealityKit
import SwiftUI

// MARK: - Companion avatar (opt-in 3D creature)

/// Process-level cache of harvested clips per companion id.
///
/// RealityKit's `Entity(contentsOf:)` keeps an internal asset cache, and on a
/// REPEAT load of the same USDZ it can hand back an instance whose
/// `availableAnimations` is EMPTY (the animations live on the first-loaded root).
/// Harvesting per-mount therefore worked for the first companion shown and left
/// every one after it a black, unbuilt view — the "first renders, switches go
/// black; none appear on device" bug. So we harvest ONCE per companion and reuse
/// the AnimationResources: they replay across fresh Entity instances of the same
/// rig, which is exactly how the cross-clip donor harvest already binds them.
@MainActor
enum CompanionClipCache {
    static var byCompanion: [String: [String: AnimationResource]] = [:]
}

/// Stable storage for the loaded companion: the mesh-bearing host entity and the
/// harvested per-clip animations. NOT @Observable — like AvatarScene, the update
/// closure drives it while SwiftUI is mid-graph-update.
@MainActor
final class CompanionScene {
    /// Names this view in the `companion` log, so two surfaces' loads read apart.
    let tag = String(UUID().uuidString.prefix(4))
    /// On screen (between onAppear and onDisappear). A load into a hidden view leaves the
    /// choreographer `.unmounted`, so no fidget timer runs for a creature nobody sees.
    var mounted = false
    /// The fit-owned OUTER node (visionOS window framing writes scale here, the
    /// same frame/root split AvatarView's pixel face uses — PR #60). Parent of
    /// `root`, so the window-fit scale can never be clobbered by anything that
    /// mutates `root`/`host` in place. Identity on macOS/iOS (the fixed camera
    /// frames there instead).
    var frame: Entity?
    /// The persistent root added to the RealityView ONCE. Creatures are swapped as
    /// its children in place, so the RealityView itself is never recreated on a
    /// companion switch — the fix for the iOS "swap → black" lifecycle trap.
    var root: Entity?
    /// The scaffold (root + lights + camera) has been built into the RealityView.
    var scaffoldBuilt = false
    /// The claimed target companion id — the in-place-reload gate. Set SYNCHRONOUSLY
    /// by the caller (make/update) before spawning the load, so the high-frequency
    /// update closure can't spawn a second reload Task for the same target. Left
    /// pointing at a failed target on load failure (deliberately — no retry storm);
    /// `displayedCompanion` is what's actually on screen.
    var loadedCompanionID: String?
    /// The companion actually rendered in `root` right now — may lag
    /// `loadedCompanionID` when a newer load is in flight or failed. sync() reads ITS
    /// dialect, so a failed switch keeps animating the creature that's really shown.
    var displayedCompanion: CompanionSpec?
    /// Monotonic reload token: a load that finishes after a newer one started is
    /// dropped, so rapid switches never leave an older creature winning the swap.
    var loadToken = 0
    /// The in-flight selection switch started by `update` — cancelled by the
    /// next switch and on disappear, so an unmount mid-load reads as a cancel
    /// (see the mesh-failed log in `reload(to:)`), not as a broken asset.
    var loadTask: Task<Void, Never>?
    var host: Entity?
    /// The loaded creature's own local-space visual bounds (host-local —
    /// captured before parenting, so no parent transform is baked in),
    /// captured once at load — right after `fit(_:)` normalizes it, right before
    /// it's parented — so the visionOS window-fit has a stable "designed content
    /// size" to scale against instead of re-measuring RealityKit bounds every
    /// tick. `nil` until the first successful load.
    var hostExtents: SIMD3<Float>?
    /// The macOS/iOS PerspectiveCamera (nil on visionOS), kept so `.fit`
    /// framing can move it once the view's size and the creature's extents
    /// are both known. `cameraDistance` guards the per-frame write.
    var camera: Entity?
    var cameraDistance: Float?
    var fillLight: DirectionalLight?
    /// Clip name → harvested animation resource (cross-bound onto `host`'s rig).
    var clips: [String: AnimationResource] = [:]
    var currentClip: String?
    /// The pure body-language brain (loops, one-shot beats, idle fidgets) for the
    /// DISPLAYED creature's dialect; rebuilt on every `reload`. The view only
    /// executes its commands.
    var choreographer: CompanionChoreographer?
    /// Bumped on every executed command — a one-shot's completion (event or
    /// watchdog) carries the generation it started under and is dropped if a
    /// newer clip has begun since (an interrupted beat must not end a newer one).
    var clipGeneration = 0
    /// The turntable's per-frame step: exists only while the creature is held or turning.
    var spinSubscription: EventSubscription?
    /// The single sleeping task that wakes the choreographer for a fidget /
    /// settle-to-Sit. nil whenever nothing is scheduled (paused, busy, asleep).
    var wakeTask: Task<Void, Never>?
    /// The absolute wake `wakeTask` is sleeping toward — lets `rearmWake` be
    /// idempotent, since `sync` runs on every SwiftUI update.
    var armedWake: Double?
    var oneShotWatchdog: Task<Void, Never>?
    /// Last emotion the fill light was tinted for — guards the per-frame colour write.
    var lastEmotion: AvatarEmotion = .neutral
    /// Last activity the skin was tinted for — guards the per-frame material
    /// rewrite (only re-paint when the state actually changes).
    var lastActivity: AvatarActivity = .idle
    /// Last shading style painted — so switching the style picker repaints live.
    var lastShadingStyle: CompanionShadingStyle = .off
    /// Last pocket beat id already handed to `choreographer.pocket(at:)`.
    var lastPocketBeatID: UInt64 = 0
    /// The Tube look the RealityView's post-process runs (nil: none). Setting the effect
    /// re-prepares its GPU state, so it is set only when this changes, never per update.
    var tubeLook: TubeLook?
    /// Last seasonal look painted (rawValue; nil = none) — the toggle, or midnight on Oct 24 /
    /// Nov 2, or the network dropping in Flight Club's window, repaints a live skin.
    var lastSeason: String?
    /// The clip currently playing on `host` — kept so a pause can park it in
    /// place and a resume can pick it back up mid-cycle.
    var playback: AnimationPlaybackController?
    /// Whether `playback` is parked (mirrors the view's `paused`, applied once
    /// per change rather than on every update).
    var parked = false
    /// The creature's baked materials, snapshotted before any shader is applied —
    /// cel rebuilds FROM these (keeping the fur texture) and Off restores them.
    var bakedMaterials: [ObjectIdentifier: [any RealityKit.Material]] = [:]
    #if !os(visionOS)
        /// The displayed creature's halo shell (nil when it has none), added at load.
        var halo: PhosphorMaterial.Halo?
    #endif
    /// The speaking glow last resolved, and the level the shell is showing right now.
    var lastGlow: SpeakingGlow = .off
    var glowLevel: Float = 0
    /// The glow's shape while it fades: an ease-out to off keeps the pulse it had.
    var glowShape: SpeakingGlow = .off
    /// The one short task easing the glow in or out. Never a per-frame clock.
    var glowTask: Task<Void, Never>?
    var built = false
    /// Which surface the scaffold was built into: M1K3's own (true) or a RealityView (false). Nil before the first.
    var ownPace: Bool?

    /// Back to nothing on screen, ready for a new surface. The look and the choreography are set again by the load that follows.
    func startOver(ownPace: Bool) {
        self.ownPace = ownPace
        scaffoldBuilt = false
        built = false
        loadTask?.cancel()
        glowTask?.cancel()
        spinSubscription?.cancel()
        spinSubscription = nil
        host?.removeFromParent()
        host = nil
        playback = nil
        displayedCompanion = nil
        cameraDistance = nil
        fillLight = nil
        camera = nil
        #if !os(visionOS)
            halo = nil
        #endif
    }
}

/// The 3D companion: an opt-in alternative to the pixel face for voice mode. Loads
/// one mesh + N per-clip USDZs from M1K3Avatar's bundle, harvests each clip onto a
/// single rig (the one-mesh/N-clip-files architecture proven in scratch/usdz-probe),
/// and crossfades clips as the AvatarController's state changes — driven by the same
/// AvatarState the pixel face reads, through ClipMapper instead of FaceExpression.
///
/// The Phosphor Fox (white lattice) is the house default creature on every surface
/// (`CompanionDefaults.houseCompanion`); the pixel face is the explicit "" pick, the
/// brand mark and the fallback when a creature's assets are absent.
///
/// VERIFY-BY-LAUNCH: RealityKit load/animation/lighting is eyeballed at ⌘R; the
/// state→clip maths is unit-tested in M1K3Avatar (ClipMapper / CompanionSpec).
///
/// Signed: Kev + claude-opus-4-8, 2026-06-11, Confidence 0.6 (render quality is the
/// gate this view exists to answer; lighting + framing constants are by-eye), Prior: Unknown
/// How the macOS/iOS camera frames the creature. `.window` is the main Mac
/// window's fixed shot (z 2.4, byte-identical to before). `.fit` places the
/// camera per the VIEW'S ASPECT so the creature's whole posed silhouette is in
/// frame — a perspective field of view is vertical, so the fixed shot clipped
/// a broadside fox's head in the 72px notch slot and on a portrait phone
/// (Kev, 2026-09-12). The maths is `CameraFit.distance` (M1K3Avatar, pinned).
enum CompanionFraming: Equatable {
    case window
    /// `includesDepth` (#312): frame the posed box's NEAR face, so a turned
    /// creature's nose — half its depth nearer the camera — can't clip a wide
    /// view. Off by default: the notch HUD keeps the headroom it was tuned with.
    case fit(headroom: Float, includesDepth: Bool = false)

    static let fit = CompanionFraming.fit(headroom: 1.25)
    /// The whole creature, near face included — the iOS surfaces, where the
    /// fox's head ran off the chat hero and the companion tiles (#312).
    static let fitWhole = CompanionFraming.fit(headroom: 1.25, includesDepth: true)
}

struct CompanionAvatarView: View {
    let controller: AvatarController
    let companion: CompanionSpec
    /// Camera framing for the macOS/iOS path; ignored on visionOS (no in-scene
    /// camera there — the window-fit scales instead).
    var framing: CompanionFraming = .window
    /// The creature's own CRT pass (scanlines + vignette) and tile clip. A host
    /// that draws its own CRT over a larger surface (the notch HUD) turns it
    /// off, or the vignette reads as a dark box behind the creature.
    var tile = true

    /// The vertical field of view the camera is built with; `CameraFit` needs
    /// the same number, so it lives once.
    private static let verticalFOVDegrees: Float = 60

    /// Opt-in shading style (phosphor glow / cel toon) over the companion's baked
    /// textures. Applies on build and switches live when the picker changes.
    @AppStorage(CompanionDefaults.shadingStyleKey) private var shadingRaw = CompanionDefaults.houseShading.rawValue

    /// The style to paint: the user's pick, or the phosphor costume while a season is in
    /// (`wearing`): the seasonal tint lives only in the phosphor shader.
    private var shadingStyle: CompanionShadingStyle {
        skin.paint
    }

    /// The pick resolved: the style to paint (a season may costume the fox's lattice) and whether
    /// the Tube pass runs, which follows the pick so it stays on under a costume.
    private var skin: (paint: CompanionShadingStyle, tube: Bool) {
        CompanionShadingStyle.skin(
            pick: CompanionShadingStyle(rawValue: shadingRaw) ?? .off, season: season, on: companion
        )
    }

    /// The `-tube.*` launch arguments over each base look, read once: they can't change while the app runs.
    private static let launchWireLook = TubeLook(defaults: .standard, base: .house)
    private static let launchSolidLook = TubeLook(defaults: .standard, base: .solid)

    /// The Tube look to run, or nil. Reduce Motion keeps the glow and drops the flicker and the
    /// sweep. Not `paused`: a park comes and goes with the keyboard, and every change of look
    /// re-sets the effect (a pipeline rebuild and the camera step-out).
    private var tubeLook: TubeLook? {
        guard skin.tube else { return nil }
        let look = TubeLook.base(for: companion) == .house ? Self.launchWireLook : Self.launchSolidLook
        return reduceMotion ? look.still : look
    }

    /// Settings ▸ Companion ▸ Seasonal looks (opt-out, default on).
    @AppStorage(CompanionDefaults.seasonalLooksKey) private var seasonalLooks = true

    /// Settings ▸ Companion ▸ Glow when speaking (opt-out, default on).
    @AppStorage(CompanionDefaults.speakingGlowKey) private var speakingGlow = true
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    /// The look in force right now: the launch-argument override, the opt-out, then the date.
    private var season: SeasonalLook? {
        SeasonalLook.now(enabled: seasonalLooks, offline: NetworkPathWatch.shared.isOffline)
    }

    /// Optional mirror of the mesh load for a host that wants a spinner (the
    /// iOS onboarding face step). Set on the main actor around `reload(to:)`.
    var loading: Binding<Bool>? = nil
    /// Park the idle clip + CRT pass in place (AvatarPresence `.paused`).
    var paused = false
    /// The turntable: the host's drag (`.companionSpinning`) writes it, this view turns the
    /// creature by it. Nil: the creature doesn't turn (the notch, backdrops, the picker tiles).
    var spinner: CompanionSpinner? = nil

    @State private var scene = CompanionScene()
    /// Bumped once at the end of every successful `reload(to:)` — a plain
    /// counter with no meaning of its own, purely to force a fresh SwiftUI
    /// render (and so a fresh RealityView `update` call) right when a creature
    /// finishes loading. Without it, the visionOS window-fit (which only runs
    /// inside `update`) would wait on the NEXT unrelated state change
    /// (`controller.state` can sit idle for a while) before framing correctly —
    /// a visible flash of default (unscaled) size between load and fit.
    @State private var loadTick = 0
    /// Bumped when a finger grabs or lets go of the turntable, so `update` runs and starts
    /// (or keeps) the per-frame step. Not per move: while held, the step reads the finger.
    @State private var spinTick = 0
    /// M1K3's own surface could not start on this Mac: a RealityView from here on.
    @State private var ownPaceFailed = false

    // Fit the creature's largest dimension to this many world units, then frame it.
    // macOS/iOS frame it with a fixed PerspectiveCamera, so the absolute size only
    // has to suit that camera (1.7). visionOS IGNORES in-scene cameras and renders
    // at TRUE world scale inside the window volume — rather than guess a metres
    // size that happens to suit "a window", the creature is normalized to this
    // reference size and then the OUTER frame node is scale-fit to the view's real
    // window bounds (the #60 pattern, promoted 2026-07-31 — see `fit(frame:to:in:)`
    // below). 1.0: an arbitrary but stable reference; only its ratio to the
    // measured extents matters once the window-fit rescales it.
    #if os(visionOS)
        private static let targetSize: Float = 1.0
    #else
        private static let targetSize: Float = 1.7
    #endif
    /// A flattering three-quarter base pose (radians about Y) rather than head-on —
    /// after the upright correction the creature's length runs in Z (depth), so this
    /// turns its broadside toward the camera.
    private static let baseYaw: Float = -0.9

    var body: some View {
        // Read (and discard) `loadTick` HERE — not inside a closure below — so
        // SwiftUI's @State dependency tracking actually registers it against
        // THIS body evaluation. A read inside the `fit` closure wouldn't count:
        // that closure only runs later, when RealityView invokes it, by which
        // point body has already finished evaluating its dependencies. `let _ =`
        // (a declaration), not `_ = ` (an expression statement) — `body` is
        // @ViewBuilder-inferred, and only declarations pass through unchanged;
        // a bare discard-assignment gets funneled through `buildExpression` and
        // fails to type-check as a View.
        let _ = loadTick
        let _ = spinTick
        #if os(visionOS)
            // visionOS IGNORES in-scene cameras — the wearer's eyes are the camera
            // and RealityView content renders at TRUE world scale, exactly the V0
            // black-avatar root cause AvatarView's pixel face hit first (PR #60).
            // Same fix here: no camera; scale-fit the creature's frame to the
            // view's own bounds instead of the old fixed 0.45 m guess.
            GeometryReader3D { geometry in
                companionCore(fit: { content, frame in
                    guard let content, let extents = scene.hostExtents else { return }
                    Self.fit(frame: frame, to: geometry, in: content, extents: extents)
                })
            }
        #else
            if case let .fit(headroom, includesDepth) = framing {
                // The camera moves with the view's aspect: the closure runs in
                // RealityView's update, once the creature's posed extents exist.
                GeometryReader { geometry in
                    companionCore(fit: { _, _ in
                        Self.fitCamera(
                            scene: scene, to: geometry.size, headroom: headroom, includesDepth: includesDepth
                        )
                    })
                }
            } else {
                companionCore(fit: nil)
            }
        #endif
    }

    #if !os(visionOS)
        /// Place the camera at the `CameraFit` distance for this view size and
        /// the creature's posed extents (width = the posed silhouette's x,
        /// height = y; `targetSize` for both before the first load lands).
        /// Writes only when the distance actually changes — this runs every
        /// update tick.
        private static func fitCamera(
            scene: CompanionScene, to size: CGSize, headroom: Float, includesDepth: Bool
        ) {
            guard let camera = scene.camera else { return }
            let extents = scene.hostExtents ?? SIMD3(repeating: targetSize)
            guard let distance = CameraFit.distance(
                contentWidth: extents.x, contentHeight: extents.y,
                contentDepth: includesDepth ? extents.z : 0,
                viewWidth: Float(size.width), viewHeight: Float(size.height),
                verticalFOVDegrees: verticalFOVDegrees, headroom: headroom
            ), distance != scene.cameraDistance else { return }
            scene.cameraDistance = distance
            camera.look(at: [0, 0, 0], from: [0, 0.15 * distance / 2.4, distance], relativeTo: nil)
        }
    #endif

    /// The shared RealityView core. `fit` is the visionOS window-fit strategy
    /// (scale-to-view-bounds, applied to the OUTER frame node — same split as
    /// AvatarView's `faceCore`, so nothing that mutates `root`/`host` in place
    /// can clobber the framing); nil means macOS/iOS, where the fixed
    /// PerspectiveCamera frames the creature instead (byte-for-byte unchanged).
    private func companionCore(fit: ((AvatarRealityContent?, Entity) -> Void)?) -> some View {
        stage(fit: fit)
            .overlay { if tile { CRTOverlay(paused: paused, tube: tubeLook) } }
            // `update` alone isn't enough: a hero covered by a pushed Settings may not render, and
            // nothing invalidates it on the way back, so the old creature stayed on (Kev, 10-30).
            .onChange(of: companion.id) { claimSwitch() }
            .onAppear {
                Self.log.notice("companion [\(scene.tag, privacy: .public)] appear \(companion.id, privacy: .public)")
                scene.mounted = true
                // The nudge captures the tick's binding, not this view: a closure holding the view
                // would hold the spinner, the spinner the closure (a leak per voice-mode session).
                let tick = $spinTick
                spinner?.attach(owner: ObjectIdentifier(scene)) { tick.wrappedValue &+= 1 }
                // Back on screen without a rebuild: the brain resumes from now (hidden
                // time never counts toward a fidget) and re-arms its one timer.
                scene.choreographer?.presenceChanged(paused ? .paused : .animating, at: Self.now())
                rearmWake()
                claimSwitch()
            }
            .onDisappear {
                Self.log.notice("companion [\(scene.tag, privacy: .public)] disappear")
                scene.mounted = false
                scene.spinSubscription?.cancel()
                scene.spinSubscription = nil
                // Lets go and stops accepting (a touch now can't be saved up for a later creature),
                // unless another view (the iPhone chat's hero or backdrop) already took it.
                spinner?.detach(owner: ObjectIdentifier(scene))
                scene.loadTask?.cancel()
                stopChoreography()
            }
            .frame(maxWidth: .infinity)
            .clipShape(RoundedRectangle(cornerRadius: tile ? 16 : 0))
    }

    /// The surface the creature is drawn on: M1K3's own at its own pace where it suits (`StagePace`), else a RealityView.
    @ViewBuilder
    private func stage(fit: ((AvatarRealityContent?, Entity) -> Void)?) -> some View {
        #if os(macOS)
            if !ownPaceFailed, StagePace.suits(companion, paint: skin.paint, tube: skin.tube) {
                CompanionStageView(paused: paused) { stage in
                    await build(ownPace: true) { stage.add($0) }
                } update: { stage in
                    refresh(ownPace: true, fit: { fit?(nil, $0) }, onFrame: stage.onFrame)
                    stage.turning = { [spinner] in spinner?.wantsFrames ?? false }
                } failed: {
                    ownPaceFailed = true
                }
            } else {
                realityStage(fit: fit)
            }
        #else
            realityStage(fit: fit)
        #endif
    }

    private func realityStage(fit: ((AvatarRealityContent?, Entity) -> Void)?) -> some View {
        RealityView { content in
            await build(ownPace: false) { content.add($0) }
        } update: { content in
            refresh(ownPace: false, fit: { fit?(content, $0) }, onFrame: { step in
                content.subscribe(to: SceneEvents.Update.self) { step(Float($0.deltaTime)) }
            })
            #if !os(visionOS)
                // Not before the creature has loaded into a mounted view: RealityKit traps setting the
                // post-process on a view that isn't drawing yet (iPhone, 2026-12-06, two crashes).
                if scene.scaffoldBuilt, scene.ownPace == false, scene.built, scene.mounted { runTube(tubeLook, in: &content) }
            #endif
        }
    }

    /// Build the STABLE scaffold once — a persistent frame + root + lights +
    /// camera. The creature is loaded into `root` and reloaded IN PLACE when
    /// the selection changes; the surface is never recreated, so it can't
    /// go black on a swap (the iOS "swap → black" lifecycle trap that made
    /// every companion after the first render as a black panel). `frame` is
    /// fit-owned (visionOS window framing); `root` is where creatures swap.
    ///
    /// A change of skin can change the surface under one scene, so whatever the last surface held is let go first.
    private func build(ownPace: Bool, add: (Entity) -> Void) async {
        scene.startOver(ownPace: ownPace)
        let frame = Entity()
        let root = Entity()
        frame.addChild(root)
        add(frame)
        scene.frame = frame
        scene.root = root
        addLighting(add: add)
        #if !os(visionOS)
            addCamera(add: add)
        #endif
        scene.scaffoldBuilt = true
        // A fresh content has no post-process yet, whatever an earlier one had.
        scene.tubeLook = nil
        scene.loadedCompanionID = companion.id
        await reload(to: companion)
    }

    /// One SwiftUI update, whichever surface it arrived through.
    private func refresh(ownPace: Bool, fit: (Entity) -> Void, onFrame: FrameSubscriber) {
        // An update can reach a new surface before it is built, while the scene still holds the old one's.
        guard scene.scaffoldBuilt, scene.ownPace == ownPace else { return }
        if scene.built, let frame = scene.frame { fit(frame) }
        if !claimSwitch(), scene.built {
            sync(to: controller.state)
        }
        if scene.built { applyPause(paused) }
        if let spinner { steer(spinner, onFrame: onFrame) }
    }

    /// Asks the surface to call `step` with the seconds each frame took, until the subscription is cancelled.
    private typealias FrameSubscriber = (_ step: @escaping (Float) -> Void) -> EventSubscription

    #if os(visionOS)
        /// Scale (never translate — content entity space is already
        /// window-relative, so writing `bounds.center` here would double-offset
        /// the creature out of view, the exact PR #60 lesson AvatarView's fit
        /// documents) the OUTER frame node so the loaded creature's own extents
        /// fill the view's real window bounds. `extents` is captured once at
        /// load (`reload(to:)`, right after the per-companion normalize-to-
        /// `targetSize` step) rather than re-measured every tick. Shares its
        /// arithmetic with AvatarView's identical fit via `WindowFit.scale`.
        private static func fit(
            frame: Entity, to geometry: GeometryProxy3D, in content: AvatarRealityContent, extents: SIMD3<Float>
        ) {
            let bounds = content.convert(geometry.frame(in: .local), from: .local, to: .scene)
            guard let scale = WindowFit.scale(
                contentWidth: extents.x, contentHeight: extents.y,
                boundsWidth: bounds.extents.x, boundsHeight: bounds.extents.y,
                headroom: 0.9
            ) else { return }
            frame.scale = SIMD3(repeating: scale)
        }
    #endif

    // MARK: - Load a creature into the persistent root (in place)

    /// Blender exports Z-up; RealityKit is Y-up, so a companion loads standing on
    /// its nose. The base pose pitches it upright (−90° about X) THEN turns it to
    /// the three-quarter yaw. Uniform across companions — all share the Blender
    /// export pipeline; a future Y-up source would need this per-spec.
    private static let blenderZUpCorrection: Float = -.pi / 2
    private static var basePose: simd_quatf {
        simd_quatf(angle: baseYaw, axis: [0, 1, 0])
            * simd_quatf(angle: blenderZUpCorrection, axis: [1, 0, 0])
    }

    private static let log = Logger(subsystem: "app.m1k3", category: "companion")

    /// One `.notice` line per load step, tagged with this view's scene so a covered twin reads apart.
    private func noteLoad(_ id: String, _ what: String) {
        Self.log.notice("companion [\(scene.tag, privacy: .public)] \(id, privacy: .public): \(what, privacy: .public)")
    }

    /// Start the swap when the selection has moved past the claim. Claims the target
    /// SYNCHRONOUSLY (not inside the async Task), so the high-frequency update closure can't
    /// spawn a second reload for the same companion before the first begins. The swap happens
    /// in the SAME RealityView (no recreation → no black). Returns whether a swap started.
    @discardableResult
    private func claimSwitch() -> Bool {
        guard scene.scaffoldBuilt, companion.id != scene.loadedCompanionID else { return false }
        scene.loadedCompanionID = companion.id
        let target = companion
        scene.loadTask?.cancel()
        scene.loadTask = Task { await reload(to: target) }
        return true
    }

    /// Load `companion`'s mesh and swap it into the persistent `root` IN PLACE — the
    /// RealityView, lights and camera are untouched, so a switch can never blank the
    /// surface. Cancels stragglers via a monotonic token (a slow load that finishes
    /// after a newer switch is dropped). Called once on build and again whenever the
    /// selection changes.
    private func reload(to companion: CompanionSpec) async {
        guard let root = scene.root else { return }
        OnboardingTrace.shared.markOnce("companion load start (\(companion.id))")
        scene.loadToken += 1
        let token = scene.loadToken
        noteLoad(companion.id, "load start #\(token)")
        loading?.wrappedValue = true
        defer { if token == scene.loadToken { loading?.wrappedValue = false } }
        // `loadedCompanionID` was claimed synchronously by the caller (make/update).

        guard let idleURL = CompanionAssets.clipURL(companion: companion.id, clip: companion.idleClip),
              let host = try? await Entity(contentsOf: idleURL)
        else {
            // Keep whatever creature is already shown rather than blanking. We do NOT
            // revert loadedCompanionID: leaving it on the failed target stops update()
            // from re-spawning the doomed load every tick (a retry storm). sync() reads
            // `displayedCompanion` (still the on-screen creature), so animation stays
            // correct even though the claim points at the failed target.
            //
            // Edge case: if this fails on the FIRST load of a companion (nothing yet
            // displayed — scene.host == nil), the surface stays blank until the user
            // re-selects (picking another face and back re-triggers update → reload).
            // Only reachable via a corrupt bundled USDZ that still resolves as a URL
            // (isInstalled checks resolution, not decodability) — i.e. a packaging bug,
            // not a runtime one. Accepting the reselect-to-recover path over a per-tick
            // retry storm; the assets are pipeline-validated (rkprobe --tick) before ship.
            // Staleness-check BEFORE logging: a superseded load's failure is
            // not an error the user can still see — logging it would plant a
            // red herring beside any real load failure (PR #82 review).
            // And not when the view was UNMOUNTED mid-load (2026-09-12: a
            // sub-second HUD show/hide tears the RealityView down while
            // `Entity(contentsOf:)` is still in flight — that is a cancel,
            // not a broken asset). `update`'s switch task is cancelled on
            // disappear / the next switch (`scene.loadTask`); `make`'s load
            // rides RealityView's own closure lifetime. Cancellation only
            // silences this log — the load itself runs to completion so a
            // re-shown view never finds a half-built scene.
            guard token == scene.loadToken else { return }
            if Task.isCancelled {
                // A cancel isn't a broken asset, so the no-retry rule above doesn't apply: give
                // the claim back and the next update, change or appear loads it again. Only while
                // it's still ours: a newer switch claims before its load bumps the token.
                if scene.loadedCompanionID == companion.id {
                    scene.loadedCompanionID = scene.displayedCompanion?.id
                }
                noteLoad(companion.id, "load #\(token) cancelled")
            } else {
                Self.log.error("companion \(companion.id, privacy: .public): mesh failed to load")
            }
            return
        }
        guard token == scene.loadToken else { // a newer switch superseded us
            noteLoad(companion.id, "load #\(token) superseded")
            return
        }

        // Reuse the process-cached clips when we've harvested this companion before:
        // RealityKit's asset cache can return an animationless clone on a repeat load,
        // which is what left re-mounted companions animation-less. Harvest (and cache)
        // only on the first miss. See CompanionClipCache.
        let clips: [String: AnimationResource]
        if let cached = CompanionClipCache.byCompanion[companion.id], !cached.isEmpty {
            clips = cached
        } else {
            let harvested = await harvestClips(idleHost: host, for: companion)
            // Only a whole set: a cut-off harvest kept here would leave this creature stuck on
            // its idle loop for the life of the process (Kev, 10-30). `try?` hides why it's short.
            let complete = CompanionAssets.isComplete(harvested.keys, for: companion)
            if !complete {
                noteLoad(companion.id, "harvest short \(harvested.count) clips, cancelled=\(Task.isCancelled)")
            }
            if complete { CompanionClipCache.byCompanion[companion.id] = harvested }
            if !complete, Task.isCancelled, token == scene.loadToken {
                if scene.loadedCompanionID == companion.id {
                    scene.loadedCompanionID = scene.displayedCompanion?.id
                }
                return
            }
            clips = harvested
        }
        guard token == scene.loadToken else { return }
        // ⚠️ No `await` below this point (review invariant, PR #91): the token
        // re-check above is the LAST one, and everything after runs atomically
        // on @MainActor. Adding a suspension anywhere in this tail would let a
        // superseded load write hostExtents/host/built unguarded — re-check the
        // token after any future await here.

        // Pose BEFORE fit() so the recentre + scale measure the final, upright silhouette.
        host.orientation = Self.basePose
        fit(host)
        // Captured BEFORE `root.addChild(host)` — host has no parent yet, so
        // `relativeTo: nil` reads local-space extents (the visionOS window-fit's
        // "designed content size"), same assumption `fit(_:)` already documents.
        scene.hostExtents = host.visualBounds(relativeTo: nil).extents

        // The swap: drop the previous creature, add the new one to the SAME root.
        scene.host?.removeFromParent()
        root.addChild(host)

        // Play the resting clip if we have it; otherwise render the STATIC mesh rather
        // than nothing. A frozen creature reads as quiet/loading; a black panel reads
        // as broken — and the mesh appearing at all is the whole point.
        // A creature mounted straight into `.paused` (Low Power at launch, a
        // still treatment on first appear) must start parked — `applyPause`
        // only runs from `update`, which hasn't happened yet (#293 review 1).
        scene.parked = paused
        if let idle = clips[companion.idleClip] {
            scene.playback = host.playAnimation(idle.repeat(), transitionDuration: 0.3)
            if scene.parked { scene.playback?.pause() }
        } else {
            Self.log.warning("companion \(companion.id, privacy: .public): no idle clip harvested — static mesh")
        }

        let activity = controller.state.activity
        // Opt-in shading style: paint the selected M1K3 shader over the baked
        // materials. CustomMaterial surface shaders are macOS/iOS only — on visionOS
        // the creature simply shows its baked textures (see PhosphorMaterial note).
        #if !os(visionOS)
            // The Phosphor Fox is the site Fox (SiteFoxPaint, Kev 2026-10-22): black
            // triangles, white lattice. Only a season colours the lattice; the permanent
            // phosphor-green tint stays rejected (Kev, 2026-09-15: "too distracting").
            // Snapshot the baked materials BEFORE any shader, so cel can adapt the
            // fur texture and Off can restore it on a live switch.
            scene.bakedMaterials = PhosphorMaterial.snapshotMaterials(of: host)
            // The speaking halo's shell, after the snapshot so Off still restores the baked
            // materials. A fresh creature starts dark; sync() eases the glow in if it is speaking.
            scene.glowTask?.cancel()
            // Built now (only when the glow is switched on) so the first word does not wait for it;
            // nothing on screen changes until the creature speaks.
            scene.halo = speakingGlow ? PhosphorMaterial.addHalo(to: host) : nil
            scene.lastGlow = .off
            scene.glowLevel = 0
            scene.glowShape = .off
            // Rides the skeletal animation for free (per-fragment shader, blind to
            // the rig). Falls back silently if the shader can't load.
            PhosphorMaterial.apply(
                shadingStyle, treatment: activity.phosphorTreatment(season: season),
                originals: scene.bakedMaterials, halo: scene.halo, glow: currentGlowValue, to: host
            )
        #endif

        scene.host = host
        scene.displayedCompanion = companion // what's really on screen now (sync reads its dialect)
        scene.clips = clips
        // nil when the idle clip is missing, so sync() will try to start a real clip
        // as soon as the state changes rather than believing idle is already playing.
        scene.currentClip = clips[companion.idleClip] != nil ? companion.idleClip : nil
        scene.lastEmotion = controller.state.emotion
        scene.lastActivity = activity
        scene.lastShadingStyle = shadingStyle
        scene.lastSeason = season?.rawValue
        // A fresh brain per creature: its dialect decides every clip, and it
        // starts on the rest clip this method just played. The first `sync`
        // brings it up to the current state.
        stopChoreography()
        var choreographer = CompanionChoreographer(dialect: companion.dialect) { Double.random(in: 0 ... 1) }
        // Hidden (a chat hero under Settings, a view the pixel face replaced): parked until
        // onAppear, or its fidget timer runs for the life of the process (Kev's phone, 11-02).
        choreographer.presenceChanged(scene.mounted ? (paused ? .paused : .animating) : .unmounted, at: Self.now())
        scene.choreographer = choreographer
        scene.built = true
        // Force a fresh SwiftUI render right now — see the `loadTick` doc comment;
        // otherwise the visionOS window-fit (which only runs inside `update`) waits
        // on the next unrelated `controller.state` change to frame correctly.
        loadTick &+= 1
        noteLoad(companion.id, "load #\(token) shown, \(clips.count) clips")
        OnboardingTrace.shared.markOnce("companion ready (\(companion.id))")
    }

    /// Harvest each bundled clip as an animation resource bound to the idle host's
    /// rig. The idle file's own clip comes from `host`; the rest cross-bind from
    /// their donor files (one mesh + N clip files — proven in scratch/usdz-probe).
    private func harvestClips(
        idleHost host: Entity, for companion: CompanionSpec
    ) async -> [String: AnimationResource] {
        var clips: [String: AnimationResource] = [:]
        if let idleAnim = host.availableAnimations.first {
            clips[companion.idleClip] = idleAnim
        }
        for (name, url) in CompanionAssets.clipURLs(for: companion) where name != companion.idleClip {
            if let donor = try? await Entity(contentsOf: url), let anim = donor.availableAnimations.first {
                clips[name] = anim
            }
        }
        return clips
    }

    /// Scale the creature so its largest extent fills `targetSize`, then recentre it
    /// on the origin — companions are authored at wildly different native sizes (the
    /// probe read native height from accessor min/max; this does it live). Assumes
    /// `host`'s parent is identity-transform (the freshly-made `root`), so world-space
    /// bounds equal local bounds.
    private func fit(_ host: Entity) {
        host.scale = SIMD3(repeating: companion.scale)
        let extents = host.visualBounds(relativeTo: nil).extents
        let maxDim = max(extents.x, extents.y, extents.z)
        if maxDim > 0 { host.scale *= Self.targetSize / maxDim }
        // Re-measure post-scale: the centre shifts with scale, so this is a second,
        // necessary read (not a cacheable duplicate of the pre-scale bounds above).
        host.position -= host.visualBounds(relativeTo: nil).center
    }

    #if !os(visionOS)
        /// Point the RealityView's post-process at `look` (nil: none), only when it changes.
        private func runTube(_ look: TubeLook?, in content: inout AvatarRealityContent) {
            guard look != scene.tubeLook else { return }
            scene.tubeLook = look
            // RealityKit (iOS 27.3) force-unwraps something on the ACTIVE camera when the effect is set, and our
            // own PerspectiveCamera lacks it: the set traps. With no camera in the scene it takes its clean path
            // ("No active camera found") and the effect still runs, so the camera steps out for the set.
            let camera = scene.camera
            if let camera { content.remove(camera) }
            content.renderingEffects.customPostProcessing = look.map { .effect(TubeEffect(look: $0)) } ?? .none
            if let camera { content.add(camera) }
            let state = look == nil ? "off" : "on"
            Self.log.notice("companion [\(scene.tag, privacy: .public)] tube \(state, privacy: .public)")
        }
    #endif

    private func addLighting(add: (Entity) -> Void) {
        let key = DirectionalLight()
        key.light.intensity = 6000
        key.light.color = .white
        key.look(at: .zero, from: [-1.2, 1.4, 2.0], relativeTo: nil)
        add(key)

        // Emotion-accent fill from the opposite side — the companion's equivalent
        // of the pixel face's accent tint, as mood lighting (textures survive).
        let fill = DirectionalLight()
        fill.light.intensity = 1800
        fill.light.color = Self.fillColor(for: controller.state.emotion)
        fill.look(at: .zero, from: [1.6, 0.4, 1.6], relativeTo: nil)
        add(fill)
        scene.fillLight = fill
    }

    #if !os(visionOS)
        private func addCamera(add: (Entity) -> Void) {
            let camera = PerspectiveCamera()
            camera.camera.fieldOfViewInDegrees = Self.verticalFOVDegrees
            // `.window`'s shot, byte-identical; `.fit` moves it in `fitCamera`
            // once the view size and the creature's extents are known.
            camera.look(at: [0, 0, 0], from: [0, 0.15, 2.4], relativeTo: nil)
            add(camera)
            scene.camera = camera
        }
    #endif

    // MARK: - Per-update sync

    private func sync(to state: AvatarState) {
        // Re-tint the fill only when the emotion actually changes — sync() runs every
        // SwiftUI update (30 fps) and a colour write is a GPU command each time.
        if state.emotion != scene.lastEmotion {
            scene.fillLight?.light.color = Self.fillColor(for: state.emotion)
            scene.lastEmotion = state.emotion
        }

        // Reactive shading: shift the glow/tint with M1K3's state, AND repaint live
        // when the style picker changes (incl. restoring textures on switch to Off).
        // Re-paint only on a real change — sync() runs ~30 fps. macOS/iOS only
        // (CustomMaterial is unavailable on visionOS — see build()).
        #if !os(visionOS)
            let style = shadingStyle
            let season = season
            if let host = scene.host,
               state.activity != scene.lastActivity || style != scene.lastShadingStyle
               || season?.rawValue != scene.lastSeason
            {
                PhosphorMaterial.apply(
                    style, treatment: state.activity.phosphorTreatment(season: season),
                    originals: scene.bakedMaterials, halo: scene.halo, glow: currentGlowValue, to: host
                )
                scene.lastActivity = state.activity
                scene.lastShadingStyle = style
                scene.lastSeason = season?.rawValue
            }
            // The speaking glow: resolve on every sync, act only on a change.
            let glow = SpeakingGlow.resolve(
                activity: Self.glowAlways ? .speaking : state.activity,
                enabled: speakingGlow, reduceMotion: reduceMotion, paused: paused
            )
            if glow != scene.lastGlow {
                scene.lastGlow = glow
                easeGlow(to: glow)
            }
        #endif

        // The choreographer was built for the DISPLAYED companion's dialect (see
        // `reload`), not the binding's: if a switch failed to load, the binding points
        // at the failed target while the previous creature is still on screen.
        guard scene.choreographer != nil else { return }
        let command = scene.choreographer?.stateChanged(state, at: Self.now())
        execute(command)
        if let beatID = controller.pocketBeat?.id, beatID != scene.lastPocketBeatID {
            scene.lastPocketBeatID = beatID
            execute(scene.choreographer?.pocket(at: Self.now()))
        }
    }

    // MARK: - The speaking glow

    #if !os(visionOS)
        /// What the halo shows right now: the level on screen, in the current shape.
        private var currentGlowValue: (shape: SpeakingGlow, level: Float) {
            (scene.glowShape, scene.glowLevel)
        }

        /// Debug builds only: `-avatar.speakingGlow.always YES` holds the glow on, so the look can be
        /// judged and captured without a voice turn. Always false in a Release build.
        private static let glowAlways: Bool = {
            #if DEBUG
                UserDefaults.standard.bool(forKey: "avatar.speakingGlow.always")
            #else
                false
            #endif
        }()

        /// Ease the halo to `glow` over a few material writes (`SpeakingGlow.ramp`). One task,
        /// replaced by the next change; the pulse itself runs in the shader.
        private func easeGlow(to glow: SpeakingGlow) {
            scene.glowTask?.cancel()
            // Switched on after the creature loaded: build the halo at its first glow.
            if scene.halo == nil, glow.isOn, let host = scene.host {
                scene.halo = PhosphorMaterial.addHalo(to: host)
            }
            guard let halo = scene.halo else { return }
            Self.log.notice("companion [\(scene.tag, privacy: .public)] glow → \(glow.level, privacy: .public) pulses=\(glow.pulses, privacy: .public)")
            // Fading out keeps the shape it had, so a pulsing glow does not freeze as it leaves.
            if glow.isOn { scene.glowShape = glow }
            let steps = SpeakingGlow.ramp(from: scene.glowLevel, to: glow.level, reduceMotion: reduceMotion)
            let scene = scene
            let colour = SpeakingGlow.colour(
                style: shadingStyle, treatment: controller.state.activity.phosphorTreatment(season: season)
            )
            if glow.isOn { PhosphorMaterial.showHalo(halo) }
            scene.glowTask = Task { @MainActor in
                for level in steps {
                    guard !Task.isCancelled else { return }
                    scene.glowLevel = level
                    PhosphorMaterial.setHalo(halo, glow: scene.glowShape, level: level, colour: colour)
                    try? await Task.sleep(for: SpeakingGlow.rampInterval)
                }
                // Faded right out: back to the creature's own mesh, so a silent one costs nothing extra.
                if !Task.isCancelled, scene.glowLevel == 0 { PhosphorMaterial.hideHalo(halo) }
            }
        }
    #endif

    // MARK: - Choreography execution

    /// Monotonic seconds for the choreographer. Uptime, not wall clock — a clock
    /// change must not fire (or starve) a fidget.
    private static func now() -> Double {
        ProcessInfo.processInfo.systemUptime
    }

    /// Play what the choreographer decided. A loop repeats; a one-shot plays once
    /// and hands control back via `finishOneShot` (a duration watchdog, so the pose is never stranded on the last frame). Every started clip leaves a `.notice` breadcrumb — `.info` never
    /// reaches OSLogStore — so the behaviour is verifiable live.
    private func execute(_ command: CompanionChoreographer.Command?) {
        defer { rearmWake() }
        guard let command else { return }
        guard let host = scene.host else {
            // No creature to play on (mid-reload / failed switch). A one-shot the
            // brain already counts as playing must end now, or it waits forever
            // and never fidgets again (review, #469); `reload` rebuilds it anyway.
            if case .oneShot = command { _ = scene.choreographer?.oneShotFinished(at: Self.now()) }
            return
        }
        scene.clipGeneration += 1
        scene.oneShotWatchdog?.cancel()
        switch command {
        case let .loop(clip, crossfade):
            guard let resource = scene.clips[clip] else { return }
            scene.playback = host.playAnimation(resource.repeat(), transitionDuration: crossfade)
            scene.currentClip = clip
            Self.log.notice("companion [\(scene.tag, privacy: .public)] clip \(clip, privacy: .public) loop")
        case let .oneShot(clip, _, crossfade):
            guard let resource = scene.clips[clip] else {
                // Nothing to play: end the beat now so the loop carries on.
                execute(scene.choreographer?.oneShotFinished(at: Self.now()))
                return
            }
            let playback = host.playAnimation(resource, transitionDuration: crossfade)
            scene.playback = playback
            scene.currentClip = clip
            Self.log.notice("companion [\(scene.tag, privacy: .public)] clip \(clip, privacy: .public) once")
            watchOneShotEnd(of: playback)
        }
        if scene.parked { scene.playback?.pause() }
    }

    /// End-of-one-shot detection: a task sleeping the clip's own duration. (RealityKit's PlaybackCompleted
    /// needs a subscribable `Scene`, and `Entity.scene` is not one on the macOS 27 SDK;
    /// a watchdog needs nothing from the framework and cannot be missed.)
    private func watchOneShotEnd(of playback: AnimationPlaybackController) {
        let generation = scene.clipGeneration
        let limit = max(playback.duration, 0.5) + 0.05
        scene.oneShotWatchdog = Task { @MainActor in
            try? await Task.sleep(for: .seconds(limit))
            guard !Task.isCancelled, scene.clipGeneration == generation else { return }
            finishOneShot()
        }
    }

    private func finishOneShot() {
        scene.oneShotWatchdog?.cancel()
        execute(scene.choreographer?.oneShotFinished(at: Self.now()))
    }

    /// (Re)arm the ONE sleeping task for the next fidget / settle. Idle cost is a
    /// single timer firing every ~12–25 s, and none at all while the surface is
    /// paused, busy or asleep (`nextWake == nil`) — never a per-frame clock.
    private func rearmWake() {
        let wake = scene.choreographer?.nextWake
        // Idempotent: `sync` calls this on every update; an unchanged schedule
        // must not churn a Task per frame.
        guard wake != scene.armedWake || (wake != nil && scene.wakeTask == nil) else { return }
        scene.wakeTask?.cancel()
        scene.wakeTask = nil
        scene.armedWake = wake
        guard let wake else { return }
        let delay = max(0, wake - Self.now()) + 0.01
        scene.wakeTask = Task { @MainActor in
            try? await Task.sleep(for: .seconds(delay))
            guard !Task.isCancelled else { return }
            scene.wakeTask = nil
            scene.armedWake = nil
            execute(scene.choreographer?.tick(at: Self.now()))
        }
    }

    /// Unmount / switch: no task may outlive the surface it animates.
    private func stopChoreography() {
        scene.wakeTask?.cancel()
        scene.wakeTask = nil
        scene.armedWake = nil
        scene.oneShotWatchdog?.cancel()
        scene.oneShotWatchdog = nil
        scene.clipGeneration += 1
        // A beat cut off mid-flight must not leave the brain waiting on a
        // completion that will never come (it would never fidget again) — and the
        // creature goes back to its loop clip, so a remount without a rebuild
        // never shows the beat's last frame frozen (review, #469). Played
        // directly, not via `execute`, which would re-arm a timer for a surface
        // that is going away; `.unmounted` keeps `nextWake` nil until onAppear.
        if case let .loop(clip, _)? = scene.choreographer?.oneShotFinished(at: Self.now()),
           let resource = scene.clips[clip], let host = scene.host
        {
            scene.playback = host.playAnimation(resource.repeat(), transitionDuration: 0)
            scene.currentClip = clip
        }
        scene.choreographer?.presenceChanged(.unmounted, at: Self.now())
    }

    /// Park or resume the running clip IN PLACE — the creature freezes mid-cycle
    /// and picks up from the same frame, no snap to the clip's start. Applied
    /// only on an actual change; `update` runs on every SwiftUI pass. The
    /// choreographer learns too, so a parked creature schedules no fidgets.
    private func applyPause(_ paused: Bool) {
        guard paused != scene.parked else { return }
        scene.parked = paused
        scene.choreographer?.presenceChanged(paused ? .paused : .animating, at: Self.now())
        rearmWake()
        guard let playback = scene.playback else { return }
        if paused { playback.pause() } else { playback.resume() }
    }

    // MARK: - The turntable

    /// Turn the creature by the spinner, and keep the per-frame step running while it is held or
    /// turning. Parked, hidden or nothing loaded: no step, and the creature stays where it is. Under
    /// Reduce Motion it faces front again at once, rather than stay turned away for as long as it's on.
    private func steer(_ spinner: CompanionSpinner, onFrame: FrameSubscriber) {
        spinner.accepting = scene.built && scene.mounted && !paused && !reduceMotion
        guard spinner.accepting else {
            scene.spinSubscription?.cancel()
            scene.spinSubscription = nil
            if reduceMotion, scene.mounted, spinner.spin.degrees != 0 {
                spinner.faceFront()
                scene.root?.orientation = simd_quatf(angle: 0, axis: [0, 1, 0])
            }
            return
        }
        scene.root?.orientation = simd_quatf(angle: spinner.spin.radians, axis: [0, 1, 0])
        guard spinner.wantsFrames, scene.spinSubscription == nil else { return }
        scene.spinSubscription = onFrame { seconds in
            MainActor.assumeIsolated { stepSpin(spinner, seconds: seconds) }
        }
    }

    /// One frame of the turntable: turn, start any zoomies a hard flick asked for, and stop
    /// stepping once it faces front and is still.
    private func stepSpin(_ spinner: CompanionSpinner, seconds: Float) {
        spinner.advance(seconds: seconds)
        scene.root?.orientation = simd_quatf(angle: spinner.spin.radians, axis: [0, 1, 0])
        if spinner.takeZoom() { execute(scene.choreographer?.zoom(at: Self.now())) }
        if !spinner.wantsFrames {
            scene.spinSubscription?.cancel()
            scene.spinSubscription = nil
        }
    }

    /// Accent colour for the fill light. Neutral gets a soft warm white rather than
    /// the dynamic `.secondary` grey, which doesn't read as light. `Material.Color`
    /// is `NSColor` on macOS and `UIColor` on iOS/visionOS — only NSColor exposes
    /// `.usingColorSpace`, so the extraction branches by platform (the AvatarView pattern).
    private static func fillColor(for emotion: AvatarEmotion) -> RealityKit.Material.Color {
        guard emotion != .neutral else {
            return RealityKit.Material.Color(white: 0.95, alpha: 1)
        }
        #if canImport(AppKit)
            return NSColor(emotion.accentColor).usingColorSpace(.deviceRGB) ?? .white
        #else
            return RealityKit.Material.Color(emotion.accentColor)
        #endif
    }
}

extension View {
    /// A sideways drag anywhere on this view turns the companion `spinner` drives; a flick spins
    /// it on. Taps and vertical scrolls are untouched: the drag is simultaneous, and only one that
    /// starts more sideways than up or down counts. Nil: no turntable. `enabled` switches it
    /// without changing the view's identity (a scroll view keeps its state).
    func companionSpinning(_ spinner: CompanionSpinner?, enabled: Bool = true) -> some View {
        modifier(CompanionSpinGesture(spinner: spinner, enabled: enabled))
    }
}

private struct CompanionSpinGesture: ViewModifier {
    let spinner: CompanionSpinner?
    let enabled: Bool
    /// Decided on the drag's first move: sideways turns the companion, anything else is left alone.
    @State private var sideways: Bool?
    @State private var lastX: CGFloat = 0
    @GestureState private var dragging = false

    func body(content: Content) -> some View {
        if let spinner {
            content
                .simultaneousGesture(
                    DragGesture(minimumDistance: 12)
                        .updating($dragging) { _, state, _ in state = true }
                        .onChanged { value in
                            let dx = value.translation.width
                            if sideways == nil {
                                sideways = abs(dx) > abs(value.translation.height)
                                guard sideways == true else { return }
                                lastX = dx // the slop is not a turn
                                spinner.grab()
                                return
                            }
                            guard sideways == true else { return }
                            spinner.drag(points: Float(dx - lastX))
                            lastX = dx
                        }
                        .onEnded { value in
                            if sideways == true { spinner.release(pointsPerSecond: Float(value.velocity.width)) }
                            sideways = nil
                        },
                    including: enabled ? .all : .subviews
                )
                // A drag cut off mid-gesture never ends: let go where it is, or it stays held.
                .onChange(of: dragging) { _, isDragging in
                    guard !isDragging else { return }
                    spinner.letGo()
                    sideways = nil
                }
        } else {
            content
        }
    }
}
