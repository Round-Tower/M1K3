//
//  BrainTier.swift
//  M1K3Inference
//
//  The three brains the user chooses between at onboarding — Mini / Lil / Big
//  M1K3 — echoing the KMP app's tier concept (app/.../domain/ai/M1K3Tier.kt).
//  Mini is Apple Foundation Models (instant, on-device, no download); Lil and
//  Big are local MLX models that download once. Pure value type in the seam
//  module (no MLX import), so its metadata + the device recommendation + the
//  selection gate + persistence are `swift test`-able; AppEnvironment maps
//  `.backing` to a concrete provider.
//
//  Model mapping (2026-06-13, mlx-swift-lm 3.31.3): Lil = Qwen3.5-4B,
//  Big = Gemma-4-E4B (the gemma-3n-E4B successor). Huge = Qwen3.5-9B — the
//  intended gemma-4-12B uses a `gemma4_unified` arch that 3.31.3 cannot load
//  (probe-verified, Gate B); swap the id once upstream registers it.
//
//  Signed: Kev + claude-opus-4-8, 2026-06-08, Confidence 0.8, Prior: Unknown
//  Review: Kev + claude-fable-5, 2026-06-10 — Gemma 4 era: four tiers, new
//  RAM thresholds (Big is ~7GB at inference now → recommended floor 24GB),
//  Huge selectable at 32GB+, recommended at 48GB+.
//  Review: Kev + claude-opus-4-8, 2026-06-13 — Lil 2B → 4B. The 2B-4bit was
//  below the floor for grounded generation + tool use (ignored good sources,
//  confabulated on an empty gate); 4B is the same Qwen3.5 family so tool-call
//  format (xmlFunction) + pre-open-think resolve unchanged. ~3GB, still fits 16GB.
//  Review: Kev + claude-opus-4-8, 2026-06-30 — added approximateContextTokens +
//  usesRotatingKVCache (the long-context work). big=8192 is the HARD gemma-4
//  RotatingKVCache window (past it the persona/grounding head silently rotates
//  out); lil/huge=32768 unbounded KVCacheSimple. HistoryBudgetPolicy clamps the
//  conversation replay below the rotating window. Token counts are estimates —
//  on-device SelfTest verify-owed (the [SPIKE]); the gemma cliff is code-grounded.
//  Review: Kev + claude-opus-4-8, 2026-06-22 — Lil/Huge moved OFF Qwen3.5 to
//  DENSE Qwen3 (Qwen3-4B-4bit / Qwen3-8B-4bit). Qwen3.5 is a GatedDeltaNet
//  hybrid whose per-timestep recurrent scan CPU-spikes on mlx-swift-lm 3.31.3.
//  NOTE: the Qwen3.5 mapping/claims ABOVE are now historical — dense Qwen3 routes
//  to .json tools (NOT xmlFunction) and does NOT pre-open <think> (verified vs the
//  real Qwen3 template); quantized KV stays safe (attentionWithCacheUpdate path).
//  See macos/docs/MODEL_CHOICES.md.
//  Review: Kev + claude-fable-5, 2026-07-02 — HUGE RETIRED (the all-gemma
//  reshuffle, step 1). Qwen3-8B was the weakest tool-caller and nobody's
//  favourite at anything; gemma-4 native tool-calling is Kev-verified live on
//  3.31.4. Three tiers again. A persisted "huge" migrates to .big via
//  `init(persisted:)` — never a silent Mini downgrade. The memory-floor /
//  isSelectable seam is KEPT (returns nil today): gemma-4-12B takes the Big
//  slot with a floor once upstream fixes RotatingKVCache.temporalOrder.
//  Review: Kev + claude-fable-5.1, 2026-09-05 — platform-aware selection floor: Lil is 8 GB on .mobile,
//  Big never (a 3 GB A12 iPad crash-looped on Lil, #227); every Mac accessor unchanged.
//  Review: Kev + claude-fable-5.1, 2026-09-05 — Mini's glyph is `apple.intelligence` (Kev's call, mobile QA pass);
//  pinned in BrainTierTests. Confidence now 0.9.
//  Review: Kev + claude-fable-5.1, 2026-09-06 — the pocket tier: LFM2.5-1.2B on MLX (~630 MB, ctx 8192) shown as
//  "Mini" only where Apple Intelligence is blocked — `offered(afm:)` lists exactly one of mini/pocket,
//  `recommended(…afm:)` swaps mini→pocket when blocked, `easedToOfferedMini(afm:)` moves a persisted pick either
//  way. Mobile floor 3.5 GB is MEASURED, not memory: the 3 GB A12 iPad loads LFM2 then fatals on its first
//  generation (Metal compiler LLVM error on MLX's bf16 gather kernel); 4 GB A13s untested. Mac eval through the
//  tier path: 91/140 live path ×2 (open 16/16, tool 6/12, security 0/14). Confidence now 0.8.
//  Review: Kev + claude-opus-4-6, 2026-09-17 — supportsImageInput gains .mini on macOS 27+ via
//  FoundationModels' Attachment(imageURL:) API, gated with #if compiler(>=6.4) + @available.
//  Confidence now 0.85.
//  Review: claude-opus-5-5, 2026-11-20 — user-visible English reaches the string catalog; English unchanged. Confidence 0.8.
//
//  Review: Kev + claude-opus-5-5, 2026-09-27, Confidence 0.85 — `.mini`'s window is MiniContextWindow.current (the
//  device's, recorded at launch; 4,096 floor), no longer a literal 4,096.
//  Review: Kev + claude-opus-5-5, 2026-10-08, Confidence 0.85 — Lil is Qwen3.5-4B again (Kev's call on the
//  post-#509/#511 evals): ~3,060 MB, and it SEES (supportsImageInput, vision 42/48 on MLXVLM). The window
//  and rotating-cache notes now say hybrid: KVCacheSimple + MambaCache (MLXVLM Qwen35.newCache).
//  Review: Kev + claude-fable-5.1, 2026-10-09, Confidence 0.85 — `lilOwnPeakCapGB` (5 GB own peak on a
//  16 GB Mac, MiB) signs the RAM cap the 1.1 bake-off applied by hand: 4.8 GB passes, E4B's 10.3 is out.
//  Review: Kev + claude-fable-5.1, 2026-10-09 (2), Confidence 0.85 — `imageReaders(platform:)` +
//  `DevicePlatform.current`: the tiers Mini's image decline may name, derived from `supportsImageInput`
//  and the platform floor (PR #526 review: "Switch to Big" went stale the day Lil learned to see).
//  Review: claude-opus-5-5, 2026-11-19 — localisation Phase 0: `tagline` and `detail` resolve from M1K3Inference's
//  catalog (`bundle: .module`); rg shows only views and accessibility labels read them. Each card line is one key
//  (no `+` join); `HostPlatform.yourDevice` stays an English argument. `displayName`, `heartbeatDescriptor` untouched.
//  English unchanged.
//  Review: claude-opus-5-5, 2026-11-19 — review fold: the Pocket and Lil card lines are now one whole sentence per
//  platform (`#if os`, the VoiceTier pattern), so a translator writes the device noun in the sentence instead of
//  receiving `HostPlatform.yourDevice` as an English argument ("Läuft vollständig auf your machine."). `detail` is
//  display-only (rg: OnboardingCards and OnboardingScreen); `HostPlatform` stays the prompt surface's English.
//  English bytes unchanged, pinned against `HostPlatform.yourDevice` in BrainTierTests.
//  Review: claude-opus-5-5, 2026-11-21 (PR #876 review) — `downloadSizeLabel` formats a measurement with one
//  decimal over a gigabyte: the byte-count formatter printed "3.06 GB" and "1 GB" where English always said
//  "3.1 GB" and "1.0 GB". English is byte-identical again; the unit and separator still localise. Confidence 0.9.
//  Review: Kev + claude-opus-5-5, 2026-11-29 — Pocket is LFM3-1.7B on the Mac and on 5 GB+ phones, LFM2.5-1.2B on 4 GB
//  phones (`pocketModelID`, Kev's call; docs/evals/2026-11-29-lfm3-*). `approxDownloadMB` follows the resolved repo.
//  Confidence 0.8: the Mac numbers are measured; a 6 GB phone is inferred from the 2,126 MB Mac peak; 4 GB keeps LFM2.5.
//  Review: Kev + claude-opus-5.5, 2026-12-06 — `modelName`, the model behind a tier, for the Debug builds' brain rows
//  (Kev: "name the models on each brain tier - at least in Debug so it's easy for me to see"). Confidence 0.9.

import Foundation

/// How a brain actually runs.
public enum BrainBacking: Sendable, Equatable {
    /// Apple's built-in on-device model — instant, no download.
    case appleFoundationModels
    /// A local MLX model identified by its HuggingFace id (downloads on first use).
    case mlx(modelID: String)
}

/// One of the three M1K3 brains. `rawValue` ("mini"/"lil"/"big") is the
/// stable persistence key — decode stored values through `init(persisted:)`,
/// which also migrates the retired "huge" (2026-07-02) to `.big`.
public enum BrainTier: String, CaseIterable, Identifiable, Sendable, Comparable {
    case mini
    /// The Mini for devices WITHOUT Apple Intelligence (a 3 GB A12 iPad, an
    /// older iPhone, a Mac with it switched off): LFM3-1.7B on MLX (~975 MB), LFM2.5-1.2B (~630 MB) on a 4 GB
    /// phone (`pocketModelID`).
    /// Shown as "Mini" — pickers offer exactly one of `.mini`/`.pocket` per
    /// device (`offered(afm:)`), so the name never doubles up. A distinct case
    /// rather than a device-dependent `.mini` so persistence, the simulator
    /// guard, the interim bridge and the AFM-only budgets keep their meaning
    /// (challenger, 2026-09-06). Tool-use 5/6 live path once PR #232 rendered
    /// its tool block in trained key order; open-chat 7–8/8 at ~1.9 s/turn.
    case pocket
    case lil
    case big

    public var id: String {
        rawValue
    }

    /// Decode a persisted tier string, migrating retired tiers instead of
    /// failing: "huge" (retired 2026-07-02, was Qwen3-8B) → `.big` — the Huge
    /// user is exactly who wants the biggest remaining brain, and a nil at the
    /// read site would silently default them to Mini. Junk still returns nil;
    /// the caller owns the default.
    public init?(persisted raw: String) {
        if raw == "huge" {
            self = .big
            return
        }
        self.init(rawValue: raw)
    }

    /// Capability/resource ordering: mini < lil < big. Explicit (NOT the
    /// `allCases` declaration order) so a future reorder can't silently change it.
    /// Drives `capped` and any "is this a heavier brain?" comparison.
    private var weight: Int {
        switch self {
        case .mini: 0
        case .pocket: 1
        case .lil: 2
        case .big: 3
        }
    }

    public static func < (lhs: BrainTier, rhs: BrainTier) -> Bool {
        lhs.weight < rhs.weight
    }

    public var displayName: String {
        switch self {
        case .mini, .pocket: "Mini"
        case .lil: "Lil"
        case .big: "Big"
        }
    }

    /// Speed-first tiers: in auto thinking-mode they don't burn a `<think>` phase
    /// on a plain grounded lookup (only on genuinely analytic or long asks), where
    /// the heavier tiers keep the grounded ⇒ think default. Mini is Apple Foundation
    /// Models (no think toggle), so the flag is a harmless no-op there; Lil is the
    /// MLX speed tier this actually accelerates.
    public var prefersFastThinking: Bool {
        self == .mini || self == .pocket || self == .lil
    }

    /// How the heartbeat digest explains the tier in apposition — "Running on
    /// Big, the larger brain." A bare proper noun in a bare-generate prompt
    /// reads as a housemate (three live pulses kept Big company on the shelf,
    /// 2026-08-30).
    public var heartbeatDescriptor: String {
        switch self {
        case .mini: "the built-in brain"
        case .pocket: "the small brain"
        case .lil: "the smaller brain"
        case .big: "the larger brain"
        }
    }

    /// The one-line personality hook (lifted from the KMP tiers). Display-only: read by the
    /// brain cards, pickers and their accessibility labels, never by a prompt, so it resolves
    /// from M1K3Inference's catalog.
    public var tagline: String {
        switch self {
        case .mini, .pocket:
            String(localized: "Fast and focused", bundle: .module, comment: "Tagline under the brain name Mini.")
        case .lil:
            String(localized: "Sharp and capable", bundle: .module, comment: "Tagline under the brain name Lil.")
        case .big:
            String(localized: "Full intelligence", bundle: .module, comment: "Tagline under the brain name Big.")
        }
    }

    /// The longer capability description shown on the brain card. Display-only (the
    /// onboarding cards on both shells), so it resolves from M1K3Inference's catalog.
    public var detail: String {
        switch self {
        case .mini:
            String(
                localized: "Apple's built-in on-device model. No download. The quickest way to start.",
                bundle: .module,
                comment: "Brain card copy for Mini (Apple's on-device model)."
            )
        case .pocket:
            Self.pocketDetail
        case .lil:
            Self.lilDetail
        case .big:
            String(
                localized: "Maximum capability, fully local. The full M1K3.",
                bundle: .module,
                comment: "Brain card copy for Big. M1K3 is the app's name."
            )
        }
    }

    /// Platform-honest wording: the same card renders in the iOS/visionOS shell,
    /// where "your Mac" would be a lie on an iPhone (caught on-simulator,
    /// 2026-07-18; consolidated onto HostPlatform same-day — macOS bytes frozen,
    /// pinned in BrainTierTests). One whole sentence per platform, so a translation
    /// carries its own device noun; the English matches `HostPlatform.yourDevice`,
    /// which stays the prompt surface's English.
    private static var lilDetail: String {
        #if os(macOS)
            String(
                localized: "A fully local engine — multi-turn conversation, memory, and reasoning that keeps up with you. Runs entirely on your machine.",
                bundle: .module,
                comment: "Brain card copy for Lil, on a Mac (\"your machine\" is the Mac)."
            )
        #elseif os(visionOS)
            String(
                localized: "A fully local engine — multi-turn conversation, memory, and reasoning that keeps up with you. Runs entirely on your Vision Pro.",
                bundle: .module,
                comment: "Brain card copy for Lil, on Apple Vision Pro. Vision Pro is Apple's product name: keep it untranslated."
            )
        #else
            String(
                localized: "A fully local engine — multi-turn conversation, memory, and reasoning that keeps up with you. Runs entirely on your device.",
                bundle: .module,
                comment: "Brain card copy for Lil, on an iPhone or iPad (\"your device\")."
            )
        #endif
    }

    /// Pocket's card (shown as Mini where Apple Intelligence is unavailable), one sentence
    /// per platform for the same reason as `lilDetail`.
    private static var pocketDetail: String {
        #if os(macOS)
            String(
                localized: "A small brain of M1K3's own, for devices without Apple Intelligence. One-time download. Runs entirely on your machine.",
                bundle: .module,
                comment: "Brain card copy for Mini without Apple Intelligence, on a Mac (\"your machine\" is the Mac). M1K3 is the app's name."
            )
        #elseif os(visionOS)
            String(
                localized: "A small brain of M1K3's own, for devices without Apple Intelligence. One-time download. Runs entirely on your Vision Pro.",
                bundle: .module,
                comment: "Brain card copy for Mini without Apple Intelligence, on Apple Vision Pro. M1K3 is the app's name; Vision Pro is Apple's product name: keep both untranslated."
            )
        #else
            String(
                localized: "A small brain of M1K3's own, for devices without Apple Intelligence. One-time download. Runs entirely on your device.",
                bundle: .module,
                comment: "Brain card copy for Mini without Apple Intelligence, on an iPhone or iPad (\"your device\"). M1K3 is the app's name."
            )
        #endif
    }

    /// SF Symbol for the brain card. Mini wears Apple Intelligence's own mark
    /// (it IS Apple Intelligence); Lil/Big keep speed → power.
    public var glyph: String {
        switch self {
        case .mini: "apple.intelligence"
        case .pocket: "bolt.circle.fill"
        case .lil: "bolt.fill"
        case .big: "brain.head.profile.fill"
        }
    }

    public var backing: BrainBacking {
        switch self {
        case .mini: .appleFoundationModels
        // LFM3-1.7B on the Mac and 6 GB+ phones, LFM2.5-1.2B on 4 GB phones (`pocketModelID`, 2026-11-29).
        case .pocket: .mlx(modelID: Self.pocketModelID(platform: .current, physicalMemoryGB: Self.livePhysicalMemoryGB))
        // Qwen3.5-4B since 2026-10-08 (Kev's call), loaded through MLXVLM so Lil SEES
        // (vision 42/48). Lil was Qwen3.5 until 2026-07-16 and left for dense
        // Qwen3-4B-Instruct-2507 on speed: its MambaCache layers are never
        // trimmable, so every tool step re-prefilled the persona + palette (~2,585
        // tokens, 6.8 s). #509's exact-seed checkpoints and #511's orphan-
        // </parameter> repair closed it: tier tool-use 19/20 at 5.9 s vs the
        // 2507's 20/20 at 5.5 s; x3 all kinds 292/324 at the same ~4.8 GB peak.
        // Weaker on code-gen (24/30 vs 30/30) and grounded-Q (18/24 vs 21/24);
        // far stronger on interview (15/15 vs 4/15). Thinks only on strong
        // analytic asks (ThinkingPolicy's speed tier). docs/evals/2026-10-07-lil-*.
        case .lil: .mlx(modelID: "mlx-community/Qwen3.5-4B-MLX-4bit")
        // gemma-4-12B since 2026-07-15 (was e4b): both June blockers cleared on
        // the pinned mlx-swift-lm 3.31.4 — the vision_embedder sanitize fix IS
        // in the tag, and the RotatingKVCache.temporalOrder tool-use crash did
        // not reproduce (full tool arm, exit 0). Live-path CHATEVAL: 13/13 vs
        // e4b's 9/13 (incl. a 17-min code-gen melt), reasoning 6/6 vs 3/6,
        // prompt-leak 7/7 vs 4/7. Cost: ~2.6× slower tool turns. See
        // docs/MODEL_CHOICES.md (2026-07-15 entry) for the full matrix.
        case .big: .mlx(modelID: "mlx-community/gemma-4-12B-it-4bit")
        }
    }

    /// LFM3-1.7B (Liquid): 381 vs LFM2.5's 312 of 450 and 372 vs Mini's 322 on the Mac (docs/evals/2026-11-29-lfm3-*),
    /// ~975 MB, 2,126 MB peak on the Mac against LFM2.5's 1,784. Standard wiring (the pocket shape cost it 190 → 174).
    public static let pocketLFM3 = "LiquidAI/LFM3-1.7B-MLX-4bit"
    /// LFM2.5-1.2B (Liquid, 2026-09-05 eval): 630 MB, ~1.0 GB active / 1.77 GB peak on the Mac, lfm2 tool dialect.
    public static let pocketLFM25 = "mlx-community/LFM2.5-1.2B-Instruct-4bit"
    /// The physical memory a phone needs for LFM3 in Pocket's seat. 6 GB devices report about 5.6, 4 GB ones about
    /// 3.8. LFM3 needs ~340 MB more than LFM2.5, and 4 GB is unmeasured (the iPhone 11 soak is owed): a floor at
    /// what's measured, widened only by a soak (Kev, 2026-11-29). Pinned in BrainTierTests.
    public static let pocketLFM3MinimumMobileGB = 5.0

    /// Pocket's repo on `platform` with `physicalMemoryGB` of RAM. Pure; `backing` passes the live values.
    public static func pocketModelID(platform: DevicePlatform, physicalMemoryGB: Double) -> String {
        platform == .mac || physicalMemoryGB >= pocketLFM3MinimumMobileGB ? pocketLFM3 : pocketLFM25
    }

    /// Pocket's approximate download for one of its repos: LFM3's shard is 973 MB (the pin), LFM2.5's 630.
    public static func pocketDownloadMB(forModelID modelID: String) -> Int {
        modelID == pocketLFM3 ? 975 : 630
    }

    /// This device's physical RAM in GB (GiB, as `ProcessInfo` reports it).
    public static var livePhysicalMemoryGB: Double {
        Double(ProcessInfo.processInfo.physicalMemory) / 1_073_741_824
    }

    /// The model behind the tier as a person reads it: the repo without its org ("Qwen3.5-4B-MLX-4bit"), or Apple's
    /// for Mini. Pocket names the repo this device resolves to. Shown on the brain rows of Debug builds only.
    public var modelName: String {
        mlxModelID.map(Self.modelName(forModelID:)) ?? "Apple Foundation Models"
    }

    /// The model line a brain row shows: the model's name in a Debug build, nil in a release, and nil while the
    /// screengrab harness captures store art (the plates are shot from Debug builds; a model id never goes in).
    public func debugModelLine(debugBuild: Bool, capturingStoreArt: Bool) -> String? {
        debugBuild && !capturingStoreArt ? modelName : nil
    }

    /// `title` with `model` after the brain's own name and ahead of any note ("Lil · ~2.9 GB download" →
    /// "Lil · Qwen3.5-4B-MLX-4bit · ~2.9 GB download"); `title` alone when there is no model line.
    public static func title(_ title: String, withModel model: String?) -> String {
        guard let model else { return title }
        guard let note = title.range(of: " · ") else { return title + " · " + model }
        return title[..<note.lowerBound] + " · " + model + title[note.lowerBound...]
    }

    /// A HuggingFace id without its org; a bare id as it is.
    public static func modelName(forModelID modelID: String) -> String {
        modelID.split(separator: "/").last.map(String.init) ?? modelID
    }

    /// The HuggingFace model id for an MLX-backed tier, or `nil` for Mini (Apple).
    public var mlxModelID: String? {
        if case let .mlx(modelID) = backing { return modelID }
        return nil
    }

    /// Approx one-time download in MB, or `nil` for the no-download Apple tier.
    /// Rough estimates surfaced as "~NN MB"; the real size shows on the progress
    /// bar at download time. lil is Qwen3.5-4B incl. its vision tower (HF index,
    /// 2026-10-08: 3,061 MB — existing Lil users pay one re-download after the
    /// swap, as they did for the 2507 in July); big is
    /// gemma-4-12B (HF index, 2026-07-15 — same one-time ~6.7GB re-download
    /// story; the model gate's progress bar is the honest surface for both).
    public var approxDownloadMB: Int? {
        switch self {
        case .mini: nil
        case .pocket: mlxModelID.map(Self.pocketDownloadMB(forModelID:))
        case .lil: 3060
        case .big: 6740
        }
    }

    public var requiresDownload: Bool {
        approxDownloadMB != nil
    }

    /// Approximate USABLE context window in tokens — a per-tier FACT, not a knob,
    /// used by `HistoryBudgetPolicy` to size the conversation replay. It is the
    /// budget layer's hard upper bound, especially on a rotating-KV tier.
    /// - `mini` (Apple Foundation Models): the DEVICE's window —
    ///   `MiniContextWindow.current`, recorded at launch from
    ///   `SystemLanguageModel.contextSize` (4,096 on an M1 Max; the WWDC26
    ///   sample shows 8,192), the 4,096 floor until then. AFM throws on
    ///   overflow, so a smaller report is believed, never rounded up.
    /// - `lil` (Qwen3.5 hybrid, `maxKVSize == nil`: `KVCacheSimple` on the attention
    ///   layers, `MambaCache` on the GatedDeltaNet ones): the native ~32K window;
    ///   growth is MEMORY-bounded, never silently truncated.
    /// - `big` (gemma-4-12B, `RotatingKVCache(maxSize: 8192)`): a HARD 8192-token
    ///   sliding window — past it the head (persona + grounding) rotates OUT
    ///   during prefill with no error. Same cache geometry as the e4b it
    ///   replaced (gemma-4 family stays off the quantized-KV allow-list).
    ///   See `usesRotatingKVCache`.
    public var approximateContextTokens: Int {
        switch self {
        case .mini: MiniContextWindow.current
        // LFM2.5 advertises 32k; 8k keeps the KV inside a small device's
        // jetsam budget — the 3 GB iPad is the design target, measured there.
        case .pocket: 8192
        case .lil: 32768
        case .big: 8192
        }
    }

    /// Whether this tier can consume an attached image. Big (gemma-4-12B)
    /// loads through VLMModelFactory with its vision tower resident (proven
    /// on-device 2026-07-14/19, ~zero RAM delta vs the text-only load). Mini
    /// (AFM) gains vision on macOS 27 via FoundationModels' Attachment API.
    /// The UI reads this to show/hide the attach affordance; the provider-side
    /// mapping drops images (loudly) for any tier where this is false.
    public var supportsImageInput: Bool {
        // Lil (Qwen3.5-4B) and Big (gemma-4-12B) load through MLXVLM with their vision towers.
        if self == .lil || self == .big { return true }
        #if compiler(>=6.4)
            if self == .mini {
                if #available(macOS 27.0, iOS 27.0, visionOS 27.0, *) { return true }
            }
        #endif
        return false
    }

    /// True when the backing model uses a fixed sliding-window KV cache
    /// (`RotatingKVCache`): exceeding `approximateContextTokens` silently drops the
    /// prompt HEAD rather than erroring, so the budget layer must clamp BELOW it
    /// (with margin for the char≈token estimate). Only `big` (gemma-4-12B) today;
    /// lil's Qwen3.5 uses unbounded `KVCacheSimple` + `MambaCache`. Verified against
    /// `MLXBrainProvider`'s per-family cache config (see docs/MODEL_CHOICES.md).
    public var usesRotatingKVCache: Bool {
        self == .big
    }

    /// Tiers whose window is a HARD budget the history policy must protect
    /// with the safety margin and the 2048-token live generation cap: Big
    /// (RotatingKVCache truncates) and pocket (8k self-imposed so a 3.5 GB
    /// device's KV stays inside its jetsam budget — an unbounded KVCacheSimple
    /// that must never be asked to grow past it). Distinct from
    /// `usesRotatingKVCache`, which is about the cache MECHANISM.
    public var hasClampedContext: Bool {
        self == .big || self == .pocket
    }

    /// "630 MB" / "2.2 GB" from an approx MB figure (1 GB = 1000 MB, matching
    /// how download sizes are quoted to users) — the one formatter every shell
    /// copies from.
    ///
    /// Built on `ByteCountFormatStyle` with the `.decimal` style (1 GB = 1000 MB, never the binary 1024), so the
    /// digits and the unit follow the person's language ("3.1 GB", "3,1 GB", "3,1 Go"). `locale` is injectable
    /// for tests; the shells use the current one.
    public static func downloadSizeLabel(megabytes: Int, locale: Locale = .current) -> String {
        // A measurement, not ByteCountFormatStyle: that prints "3.06 GB" and "1 GB" where the English label always
        // said "3.1 GB" and "1.0 GB". One decimal over a gigabyte, none under; the unit and separator localise.
        let overAGigabyte = megabytes >= 1000
        let size = overAGigabyte
            ? Measurement(value: Double(megabytes) / 1000, unit: UnitInformationStorage.gigabytes)
            : Measurement(value: Double(megabytes), unit: UnitInformationStorage.megabytes)
        let style = Measurement<UnitInformationStorage>.FormatStyle(
            width: .abbreviated, locale: locale, usage: .asProvided,
            numberFormatStyle: .number.precision(.fractionLength(overAGigabyte ? 1 : 0))
        )
        return size.formatted(style)
    }

    /// The memory floor below which this brain shouldn't even be SELECTABLE
    /// (the card disables with a "needs NN GB" badge), or nil for no gate.
    /// Distinct from `recommended` — selection is permissive, recommendation
    /// is comfortable. The seam kept warm since Huge retired (2026-07-02) is
    /// armed again for 12B-Big (2026-07-15): ~7.4GB peak at inference is
    /// physically impossible on an 8GB Mac, so an explicit pick there would
    /// only swap-thrash. 16GB is tight-but-runnable; the RECOMMENDATION floor
    /// stays 24GB.
    public var minimumPhysicalMemoryGB: Double? {
        minimumPhysicalMemoryGB(platform: .mac)
    }

    /// The same floor, per platform. On iOS/iPadOS the per-app jetsam budget is
    /// well under physical RAM: Lil's ~2.2 GB of weights (plus KV) cannot load on
    /// a 3 GB A12 iPad — the load is killed and a relaunch into the persisted pick
    /// loops (#227, Kev's iPad, 2026-09-05). 8 GB = the iPhone 15 Pro-class and
    /// later, the only cohort with any evidence behind it; 6 GB phones are
    /// unmeasured and stay locked until a soak says otherwise (loosen here + the
    /// test). Big is never SELECTABLE on mobile — the pickers don't list it, and
    /// an infinite floor makes a persisted/migrated `.big` ease down on restore
    /// instead of warming gemma-4-12B on a phone (the same loop, different brain).
    public func minimumPhysicalMemoryGB(platform: DevicePlatform) -> Double? {
        switch (self, platform) {
        case (.mini, _): nil
        case (.pocket, .mac): nil
        // MEASURED 2026-09-06 on the 3 GB A12 iPad (iPad11,6, iPadOS 26.4): the
        // 632 MB download and the load both succeed ("brain warm: Mini ready",
        // ~2 s from disk), then the FIRST generation dies — MTLCompilerService
        // hits an LLVM ERROR building the pipeline for MLX's bfloat16 gather
        // kernel (gather_frontbfloat16_int32_int_2) and MLX fatals. Not memory
        // (the library compiled; free pages were ~120 MB but no jetsam fired):
        // the A12 GPU cannot build that kernel. 3.5 GB excludes the whole 3 GB
        // A12 class (XR/XS, iPad 8/Air 3/mini 5 — they report ~2.9) and admits
        // 4 GB devices (which report ~3.8); those A13s are UNTESTED and may need
        // the fp16-scale checkpoint (follow-up issue) — the Lil precedent: a
        // floor at the measured failure, widened only by a soak.
        case (.pocket, .mobile): 3.5
        case (.lil, .mac): nil
        // 8 GB was measured on the dense Qwen3-4B. Qwen3.5-4B (2026-10-08) loads through MLXVLM and
        // peaked ~4.8 GB on the Mac, over the 4 GB mobile memoryLimit: UNMEASURED on an iPhone. If the
        // device soak fails, `.infinity` here (the Big precedent) eases a persisted Lil to Mini.
        case (.lil, .mobile): 8
        case (.big, .mac): 16
        case (.big, .mobile): .infinity
        }
    }

    /// Whether this Mac has enough memory to offer the tier at all.
    public func isSelectable(forPhysicalMemoryGB gigabytes: Double) -> Bool {
        isSelectable(forPhysicalMemoryGB: gigabytes, platform: .mac)
    }

    /// Whether this device has enough memory to offer the tier at all.
    public func isSelectable(forPhysicalMemoryGB gigabytes: Double, platform: DevicePlatform) -> Bool {
        guard let floor = minimumPhysicalMemoryGB(platform: platform) else { return true }
        return gigabytes >= floor
    }

    /// RAM at which running Big is COMFORTABLE — the bar for reaching the deep
    /// tier on demand (delegate_deep), as opposed to running it as the resident
    /// front. Deliberately NOT derived from `recommended`/`capped`: those now
    /// top out at Lil, so `capped(.big, …) == .big` is false everywhere and any
    /// caller asking "can this Mac run Big?" through them would get NO forever,
    /// silently disabling escalation — the one job Big is being kept for.
    ///
    /// 24GB is the same comfortable bar Big's recommendation used to carry; the
    /// number didn't change, only what it governs.
    /// The tiers a picker shows on a device with this Apple Intelligence
    /// state: `.pocket` stands in for `.mini` whenever AFM is blocked (either
    /// reason — the user can still flip it on, and the menu then changes at
    /// the next launch), so a device never sees two brains called "Mini".
    /// `.notReady` is a transient asset sync: Mini stays listed.
    public static func offered(afm: AFMAvailability) -> [BrainTier] {
        allCases.filter { tier in
            switch tier {
            case .mini: !afm.isBlocked
            case .pocket: afm.isBlocked
            case .lil, .big: true
            }
        }
    }

    /// `offered(afm:)` plus the tier that is ACTIVE right now if the set would
    /// omit it — the `.notReady` window after a user switches Apple Intelligence
    /// on while pocket is serving (`easedToOfferedMini` keeps pocket then). A
    /// picker must never show no row for the brain that is answering.
    public static func offered(afm: AFMAvailability, including active: BrainTier) -> [BrainTier] {
        let base = offered(afm: afm)
        // The AFM Mini on a blocked device is the one "active" tier that cannot
        // serve (a below-floor pocket eases onto it): re-admitting it would make
        // `MobileBrainMenu.hasLocalBrain` true and defeat the Home-only path
        // (#230, PR #234 review 12).
        if active == .mini, afm.isBlocked { return base }
        return base.contains(active) ? base : allCases.filter { base.contains($0) || $0 == active }
    }

    /// The persisted pick, moved onto the Mini this device can actually run:
    /// `.mini` → `.pocket` when Apple Intelligence is blocked (a restored AFM
    /// Mini would sit unready forever — #230's shape), `.pocket` → `.mini` once
    /// it is back (`offered` no longer lists pocket). `.notReady` moves nothing;
    /// any other tier is sovereign.
    public func easedToOfferedMini(afm: AFMAvailability) -> BrainTier {
        switch (self, afm) {
        case (.mini, .blocked): .pocket
        case (.pocket, .available): .mini
        default: self
        }
    }

    public static let deepReasoningFloorGB: Double = 24

    /// Lil's RAM cap, SIGNED 2026-10-09 (Kev): 5 GB of the brain's OWN peak — what it adds
    /// over what was already resident (`BrainRun.ownPeakMemoryMB`: MLX peak minus the
    /// embedder and any earlier brain) — on a 16 GB Mac, the smallest Mac that recommends
    /// Lil (`recommended`). Measured on master, ×3 all kinds, one brain per launch: the
    /// incumbent Qwen3-4B 4.8 GB and Qwen3.5-4B 4.8 GB both fit; gemma-4 E4B's 10.3 GB is what
    /// the cap rejects (MODEL_CHOICES.md 2026-10-08). A Lil candidate
    /// over it is not Lil, whatever it scores. `run_chateval.py summarise` flags a lil run that
    /// exceeds it; `lilOwnPeakCapMB` is the same number in the mebibytes MLX reports.
    public static let lilOwnPeakCapGB: Double = 5

    /// `lilOwnPeakCapGB` in MiB — the unit of `peakMemoryMB` / `ownPeakMemoryMB`
    /// (MLXMemoryBudget divides by 1,048,576), NOT the 1000-MB "GB" of download sizes.
    public static let lilOwnPeakCapMB: Int = .init(lilOwnPeakCapGB * 1024)

    /// Whether a measured own peak (MiB) is inside Lil's cap. Inclusive: the cap is the
    /// number itself, not a strict bound.
    public static func lilOwnPeakWithinCap(megabytes: Int) -> Bool {
        megabytes <= lilOwnPeakCapMB
    }

    /// Whether this Mac can comfortably host Big for a deep dive.
    public static func supportsDeepReasoning(forPhysicalMemoryGB gigabytes: Double) -> Bool {
        gigabytes >= deepReasoningFloorGB
    }

    /// The brain best matched to this Mac's memory, echoing KMP's device tiers.
    /// Big (gemma-4-12B) peaks ~7.4GB at inference — recommending it on a
    /// 16GB Mac that also runs a browser would be hostile, so its floor
    /// is 24GB. Big is the ceiling for every larger Mac (Huge retired
    /// 2026-07-02). Tunable thresholds.
    public static func recommended(
        forPhysicalMemoryGB gigabytes: Double,
        platform: DevicePlatform = .mac,
        afm: AFMAvailability = .available
    ) -> BrainTier {
        let ladder = recommendedByMemory(forPhysicalMemoryGB: gigabytes, platform: platform)
        // Where the ladder lands on a Mini this device can't run, the Mini it
        // CAN run: pocket (the offered-set rule, one Mini per device).
        return ladder == .mini && afm.isBlocked ? .pocket : ladder
    }

    private static func recommendedByMemory(
        forPhysicalMemoryGB gigabytes: Double,
        platform: DevicePlatform
    ) -> BrainTier {
        switch platform {
        case .mac:
            // ★ Lil is the FRONT at every Mac size (2026-08-11, Kev: "lil is our
            // snappy, witty agent — and big is for deep reasoning"). Big used to
            // be the automatic pick at 24GB+, which is precisely why a 64GB Mac
            // woke on the SLOWEST brain it could choose. Measured same-build,
            // same fixtures, live path: lil 10,022ms median (max 18,132) vs big
            // 30,500ms (max 289,020) — 3x slower with a tail that blew the 120s
            // MCP deadline on an ordinary question.
            //
            // Big is NOT retired: still fully selectable (minimumPhysicalMemoryGB
            // 16), still the deep tier, still reached on demand via delegate_deep
            // — see `supportsDeepReasoning`. What changed is only which brain you
            // get without asking.
            switch gigabytes {
            case 16...: .lil
            default: .mini
            }
        case .mobile:
            // Physical RAM OVERSTATES the per-app jetsam budget on iOS/visionOS, and
            // Big (gemma-4-12B, ~7.4GB at inference) exceeds any current mobile budget —
            // so the mobile ladder tops out at Lil, and only on ≥16GB iPad Pro /
            // Vision Pro. Everything smaller stays on Mini (Apple Foundation Models,
            // no MLX footprint). Tunable, and verify-by-launch on real devices.
            switch gigabytes {
            case 16...: .lil
            default: .mini
            }
        }
    }

    /// Which platform class a memory-based recommendation is for. The RAM→tier
    /// ladder differs: on iOS/visionOS physical RAM overstates the usable budget,
    /// so the mobile ladder is deliberately more conservative (see `recommended`).
    public enum DevicePlatform: Sendable, Equatable {
        case mac
        case mobile

        /// The platform this process runs on: the Mac, or the iOS/visionOS shell.
        public static var current: DevicePlatform {
            #if os(macOS)
                .mac
            #else
                .mobile
            #endif
        }
    }

    /// The brains an image decline may send the user to: the MLX tiers that see AND can be
    /// picked on `platform` (a finite floor — Big's infinite mobile floor keeps it off a phone).
    /// Mini (AFM) is never listed: it is the brain that just failed to read the image. Derived
    /// rather than written, so the decline can't say "Switch to Big" after Lil learned to see.
    public static func imageReaders(platform: DevicePlatform) -> [BrainTier] {
        allCases.filter { tier in
            tier.mlxModelID != nil && tier.supportsImageInput
                && tier.minimumPhysicalMemoryGB(platform: platform) != .infinity
        }
    }

    /// Convenience: the recommendation for the machine we're running on.
    public static var recommendedForThisMac: BrainTier {
        recommendedForThisMac(afm: .available)
    }

    /// The same, for the Mac's live Apple Intelligence state (pocket when blocked).
    public static func recommendedForThisMac(afm: AFMAvailability) -> BrainTier {
        recommended(forPhysicalMemoryGB: physicalMemoryGB, afm: afm)
    }

    /// Ease an AUTOMATIC brain pick down to what this much memory comfortably
    /// runs — never heavier than `recommended(forPhysicalMemoryGB:)`. LOWER-ONLY:
    /// a pick already at or below the comfortable ceiling is returned unchanged;
    /// this never RAISES a tier, because raising would start a silent multi-GB
    /// download the user never asked for (the onboarding flow owns that choice —
    /// see #81's download honesty). The point is to stop auto-routing from keeping
    /// a too-heavy brain on a small Mac (Big has no hard memory floor, so without
    /// this it would ride along on an 8GB machine and thrash swap). Manual
    /// selection is the user's sovereign choice and is deliberately NOT capped.
    public static func capped(
        _ tier: BrainTier, forPhysicalMemoryGB gigabytes: Double, platform: DevicePlatform = .mac
    ) -> BrainTier {
        // DELIBERATELY memory-only (afm defaults to .available): a pocket below
        // its floor on a blocked device must land on `.mini` — unready, so the
        // shell's Home-only path (#230) takes over — never stay on a pocket the
        // device cannot load (PR #234 review 10 proposed threading afm here;
        // that would re-open the doomed-load door the floor closed). Pinned in
        // BrainTierTests.pocketBelowFloorEasesToMiniNotItself.
        min(tier, recommended(forPhysicalMemoryGB: gigabytes, platform: platform))
    }

    /// Convenience: `capped` for the machine we're running on.
    public static func cappedForThisMac(_ tier: BrainTier) -> BrainTier {
        capped(tier, forPhysicalMemoryGB: physicalMemoryGB)
    }

    /// Restore-boundary easing: a persisted pick BELOW its tier's hard floor
    /// eases down via `capped` (it would otherwise run while its own picker row
    /// renders locked — stranded); any selectable pick passes through UNTOUCHED.
    /// Deliberately narrower than `capped` alone: an explicit pick that merely
    /// exceeds the RECOMMENDATION ceiling (Big on a 16GB Mac) is legitimate —
    /// demoting it would violate #81's never-touch-an-explicit-pick honesty rule.
    /// Armed by the 12B floor (2026-07-15); a no-op while no tier carried one.
    public static func selectableOrEased(
        _ tier: BrainTier, forPhysicalMemoryGB gigabytes: Double, platform: DevicePlatform = .mac
    ) -> BrainTier {
        tier.isSelectable(forPhysicalMemoryGB: gigabytes, platform: platform)
            ? tier
            : capped(tier, forPhysicalMemoryGB: gigabytes, platform: platform)
    }

    /// Convenience: whether this tier is selectable on the machine we're on.
    public var isSelectableOnThisMac: Bool {
        isSelectable(forPhysicalMemoryGB: Self.physicalMemoryGB)
    }

    private static var physicalMemoryGB: Double {
        Double(ProcessInfo.processInfo.physicalMemory) / 1_073_741_824
    }
}
