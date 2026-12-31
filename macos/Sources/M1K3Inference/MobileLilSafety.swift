//
//  MobileLilSafety.swift
//  M1K3Inference
//
//  Lil on an 8 GB iPhone or iPad has never been measured, so two things stand between it and a crash loop: a memory
//  check before the weights load, and the next launch starting on Mini if the app died with Lil at work
//  (`LocalBrainCrashBreaker`, M1K3Diagnostics). Here: the check, the order it works in, what a launch does about a
//  held Lil, and the words. All of it is for devices reading under 10 GiB; a 12 GB phone behaves as it did.
//
//  What the reading is: `os_proc_available_memory()` is THIS app's limit minus its own footprint. Other apps don't
//  move it, so the words never tell anyone to close them.
//
//  Where 4,096 MB comes from. On a 12 GB iPhone 17 Pro (docs/evals/2026-11-09-vision-ttft-iphone) MLX held
//  3,050 to 3,902 MB active with Lil resident and the app's footprint was 3,609 to 4,499 MB. The weights at rest
//  are about 3,050, so 4,096 leaves about 1 GB over them: enough for an ordinary answer (peak 3,457) and NOT a
//  promise for a heavy one (peak 5,176, a long turn carrying web results). A turn like that is the breaker's job.
//  Forum reports put the per-app ceiling near 6 GB with the increased-memory-limit entitlement, so an 8 GB phone
//  with nothing else in the app should clear it. Both ends are unproven on the phone this is for.
//
//  Signed: Kev + claude-sonnet-5-6, 2026-12-30, Confidence 0.5 (the rule is pinned; the number is inference).
//  Prior: none (new file).
//  Review: Kev + claude-sonnet-5-6, 2026-12-30 (review fold) — the launch plan (a 12 GB phone is untouched; a memory
//  hold is retried at the next launch, a crash is not), the pinned read order, no stand-down out of front, the
//  pre-download check, and truer words. Confidence 0.75; the 4,096 is still 0.5.
//  Review: Kev + claude-opus-5-6, 2026-12-31 — read off Kev's 12 GB 17 Pro in ordinary use (a story, a web answer, a
//  photo, voice, PDFs): the footprint peaked at 5,159 MB, as the heavy turn above did, and the system gave the app
//  about 6,140 in all. So an 8 GB phone needs a ceiling over about 5.2 GB for a heavy turn. No 8 GB phone has run it.
//  Rules unchanged. Confidence 0.75; the 4,096 is still 0.5.
//  Review: Kev + claude-opus-5-6, 2026-12-31 (second review) — a phone that says no twice stops asking at every launch
//  (`refusals`), and the crash card no longer says "this time": Lil waits for a pick. Confidence 0.8.
//

import Foundation

public enum LilMemoryGate {
    /// What the system must still give the app before Lil's weights go in (MiB).
    public static let requiredAvailableMB = 4096
    /// Only devices reading under this are checked: 12 GB phones read about 11 and run Lil today, unchecked.
    public static let enforcedBelowPhysicalGB = 10.0

    /// The longest the check waits for a running evaluation before reading anyway.
    public static let evaluationWaitLimit: Duration = .seconds(5)

    public enum Verdict: Equatable, Sendable {
        case load
        case notEnoughMemory(availableMB: Int)
    }

    public enum Action: Equatable, Sendable {
        case load
        case standDown
        /// Out of front: nothing is decided there. The load is owed to the return.
        case later
    }

    /// - Parameters:
    ///   - availableMB: `os_proc_available_memory()` in MiB; nil where the system doesn't say.
    ///   - weightsAlreadyLoaded: this brain's weights are in memory, or going in, so nothing is added.
    ///   - reclaimableMB: what an outgoing brain will give back before the load (the check before a download).
    public static func verdict(
        tier: BrainTier, physicalMemoryGB: Double, availableMB: Int?, weightsAlreadyLoaded: Bool,
        reclaimableMB: Int = 0
    ) -> Verdict {
        guard tier == .lil, physicalMemoryGB < enforcedBelowPhysicalGB, !weightsAlreadyLoaded,
              let availableMB, availableMB + reclaimableMB < requiredAvailableMB
        else { return .load }
        return .notEnoughMemory(availableMB: availableMB + reclaimableMB)
    }

    public static func action(for verdict: Verdict, appActive: Bool) -> Action {
        guard case .notEnoughMemory = verdict else { return .load }
        return appActive ? .standDown : .later
    }
}

/// The order the check works in: nothing is read while an abandoned load, a running evaluation or the outgoing
/// brain still holds memory that Lil would get.
@MainActor
public enum LilPreflight {
    public static func run(
        settleAbandonedLoad: @MainActor () async -> Void,
        isEvaluating: @MainActor () -> Bool,
        releaseOutgoing: @MainActor () async -> Void,
        read: @MainActor () -> LilMemoryGate.Verdict,
        sleep: @MainActor (Duration) async -> Void
    ) async -> LilMemoryGate.Verdict {
        await settleAbandonedLoad()
        let step: Duration = .milliseconds(100)
        var waited: Duration = .zero
        while waited < LilMemoryGate.evaluationWaitLimit, isEvaluating() {
            await sleep(step)
            waited += step
        }
        await releaseOutgoing()
        let first = read()
        if first == .load { return first }
        // Freed memory takes a moment to come back: read once more before refusing.
        await sleep(.seconds(1))
        return read()
    }
}

/// Why the phone put Lil aside. Display-only: the chat's card and Settings read it.
public enum LilHold: String, Equatable, Sendable {
    case shortOfMemory
    /// Refused again after a fresh start: no more trying by itself.
    case stillShortOfMemory
    case closedUnexpectedly

    public var message: String {
        switch self {
        case .shortOfMemory:
            String(
                localized: "M1K3 doesn’t have enough free memory for Lil right now, so I haven’t started it. Closing M1K3 and opening it again can help.",
                bundle: .module,
                comment: "Card on iPhone and iPad. M1K3 and Lil are names: never translated. The speaker is the assistant."
            )
        case .stillShortOfMemory:
            String(
                localized: "There still isn’t enough free memory for Lil, so I’ve stopped trying to start it. You can pick Lil again any time.",
                bundle: .module,
                comment: "Card on iPhone and iPad. M1K3, Mini and Lil are names: never translated. The speaker is the assistant."
            )
        case .closedUnexpectedly:
            String(
                localized: "M1K3 closed unexpectedly while Lil was working, so I haven’t started Lil. You can pick it again any time.",
                bundle: .module,
                comment: "Card after a crash, iPhone and iPad. M1K3 and Lil are names: never translated. The speaker is the assistant."
            )
        }
    }
}

/// What is remembered about a held Lil, until a pick (or, for the card, a dismissal).
public struct LilHoldState: Equatable, Sendable {
    /// The person wants Lil and memory said no: the next launch tries it again.
    public var wanted: Bool
    /// The reason on show, until dismissed.
    public var card: LilHold?
    /// How many times in a row memory has said no since Lil was last picked or loaded.
    public var refusals: Int

    static let wantedKey = "brain.lilWanted"
    static let cardKey = "brain.lilHold"
    static let refusalsKey = "brain.lilRefusals"
    /// One retry by itself, at the next launch. A phone that says no twice is not having a bad moment.
    static let refusalLimit = 2

    public init(wanted: Bool = false, card: LilHold? = nil, refusals: Int = 0) {
        self.wanted = wanted
        self.card = card
        self.refusals = refusals
    }

    /// Memory said no.
    public func refused() -> LilHoldState {
        let count = refusals + 1
        let again = count < Self.refusalLimit
        return LilHoldState(wanted: again, card: again ? .shortOfMemory : .stillShortOfMemory, refusals: count)
    }

    /// The person took the Mini that stands in for Lil: that is not a choice against Lil.
    public func takingStandIn() -> LilHoldState {
        wanted ? LilHoldState(wanted: true, refusals: refusals) : LilHoldState()
    }

    public init(defaults: UserDefaults) {
        wanted = defaults.bool(forKey: Self.wantedKey)
        card = defaults.string(forKey: Self.cardKey).flatMap(LilHold.init(rawValue:))
        refusals = defaults.integer(forKey: Self.refusalsKey)
    }

    public func save(to defaults: UserDefaults) {
        if wanted { defaults.set(true, forKey: Self.wantedKey) } else { defaults.removeObject(forKey: Self.wantedKey) }
        if let card { defaults.set(card.rawValue, forKey: Self.cardKey) } else { defaults.removeObject(forKey: Self.cardKey) }
        if refusals > 0 { defaults.set(refusals, forKey: Self.refusalsKey) } else { defaults.removeObject(forKey: Self.refusalsKey) }
    }
}

/// What a launch restores, given how the last session ended.
public enum LilLaunch {
    public struct Plan: Equatable, Sendable {
        public var brain: BrainTier
        public var state: LilHoldState

        public init(brain: BrainTier, state: LilHoldState) {
            self.brain = brain
            self.state = state
        }
    }

    public static func plan(
        stored: BrainTier, state: LilHoldState, closedWithLilAtWork: Bool, physicalMemoryGB: Double,
        lilOnDisk: Bool
    ) -> Plan {
        // 12 GB and up: none of this applies.
        guard physicalMemoryGB < LilMemoryGate.enforcedBelowPhysicalGB else {
            return Plan(brain: stored, state: LilHoldState())
        }
        if closedWithLilAtWork, stored == .lil || state.wanted {
            return Plan(brain: .mini, state: LilHoldState(card: .closedUnexpectedly))
        }
        // A brief shortage is not a choice: try Lil again. The card comes back only if the check says no again.
        // Never a download by itself (#237): a Lil that isn't here waits for the card's button.
        if state.wanted, lilOnDisk {
            return Plan(brain: .lil, state: LilHoldState(wanted: true, refusals: state.refusals))
        }
        return Plan(brain: stored, state: state)
    }
}
