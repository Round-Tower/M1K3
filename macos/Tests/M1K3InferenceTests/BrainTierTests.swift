//
//  BrainTierTests.swift
//  M1K3InferenceTests
//
//  Contract tests for the brain tiers — Mini / Lil / Big M1K3, the
//  "choose your brain" model selection echoed from the KMP app
//  (app/.../domain/ai/M1K3Tier.kt). Pure metadata + a RAM→tier recommendation
//  + a selection gate + a persistence round-trip, all Metal-free so they run
//  under `swift test`. The actual model download/generation is
//  verify-by-launch; THIS is the part we can pin.
//
//  Signed: Kev + claude-opus-4-8, 2026-06-08, Confidence 0.9, Prior: Unknown
//  Review: Kev + claude-fable-5, 2026-06-10 — four tiers (Gemma 4 era):
//  Lil → Qwen3.5-2B, Big → Gemma-4-E4B, new Huge gated to 32GB+.
//  Review: Kev + claude-opus-4-8, 2026-06-13 — Lil promoted Qwen3.5-2B → 4B:
//  the 2B-4bit ignored grounding and confabulated (greeted instead of answering,
//  invented facts on empty gate); 4B clears the reliability floor, same family
//  (xmlFunction tool-calls, pre-open-think) so it's a drop-in id swap.
//  Review: Kev + claude-fable-5, 2026-07-02 — Huge RETIRED (Qwen3-8B: weakest
//  tool-caller, nobody's favourite at anything; the all-gemma reshuffle).
//  Three tiers again; a persisted "huge" migrates to .big via
//  BrainTier(persisted:) — the Huge user is exactly who wants Big.
//  Review: Kev + claude-fable-5.1, 2026-09-06 — four tiers again — pocket (LFM2.5-1.2B as the non-AFM Mini): facts,
//  the measured 3.5 GB mobile floor, ordering, `offered(afm:)`, `recommended(…afm:)`, `easedToOfferedMini`.
//  Confidence 0.9.
//  Review: Kev + claude-opus-5-5, 2026-10-08 — Lil is Qwen3.5-4B (MLXVLM, sees) again, Kev's call on the
//  post-#509/#511 evals; ~3,060 MB download. Confidence 0.85.
//  Review: Kev + claude-fable-5.1, 2026-10-09 — pins the signed Lil RAM cap (5 GB own peak, MiB, inclusive).
//  Review: Kev + claude-fable-5.1, 2026-10-09 (2) — `imageReaders(platform:)`: the tiers an image decline
//  may name, derived from `supportsImageInput` and the platform floor (PR #526 review). Confidence 0.85.
//  Review: claude-opus-5-5, 2026-11-19 — localisation: the catalogued taglines and the Mini/Big card copy keep
//  their English bytes (each was a `+` join before it became one key).
//  Review: claude-opus-5-5, 2026-11-20 — byte counts via the one localised formatter; pins compare or assert structure. Confidence 0.75.
//  Review: claude-opus-5-5, 2026-11-20 (full suite) — imports Foundation for `Locale`; the bundle did not compile.
//  Review: claude-opus-5-5, 2026-11-21 (PR #876 review) — exact-string pins for the tiers' sizes in English,
//  German and French. Confidence 0.9.
//  Review: Kev + claude-opus-5-5, 2026-11-29 — Pocket's facts are LFM3's on the Mac host; `pocketModelByDevice` pins the
//  5 GB mobile floor both sides, and `pocketLineage` pins the LFM2.5 → LFM3 update path.
//  Review: Kev + claude-opus-5.5, 2026-12-06 — `modelName` (Kev: "name the models on each brain tier - at least in
//  Debug"): the repo without its org, Apple's for Mini. Confidence 0.9.
//  Review: Kev + claude-opus-5.6, 2026-12-24 — the names are for everyone now (`BrainModel`: name and maker), so the
//  Debug-only tests are gone; the name table is tested in BrainModelTests. Confidence 0.9.
//
//  Review: Kev + claude-sonnet-5-6, 2026-12-30 — Lil's mobile floor pinned at 7 GiB (the 8 GB class as devices report
//  it) and the box figures people are told. Confidence 0.8.

import Foundation
@testable import M1K3Inference
import Testing

struct BrainTierTests {
    @Test("each tier names the model behind it, and who made it")
    func models() {
        #expect(BrainTier.mini.model == BrainModel(name: "Apple Foundation Models", maker: nil))
        #expect(BrainTier.lil.model == BrainModel(name: "Qwen3.5 4B", maker: "Alibaba"))
        #expect(BrainTier.big.model == BrainModel(name: "Gemma 4 12B", maker: "Google"))
        // Pocket follows the repo each device resolves to.
        #expect(BrainModel(modelID: BrainTier.pocketModelID(platform: .mac, physicalMemoryGB: 16))
            == BrainModel(name: "LFM3 1.7B", maker: "Liquid AI"))
        #expect(BrainModel(modelID: BrainTier.pocketModelID(platform: .mobile, physicalMemoryGB: 3.8))
            == BrainModel(name: "LFM2.5 1.2B", maker: "Liquid AI"))
    }

    @Test("a menu title takes the model straight after the brain's name, ahead of any note")
    func titleWithModel() {
        let model = "Qwen3.5 4B"
        #expect(BrainTier.title("Lil", withModel: model) == "Lil · Qwen3.5 4B")
        #expect(BrainTier.title("Lil · ~2.9 GB download", withModel: model) == "Lil · Qwen3.5 4B · ~2.9 GB download")
        #expect(BrainTier.title("Mini (M1K3's own) · needs 8GB+", withModel: "LFM3 1.7B")
            == "Mini (M1K3's own) · LFM3 1.7B · needs 8GB+")
        #expect(BrainTier.title("Lil · ~2.9 GB download", withModel: nil) == "Lil · ~2.9 GB download")
    }

    @Test("the model shows to everyone, and never while store art is being captured")
    func shownModel() {
        #expect(BrainTier.lil.shownModel(capturingStoreArt: false) == BrainTier.lil.model)
        #expect(BrainTier.lil.shownModel(capturingStoreArt: true) == nil)
    }

    @Test("there are exactly four tiers, mini/pocket/lil/big — pocket is the Mini for devices without Apple Intelligence")
    func threeTiers() {
        #expect(BrainTier.allCases == [.mini, .pocket, .lil, .big])
    }

    @Test("every tier carries non-empty display copy")
    func copyIsPresent() {
        for tier in BrainTier.allCases {
            #expect(!tier.displayName.isEmpty)
            #expect(!tier.tagline.isEmpty)
            #expect(!tier.pitch.isEmpty)
            #expect(!tier.glyph.isEmpty)
        }
    }

    @Test("the catalogued taglines and card copy keep their English bytes")
    func catalogCopyEnglishBytes() {
        #expect(BrainTier.mini.tagline == "Fast and focused")
        #expect(BrainTier.pocket.tagline == "Fast and focused")
        #expect(BrainTier.lil.tagline == "Sharp and capable")
        #expect(BrainTier.big.tagline == "Full intelligence")
        #expect(BrainTier.mini.pitch == "My quickest brain, for everyday questions.")
        #expect(BrainTier.pocket.pitch == BrainTier.mini.pitch, "one Mini to the person, whichever model serves")
        #expect(BrainTier.lil.pitch == "My everyday brain: quick, and it sees pictures.")
        #expect(BrainTier.big.pitch == "The deep thinker. Slower, sharper, for the hard questions.")
    }

    @Test("Mini wears the Apple Intelligence symbol — it is Apple Intelligence")
    func miniGlyph() {
        #expect(BrainTier.mini.glyph == "apple.intelligence")
    }

    @Test("display names follow the M1K3 family naming")
    func displayNames() {
        #expect(BrainTier.mini.displayName == "Mini")
        #expect(BrainTier.lil.displayName == "Lil")
        #expect(BrainTier.big.displayName == "Big")
    }

    @Test("Mini runs on Apple Foundation Models with no download")
    func miniIsAppleNoDownload() {
        #expect(BrainTier.mini.backing == .appleFoundationModels)
        #expect(BrainTier.mini.approxDownloadMB == nil)
        #expect(!BrainTier.mini.requiresDownload)
    }

    @Test("the MLX tiers point at Qwen3.5-4B (Lil, sees) and gemma-4-12B (Big)")
    func mlxTierModels() {
        // lil is Qwen3.5-4B again since 2026-10-08 (Kev's call), loaded through MLXVLM so it SEES.
        // It left in July for dense Qwen3-4B-2507 on speed: every tool step re-prefilled the persona
        // (its MambaCache layers are never trimmable). #509's exact-seed checkpoints and #511's
        // orphan-</parameter> repair closed that: tier tool-use 19/20 at 5.9 s vs the 2507's 20/20 at
        // 5.5 s; x3 all kinds 292/324 incl. vision 42/48, same ~4.8 GB peak
        // (docs/evals/2026-10-07-lil-*, read in docs/evals/2026-10-06-release-1-1-record.md).
        #expect(BrainTier.lil.mlxModelID == "mlx-community/Qwen3.5-4B-MLX-4bit")
        #expect(BrainTier.lil.approxDownloadMB == 3060)
        // big is gemma-4-12B since 2026-07-15: both June blockers cleared on the
        // pinned mlx-swift-lm 3.31.4 (vision_embedder sanitize IS in the tag;
        // the RotatingKVCache.temporalOrder tool-use crash did not reproduce),
        // and the live-path CHATEVAL swept 13/13 vs e4b's 9/13 — see
        // macos/scratch/eval-2026-07-15-model-runs/RESULTS.md + MODEL_CHOICES.md.
        #expect(BrainTier.big.mlxModelID == "mlx-community/gemma-4-12B-it-4bit")
        #expect(BrainTier.mini.mlxModelID == nil)
        for tier in [BrainTier.lil, .big] {
            #expect((tier.approxDownloadMB ?? 0) > 0)
            #expect(tier.requiresDownload)
        }
    }

    /// Signed 2026-10-09 (Kev): Lil's RAM cap is its OWN peak — what the brain adds over what was
    /// resident (`BrainRun.ownPeakMemoryMB`), in the mebibytes MLX reports — on a 16 GB Mac, the
    /// smallest Mac that recommends Lil. Measured on master: incumbent Qwen3-4B 4.8 GB, Qwen3.5-4B
    /// 4.8 GB (both pass); gemma-4 E4B 10.3 GB is what it rejects. run_chateval.py flags a lil run
    /// over it (test_run_chateval.py).
    @Test("Lil's own-peak RAM cap: 5 GB on a 16 GB Mac — 4.8 GB passes, E4B's 10.3 GB is what it rejects")
    func lilOwnPeakCap() {
        #expect(BrainTier.lilOwnPeakCapGB == 5)
        #expect(BrainTier.lilOwnPeakCapMB == 5120)
        #expect(BrainTier.lilOwnPeakWithinCap(megabytes: 4915), "4.8 GB: the incumbent and Qwen3.5-4B")
        #expect(BrainTier.lilOwnPeakWithinCap(megabytes: 5120), "the cap itself is inside it")
        #expect(!BrainTier.lilOwnPeakWithinCap(megabytes: 5121))
        #expect(!BrainTier.lilOwnPeakWithinCap(megabytes: 10547), "10.3 GB: gemma-4 E4B")
    }

    @Test("★ Lil is the recommended FRONT at every Mac size — Big is never auto-resident")
    func recommendationByMemory() {
        #expect(BrainTier.recommended(forPhysicalMemoryGB: 8) == .mini)
        #expect(BrainTier.recommended(forPhysicalMemoryGB: 15.9) == .mini)
        #expect(BrainTier.recommended(forPhysicalMemoryGB: 16) == .lil)
        // ★ 2026-08-11, Kev's call on measured evidence: "lil is our snappy,
        // witty agent — and big is for deep reasoning." Big used to be the
        // automatic pick at 24GB+, which is why a 64GB Mac woke on the SLOW
        // brain. Same build, same fixtures, live path:
        //     lil 10,022ms median (max 18,132)
        //     big 30,500ms median (max 289,020)
        // Big is 3x slower with a tail that blew the 120s MCP deadline on an
        // ordinary question. It stays fully SELECTABLE (see the floors below) —
        // a user may still choose it — and it is reached for depth via
        // delegate_deep. It is simply never the automatic FRONT any more.
        #expect(BrainTier.recommended(forPhysicalMemoryGB: 23.9) == .lil)
        #expect(BrainTier.recommended(forPhysicalMemoryGB: 24) == .lil)
        #expect(BrainTier.recommended(forPhysicalMemoryGB: 48) == .lil)
        #expect(BrainTier.recommended(forPhysicalMemoryGB: 64) == .lil)
    }

    @Test("Big stays SELECTABLE everywhere it can run — the change is the default, not the ladder")
    func bigRemainsSelectable() {
        // Dropping Big from the RECOMMENDATION must not drop it from the
        // product. A user who wants the deep brain resident can still pick it.
        #expect(BrainTier.big.isSelectable(forPhysicalMemoryGB: 16))
        #expect(BrainTier.big.isSelectable(forPhysicalMemoryGB: 64))
        #expect(!BrainTier.big.isSelectable(forPhysicalMemoryGB: 8))
    }

    @Test("★ deep reasoning has its OWN floor, independent of what is recommended")
    func deepReasoningFloor() {
        // Load-bearing separation. `capped`/`recommended` now top out at Lil, so
        // anything asking "can this Mac run Big?" via `capped` would get NO
        // forever — silently killing delegate_deep's escalation, the very
        // feature Big is being reserved for. Deep reasoning keeps the 24GB
        // comfortable bar it always had.
        #expect(!BrainTier.supportsDeepReasoning(forPhysicalMemoryGB: 16))
        #expect(!BrainTier.supportsDeepReasoning(forPhysicalMemoryGB: 23.9))
        #expect(BrainTier.supportsDeepReasoning(forPhysicalMemoryGB: 24))
        #expect(BrainTier.supportsDeepReasoning(forPhysicalMemoryGB: 64))
    }

    @Test("mobile recommendation is conservative — never Big, Lil only on iPad-Pro/Vision-Pro RAM")
    func recommendationOnMobile() {
        // Physical RAM OVERSTATES the per-app jetsam budget on iOS/visionOS, and
        // Big (gemma-4-12B, ~7.4GB at inference) exceeds any current mobile budget —
        // so the mobile ladder tops out at Lil and only on ≥16GB devices.
        #expect(BrainTier.recommended(forPhysicalMemoryGB: 6, platform: .mobile) == .mini)
        #expect(BrainTier.recommended(forPhysicalMemoryGB: 8, platform: .mobile) == .mini)
        #expect(BrainTier.recommended(forPhysicalMemoryGB: 15.9, platform: .mobile) == .mini)
        // iPad Pro / Vision Pro (16GB+) comfortably run the 4-bit 4B Lil.
        #expect(BrainTier.recommended(forPhysicalMemoryGB: 16, platform: .mobile) == .lil)
        // Big is NEVER recommended on mobile, even at high RAM.
        #expect(BrainTier.recommended(forPhysicalMemoryGB: 24, platform: .mobile) == .lil)
        #expect(BrainTier.recommended(forPhysicalMemoryGB: 64, platform: .mobile) == .lil)
        // Both ladders now top out at Lil — but for DIFFERENT reasons, and the
        // distinction matters if either is ever retuned. Mobile: Big exceeds any
        // per-app jetsam budget, so it cannot run at all. Mac: Big runs fine and
        // is fully selectable, it is simply 3x slower than Lil (measured
        // 2026-08-11) and therefore the wrong DEFAULT.
        #expect(BrainTier.recommended(forPhysicalMemoryGB: 24) == .lil)
        #expect(BrainTier.recommended(forPhysicalMemoryGB: 24, platform: .mac) == .lil)
    }

    @Test("tiers order by capability — mini < pocket < lil < big")
    func tierOrdering() {
        #expect(BrainTier.mini < .pocket)
        #expect(BrainTier.pocket < .lil)
        #expect(BrainTier.lil < .big)
        #expect(BrainTier.allCases.sorted() == [.mini, .pocket, .lil, .big])
        // min/max read naturally off the ordering (what `capped` relies on).
        #expect(min(BrainTier.big, .lil) == .lil)
        #expect(max(BrainTier.mini, .big) == .big)
    }

    @Test("capped eases a too-heavy automatic pick down to the Mac's comfortable ceiling")
    func cappedDemotesTooHeavy() {
        // Big auto-picked on a 16GB Mac → eased to that Mac's ceiling (Lil).
        #expect(BrainTier.capped(.big, forPhysicalMemoryGB: 16) == .lil)
        // Belt-and-braces with Big's 16GB selection floor (2026-07-15): even if
        // a persisted .big pick predates the floor, the cap eases an 8GB Mac to
        // Mini instead of letting it swap-thrash.
        #expect(BrainTier.capped(.big, forPhysicalMemoryGB: 8) == .mini)
    }

    @Test("capped NEVER raises a tier — a light pick on a big Mac stays put (no silent download)")
    func cappedNeverRaises() {
        // A .lil pick on a 64GB Mac is left alone: raising to Big would start
        // a multi-GB download the user never asked for (#81's honesty rule).
        #expect(BrainTier.capped(.lil, forPhysicalMemoryGB: 64) == .lil)
        #expect(BrainTier.capped(.mini, forPhysicalMemoryGB: 8) == .mini)
        #expect(BrainTier.capped(.mini, forPhysicalMemoryGB: 128) == .mini)
    }

    @Test("capped now eases Big down to Lil — the AUTOMATIC path picks snappy")
    func cappedEasesBigToLil() {
        // `capped` governs the AUTOMATIC path only (auto-route's "let M1K3
        // choose"). With Lil the recommendation everywhere, asking M1K3 to
        // choose gets you the snappy brain — which is the whole point of the
        // 2026-08-11 change. This USED to return .big at 24GB+.
        #expect(BrainTier.capped(.big, forPhysicalMemoryGB: 48) == .lil)
        #expect(BrainTier.capped(.big, forPhysicalMemoryGB: 24) == .lil)
        #expect(BrainTier.capped(.lil, forPhysicalMemoryGB: 16) == .lil)
    }

    @Test("★ a user who CHOSE Big keeps it across a relaunch — capping is not demotion")
    func explicitBigSurvivesRestore() {
        // The safety property that makes the ladder change tolerable, and the
        // one most likely to be broken by a careless follow-up. `capped` easing
        // Big to Lil is correct for the AUTOMATIC path and would be a betrayal
        // on the RESTORE path: someone who deliberately picked the deep brain
        // must not be silently downgraded every time they quit the app.
        // `selectableOrEased` only eases a pick below its tier's HARD floor.
        #expect(BrainTier.selectableOrEased(.big, forPhysicalMemoryGB: 64) == .big)
        #expect(BrainTier.selectableOrEased(.big, forPhysicalMemoryGB: 24) == .big)
        #expect(BrainTier.selectableOrEased(.big, forPhysicalMemoryGB: 16) == .big)
        // Below Big's 16GB hard floor it still eases — that pick can't run.
        #expect(BrainTier.selectableOrEased(.big, forPhysicalMemoryGB: 8) != .big)
    }

    @Test("Lil's mobile floor admits the 8 GB class as devices REPORT it, and still excludes the 6 GB class")
    func lilMobileFloorAdmitsReportedEightGB() {
        // Devices report less than their label: 6 GB reads about 5.6, 8 GB about 7.5 (inferred).
        #expect(BrainTier.lil.isSelectable(forPhysicalMemoryGB: 7.5, platform: .mobile))
        #expect(BrainTier.lil.isSelectable(forPhysicalMemoryGB: 7.2, platform: .mobile))
        #expect(!BrainTier.lil.isSelectable(forPhysicalMemoryGB: 5.9, platform: .mobile))
        #expect(!BrainTier.lil.isSelectable(forPhysicalMemoryGB: 6, platform: .mobile))
        #expect(BrainTier.selectableOrEased(.lil, forPhysicalMemoryGB: 7.5, platform: .mobile) == .lil)
    }

    @Test("the memory a person is told is the label on the box, never the reading or the floor")
    func memoryIsStatedAsTheLabel() {
        #expect(BrainTier.lil.statedMemoryGB(platform: .mobile) == 8)
        #expect(BrainTier.pocket.statedMemoryGB(platform: .mobile) == 4)
        #expect(BrainTier.big.statedMemoryGB(platform: .mac) == 16)
        #expect(BrainTier.big.statedMemoryGB(platform: .mobile) == nil)
        #expect(BrainTier.lil.statedMemoryGB(platform: .mac) == nil)
        #expect(BrainTier.labelledMemoryGB(forReadingGB: 2.9) == 3)
        #expect(BrainTier.labelledMemoryGB(forReadingGB: 5.6) == 6)
        #expect(BrainTier.labelledMemoryGB(forReadingGB: 7.5) == 8)
        #expect(BrainTier.labelledMemoryGB(forReadingGB: 11.2) == 12)
    }

    @Test("Lil needs 8 GB on mobile — a 3 GB A12 iPad locks the card, a 12 GB iPhone 17 Pro passes (#227)")
    func lilMobileFloor() {
        // Kev's iPad (iPad11,6, 3 GB): picked Lil, iOS jetsam killed the load and
        // the relaunch re-entered the same brain — a crash loop. Lil is ~2.2 GB of
        // weights before KV; the per-app budget on a 3 GB device can never hold it.
        #expect(BrainTier.lil.minimumPhysicalMemoryGB(platform: .mobile) == 7)
        #expect(!BrainTier.lil.isSelectable(forPhysicalMemoryGB: 3, platform: .mobile))
        #expect(!BrainTier.lil.isSelectable(forPhysicalMemoryGB: 4, platform: .mobile))
        // 6 GB phones (iPhone 13 Pro / 14) are unmeasured — locked until a soak says otherwise.
        #expect(!BrainTier.lil.isSelectable(forPhysicalMemoryGB: 6, platform: .mobile))
        #expect(BrainTier.lil.isSelectable(forPhysicalMemoryGB: 8, platform: .mobile))
        #expect(BrainTier.lil.isSelectable(forPhysicalMemoryGB: 12, platform: .mobile))
        // Mini has no MLX footprint anywhere; the Mac ladder is untouched.
        #expect(BrainTier.mini.isSelectable(forPhysicalMemoryGB: 3, platform: .mobile))
        #expect(BrainTier.lil.minimumPhysicalMemoryGB(platform: .mac) == nil)
        #expect(BrainTier.lil.isSelectable(forPhysicalMemoryGB: 8, platform: .mac))
        // A persisted locked pick eases to a selectable tier on restore — the loop breaker.
        #expect(BrainTier.selectableOrEased(.lil, forPhysicalMemoryGB: 3, platform: .mobile) == .mini)
        #expect(BrainTier.selectableOrEased(.lil, forPhysicalMemoryGB: 12, platform: .mobile) == .lil)
    }

    @Test("Big is never selectable on mobile, whatever the RAM — a persisted Big eases down on restore")
    func bigNeverSelectableOnMobile() {
        for gigabytes in [8.0, 16, 64] {
            #expect(!BrainTier.big.isSelectable(forPhysicalMemoryGB: gigabytes, platform: .mobile))
        }
        // Eases to the mobile ladder's pick for that RAM: Mini under 16 GB, Lil at 16+.
        #expect(BrainTier.selectableOrEased(.big, forPhysicalMemoryGB: 8, platform: .mobile) == .mini)
        #expect(BrainTier.selectableOrEased(.big, forPhysicalMemoryGB: 16, platform: .mobile) == .lil)
        #expect(BrainTier.selectableOrEased(.big, forPhysicalMemoryGB: 64, platform: .mobile) == .lil)
        // The floor is infinite by design — callers must never format it through Int.
        #expect(BrainTier.big.minimumPhysicalMemoryGB(platform: .mobile) == .infinity)
        #expect(BrainTier.big.isSelectable(forPhysicalMemoryGB: 16, platform: .mac))
    }

    @Test("Big-12B carries the promised 16GB selection floor; Mini/Lil stay floorless (on the Mac)")
    func bigTwelveBSelectionFloor() {
        // The seam this test's predecessor kept warm ("gemma-4-12B will want it
        // back when Big upgrades") is now armed: 12B peaks ~7.4GB at inference
        // (2026-06-24 memloop, geometry unchanged), which an 8GB Mac physically
        // cannot hold — the card disables rather than letting an explicit pick
        // swap-thrash. 16GB is tight-but-runnable: selection stays permissive,
        // the RECOMMENDATION floor stays 24GB (recommendationByMemory above).
        #expect(BrainTier.big.minimumPhysicalMemoryGB == 16)
        #expect(!BrainTier.big.isSelectable(forPhysicalMemoryGB: 8))
        #expect(BrainTier.big.isSelectable(forPhysicalMemoryGB: 16))
        for tier in [BrainTier.mini, .lil] {
            #expect(tier.minimumPhysicalMemoryGB == nil)
            #expect(tier.isSelectable(forPhysicalMemoryGB: 8))
        }
    }

    @Test("a persisted pick below its tier's floor eases down; a selectable pick is never touched")
    func selectableOrEased() {
        // The 12B floor (2026-07-15) created a new boundary case: a persisted
        // .big on a sub-16GB Mac would render as a LOCKED row while still
        // running — stranded. Ease exactly that case through capped(); an
        // explicit pick that merely exceeds the RECOMMENDATION ceiling (Big on
        // a 16GB Mac) is legitimate and must never be demoted (#81's honesty
        // rule — capped() is for automatic picks only).
        #expect(BrainTier.selectableOrEased(.big, forPhysicalMemoryGB: 8) == .mini)
        #expect(BrainTier.selectableOrEased(.big, forPhysicalMemoryGB: 16) == .big)
        #expect(BrainTier.selectableOrEased(.big, forPhysicalMemoryGB: 64) == .big)
        #expect(BrainTier.selectableOrEased(.lil, forPhysicalMemoryGB: 8) == .lil)
        #expect(BrainTier.selectableOrEased(.mini, forPhysicalMemoryGB: 8) == .mini)
    }

    @Test("rawValue round-trips for @AppStorage persistence; retired 'huge' is not a live rawValue")
    func persistenceRoundTrip() {
        for tier in BrainTier.allCases {
            #expect(BrainTier(rawValue: tier.rawValue) == tier)
        }
        #expect(BrainTier(rawValue: "mini") == .mini)
        #expect(BrainTier(rawValue: "lil") == .lil)
        #expect(BrainTier(rawValue: "big") == .big)
        #expect(BrainTier(rawValue: "huge") == nil)
        #expect(BrainTier(rawValue: "nonsense") == nil)
    }

    @Test("persisted decoding migrates the retired 'huge' to Big — never a silent Mini downgrade")
    func persistedMigratesHugeToBig() {
        // A Huge user is exactly who wants Big (the biggest remaining brain).
        // Falling to nil at the read site would default them to Mini — hostile.
        #expect(BrainTier(persisted: "huge") == .big)
        // Live values decode unchanged.
        for tier in BrainTier.allCases {
            #expect(BrainTier(persisted: tier.rawValue) == tier)
        }
        // Junk still fails — the caller owns the default.
        #expect(BrainTier(persisted: "nonsense") == nil)
        #expect(BrainTier(persisted: "") == nil)
    }

    @Test("context-window metadata: big is the hard 8192 rotating window; dense-Qwen lil is wide")
    func contextWindowMetadata() {
        // big = gemma-4-12B → RotatingKVCache(maxSize: 8192): the load-bearing fact.
        #expect(BrainTier.big.approximateContextTokens == 8192)
        #expect(BrainTier.big.usesRotatingKVCache)
        // dense Qwen3 lil is unbounded (memory-bound, not truncation-bound) and wide.
        #expect(BrainTier.lil.approximateContextTokens == 32768)
        #expect(!BrainTier.lil.usesRotatingKVCache)
        // mini (AFM) is the DEVICE's window (MiniContextWindow) — the 4,096 floor in
        // tests, which never record one (suites run in parallel) — and not rotating.
        #expect(BrainTier.mini.approximateContextTokens == MiniContextWindow.floorTokens)
        #expect(!BrainTier.mini.usesRotatingKVCache)
        // Only big rotates — the clamp is a correctness bound there, a latency knob elsewhere.
        #expect(BrainTier.allCases.filter(\.usesRotatingKVCache) == [.big])
        // …but pocket's self-imposed 8k is a hard budget too: both get the history clamp.
        #expect(BrainTier.allCases.filter(\.hasClampedContext) == [.pocket, .big])
    }

    @Test("image input: Lil and Big through the VLM load path, Mini on macOS 27+")
    func imageInputCapability() {
        // big = gemma-4-12B loaded via VLMModelFactory (vision tower resident,
        // proven on-device 2026-07-14/19). The UI reads this to show/hide the
        // attach affordance; the mapping layer reads it to drop images before a
        // non-vision model.
        #expect(BrainTier.big.supportsImageInput)
        // lil = Qwen3.5-4B since 2026-10-08, its exact id routed through MLXVLM
        // (vision tower shipped in the conversion): vision 42/48 on the x3 run.
        #expect(BrainTier.lil.supportsImageInput)
        // mini (AFM): gains vision on macOS 27+ via FoundationModels'
        // Attachment API. The test runs on the build host — Xcode 27 → true.
        #if compiler(>=6.4)
            if #available(macOS 27.0, iOS 27.0, visionOS 27.0, *) {
                #expect(BrainTier.mini.supportsImageInput)
                #expect(Set(BrainTier.allCases.filter(\.supportsImageInput)) == [.mini, .lil, .big])
            } else {
                #expect(!BrainTier.mini.supportsImageInput)
                #expect(BrainTier.allCases.filter(\.supportsImageInput) == [.lil, .big])
            }
        #else
            #expect(!BrainTier.mini.supportsImageInput)
            #expect(BrainTier.allCases.filter(\.supportsImageInput) == [.lil, .big])
        #endif
    }

    /// The brains an AFM image decline may send the user to: the MLX tiers that see AND can be
    /// picked on this platform. Mini is the brain that just failed, so it is never named; Big's
    /// infinite mobile floor keeps it off a phone's list. Derived, so the decline can't go stale
    /// the way "Switch to Big" did once Lil (Qwen3.5-4B) learned to see (PR #526 review).
    @Test("image readers: Lil and Big on the Mac, Lil alone on mobile, never Mini or pocket")
    func imageReadersPerPlatform() {
        #expect(BrainTier.imageReaders(platform: .mac) == [.lil, .big])
        #expect(BrainTier.imageReaders(platform: .mobile) == [.lil])
        for platform in [BrainTier.DevicePlatform.mac, .mobile] {
            let readers = BrainTier.imageReaders(platform: platform)
            #expect(!readers.contains(.mini))
            #expect(!readers.contains(.pocket))
            #expect(readers.filter(\.supportsImageInput) == readers)
        }
    }

    // MARK: - Pocket: the Mini for devices without Apple Intelligence (2026-09-06)

    @Test("pocket shows as Mini, runs LFM3-1.7B on MLX on the Mac, one-time ~975 MB download")
    func pocketFacts() {
        #expect(BrainTier.pocket.displayName == "Mini")
        // swift test runs on the Mac, where Pocket is LFM3 at any RAM.
        #expect(BrainTier.pocket.backing == .mlx(modelID: "LiquidAI/LFM3-1.7B-MLX-4bit"))
        #expect(BrainTier.pocket.mlxModelID == "LiquidAI/LFM3-1.7B-MLX-4bit")
        #expect(BrainTier.pocket.approxDownloadMB == 975)
        #expect(BrainTier.pocket.requiresDownload)
        #expect(BrainTier.pocket.prefersFastThinking)
        #expect(!BrainTier.pocket.supportsImageInput)
        #expect(!BrainTier.pocket.usesRotatingKVCache)
        #expect(BrainTier.pocket.approximateContextTokens == 8192)
        #expect(BrainTier.pocket.glyph != BrainTier.mini.glyph)
        #expect(BrainTier(persisted: "pocket") == .pocket)
    }

    @Test("pocket's repo: LFM3 on any Mac and on a phone with 5 GB+ (6 GB devices), LFM2.5 on a 4 GB phone")
    func pocketModelByDevice() {
        let lfm3 = "LiquidAI/LFM3-1.7B-MLX-4bit"
        let lfm25 = "mlx-community/LFM2.5-1.2B-Instruct-4bit"
        #expect(BrainTier.pocketLFM3 == lfm3)
        #expect(BrainTier.pocketLFM25 == lfm25)
        #expect(BrainTier.pocketLFM3MinimumMobileGB == 5.0)
        // The Mac never steps down, whatever its RAM.
        #expect(BrainTier.pocketModelID(platform: .mac, physicalMemoryGB: 8) == lfm3)
        #expect(BrainTier.pocketModelID(platform: .mac, physicalMemoryGB: 3.8) == lfm3)
        // Phones: a 4 GB device reports about 3.8, a 6 GB one about 5.6; the floor sits between them.
        #expect(BrainTier.pocketModelID(platform: .mobile, physicalMemoryGB: 3.8) == lfm25)
        #expect(BrainTier.pocketModelID(platform: .mobile, physicalMemoryGB: 4.99) == lfm25)
        #expect(BrainTier.pocketModelID(platform: .mobile, physicalMemoryGB: 5.0) == lfm3)
        #expect(BrainTier.pocketModelID(platform: .mobile, physicalMemoryGB: 5.6) == lfm3)
        #expect(BrainTier.pocketModelID(platform: .mobile, physicalMemoryGB: 12) == lfm3)
        // Each repo's card size, whichever the device resolves to.
        #expect(BrainTier.pocketDownloadMB(forModelID: lfm3) == 975)
        #expect(BrainTier.pocketDownloadMB(forModelID: lfm25) == 630)
    }

    @Test("pocket's update path: LFM2.5 is LFM3's predecessor, so an existing Pocket keeps serving until the person taps Update")
    func pocketLineage() {
        // On the Mac (where swift test runs), Pocket resolves to LFM3.
        #expect(BrainTier.pocket.predecessorMLXModelID == BrainTier.pocketLFM25)
        #expect(BrainTier.pocket.lineageMLXModelIDs == [BrainTier.pocketLFM3, BrainTier.pocketLFM25])
        #expect(BrainTier(lineageModelID: BrainTier.pocketLFM25) == .pocket)
        // LFM2.5 already on disk, LFM3 not: load LFM2.5 and offer the update (no launch-gate download).
        let resolution = BrainTier.pocket.weightsResolution { $0 == BrainTier.pocketLFM25 }
        #expect(resolution == .predecessor(BrainTier.pocketLFM25, update: BrainTier.pocketLFM3))
        // A fresh install downloads LFM3 directly.
        #expect(BrainTier.pocket.weightsResolution { _ in false } == .download(BrainTier.pocketLFM3))
    }

    @Test("pocket: no Mac floor; 3.5 GB on mobile — the 3 GB A12 iPad fails its first generation (measured)")
    func pocketFloors() {
        #expect(BrainTier.pocket.minimumPhysicalMemoryGB(platform: .mac) == nil)
        // 3.5 GB on mobile: the 3 GB A12 iPad (reports ~2.9) loads LFM2 and dies on
        // the first generation (Metal compiler LLVM error on the bf16 gather kernel).
        #expect(BrainTier.pocket.minimumPhysicalMemoryGB(platform: .mobile) == 3.5)
        #expect(!BrainTier.pocket.isSelectable(forPhysicalMemoryGB: 2.9, platform: .mobile))
        #expect(BrainTier.pocket.isSelectable(forPhysicalMemoryGB: 3.8, platform: .mobile))
    }

    @Test("pocket sits between mini and lil in the ladder")
    func pocketOrder() {
        #expect(BrainTier.mini < BrainTier.pocket)
        #expect(BrainTier.pocket < BrainTier.lil)
    }

    @Test("offered tiers: exactly one of mini/pocket per device — pocket replaces mini whenever AFM is blocked")
    func offered() {
        #expect(BrainTier.offered(afm: .available) == [.mini, .lil, .big])
        #expect(BrainTier.offered(afm: .notReady) == [.mini, .lil, .big])
        #expect(BrainTier.offered(afm: .blocked(userFixable: true)) == [.pocket, .lil, .big])
        #expect(BrainTier.offered(afm: .blocked(userFixable: false)) == [.pocket, .lil, .big])
    }

    @Test("the ladder recommends pocket where it would have recommended an unavailable Mini")
    func ladderWithoutAFM() {
        #expect(BrainTier.recommended(forPhysicalMemoryGB: 8, platform: .mac, afm: .blocked(userFixable: false)) == .pocket)
        #expect(BrainTier.recommended(forPhysicalMemoryGB: 8, platform: .mac, afm: .available) == .mini)
        #expect(BrainTier.recommended(forPhysicalMemoryGB: 16, platform: .mac, afm: .blocked(userFixable: true)) == .lil)
        // The ladder names pocket even below its floor — MobileBrainMenu applies the floor.
        #expect(BrainTier.recommended(forPhysicalMemoryGB: 2.9, platform: .mobile, afm: .blocked(userFixable: false)) == .pocket)
        #expect(BrainTier.recommended(forPhysicalMemoryGB: 6, platform: .mobile, afm: .notReady) == .mini)
    }

    @Test("a persisted Mini eases to whichever Mini this device can run — and back")
    func easedToOfferedMini() {
        // Blocked: the AFM Mini never answers here — pocket does.
        #expect(BrainTier.mini.easedToOfferedMini(afm: .blocked(userFixable: false)) == .pocket)
        #expect(BrainTier.mini.easedToOfferedMini(afm: .blocked(userFixable: true)) == .pocket)
        // Apple Intelligence back on: the instant Mini takes over (pocket is no longer offered).
        #expect(BrainTier.pocket.easedToOfferedMini(afm: .available) == .mini)
        // notReady is a transient sync: neither direction moves.
        #expect(BrainTier.mini.easedToOfferedMini(afm: .notReady) == .mini)
        #expect(BrainTier.pocket.easedToOfferedMini(afm: .notReady) == .pocket)
        // An explicit heavier pick is sovereign.
        #expect(BrainTier.lil.easedToOfferedMini(afm: .blocked(userFixable: false)) == .lil)
        #expect(BrainTier.big.easedToOfferedMini(afm: .available) == .big)
    }

    @Test("offered(afm:including:) keeps the serving tier visible through the notReady window")
    func offeredIncludingActive() {
        // Apple Intelligence just switched on, assets syncing, pocket still answering.
        #expect(BrainTier.offered(afm: .notReady, including: .pocket) == [.mini, .pocket, .lil, .big])
        // Already offered: unchanged.
        #expect(BrainTier.offered(afm: .available, including: .lil) == [.mini, .lil, .big])
        #expect(BrainTier.offered(afm: .blocked(userFixable: true), including: .pocket) == [.pocket, .lil, .big])
        // A stranded AFM Mini on a blocked device is never rescued — it cannot answer.
        #expect(BrainTier.offered(afm: .blocked(userFixable: false), including: .mini) == [.pocket, .lil, .big])
        #expect(BrainTier.offered(afm: .blocked(userFixable: true), including: .mini) == [.pocket, .lil, .big])
    }

    @Test("one download-size formatter for every shell: decimal units (1 GB = 1000 MB), in the person's language")
    func downloadSizeLabel() {
        let english = Locale(identifier: "en_US")
        let german = Locale(identifier: "de_DE")
        // Megabytes below a gigabyte stay megabytes; the number is the quoted one, not a 1024 conversion.
        #expect(BrainTier.downloadSizeLabel(megabytes: 630, locale: english).contains("630"))
        #expect(BrainTier.downloadSizeLabel(megabytes: 630, locale: english).contains("MB"))
        // 1000 MB is exactly one gigabyte (decimal), where the binary divisor would give 0.98.
        #expect(BrainTier.downloadSizeLabel(megabytes: 1000, locale: english).hasPrefix("1"))
        #expect(BrainTier.downloadSizeLabel(megabytes: 1000, locale: english).contains("GB"))
        // 1500 MB: the decimal separator follows the locale ("1.5 GB" vs "1,5 GB").
        let en = BrainTier.downloadSizeLabel(megabytes: 1500, locale: english)
        let de = BrainTier.downloadSizeLabel(megabytes: 1500, locale: german)
        #expect(en.contains("1.5") && en.contains("GB"))
        #expect(de.contains("1,5") && de.contains("GB"))
        // English is byte-identical to the label it replaced: one decimal over a gigabyte (the PR #876 review
        // caught "3.06 GB" and "1 GB" from the byte-count formatter). The tiers' own sizes, exactly.
        #expect(BrainTier.downloadSizeLabel(megabytes: 630, locale: english) == "630 MB")
        #expect(BrainTier.downloadSizeLabel(megabytes: 1000, locale: english) == "1.0 GB")
        #expect(BrainTier.downloadSizeLabel(megabytes: 3060, locale: english) == "3.1 GB")
        #expect(BrainTier.downloadSizeLabel(megabytes: 6740, locale: english) == "6.7 GB")
        // Translated: the separator and the unit follow the locale.
        #expect(BrainTier.downloadSizeLabel(megabytes: 3060, locale: german) == "3,1\u{00A0}GB", "a no-break space")
        #expect(BrainTier.downloadSizeLabel(megabytes: 3060, locale: Locale(identifier: "fr_FR")) == "3,1\u{202F}Go", "a narrow no-break space")
    }

    @Test("a pocket below its floor eases to Mini (unready → the shell's Home-only path), never to itself")
    func pocketBelowFloorEasesToMiniNotItself() {
        // The 3 GB A12 iPad, Apple Intelligence blocked: easedToOfferedMini says pocket,
        // the floor says no — the landing is Mini, and the shell reads hasLocalBrain == false.
        let eased = BrainTier.selectableOrEased(.pocket, forPhysicalMemoryGB: 2.9, platform: .mobile)
        #expect(eased == .mini)
        #expect(!BrainTier.pocket.isSelectable(forPhysicalMemoryGB: 2.9, platform: .mobile))
        // Above the floor it stays.
        #expect(BrainTier.selectableOrEased(.pocket, forPhysicalMemoryGB: 3.8, platform: .mobile) == .pocket)
    }
}
