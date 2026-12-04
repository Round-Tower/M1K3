//
//  BrainSwitcherTests.swift
//  M1K3InferenceTests
//
//  The pure rows + indicator label behind the chat toolbar's brain hot-swap.
//  The Menu wiring is verify-by-launch; this is the part with a right answer —
//  especially the "never lie during a download" invariant (selectBrain flips the
//  active tier BEFORE the weights finish, so the label must compose with load).
//
//  Signed: Kev + claude-opus-4-8, 2026-06-21, Confidence 0.85. Prior: this file.
//  Review: Kev + claude-fable-5.1, 2026-09-29 — `reselectMatchesTheAudition`: the no-op predicate takes the
//  model a tier should be serving (an audition's, when one stands in). Confidence 0.9.
//  Review: Kev + claude-fable-5.1, 2026-09-06 — rows follow `BrainTier.offered(afm:)` — the AFM device lists
//  mini/lil/big, a blocked one pocket/lil/big with pocket titled "Mini · … download". Confidence 0.9.

@testable import M1K3Inference
import Testing

struct BrainSwitcherTests {
    private func rows(
        active: BrainTier,
        downloaded: Set<BrainTier> = [],
        locked: Set<BrainTier> = []
    ) -> [BrainSwitchRow] {
        BrainSwitcher.rows(
            active: active,
            isDownloaded: { downloaded.contains($0) },
            isLocked: { locked.contains($0) }
        )
    }

    private func row(_ tier: BrainTier, in rows: [BrainSwitchRow]) -> BrainSwitchRow {
        rows.first { $0.tier == tier }!
    }

    // MARK: - rows

    @Test("one row per OFFERED tier, in BrainTier order — the AFM Mini's device never lists pocket")
    func ordering() {
        #expect(rows(active: .mini).map(\.tier) == [.mini, .lil, .big])
        #expect(rows(active: .mini).map(\.tier) == BrainTier.offered(afm: .available))
    }

    @Test("only the active tier is marked active")
    func activeMarking() {
        let result = rows(active: .lil, downloaded: [.lil])
        #expect(result.filter(\.isActive).map(\.tier) == [.lil])
    }

    @Test("a locked tier is present (not dropped) and never a download prompt")
    func lockedTierShownNotDropped() {
        // The "· needs NNGB+" hint branch revived 2026-07-15, exactly as this
        // test's dormant-era comment predicted: gemma-4-12B took the Big slot
        // with a 16GB selection floor. A locked Big now EXPLAINS itself.
        let big = row(.big, in: rows(active: .mini, locked: [.big]))
        #expect(big.isLocked)
        #expect(!big.needsDownload) // a locked row is never a download CTA
        #expect(big.menuTitle == "Big · needs 16GB+")
        // The floor-LESS locked branch (plain name, no hint) stays pinned via a
        // tier with no floor — the lock mechanism itself is injected.
        let lil = row(.lil, in: rows(active: .mini, locked: [.lil]))
        #expect(lil.isLocked)
        #expect(lil.menuTitle == "Lil") // floor-less locked row: plain name
    }

    @Test("Mini never needs a download and never locks")
    func miniAlwaysReady() {
        let mini = row(.mini, in: rows(active: .mini))
        #expect(!mini.needsDownload)
        #expect(!mini.isLocked)
        #expect(mini.menuTitle == "Mini")
    }

    @Test("a selectable, not-yet-downloaded tier needs a download — with a size hint")
    func needsDownloadWithSize() {
        let lil = row(.lil, in: rows(active: .mini))
        #expect(lil.needsDownload)
        #expect(lil.menuTitle.contains("Lil"))
        #expect(lil.menuTitle.contains("GB")) // ~2.9 GB
    }

    @Test("a downloaded tier is not a download prompt — just its name")
    func downloadedIsPlain() {
        let lil = row(.lil, in: rows(active: .lil, downloaded: [.lil]))
        #expect(!lil.needsDownload)
        #expect(lil.menuTitle == "Lil")
    }

    // MARK: - indicatorLabel (the no-lie-during-download invariant)

    @Test("indicator is the plain brain name only when truly settled (idle or ready)")
    func indicatorWhenSettled() {
        #expect(BrainSwitcher.indicatorLabel(active: .big, load: .ready) == "Big")
        #expect(BrainSwitcher.indicatorLabel(active: .big, load: .idle) == "Big")
    }

    @Test("indicator flags preparing (loading weights into memory) — not yet ready")
    func indicatorWhilePreparing() {
        #expect(BrainSwitcher.indicatorLabel(active: .lil, load: .preparing) == "Lil · loading")
    }

    @Test("indicator shows the percent while downloading — never a false 'ready'")
    func indicatorWhileDownloading() {
        #expect(BrainSwitcher.indicatorLabel(active: .big, load: .downloading(fraction: 0.34)) == "Big · 34%")
        #expect(BrainSwitcher.indicatorLabel(active: .big, load: .downloading(fraction: 0)) == "Big · 0%")
    }

    @Test("indicator flags a failed load")
    func indicatorWhenFailed() {
        #expect(BrainSwitcher.indicatorLabel(active: .lil, load: .failed(message: "boom")) == "Lil · failed")
    }

    /// The "no redundant multi-GB reload" invariant (109 review nit): re-selecting
    /// a warm brain is a no-op; anything less than warm-and-matching falls through.
    @Test("reselect is a no-op only for the same tier, ready, with the matching loaded model")
    func reselectNoOpWhenWarm() throws {
        let modelID = try #require(BrainTier.big.mlxModelID)
        #expect(BrainSwitcher.reselectIsNoOp(
            tier: .big, selected: .big, load: .ready, loadedModelID: modelID
        ))
    }

    @Test("a non-ready load state falls through (onboarding 'Try again' / first wake)")
    func reselectFallsThroughWhenNotReady() throws {
        let modelID = try #require(BrainTier.big.mlxModelID)
        for load in [ModelLoadState.idle, .preparing, .downloading(fraction: 0.5), .failed(message: "x")] {
            #expect(!BrainSwitcher.reselectIsNoOp(
                tier: .big, selected: .big, load: load, loadedModelID: modelID
            ), "\(load)")
        }
    }

    @Test("a different tier falls through — that's a real switch")
    func reselectFallsThroughForDifferentTier() throws {
        let modelID = try #require(BrainTier.big.mlxModelID)
        #expect(!BrainSwitcher.reselectIsNoOp(
            tier: .lil, selected: .big, load: .ready, loadedModelID: modelID
        ))
    }

    @Test("a loaded-model mismatch falls through — the warm provider isn't this tier's")
    func reselectFallsThroughOnModelMismatch() {
        #expect(!BrainSwitcher.reselectIsNoOp(
            tier: .big, selected: .big, load: .ready, loadedModelID: "some/other-model"
        ))
        #expect(!BrainSwitcher.reselectIsNoOp(
            tier: .big, selected: .big, load: .ready, loadedModelID: nil
        ))
    }

    @Test("with an audition standing in, the warm model to match is the audition's (2026-09-29)")
    func reselectMatchesTheAudition() throws {
        let stock = try #require(BrainTier.lil.mlxModelID)
        // The audition is warm: re-selecting Lil must not reload it.
        #expect(BrainSwitcher.reselectIsNoOp(
            tier: .lil, selected: .lil, load: .ready, loadedModelID: "acme/Challenger-4B", expectedModelID: "acme/Challenger-4B"
        ))
        // The stock model is warm but an audition was just chosen: reload.
        #expect(!BrainSwitcher.reselectIsNoOp(
            tier: .lil, selected: .lil, load: .ready, loadedModelID: stock, expectedModelID: "acme/Challenger-4B"
        ))
    }

    @Test("Mini (no MLX model) is never guarded — re-selecting it is cheap")
    func reselectNeverGuardsMini() {
        #expect(!BrainSwitcher.reselectIsNoOp(
            tier: .mini, selected: .mini, load: .ready, loadedModelID: nil
        ))
    }

    @Test("without Apple Intelligence the switcher offers pocket as Mini and never the AFM Mini")
    func pocketReplacesMiniWhenBlocked() {
        let rows = BrainSwitcher.rows(
            active: .pocket,
            isDownloaded: { _ in false },
            isLocked: { _ in false },
            afm: .blocked(userFixable: false)
        )
        #expect(rows.map(\.tier) == [.pocket, .lil, .big])
        #expect(rows[0].isActive)
        #expect(rows[0].needsDownload)
        #expect(rows[0].menuTitle.hasPrefix("Mini (M1K3's own) · "))
        #expect(rows[0].menuTitle.hasSuffix("download"))
    }

    @Test("an active pocket stays a row while Apple Intelligence syncs (notReady)")
    func activePocketSurvivesNotReady() {
        let rows = BrainSwitcher.rows(
            active: .pocket, isDownloaded: { _ in true }, isLocked: { _ in false }, afm: .notReady
        )
        #expect(rows.map(\.tier) == [.mini, .pocket, .lil, .big])
        #expect(rows.first { $0.tier == .pocket }?.isActive == true)
        // Two Minis in one menu — the titles must still tell them apart.
        #expect(Set(rows.map(\.menuTitle)).count == rows.count)
    }

    // 2026-10-20: three launch paths (init, M1K3App, ContentView's .task — which re-fires on every chat remount)
    // each ran a full preload; a remount over a ready Lil flipped the gate to interim and started another warm.
    @Test("preload is a no-op when this provider is already ready or already loading")
    func preloadNoOp() {
        #expect(BrainSwitcher.preloadIsNoOp(load: .ready, readyProviderMatches: true, inFlightForProvider: false))
        #expect(BrainSwitcher.preloadIsNoOp(load: .preparing, readyProviderMatches: false, inFlightForProvider: true))
    }

    @Test("preload runs for a new provider, a failed load, or a cold start")
    func preloadRuns() {
        #expect(!BrainSwitcher.preloadIsNoOp(load: .ready, readyProviderMatches: false, inFlightForProvider: false))
        #expect(!BrainSwitcher.preloadIsNoOp(
            load: .failed(message: "x"), readyProviderMatches: true, inFlightForProvider: false
        ))
        #expect(!BrainSwitcher.preloadIsNoOp(load: .idle, readyProviderMatches: false, inFlightForProvider: false))
    }

    /// The launch warm is awaited directly, so a brain switch cannot cancel it. Launch restores Big, the user picks
    /// Lil, Big's load returns uncancelled: it used to write `.ready` over Lil's download bar and warm a persona
    /// prefix on weights the switch had just released (concurrency audit 2026-07-16, finding 7).
    @Test("a preload frame whose provider is no longer the selection writes nothing")
    func supersededPreloadWritesNothing() {
        let stale = BrainSwitcher.preloadCompletion(cancelled: false, providerIsCurrent: false, selectionIsMLX: true)
        #expect(stale == .superseded)
        #expect(stale.mayWriteLoadState == false)
    }

    /// Picking Mini keeps the outgoing MLX provider in place and only releases its memory, so identity alone
    /// still matches. The untracked launch warm of Big then finished under Mini, marked the released provider
    /// ready and rebuilt its persona prefix.
    @Test("a preload that finishes after the selection left MLX writes nothing, though its provider still matches")
    func preloadFinishingUnderMiniWritesNothing() {
        let underMini = BrainSwitcher.preloadCompletion(cancelled: false, providerIsCurrent: true, selectionIsMLX: false)
        #expect(underMini == .superseded)
        #expect(underMini.mayWriteLoadState == false)
        #expect(BrainSwitcher.preloadCompletion(cancelled: false, providerIsCurrent: false, selectionIsMLX: false) == .superseded)
    }

    @Test("a cancelled preload is abandoned whichever provider is current; the current, uncancelled one is ready")
    func preloadCompletionOtherwise() {
        for selectionIsMLX in [true, false] {
            for providerIsCurrent in [true, false] {
                let cancelled = BrainSwitcher.preloadCompletion(
                    cancelled: true, providerIsCurrent: providerIsCurrent, selectionIsMLX: selectionIsMLX
                )
                #expect(cancelled == .abandoned)
                #expect(cancelled.mayWriteLoadState == false)
            }
        }
        let current = BrainSwitcher.preloadCompletion(cancelled: false, providerIsCurrent: true, selectionIsMLX: true)
        #expect(current == .ready)
        #expect(current.mayWriteLoadState)
    }

    // 2026-10-20: the Kokoro graph compile (31 s) ran beside Big's load and the swap to Lil. The launch voice restore
    // waits for an MLX brain to settle; Mini has nothing to wait for.
    @Test("the launch voice restore waits while an MLX brain is still coming up")
    func voiceRestoreWaitsForMLXBrain() {
        #expect(!BrainSwitcher.launchVoiceRestoreMayStart(brainIsMLX: true, load: .idle))
        #expect(!BrainSwitcher.launchVoiceRestoreMayStart(brainIsMLX: true, load: .preparing))
        #expect(!BrainSwitcher.launchVoiceRestoreMayStart(brainIsMLX: true, load: .progress(0.4)))
    }

    @Test("the launch voice restore starts once the brain settled, or at once on Mini")
    func voiceRestoreStarts() {
        #expect(BrainSwitcher.launchVoiceRestoreMayStart(brainIsMLX: true, load: .ready))
        #expect(BrainSwitcher.launchVoiceRestoreMayStart(brainIsMLX: true, load: .failed(message: "x")))
        #expect(BrainSwitcher.launchVoiceRestoreMayStart(brainIsMLX: false, load: .idle))
    }
}
