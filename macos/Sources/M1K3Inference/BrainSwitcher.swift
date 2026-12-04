//
//  BrainSwitcher.swift
//  M1K3Inference
//
//  The pure model behind the chat toolbar's brain hot-swap: one row per tier
//  (selectable / locked / needs-download) and the "currently using X" indicator
//  label. Pure value logic in the seam module (no MLX, no SwiftUI) so it's
//  `swift test`-able; the Menu itself is verify-by-launch.
//
//  The load-bearing invariant lives in `indicatorLabel`: `AppEnvironment.selectBrain`
//  flips the active tier on its FIRST line — BEFORE the weights finish downloading —
//  so the label MUST compose the active tier with the load state, or it would claim
//  "Big M1K3" while Big is still pulling 5 GB. Tested.
//
//  Signed: Kev + claude-opus-4-8, 2026-06-21, Confidence 0.85 (textbook composition;
//  the no-lie-during-download + locked-not-dropped rules are pinned by tests; the
//  toolbar wiring + look are verify-by-launch). Prior: Unknown.
//  Review: Kev + claude-fable-5.1, 2026-09-29 — `reselectIsNoOp(…expectedModelID:)`: an audition standing in
//  for a tier is the model to match. Mini stays unguarded (it has no stock MLX id). Confidence 0.9.
//  Review: Kev + claude-fable-5.1, 2026-09-06 — `rows(…afm:)` lists `BrainTier.offered(afm:)` — never two brains
//  called Mini, never the AFM Mini on a blocked Mac. Default `.available` keeps every existing caller byte-identical.
//  Confidence now 0.85.
//  Review: Kev + claude-fable-5.2, 2026-12-04 (concurrency audit, finding 7) — `preloadCompletion`: a finished
//  warm-up that was neither cancelled nor still the selection is superseded and writes no load state. Confidence
//  0.85.

import Foundation

/// One entry in the brain switcher menu.
public struct BrainSwitchRow: Identifiable, Equatable, Sendable {
    public let tier: BrainTier
    /// The brain currently selected — gets the checkmark.
    public let isActive: Bool
    /// This Mac lacks the memory to run it — shown disabled, NOT hidden (so the
    /// user sees it exists and why it's unavailable).
    public let isLocked: Bool
    /// Selectable, but its weights aren't on disk yet — tapping should route to the
    /// onboarding download flow, never silently start a multi-GB pull in place.
    public let needsDownload: Bool
    /// The row's menu label: the name, plus a download-size or memory-floor hint.
    public let menuTitle: String

    public var id: String {
        tier.id
    }
}

public enum BrainSwitcher {
    /// One row per OFFERED tier (`BrainTier.offered(afm:)`), in tier order. `isDownloaded` and
    /// `isLocked` are injected predicates (the view passes `env.isBrainDownloaded`
    /// and `{ !$0.isSelectableOnThisMac }`) so this stays pure and deterministic.
    public static func rows(
        active: BrainTier,
        isDownloaded: (BrainTier) -> Bool,
        isLocked: (BrainTier) -> Bool,
        afm: AFMAvailability = .available
    ) -> [BrainSwitchRow] {
        BrainTier.offered(afm: afm, including: active).map { tier in
            let locked = isLocked(tier)
            let needsDownload = !locked && tier.requiresDownload && !isDownloaded(tier)
            return BrainSwitchRow(
                tier: tier,
                isActive: tier == active,
                isLocked: locked,
                needsDownload: needsDownload,
                menuTitle: menuTitle(tier: tier, locked: locked, needsDownload: needsDownload)
            )
        }
    }

    private static func menuTitle(tier: BrainTier, locked: Bool, needsDownload: Bool) -> String {
        // Through the notReady window both Minis can sit in one menu: pocket
        // says whose it is so two rows never share a title (PR #234 review 12).
        let name = tier == .pocket ? "Mini (M1K3's own)" : tier.displayName
        if locked, let floor = tier.minimumPhysicalMemoryGB {
            return "\(name) · needs \(Int(floor))GB+"
        }
        if needsDownload, let megabytes = tier.approxDownloadMB {
            return "\(name) · \(downloadSize(megabytes)) download"
        }
        return name
    }

    /// "~2.9 GB" / "~600 MB" from an approx MB figure (1 GB = 1000 MB, matching
    /// how download sizes are quoted to users — not the 1024 binary divisor).
    private static func downloadSize(_ megabytes: Int) -> String {
        "~" + BrainTier.downloadSizeLabel(megabytes: megabytes)
    }

    /// TRUE when re-selecting `tier` would be a pure no-op: it is already the
    /// selected brain, the provider is `.ready`, and the loaded model id matches
    /// the tier's. This is the "no redundant multi-GB reload" invariant —
    /// re-selecting a warm brain must never spin up a fresh provider (cold
    /// persona-KV prefix) for nothing. A non-ready state (failed / downloading /
    /// preparing / idle) falls through so onboarding "Try again" and first-wake
    /// re-attempt; Mini (nil `mlxModelID`) is cheap and never guarded.
    /// Extracted from `AppEnvironment.selectBrain` so the predicate is
    /// unit-testable (109 review nit — the app target has no test bundle).
    public static func reselectIsNoOp(
        tier: BrainTier,
        selected: BrainTier,
        load: ModelLoadState,
        loadedModelID: String?,
        expectedModelID: String? = nil
    ) -> Bool {
        // `expectedModelID`: what the tier should be serving when it isn't the stock
        // model: an audition's source key (2026-09-29), compared against the loaded
        // provider's own source key, so a same-named audition still reloads.
        guard tier == selected, load == .ready, let modelID = expectedModelID ?? tier.mlxModelID else { return false }
        return modelID == loadedModelID
    }

    /// Whether a preload of the CURRENT provider should do nothing: it is already ready (a chat remount re-fires
    /// the launch warm), or a preload for it is already running (three launch paths race). A new provider, a
    /// failed load and a cold start all run. Added 2026-10-20: a remount over a ready Lil re-zeroed the bar,
    /// fronted Mini and started another prefix warm.
    public static func preloadIsNoOp(
        load: ModelLoadState,
        readyProviderMatches: Bool,
        inFlightForProvider: Bool
    ) -> Bool {
        inFlightForProvider || (load == .ready && readyProviderMatches)
    }

    /// What a preload frame may do when its load returns (or fails).
    public enum PreloadCompletion: Equatable, Sendable {
        /// The frame's provider is still the one an MLX selection runs on, and nobody cancelled it: write the outcome.
        case ready
        /// Cancelled by a brain switch: hand the load state back to the current selection.
        case abandoned
        /// Not cancelled, but the selection moved on while it loaded: to another provider, or off MLX
        /// altogether. It writes nothing: no load state, no ready provider, no progress, no persona warm.
        case superseded

        /// Only a `.ready` frame may write a load OUTCOME (ready, failed or a progress fraction). An abandoned
        /// frame hands the state back instead (`abandonPreload`), which is not an outcome.
        public var mayWriteLoadState: Bool {
            self == .ready
        }
    }

    /// Cancellation alone does not cover every stale frame: the launch warm is awaited directly from the app
    /// delegate and the chat view's `.task`, so `selectBrain` has no task of theirs to cancel. A frame whose
    /// provider is no longer the selection is superseded whether or not it was cancelled.
    ///
    /// Identity alone misses one switch: picking Mini keeps the outgoing MLX provider in place (only its memory
    /// is released), so a frame for it still matches. Left to finish as `.ready` it would mark a released
    /// provider ready and rebuild the persona prefix the switch had just dropped, for a brain nobody selected
    /// (both pre-push reviewers, 2026-12-04). So the selection must also still be an MLX brain.
    public static func preloadCompletion(
        cancelled: Bool, providerIsCurrent: Bool, selectionIsMLX: Bool
    ) -> PreloadCompletion {
        if cancelled { return .abandoned }
        return providerIsCurrent && selectionIsMLX ? .ready : .superseded
    }

    /// Whether the launch-time M1K3 Voice restore may start yet. Its Kokoro graph compile is a burst of MLX work
    /// (31 s on 2026-10-20, contended) that ran beside the brain's load and a swap; voice is rarely the first thing
    /// asked of a fresh launch, so it waits for an MLX brain to settle (ready or failed). Mini loads no MLX weights,
    /// so on Mini it starts at once. The caller caps the wait so a load that never settles can't strand the voice.
    public static func launchVoiceRestoreMayStart(brainIsMLX: Bool, load: ModelLoadState) -> Bool {
        guard brainIsMLX else { return true }
        switch load {
        case .ready, .failed: return true
        case .idle, .downloading, .preparing: return false
        }
    }

    /// The toolbar indicator: the active brain composed WITH the load state, so it
    /// never claims a brain that's still downloading (see the file header).
    public static func indicatorLabel(active: BrainTier, load: ModelLoadState) -> String {
        switch load {
        case let .downloading(fraction):
            return "\(active.displayName) · \(Int((fraction * 100).rounded()))%"
        case .preparing: // on disk, loading weights into memory — not yet ready
            return "\(active.displayName) · loading"
        case .failed:
            return "\(active.displayName) · failed"
        case .idle, .ready: // the only truly settled states → plain name
            return active.displayName
        }
    }
}
