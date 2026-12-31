//
//  LilHoldPolicyTests.swift
//  M1K3InferenceTests
//
//  What a launch does about a Lil that was held back, the order the memory check works in, and the one load at a
//  time that stops a re-pick putting two copies in memory (review of the 8 GB net, 2026-12-30).
//
//  Signed: Kev + claude-sonnet-5-6, 2026-12-30, Confidence 0.85 (pure; the shell's wiring is scan-pinned).
//  Prior: none (new file).
//

import Foundation
@testable import M1K3Inference
import Testing

struct LilLaunchPlanTests {
    private func plan(
        _ stored: BrainTier, wanted: Bool = false, card: LilHold? = nil, crashed: Bool = false, gb: Double = 7.5,
        onDisk: Bool = true
    ) -> LilLaunch.Plan {
        LilLaunch.plan(
            stored: stored, state: LilHoldState(wanted: wanted, card: card), closedWithLilAtWork: crashed,
            physicalMemoryGB: gb, lilOnDisk: onDisk
        )
    }

    @Test("a 12 GB phone keeps its pick whatever happened, and keeps no hold")
    func roomyPhonesAreUntouched() {
        #expect(plan(.lil, crashed: true, gb: 11.2) == .init(brain: .lil, state: .init()))
        #expect(plan(.mini, wanted: true, card: .shortOfMemory, gb: 11.2) == .init(brain: .mini, state: .init()))
    }

    @Test("an 8 GB phone that closed with Lil at work starts on Mini, says why, and does not retry by itself")
    func crash() {
        let held = LilLaunch.Plan(brain: .mini, state: .init(wanted: false, card: .closedUnexpectedly))
        #expect(plan(.lil, crashed: true) == held)
        #expect(plan(.mini, wanted: true, crashed: true) == held)
    }

    @Test("a crash on another pick is none of Lil's business")
    func otherPick() {
        #expect(plan(.mini, crashed: true) == .init(brain: .mini, state: .init()))
    }

    @Test("a Lil held for memory is tried again at the next launch: a brief shortage is not a choice")
    func shortageIsRetried() {
        #expect(plan(.mini, wanted: true, card: .shortOfMemory) == .init(brain: .lil, state: .init(wanted: true)))
    }

    @Test("a held Lil that was never downloaded is not fetched by a launch: the card's button is the tap (#237)")
    func notDownloaded() {
        #expect(plan(.mini, wanted: true, card: .shortOfMemory, onDisk: false)
            == .init(brain: .mini, state: .init(wanted: true, card: .shortOfMemory)))
    }

    @Test("an undismissed crash card survives a relaunch")
    func cardSurvives() {
        #expect(plan(.mini, card: .closedUnexpectedly).state.card == .closedUnexpectedly)
    }

    @Test("a phone that is always short tries Lil once more by itself, then stops asking at every launch")
    func refusedTwice() {
        let first = LilHoldState().refused()
        #expect(first == LilHoldState(wanted: true, card: .shortOfMemory, refusals: 1))
        // OK takes the card down; the next launch still tries, and remembers it was refused.
        var dismissed = first
        dismissed.card = nil
        let retry = LilLaunch.plan(
            stored: .mini, state: dismissed, closedWithLilAtWork: false, physicalMemoryGB: 7.5, lilOnDisk: true
        )
        #expect(retry == .init(brain: .lil, state: .init(wanted: true, refusals: 1)))
        let second = retry.state.refused()
        #expect(second.card == .stillShortOfMemory && !second.wanted)
        let after = LilLaunch.plan(
            stored: .mini, state: second, closedWithLilAtWork: false, physicalMemoryGB: 7.5, lilOnDisk: true
        )
        #expect(after.brain == .mini, "no third try by itself")
    }

    @Test("taking the Mini that stands in keeps Lil wanted; taking one nobody was held for keeps nothing")
    func standIn() {
        #expect(LilHoldState().refused().takingStandIn() == LilHoldState(wanted: true, refusals: 1))
        #expect(LilHoldState(card: .closedUnexpectedly).takingStandIn() == LilHoldState())
    }

    @Test("the hold is kept on the device and read back")
    func persists() throws {
        let defaults = try #require(UserDefaults(suiteName: "lil-hold-\(UUID().uuidString)"))
        #expect(LilHoldState(defaults: defaults) == LilHoldState())
        LilHoldState(wanted: true, card: .shortOfMemory, refusals: 1).save(to: defaults)
        #expect(LilHoldState(defaults: defaults) == LilHoldState(wanted: true, card: .shortOfMemory, refusals: 1))
        LilHoldState().save(to: defaults)
        #expect(LilHoldState(defaults: defaults) == LilHoldState())
    }
}

@MainActor
struct LilPreflightTests {
    private final class Log {
        var steps: [String] = []
        var evaluatingFor = 0
        var readings: [LilMemoryGate.Verdict] = [.load]
    }

    private func run(_ log: Log) async -> LilMemoryGate.Verdict {
        await LilPreflight.run(
            settleAbandonedLoad: { log.steps.append("settle") },
            isEvaluating: {
                defer { log.evaluatingFor -= 1 }
                return log.evaluatingFor > 0
            },
            releaseOutgoing: { log.steps.append("release") },
            read: {
                log.steps.append("read")
                return log.readings.count > 1 ? log.readings.removeFirst() : log.readings[0]
            },
            sleep: { _ in log.steps.append("sleep") }
        )
    }

    @Test("memory is read only after the abandoned load, the running evaluation and the outgoing brain are gone")
    func order() async {
        let log = Log()
        log.evaluatingFor = 2
        #expect(await run(log) == .load)
        #expect(log.steps == ["settle", "sleep", "sleep", "release", "read"])
    }

    @Test("an evaluation that never ends is waited on for a bounded time")
    func bounded() async {
        let log = Log()
        log.evaluatingFor = .max
        _ = await run(log)
        #expect(log.steps.count(where: { $0 == "sleep" }) == 50)
        #expect(log.steps.last == "read")
    }

    @Test("a short reading is taken once more before refusing")
    func secondRead() async {
        let log = Log()
        log.readings = [.notEnoughMemory(availableMB: 1), .load]
        #expect(await run(log) == .load)
        #expect(log.steps == ["settle", "release", "read", "sleep", "read"])
    }
}

@MainActor
struct LocalBrainLoadsTests {
    private final class Brain: Sendable {}

    /// A load that ends only when told to.
    private actor Gate {
        private var waiting: [CheckedContinuation<Void, Never>] = []
        private(set) var started = 0

        func wait() async {
            started += 1
            await withCheckedContinuation { waiting.append($0) }
        }

        func open() {
            waiting.forEach { $0.resume() }
            waiting = []
        }
    }

    private func settleQueue() async {
        for _ in 0 ..< 50 {
            await Task.yield()
        }
    }

    @Test("a cancelled caller still waits for the load to end: nothing may start beside it")
    func cancelledCallerWaits() async {
        let loads = LocalBrainLoads<Brain>()
        let gate = Gate()
        let brain = Brain()
        var returned = false
        let caller = Task { @MainActor in
            try? await loads.load(brain) { await gate.wait() }
            returned = true
        }
        await settleQueue()
        caller.cancel()
        await settleQueue()
        #expect(!returned)
        #expect(loads.inFlight === brain)
        #expect(loads.isLoadedOrLoading(brain))
        await gate.open()
        await caller.value
        #expect(loads.inFlight == nil)
        #expect(loads.loaded === brain)
    }

    @Test("the same brain asked for again joins the load; another waits for it: never two at once")
    func oneAtATime() async {
        let loads = LocalBrainLoads<Brain>()
        let gate = Gate()
        let first = Brain()
        let second = Brain()
        let one = Task { @MainActor in try? await loads.load(first) { await gate.wait() } }
        await settleQueue()
        let again = Task { @MainActor in try? await loads.load(first) { await gate.wait() } }
        let other = Task { @MainActor in try? await loads.load(second) { await gate.wait() } }
        await settleQueue()
        #expect(await gate.started == 1)
        await gate.open()
        await one.value
        await again.value
        await settleQueue()
        #expect(await gate.started == 2)
        await gate.open()
        await other.value
        #expect(loads.loaded === second)
    }

    @Test("a load that fails leaves nothing loaded and nothing in flight")
    func failure() async {
        struct Nope: Error {}
        let loads = LocalBrainLoads<Brain>()
        let brain = Brain()
        await #expect(throws: Nope.self) { try await loads.load(brain) { throw Nope() } }
        #expect(loads.inFlight == nil)
        #expect(!loads.isLoadedOrLoading(brain))
    }
}
