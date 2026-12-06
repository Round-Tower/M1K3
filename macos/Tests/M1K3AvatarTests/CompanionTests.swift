import M1K3Avatar
import Testing

/// CompanionSpec + ClipMapper: the pure layer that turns an AvatarState into a
/// named animation clip for a 3D companion, across the two model dialects
/// (Quaternius pack vs the Khronos Fox). RealityKit playback is verify-by-launch;
/// this maths carries the tests.
struct CompanionTests {
    // MARK: - Gait resolution (dialect-independent)

    // 2026-10-01: this used to pin "excited → .react gait regardless of activity".
    // That WAS the bug — generating derives excited, so a streaming reply looped
    // Jump/Run and the move clip never played. The react beat is now a one-shot
    // fired by CompanionChoreographer; the loop gait follows the activity.
    @Test("excited no longer hijacks the loop gait — the activity drives it")
    func excitedDoesNotLoopReact() {
        for activity in AvatarActivity.allCases {
            let state = AvatarState(emotion: .excited, activity: activity)
            #expect(ClipMapper.gait(for: state) != .react)
        }
    }

    @Test("sleepy at idle settles; sleepy while busy follows the activity")
    func sleepyGait() {
        #expect(ClipMapper.gait(for: AvatarState(emotion: .sleepy, activity: .idle)) == .sleepy)
        #expect(ClipMapper.gait(for: AvatarState(emotion: .sleepy, activity: .generating)) == .move)
    }

    @Test("error activity and distressed emotions show the distress gait")
    func distressGait() {
        #expect(ClipMapper.gait(for: .error) == .distress)
        #expect(ClipMapper.gait(for: AvatarState(emotion: .angry, activity: .idle)) == .distress)
        #expect(ClipMapper.gait(for: AvatarState(emotion: .sad, activity: .idle)) == .distress)
    }

    @Test("calm activities map to rest, engaged ones to alert/move")
    func activityGaits() {
        #expect(ClipMapper.gait(for: .idle) == .rest)
        #expect(ClipMapper.gait(for: AvatarState(emotion: .neutral, activity: .listening)) == .alert)
        #expect(ClipMapper.gait(for: AvatarState(emotion: .thinking, activity: .thinking)) == .alert)
        #expect(ClipMapper.gait(for: AvatarState(emotion: .excited, activity: .generating)) == .move) // excited no longer wins
        #expect(ClipMapper.gait(for: AvatarState(emotion: .happy, activity: .generating)) == .move)
        #expect(ClipMapper.gait(for: AvatarState(emotion: .happy, activity: .speaking)) == .move)
    }

    // MARK: - Dialect clip names

    @Test("Quaternius dialect names every gait with a pack clip")
    func quaterniusClipNames() {
        #expect(CompanionDialect.quaternius.clipName(for: .rest) == "Idle_A")
        #expect(CompanionDialect.quaternius.clipName(for: .alert) == "Idle_B")
        #expect(CompanionDialect.quaternius.clipName(for: .move) == "Walk")
        #expect(CompanionDialect.quaternius.clipName(for: .react) == "Jump")
        #expect(CompanionDialect.quaternius.clipName(for: .distress) == "Fear")
        #expect(CompanionDialect.quaternius.clipName(for: .sleepy) == "Sit")
        #expect(CompanionDialect.quaternius.clipName(for: .affection) == "Clicked")
        #expect(CompanionDialect.quaternius.clipName(for: .fidget) == "Idle_B")
    }

    @Test("Fox dialect collapses missing gaits onto its 5 clips")
    func foxClipNames() {
        #expect(CompanionDialect.fox.clipName(for: .rest) == "Survey")
        #expect(CompanionDialect.fox.clipName(for: .alert) == "Survey") // no distinct alert clip
        #expect(CompanionDialect.fox.clipName(for: .move) == "Walk")
        #expect(CompanionDialect.fox.clipName(for: .react) == "Run")
        #expect(CompanionDialect.fox.clipName(for: .distress) == "Run")
        #expect(CompanionDialect.fox.clipName(for: .sleepy) == "Sit") // M1K3's own, keyed on the rig (2026-12-05)
        #expect(CompanionDialect.fox.clipName(for: .lie) == "Lie")
        #expect(CompanionDialect.fox.clipName(for: .fidget) == "Survey") // no fidget clip
        #expect(CompanionDialect.fox.clipName(for: .affection) == "Run")
    }

    /// Kev + claude-opus-5.5, 2026-12-05, Prior: Unknown (this file is unsigned) — the fox's Sit and Lie.
    @Test("a dialect with no Lie clip lies down as it sits")
    func lieFallsBackToSit() {
        for dialect in [CompanionDialect.quaternius, .aquatic, .avian] {
            #expect(dialect.clipName(for: .lie) == dialect.clipName(for: .sleepy), "\(dialect)")
        }
    }

    /// Kev, 2026-12-06: every companion sits as soon as the fox does; only the fox has a Lie clip.
    @Test("every companion sits after 20 quiet seconds; only the fox then lies down, at 75")
    func restSchedules() {
        #expect(CompanionChoreographer.sitAfter == 20)
        #expect(CompanionDialect.fox.restSchedule == RestSchedule(sitAfter: 20, lieAfter: 75))
        for dialect in [CompanionDialect.quaternius, .aquatic, .avian] {
            #expect(dialect.restSchedule == RestSchedule(sitAfter: 20, lieAfter: nil), "\(dialect)")
        }
    }

    @Test("aquatic dialect: move is Swim and react is Fly — never the land gaits")
    func aquaticClipNames() {
        #expect(CompanionDialect.aquatic.clipName(for: .rest) == "Idle_A")
        #expect(CompanionDialect.aquatic.clipName(for: .alert) == "Idle_B")
        #expect(CompanionDialect.aquatic.clipName(for: .move) == "Swim") // gliding, never trudging
        #expect(CompanionDialect.aquatic.clipName(for: .react) == "Fly") // the squid jet
        #expect(CompanionDialect.aquatic.clipName(for: .distress) == "Fear")
    }

    @Test("avian dialect: move is Fly and react is Jump")
    func avianClipNames() {
        #expect(CompanionDialect.avian.clipName(for: .rest) == "Idle_A")
        #expect(CompanionDialect.avian.clipName(for: .alert) == "Idle_B")
        #expect(CompanionDialect.avian.clipName(for: .move) == "Fly") // a bird with something to say takes wing
        #expect(CompanionDialect.avian.clipName(for: .react) == "Jump") // the happy hop
        #expect(CompanionDialect.avian.clipName(for: .distress) == "Fear")
    }

    // MARK: - The load-bearing invariant

    @Test("every spec ships every clip its mapper can ever emit (no missing-clip crash)")
    func everyEmittedClipIsBundled() {
        for spec in CompanionSpec.all {
            for gait in CompanionGait.allCases {
                let clip = spec.dialect.clipName(for: gait)
                #expect(spec.clips.contains(clip), "\(spec.id) is missing emitted clip \(clip)")
            }
        }
    }

    @Test("the idle clip a spec advertises is the one it rests on")
    func idleClipIsRestClip() {
        for spec in CompanionSpec.all {
            #expect(spec.idleClip == spec.dialect.clipName(for: .rest))
            #expect(spec.clips.contains(spec.idleClip))
        }
    }

    // MARK: - Spec catalogue

    @Test("Fox is the v1 ship companion, with the fox dialect")
    func foxSpec() {
        let fox = CompanionSpec.fox
        #expect(fox.id == "Fox")
        #expect(fox.dialect == .fox)
        #expect(fox.clips == ["Survey", "Walk", "Run", "Sit", "Lie"])
        #expect(fox.scale > 0)
    }

    @Test("Phosphor Fox is the Blender-built lattice fox, sharing the fox dialect")
    func phosphorFoxSpec() {
        let phos = CompanionSpec.phosphorFox
        #expect(phos.id == "PhosphorFox")
        #expect(phos.displayName == "Phosphor Fox")
        // Same Khronos source rig, so the same fox dialect and clips — the phosphor
        // look is baked geometry, not a different animation vocabulary.
        #expect(phos.dialect == .fox)
        #expect(phos.clips == CompanionSpec.fox.clips)
        #expect(phos.scale > 0)
        // Distinct creature, not a re-skin of the same id (the picker keys on id).
        #expect(phos.id != CompanionSpec.fox.id)
    }

    @Test("clip(for:) resolves through gait → dialect in one hop")
    func endToEndClip() {
        #expect(ClipMapper.clip(for: .idle, dialect: .fox) == "Survey")
        #expect(ClipMapper.clip(for: .error, dialect: .quaternius) == "Fear")
        #expect(ClipMapper.clip(for: AvatarState(emotion: .excited, activity: .speaking), dialect: .quaternius) == "Walk")
    }

    // MARK: - Selection resolution (picker ↔ persisted id)

    @Test("named resolves a bundled id, and treats empty/unknown as the pixel face")
    func namedResolution() {
        #expect(CompanionSpec.named("Fox") == .fox)
        // Gecko's comeback (2026-07-17): the 06-21 drop was the Rig-prim trap +
        // the pack's 11-frame takes, both fixed in #20 — re-exported with
        // --retime 4, rkprobe --tick 8/8 MOVES. The old stale-id-→-nil pin
        // reverses: a persisted "Gecko" now resolves to a real creature again.
        #expect(CompanionSpec.named("Gecko") == .gecko)
        // Colobus joins the same day, same pipeline run (rkprobe 8/8 MOVES).
        #expect(CompanionSpec.named("Colobus") == .colobus)
        #expect(CompanionSpec.named("PhosphorFox") == .phosphorFox)
        #expect(CompanionSpec.named("") == nil) // the pixel-face sentinel
        #expect(CompanionSpec.named("pixel") == nil)
        #expect(CompanionSpec.named("Wolpertinger") == nil)
    }

    @Test("shipped companions report installed; their whole clip set is bundled")
    func installedReflectsBundle() {
        for spec in CompanionSpec.all {
            #expect(CompanionAssets.isInstalled(spec))
            // Every declared clip is actually on disk (so no gait silently dead-ends).
            #expect(CompanionAssets.clipURLs(for: spec).count == spec.clips.count, "\(spec.id) missing clips")
        }
    }

    // MARK: - Crossfade

    @Test("crossfade duration is positive and snappier for reactions")
    func crossfadeDurations() {
        #expect(ClipMapper.crossfadeDuration(to: .rest) > 0)
        #expect(ClipMapper.crossfadeDuration(to: .react) < ClipMapper.crossfadeDuration(to: .rest))
        for gait in CompanionGait.allCases {
            let d = ClipMapper.crossfadeDuration(to: gait)
            #expect(d > 0)
            #expect(d <= 1.0)
        }
    }

    @Test("a clip harvest is complete only with every clip bundled for the companion")
    func harvestCompleteness() throws {
        let spec = CompanionSpec.fox
        let bundled = CompanionAssets.clipURLs(for: spec).map(\.clip)
        try #require(bundled.count > 1, "the test needs a companion with more than its idle clip")
        #expect(CompanionAssets.isComplete(bundled, for: spec))
        #expect(CompanionAssets.isComplete(bundled + ["extra"], for: spec))
        // What a cancelled harvest leaves: the idle clip alone, which must never reach the cache.
        #expect(!CompanionAssets.isComplete([spec.idleClip], for: spec))
        #expect(!CompanionAssets.isComplete([], for: spec))
    }
}
