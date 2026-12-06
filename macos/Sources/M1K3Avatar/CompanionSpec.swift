//
//  CompanionSpec.swift
//  M1K3Avatar
//
//  A 3D companion creature — the avatar skin for voice mode (the Phosphor Fox is the
//  house default, `CompanionDefaults.houseCompanion`), sibling to the procedural
//  pixel face (the explicit "" pick and the fallback when assets are absent).
//  Pure data: the creature's identity, its display scale, and which animation
//  dialect its converted USDZ clips speak. No RealityKit here — playback lives in
//  the app's CompanionAvatarView (verify-by-launch); this layer is `swift test`'d.
//
//  Assets are per-clip USDZs (one mesh per file, animation harvested by filename —
//  clip names die in USD, the FILENAME is the clip identity; see scratch/usdz-probe).
//
//  Signed: Kev + claude-opus-4-8, 2026-06-11, Confidence 0.7 (mapping is by-design;
//  per-companion scale is a by-eye nudge on top of the view's auto-fit), Prior: Unknown
//
//  Review: Kev + claude-opus-5, 2026-07-26 — added `phosphorFox`, the site's hero
//  look made real in Blender (tools/companion-pipeline/build_phosphor_fox.py). A pure
//  data addition: the wireframe lattice is BAKED GEOMETRY, so no shader, renderer or
//  picker change was needed. Gated `rkprobe --tick` 3/3 MOVES + 2187 tests green;
//  the on-screen result is verify-at-⌘R.
//  Review: Kev + claude-opus-5-5, 2026-10-01 — three new gaits (`.sleepy` Sit, `.affection` Clicked, `.fidget`
//  Idle_B) so the bundled-but-never-played clips have a name to be reached by; the fox collapses all three
//  onto Survey/Run (it ships only three clips). Part of the companion-choreography fix. Confidence now 0.75.
//  Review: claude-fable-5.1, 2026-09-09 — the phosphorFox doc claimed `.off` reproduces the site; a capture
//  showed a grey wireframe. Corrected: the lattice is baked, the glow is the shader. Confidence now 0.7.
//  Review: Kev + claude-opus-5.5, 2026-10-11 — the Phosphor Fox is the house default (Kev, TestFlight 499):
//  it leads `all`, and the header/doc stop calling creatures opt-in. Confidence 0.85.
//  Review: Kev + claude-opus-5.5, 2026-10-11 (pre-push review fold) — `named` calls the empty id "the explicit
//  pixel-face pick", not "the default" (doc only). Confidence 0.9.
//  Review: Kev + claude-opus-5-5, 2026-10-22 — the site Fox: docs name SiteFoxPaint (black triangles, white lattice;
//  seasons colour the lattice). No behaviour change in this file. Confidence 0.9.
//  Review: Kev + claude-opus-5.5, 2026-12-05 — both foxes ship Sit and Lie (M1K3's own clips from Android,
//  keyed on tomkranis's rig; rkprobe_tick --onto Survey: Sit 118°, Lie 143° from rest). `restSchedule`: the
//  fox sits at 20 s and lies at 75 s, the others keep 120 s and no Lie. Confidence 0.8.
//  Review: Kev + claude-opus-5.5, 2026-12-06 — Kev: the others sit at 20 s too (their packs have no lying
//  clip, so still no Lie). Confidence 0.85.

/// The two animation vocabularies in M1K3's companion lineup. The Quaternius
/// "Quirky Series" pack shares a rich clip set (Idle_A/Idle_B/Walk/Run/Jump/Fear/…);
/// the Khronos Fox speaks a leaner three-clip dialect (Survey/Walk/Run). A dialect
/// maps every abstract `CompanionGait` onto a clip it actually ships, collapsing
/// where a clip is missing — so the mapper can never name a clip that isn't bundled.
public enum CompanionDialect: Equatable, Sendable {
    case quaternius
    case fox
    /// Quaternius rig, water-native accent: creatures that should never be
    /// seen walking. Moving = swimming; a beat of delight = the jet burst.
    case aquatic
    /// Quaternius rig, air-native accent: moving = on the wing; delight = a
    /// happy hop.
    case avian

    public func clipName(for gait: CompanionGait) -> String {
        switch self {
        case .quaternius:
            switch gait {
            case .rest: "Idle_A"
            case .alert: "Idle_B"
            case .move: "Walk"
            case .react: "Jump"
            case .distress: "Fear"
            case .sleepy, .lie: "Sit"
            case .affection: "Clicked"
            case .fidget: "Idle_B"
            }
        case .fox:
            switch gait {
            case .rest, .alert: "Survey" // no distinct alert clip — survey reads as attentive
            case .move: "Walk"
            case .react, .distress, .affection: "Run" // no jump/fear/hug — run carries energy, agitation and a delighted dash
            case .sleepy: "Sit" // M1K3's own Sit and Lie, keyed on the same rig (app/tools/companion)
            case .lie: "Lie"
            case .fidget: "Survey" // no fidget clip: the fox just keeps looking around
            }
        case .aquatic:
            switch gait {
            case .rest: "Idle_A"
            case .alert: "Idle_B"
            case .move: "Swim" // speaking/generating = gliding, never trudging
            case .react: "Fly" // the squid jet — delight as propulsion
            case .distress: "Fear"
            case .sleepy, .lie: "Sit"
            case .affection: "Clicked"
            case .fidget: "Idle_B"
            }
        case .avian:
            switch gait {
            case .rest: "Idle_A"
            case .alert: "Idle_B" // attentive head-tilt while listening/thinking
            case .move: "Fly" // a bird with something to say takes wing
            case .react: "Jump" // the happy hop
            case .distress: "Fear"
            case .sleepy, .lie: "Sit"
            case .affection: "Clicked"
            case .fidget: "Idle_B"
            }
        }
    }
}

public extension CompanionDialect {
    /// When a resting companion sits, and lies down. Every companion sits after 20 quiet seconds
    /// (Android's fox timing); only the fox has a Lie clip, so only it lies down, after 75. The
    /// other pack's models ship Sit but no lying clip (their nearest, Death, is a collapse).
    /// Kev + claude-opus-5.5, 2026-12-05; the others' sit moved from two minutes to 20 s on 12-06.
    var restSchedule: RestSchedule {
        let sitAfter = CompanionChoreographer.sitAfter
        return switch self {
        case .fox: RestSchedule(sitAfter: sitAfter, lieAfter: 75)
        case .quaternius, .aquatic, .avian: RestSchedule(sitAfter: sitAfter, lieAfter: nil)
        }
    }
}

/// Quiet seconds at rest before a companion sits, and before it lies down (nil: it never does).
public struct RestSchedule: Equatable, Sendable {
    public let sitAfter: Double
    public let lieAfter: Double?

    public init(sitAfter: Double, lieAfter: Double?) {
        self.sitAfter = sitAfter
        self.lieAfter = lieAfter
    }
}

/// One installable companion. `clips` is the exact set of per-clip USDZ filenames
/// bundled for it (without the `.usdz` extension); `idleClip` is the resting clip
/// loaded first (and the one whose file carries the mesh the others bind onto).
public struct CompanionSpec: Equatable, Sendable, Identifiable {
    public let id: String
    public let displayName: String
    public let dialect: CompanionDialect
    public let clips: [String]
    /// By-eye fine-tune multiplied on top of the view's bounding-box auto-fit.
    public let scale: Float

    public init(id: String, displayName: String, dialect: CompanionDialect, clips: [String], scale: Float = 1.0) {
        self.id = id
        self.displayName = displayName
        self.dialect = dialect
        self.clips = clips
        self.scale = scale
    }

    /// The resting clip — what the companion idles on and the mesh-bearing file.
    public var idleClip: String {
        dialect.clipName(for: .rest)
    }

    // MARK: - Catalogue

    /// v1 ship companion — the site's hero, the leanest assets (~390 KB), and the
    /// fox dialect's special case proven first.
    public static let fox = CompanionSpec(
        id: "Fox",
        displayName: "Fox",
        dialect: .fox,
        clips: ["Survey", "Walk", "Run", "Sit", "Lie"]
    )

    /// Every known companion. The voice-mode picker self-limits to the subset that
    /// actually ships assets (CompanionAssets.isInstalled), so adding a creature is
    /// a spec line here plus its USDZ folder — no picker wiring.
    ///
    /// The companion-jam pair (2026-07-09): a squid and a sparrow, each with a
    /// nature-true dialect (aquatic swims/jets, avian flies/hops). Clips list
    /// = the full exported set; bundled ⊋ emittable is fine (Walk/Run/Sit/
    /// Clicked/Swim-for-the-bird are just bytes until a dialect wants them).
    public static let inkfish = CompanionSpec(
        id: "Inkfish",
        displayName: "Inkfish",
        dialect: .aquatic,
        clips: ["Idle_A", "Idle_B", "Walk", "Run", "Jump", "Fear", "Sit", "Clicked", "Swim", "Fly"]
    )

    public static let sparrow = CompanionSpec(
        id: "Sparrow",
        displayName: "Sparrow",
        dialect: .avian,
        clips: ["Idle_A", "Idle_B", "Walk", "Run", "Jump", "Fear", "Sit", "Clicked", "Swim", "Fly"]
    )

    /// Gecko's comeback (2026-07-17). Dropped 2026-06-21 when her converted
    /// clips froze on-device — later root-caused in #20 as two stacked traps
    /// (a SkelRoot prim named `Rig`, which RealityKit refuses to bind, and the
    /// Quirky pack's 11-frame compressed takes), both fixed in the pipeline.
    /// Re-exported with --retime 4; rkprobe --tick verified 8/8 clips MOVES.
    /// First creature to speak the plain `.quaternius` dialect.
    public static let gecko = CompanionSpec(
        id: "Gecko",
        displayName: "Gecko",
        dialect: .quaternius,
        clips: ["Idle_A", "Idle_B", "Walk", "Run", "Jump", "Fear", "Sit", "Clicked"]
    )

    /// Colobus (2026-07-17, same pipeline run as the gecko comeback):
    /// re-exported with --retime 4, rkprobe --tick 8/8 MOVES.
    public static let colobus = CompanionSpec(
        id: "Colobus",
        displayName: "Colobus",
        dialect: .quaternius,
        clips: ["Idle_A", "Idle_B", "Walk", "Run", "Jump", "Fear", "Sit", "Clicked"]
    )

    /// The Phosphor Fox (2026-07-26) — the site's hero look, made real in Blender.
    ///
    /// m1k3.app renders its fox as a dark body plus an *additive glowing wireframe
    /// shell* (`site/index.html` → `phosphorise()`): a see-through triangle lattice
    /// you can look straight through to the far legs. The app's `.phosphor` shading
    /// style is a different animal — a fresnel rim-glow, which lights the silhouette
    /// but has no interior lattice — so the two never matched.
    ///
    /// A shader can't close that gap honestly: a surface shader only draws on front
    /// faces over an opaque body, so the see-through quality (the thing that makes
    /// the site read as a wireframe sculpture) is unreachable. So the lattice is
    /// baked as **real geometry** instead. How — and why the modifier order is the
    /// crux — is documented with the code that does it, not duplicated here:
    /// `macos/tools/companion-pipeline/build_phosphor_fox.py`.
    ///
    /// Ships as its OWN creature rather than a re-skin: the LATTICE is in the asset.
    /// The app paints it as the site does (`SiteFoxPaint`, 2026-10-22): solid black
    /// triangles under the white lattice, the house default; a season (which wears
    /// `.phosphor`) colours the lattice instead. Same Khronos rig → same `.fox` dialect,
    /// same three clips.
    public static let phosphorFox = CompanionSpec(
        id: "PhosphorFox",
        displayName: "Phosphor Fox",
        dialect: .fox,
        clips: ["Survey", "Walk", "Run", "Sit", "Lie"]
    )

    /// The house companion first, then the rest in the order they joined the cast.
    public static let all: [CompanionSpec] = [.phosphorFox, .fox, .inkfish, .sparrow, .gecko, .colobus]

    /// Resolve a persisted picker id to a spec. The empty string (and any unknown
    /// id) means "pixel face" — the explicit pixel-face pick — and returns nil.
    public static func named(_ id: String) -> CompanionSpec? {
        all.first { $0.id == id }
    }
}
