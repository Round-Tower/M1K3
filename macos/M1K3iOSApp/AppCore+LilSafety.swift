//
//  AppCore+LilSafety.swift
//  M1K3iOS
//
//  The net under Lil on an 8 GB iPhone or iPad, which nobody has measured: memory is checked before the weights go
//  in (`LilMemoryGate`), a launch after the app stopped with Lil at work starts on Mini (`LocalBrainCrashBreaker`,
//  read in init), and either way the chat says so with a way back. The memory lines are what a device soak reads
//  (`ios-core` and `mlx-memory`, notice level, numbers and a tier name only).
//
//  App glue: the rules are pinned in MobileLilSafetyTests, LilHoldPolicyTests and LocalBrainCrashBreakerTests;
//  LilSafetyNetScanTests pins the wiring.
//
//  Signed: Kev + claude-sonnet-5-6, 2026-12-30, Confidence 0.6 (built for the Simulator, which has no MLX: no load,
//  refusal or kill has been seen on a device). Prior: none (new file).
//  Review: Kev + claude-sonnet-5-6, 2026-12-30 (review fold) — the check releases the outgoing weights (not only
//  retires), waits for loads and evaluations, decides nothing out of front, and runs before the download too; a
//  memory hold keeps Lil wanted across a relaunch; "Try Lil again" leaves Private Cloud alone; the M1K3 voice
//  waits for Lil on 8 GB. Confidence 0.65: still no device run of any refusal.
//  Review: Kev + claude-opus-5-6, 2026-12-31 — the voice loading beside Lil is written down for the breaker, and a second
//  refusal stops the retry at each launch (`LilHoldState.refused`). Confidence 0.65: no 8 GB device yet.
//

import Foundation
import M1K3Chat
import M1K3Diagnostics
import M1K3Inference
import M1K3LogCore
import M1K3MLX

extension AppCore {
    private nonisolated static let memoryLog = M1K3Log.logger(.iosCore)

    /// This build on this system. A session written under another is not held against Lil.
    nonisolated static var buildStamp: String {
        let build = Bundle.main.object(forInfoDictionaryKey: "CFBundleVersion") as? String ?? "?"
        return "\(build)|\(ProcessInfo.processInfo.operatingSystemVersionString)"
    }

    /// The on-device brain at work, for the session note. Every read is observable.
    var localBrainUse: SessionMoment.LocalBrainUse? {
        // A load still running counts even if the pick has moved on: its weights are going into memory.
        if let loadingTier { return .init(tier: loadingTier.rawValue, loading: true, answering: false) }
        guard !homeBrainActive, currentMLX != nil, brainLoad == .ready else { return nil }
        return .init(
            tier: selectedBrain.rawValue, loading: false,
            answering: (chat.isResponding || isLooking) && turnUsesThisDevicesGPU,
            voiceLoading: voicePreparing
        )
    }

    /// M1K3's voice is on its way into memory.
    private var voicePreparing: Bool {
        switch voiceLoad {
        case .downloading, .preparing: true
        case .idle, .ready, .failed: false
        }
    }

    enum LilGo {
        case load
        /// A newer pick owns the slot.
        case superseded
        /// Mini is in Lil's place and the card says why.
        case stoodDown
        /// Out of front: the load is owed to the return.
        case owed
    }

    /// Why Lil was put aside, while the card is up.
    var lilHold: LilHold? {
        lilState.card
    }

    /// Whether Lil's weights may go in now.
    func lilMayLoad(_ mlx: MLXBrainProvider, generation: Int) async -> LilGo {
        guard selectedBrain == .lil else { return .load }
        // A 12 GB phone is not checked, but its numbers are what an 8 GB one is judged by.
        guard Self.physicalMemoryGB < LilMemoryGate.enforcedBelowPhysicalGB else {
            logLocalBrainMemory("before load, not checked")
            return .load
        }
        let outgoing = currentMLX.flatMap { $0 === mlx ? nil : $0 }
        // Already in memory, or on its way (a re-take after a shed, a re-pick mid-load): nothing to ask for.
        if outgoing == nil, loads.isLoadedOrLoading(mlx) { return .load }
        if outgoing != nil {
            activeProvider.setProvider(afm) // Mini holds the slot while Lil is checked and loaded
            currentMLX = nil
        }
        let verdict = await LilPreflight.run(
            settleAbandonedLoad: { [loads] in
                if loads.inFlight !== mlx { await loads.settle() }
            },
            isEvaluating: { MLXBrainProvider.evaluating },
            releaseOutgoing: {
                // `retire()` alone keeps the loaded weights cached: the release is what gives them back.
                await outgoing?.retire()
                await outgoing?.releaseModel()
            },
            read: { self.lilVerdict(for: mlx) },
            sleep: { try? await Task.sleep(for: $0) }
        )
        logLocalBrainMemory("before load, need=\(LilMemoryGate.requiredAvailableMB)MB")
        // A pick made while we waited owns the slot now.
        guard generation == warmGeneration else { return .superseded }
        switch LilMemoryGate.action(for: verdict, appActive: Self.appIsActive) {
        case .load: return .load
        case .later: return .owed
        case .standDown:
            standDownFromLil()
            return .stoodDown
        }
    }

    private func lilVerdict(for mlx: MLXBrainProvider) -> LilMemoryGate.Verdict {
        LilMemoryGate.verdict(
            tier: .lil, physicalMemoryGB: Self.physicalMemoryGB, availableMB: Self.freeMemoryMB(),
            weightsAlreadyLoaded: loads.isLoadedOrLoading(mlx)
        )
    }

    /// Asked before Lil's 3 GB download, so nobody fetches it to be refused. What a resident brain will give back
    /// counts in its favour. Out of front nothing is decided: the check before the load still runs.
    func lilIsRefusedBeforeDownload() -> Bool {
        guard selectedBrain == .lil, Self.appIsActive else { return false }
        let verdict = LilMemoryGate.verdict(
            tier: .lil, physicalMemoryGB: Self.physicalMemoryGB, availableMB: Self.freeMemoryMB(),
            weightsAlreadyLoaded: false, reclaimableMB: currentMLX != nil ? MLXMemoryBudget.activeMB() : 0
        )
        logLocalBrainMemory("before download, need=\(LilMemoryGate.requiredAvailableMB)MB")
        return verdict != .load
    }

    /// Put this device's Mini in Lil's place for want of memory, and remember that Lil is still wanted. A Mini that
    /// would have to download is offered, never started (#237).
    func standDownFromLil() {
        let refused = lilState.refused() // read before the pick, which clears it
        let mini = BrainTier.mini.easedToOfferedMini(afm: miniAvailability)
        let onDisk = Self.weightsResolution(for: mini, inventory: LocalModelInventory())?.isOnDisk ?? false
        if mini.requiresDownload, !onDisk {
            selectBrain(.mini)
            if Self.isSelectableOnThisDevice(mini) { pendingBrainDownloadOffer = mini }
        } else {
            selectBrain(mini)
        }
        // After the pick, which clears both.
        lilState = refused
        guard let card = refused.card else { return }
        brainNote = card.message // Settings ▸ Brain says it too
        Self.memoryLog.notice("lil put aside: \(card.rawValue, privacy: .public)")
    }

    /// "OK" on the card. Lil, if wanted for the next launch, stays wanted.
    func dismissLilCard() {
        lilState.card = nil
    }

    /// The card's way back. The load checks memory again. Private Cloud stays as the person set it.
    func retryLil() {
        selectBrain(.lil)
    }

    /// The M1K3 voice on an 8 GB device: after the brain has settled (the Mac's rule, capped at 90 s), and only in
    /// front, where its GPU work is allowed. A Built-in pick made meanwhile stands.
    func restoreM1K3VoiceWhenBrainSettles() {
        Task { [weak self] in
            let deadline = ContinuousClock.now + .seconds(90)
            while let self {
                let settled = BrainSwitcher.launchVoiceRestoreMayStart(
                    brainIsMLX: selectedBrain.mlxModelID != nil && !homeBrainActive, load: brainLoad
                )
                if settled || ContinuousClock.now >= deadline, Self.appIsActive { break }
                try? await Task.sleep(for: .milliseconds(500))
            }
            guard let self, selectedVoiceTier == .m1k3Voice else { return }
            prepareM1K3Voice()
        }
    }

    /// One line at each end of an evaluation on this GPU: an answer, a look, a title or the persona warm.
    func noteEvaluating(_ running: Bool) {
        guard running != evaluationLogged, !running || loads.loaded != nil else { return }
        evaluationLogged = running
        if running { MLXMemoryBudget.resetPeak() }
        logLocalBrainMemory(
            "\(running ? "evaluation started" : "evaluation ended"), answering=\(chat.isResponding || isLooking)"
        )
    }

    /// Physical, available, MLX active and peak (since the evaluation started), footprint and its lifetime peak.
    func logLocalBrainMemory(_ moment: String) {
        let physicalMB = Int(Self.physicalMemoryGB * 1024)
        let available = Self.freeMemoryMB().map(String.init) ?? "unknown"
        let snapshot = MLXMemoryBudget.snapshotDescription(label: moment)
        let tier = selectedBrain.rawValue
        Self.memoryLog.notice(
            "brain memory [\(tier, privacy: .public)] physical=\(physicalMB, privacy: .public)MB available=\(available, privacy: .public)MB; \(snapshot, privacy: .public)"
        )
    }
}
