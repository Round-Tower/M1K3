//
//  MobileLilSafetyTests.swift
//  M1K3InferenceTests
//
//  The check before Lil loads on an 8 GB phone, and the words for when it holds back. Nobody has measured Lil on
//  such a phone, so the number is pinned here with the readings it must let through and stop.
//
//  Signed: Kev + claude-sonnet-5-6, 2026-12-30, Confidence 0.8 (the rule; the 4,096 number itself is inferred from
//  a 12 GB phone and the Mac). Prior: none (new file).
//

@testable import M1K3Inference
import Testing

struct MobileLilSafetyTests {
    private func verdict(
        _ tier: BrainTier = .lil, physical: Double = 7.5, available: Int?, loaded: Bool = false
    ) -> LilMemoryGate.Verdict {
        LilMemoryGate.verdict(
            tier: tier, physicalMemoryGB: physical, availableMB: available, weightsAlreadyLoaded: loaded
        )
    }

    @Test("an 8 GB phone loads Lil with 4 GiB free, and holds back one MB short of it")
    func threshold() {
        #expect(LilMemoryGate.requiredAvailableMB == 4096)
        #expect(verdict(available: 4096) == .load)
        #expect(verdict(available: 5800) == .load)
        #expect(verdict(available: 4095) == .notEnoughMemory(availableMB: 4095))
    }

    @Test("a 12 GB phone, which runs Lil today, is never blocked")
    func roomyPhonesAreNotGated() {
        #expect(verdict(physical: 11.2, available: 100) == .load)
        #expect(verdict(physical: 15.3, available: 100) == .load)
    }

    @Test("weights already in memory are not asked for twice: a re-take after a shed is never blocked")
    func loadedWeightsPass() {
        #expect(verdict(available: 900, loaded: true) == .load)
    }

    @Test("only Lil is checked, and a system that won't say is not a refusal")
    func scope() {
        #expect(verdict(.pocket, physical: 3.8, available: 100) == .load)
        #expect(verdict(available: nil) == .load)
    }

    @Test("memory another brain is about to give back counts, for the check before the download")
    func reclaimable() {
        #expect(LilMemoryGate.verdict(
            tier: .lil, physicalMemoryGB: 7.5, availableMB: 3500, weightsAlreadyLoaded: false, reclaimableMB: 600
        ) == .load)
        #expect(LilMemoryGate.verdict(
            tier: .lil, physicalMemoryGB: 7.5, availableMB: 3000, weightsAlreadyLoaded: false, reclaimableMB: 600
        ) == .notEnoughMemory(availableMB: 3600))
    }

    @Test("short of memory out of front waits for the return; only in front does Lil stand down")
    func notInFront() {
        #expect(LilMemoryGate.action(for: .load, appActive: false) == .load)
        #expect(LilMemoryGate.action(for: .notEnoughMemory(availableMB: 1), appActive: true) == .standDown)
        #expect(LilMemoryGate.action(for: .notEnoughMemory(availableMB: 1), appActive: false) == .later)
    }

    @Test("what a person is told, word for word, true whoever then answers")
    func words() {
        #expect(LilHold.shortOfMemory.message
            == "M1K3 doesn’t have enough free memory for Lil right now, so I haven’t started it. "
            + "Closing M1K3 and opening it again can help.")
        #expect(LilHold.closedUnexpectedly.message
            == "M1K3 closed unexpectedly while Lil was working, so I haven’t started Lil. "
            + "You can pick it again any time.")
        #expect(LilHold.stillShortOfMemory.message
            == "There still isn’t enough free memory for Lil, so I’ve stopped trying to start it. "
            + "You can pick Lil again any time.")
    }
}
