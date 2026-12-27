//
//  AvatarController.swift
//  M1K3Avatar
//
//  Observable state owner for the avatar companion panel. Driven by AppEnvironment
//  at every meaningful transition (dictation → thinking → generating → speaking).
//  Pure: no RealityKit, no UI dep — safe to `swift test`.
//
//  Signed: Kev + claude-sonnet-4-6, 2026-06-08, Confidence 0.9, Prior: Unknown
//  Review: Kev + claude-opus-5-5, 2026-10-01 — `setEmotion` is remembered and survives `setActivity` until
//  `resetToIdle` (an MCP `speak` emotion was wiped by `setActivity(.speaking)`; companions played 2/3 of
//  their clips). `.error` drops it. Confidence now 0.85.
//  Review: Kev + claude-opus-5.5, 2026-12-02 — `clearEmotion()`: the brain-arrival beat lets go of `.excited` without
//  resetting a turn that started inside its hold (a review find: the emotion rode the whole turn). Confidence 0.85.
//  Review: Kev + antigravity, 2026-12-27 — #721 memory pocketing beat (`pocketBeat`, `noteOwnMemoryPocketed`,
//  `noteVisitorMemoryPocketed`, `clearPocketBeat`, `onPocket`) and active MCP visit tracking (`visitorPresence`,
//  `hasActiveVisitor`, `beginVisit`, `endVisit`, `endAllVisits`). Confidence 0.85.

import Foundation
import Observation

@MainActor
@Observable
public final class AvatarController {
    public private(set) var state: AvatarState = .idle
    public private(set) var pocketBeat: MemoryPocketBeat?
    public private(set) var visitorPresence = VisitorVisitState(activeCount: 0, seed: 0, clientLabel: nil)
    /// Optional shell hook to play the soft `.save` earcon when a beat fires.
    @ObservationIgnored public var onPocket: (@MainActor () -> Void)?

    public var hasActiveVisitor: Bool {
        visitorPresence.activeCount > 0
    }

    /// An emotion somebody SET on purpose (an MCP `speak` emotion, a sparkle) as
    /// opposed to one `fromActivity` derived. It outlives `setActivity` calls
    /// within the turn — before this, `setActivity(.speaking)` wiped the emotion
    /// the model had just chosen — and is cleared by `resetToIdle`.
    /// An emotion somebody SET on purpose (an MCP `speak` emotion, a sparkle) as
    /// opposed to one `fromActivity` derived. It outlives `setActivity` calls
    /// within the turn — before this, `setActivity(.speaking)` wiped the emotion
    /// the model had just chosen — and is cleared by `resetToIdle`.
    private var explicitEmotion: AvatarEmotion?
    private var nextPocketID: UInt64 = 0
    private var pocketClearTask: Task<Void, Never>?

    private struct ActiveVisit {
        let token: UInt64
        let seed: UInt64
        let label: String?
        let expiry: Task<Void, Never>
    }

    private var nextVisitToken: UInt64 = 0
    private var activeVisits: [ActiveVisit] = []

    public init() {}

    public func setActivity(_ activity: AvatarActivity) {
        let derived = AvatarState.fromActivity(activity)
        // Error is the app's own verdict on the turn; it neither borrows nor
        // keeps a stale explicit emotion.
        if activity == .error { explicitEmotion = nil }
        state = AvatarState(emotion: explicitEmotion ?? derived.emotion, activity: activity)
    }

    public func setEmotion(_ emotion: AvatarEmotion) {
        explicitEmotion = emotion
        state = AvatarState(emotion: emotion, activity: state.activity)
    }

    /// Drop a set emotion and keep the activity: a beat that has had its moment (the brain-arrival jump) lets go
    /// without stopping a turn that started meanwhile, which gets its own derived emotion back.
    public func clearEmotion() {
        explicitEmotion = nil
        state = AvatarState(emotion: AvatarState.fromActivity(state.activity).emotion, activity: state.activity)
    }

    public func resetToIdle() {
        explicitEmotion = nil
        state = .idle
    }

    // MARK: - Memory pocketing (#721)

    /// Celebrate keeping a fact from the person's own conversation or intent.
    public func noteOwnMemoryPocketed(
        title: String? = nil, duration: TimeInterval = MemoryPocketBeat.displayDuration
    ) {
        nextPocketID &+= 1
        triggerPocketBeat(.own(id: nextPocketID, title: title), duration: duration)
    }

    /// Play the companion's tuck-away gesture for a visiting agent's write —
    /// structurally carries no text so no caption appears.
    public func noteVisitorMemoryPocketed(duration: TimeInterval = MemoryPocketBeat.displayDuration) {
        nextPocketID &+= 1
        triggerPocketBeat(.visitor(id: nextPocketID), duration: duration)
    }

    /// Trigger a pocketing beat from a caller provenance tag, failing closed to
    /// a caption-free visitor beat on `mcp:`, `nil`, or unrecognised origins.
    public func noteMemoryPocketed(
        provenance: String?,
        title: String?,
        duration: TimeInterval = MemoryPocketBeat.displayDuration
    ) {
        nextPocketID &+= 1
        triggerPocketBeat(
            .forProvenance(provenance, id: nextPocketID, title: title),
            duration: duration
        )
    }

    public func clearPocketBeat() {
        pocketClearTask?.cancel()
        pocketClearTask = nil
        pocketBeat = nil
    }

    private func triggerPocketBeat(_ beat: MemoryPocketBeat, duration: TimeInterval) {
        pocketClearTask?.cancel()
        pocketBeat = beat
        onPocket?()
        guard duration > 0 else { return }
        let beatID = beat.id
        pocketClearTask = Task { @MainActor [weak self] in
            try? await Task.sleep(for: .seconds(duration))
            guard let self, !Task.isCancelled, self.pocketBeat?.id == beatID else { return }
            self.pocketBeat = nil
            self.pocketClearTask = nil
        }
    }

    // MARK: - Visible visitors (#721)

    /// Register an active visitor call (MCP or Brain at Home). Returns a token
    /// for `endVisit(_:)`; expires automatically after `maxDuration` so a
    /// dropped socket can never strand the visitor presence.
    public func beginVisit(
        seed: UInt64, clientLabel: String? = nil, maxDuration: TimeInterval = 60
    ) -> UInt64 {
        nextVisitToken &+= 1
        if nextVisitToken == 0 { nextVisitToken = 1 }
        let token = nextVisitToken
        let sanitized = VisitorVisitState.sanitizeLabel(clientLabel)
        let expiry = Task { @MainActor [weak self] in
            if maxDuration > 0 { try? await Task.sleep(for: .seconds(maxDuration)) }
            guard let self, !Task.isCancelled else { return }
            self.endVisit(token)
        }
        activeVisits.append(ActiveVisit(token: token, seed: seed, label: sanitized, expiry: expiry))
        syncVisitorPresence()
        return token
    }

    public func endVisit(_ token: UInt64) {
        guard let index = activeVisits.firstIndex(where: { $0.token == token }) else { return }
        activeVisits[index].expiry.cancel()
        activeVisits.remove(at: index)
        syncVisitorPresence()
    }

    public func endAllVisits() {
        for visit in activeVisits {
            visit.expiry.cancel()
        }
        activeVisits.removeAll()
        syncVisitorPresence()
    }

    private func syncVisitorPresence() {
        guard let latest = activeVisits.last else {
            visitorPresence = VisitorVisitState(activeCount: 0, seed: 0, clientLabel: nil)
            return
        }
        // Prefer the newest visit carrying a label so seed and clientLabel stay
        // paired to the same visitor when an anonymous call overlaps it.
        let primary = activeVisits.reversed().first { $0.label != nil } ?? latest
        visitorPresence = VisitorVisitState(
            activeCount: activeVisits.count,
            seed: primary.seed,
            clientLabel: primary.label
        )
    }
}
