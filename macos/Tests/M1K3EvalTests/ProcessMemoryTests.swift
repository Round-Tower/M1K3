//
//  ProcessMemoryTests.swift
//  M1K3EvalTests
//
//  The process-memory record that gates a LiteRT (or any) brain against Lil's cap the same
//  way on both arms (Kev, 2026-12-17: phys_footprint AND resident, both under 5 GB).
//
//  Signed: Kev + claude-opus-5-5, 2026-12-17, Confidence 0.85. Prior: Unknown (new file).

import Foundation
@testable import M1K3Eval
import Testing

struct ProcessMemoryTests {
    private let mib: UInt64 = 1_048_576

    @Test("peaks track the highest sample of each measure independently; own = peak minus start")
    func peaks() {
        var acc = ProcessMemoryAccumulator(footprint: 500 * mib, resident: 700 * mib)
        acc.add(footprint: 2000 * mib, resident: 1000 * mib)
        acc.add(footprint: 1500 * mib, resident: 3000 * mib)
        let r = acc.result
        #expect(r.peakFootprintMB == 2000)
        #expect(r.peakResidentMB == 3000)
        #expect(r.ownFootprintMB == 1500)
        #expect(r.ownResidentMB == 2300)
        #expect(r.samples == 2)
    }

    @Test("the gate needs BOTH own peaks at or under the cap")
    func gate() {
        let both = peak(footprint: (0, 4900), resident: (0, 5000))
        #expect(both.fits(capMB: 5000))
        let residentOver = peak(footprint: (0, 2000), resident: (0, 5200))
        #expect(!residentOver.fits(capMB: 5000))
        let footprintOver = peak(footprint: (100, 5200), resident: (0, 10))
        #expect(!footprintOver.fits(capMB: 5000))
    }

    @Test("a peak below the start never reads as negative")
    func noNegative() {
        let r = peak(footprint: (900, 800), resident: (900, 800))
        #expect(r.ownFootprintMB == 0)
        #expect(r.ownResidentMB == 0)
    }

    @Test("this process reads a non-zero footprint and resident size")
    func readsLive() throws {
        let now = try #require(ProcessMemory.current())
        #expect(now.footprint > 0)
        #expect(now.resident > 0)
    }

    @Test("a report recorded before the field existed still decodes, with no process memory")
    func oldReportDecodes() throws {
        let run = ChatEvalReport.BrainRun(
            brainID: "lil", modelID: "x", scores: [], peakMemoryMB: 1, residentMemoryMBAtStart: 0,
            processMemory: peak(footprint: (1, 2), resident: (3, 4), samples: 5)
        )
        var object = try #require(JSONSerialization.jsonObject(with: JSONEncoder().encode(run)) as? [String: Any])
        #expect(object["processMemory"] != nil)
        let roundTrip = try JSONDecoder().decode(ChatEvalReport.BrainRun.self, from: JSONEncoder().encode(run))
        #expect(roundTrip == run)
        object.removeValue(forKey: "processMemory")
        let stripped = try JSONSerialization.data(withJSONObject: object)
        let old = try JSONDecoder().decode(ChatEvalReport.BrainRun.self, from: stripped)
        #expect(old.processMemory == nil)
        #expect(old.peakMemoryMB == 1)
    }

    private func peak(footprint: (Int, Int), resident: (Int, Int), samples: Int = 1) -> ProcessMemoryPeak {
        ProcessMemoryPeak(
            footprintAtStartMB: footprint.0, peakFootprintMB: footprint.1,
            residentAtStartMB: resident.0, peakResidentMB: resident.1, samples: samples
        )
    }
}
