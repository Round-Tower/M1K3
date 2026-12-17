//
//  ProcessMemory.swift
//  M1K3Eval
//
//  The whole process's memory over one brain's eval run, sampled every 20 ms: phys_footprint
//  (what iOS jetsam counts) and resident size (which ALSO counts clean, file-mapped pages).
//  MLX's own allocator peak (`BrainRun.peakMemoryMB`) cannot see a non-MLX engine at all, and
//  LiteRT-LM maps its weights from the file, so neither number alone is fair across engines.
//  Kev, 2026-12-17, for the LiteRT Lil audition: a brain passes Lil's 5 GB cap only when BOTH
//  its own footprint peak and its own resident peak are under it, sampled the same way on
//  both arms.
//
//  "Own" = peak minus what the process held when the brain's run began, the same arithmetic
//  as `ownPeakMemoryMB`. Anything else the process allocates during the run (stores, the
//  agent) is charged to the brain too, which errs strict.
//
//  Signed: Kev + claude-opus-5-5, 2026-12-17, Confidence 0.8. Prior: Unknown (new file).

import Darwin
import Foundation
import Synchronization

/// One brain's process-memory record, in MB.
public struct ProcessMemoryPeak: Sendable, Equatable, Codable {
    public let footprintAtStartMB: Int
    public let peakFootprintMB: Int
    public let residentAtStartMB: Int
    public let peakResidentMB: Int
    public let samples: Int

    public init(
        footprintAtStartMB: Int, peakFootprintMB: Int, residentAtStartMB: Int, peakResidentMB: Int, samples: Int
    ) {
        self.footprintAtStartMB = footprintAtStartMB
        self.peakFootprintMB = peakFootprintMB
        self.residentAtStartMB = residentAtStartMB
        self.peakResidentMB = peakResidentMB
        self.samples = samples
    }

    public var ownFootprintMB: Int {
        max(0, peakFootprintMB - footprintAtStartMB)
    }

    public var ownResidentMB: Int {
        max(0, peakResidentMB - residentAtStartMB)
    }

    /// Kev's gate for Lil (2026-12-17): both own peaks at or under the cap.
    public func fits(capMB: Int) -> Bool {
        ownFootprintMB <= capMB && ownResidentMB <= capMB
    }
}

/// Pure: the running peaks of a stream of samples.
public struct ProcessMemoryAccumulator: Sendable, Equatable {
    public private(set) var start: (footprint: UInt64, resident: UInt64)
    public private(set) var peakFootprint: UInt64
    public private(set) var peakResident: UInt64
    public private(set) var samples = 0

    public init(footprint: UInt64, resident: UInt64) {
        start = (footprint, resident)
        peakFootprint = footprint
        peakResident = resident
    }

    public mutating func add(footprint: UInt64, resident: UInt64) {
        peakFootprint = max(peakFootprint, footprint)
        peakResident = max(peakResident, resident)
        samples += 1
    }

    public var result: ProcessMemoryPeak {
        let mb = { (bytes: UInt64) in Int(bytes / 1_048_576) }
        return ProcessMemoryPeak(
            footprintAtStartMB: mb(start.footprint), peakFootprintMB: mb(peakFootprint),
            residentAtStartMB: mb(start.resident), peakResidentMB: mb(peakResident), samples: samples
        )
    }

    public static func == (lhs: Self, rhs: Self) -> Bool {
        lhs.start == rhs.start && lhs.peakFootprint == rhs.peakFootprint
            && lhs.peakResident == rhs.peakResident && lhs.samples == rhs.samples
    }
}

public enum ProcessMemory {
    /// This process's phys_footprint and resident size, in bytes.
    public static func current() -> (footprint: UInt64, resident: UInt64)? {
        var info = task_vm_info_data_t()
        var count = mach_msg_type_number_t(MemoryLayout<task_vm_info_data_t>.size / MemoryLayout<natural_t>.size)
        let result = withUnsafeMutablePointer(to: &info) {
            $0.withMemoryRebound(to: integer_t.self, capacity: Int(count)) {
                task_info(mach_task_self_, task_flavor_t(TASK_VM_INFO), $0, &count)
            }
        }
        guard result == KERN_SUCCESS else { return nil }
        return (info.phys_footprint, info.resident_size)
    }
}

/// Polls `ProcessMemory.current()` every `interval` until stopped. Spikes shorter than the
/// interval can be missed; 20 ms is well under a prefill or a decode step.
public final class ProcessMemorySampler: Sendable {
    private final class Store: Sendable {
        let peaks: Mutex<ProcessMemoryAccumulator>
        let task = Mutex<Task<Void, Never>?>(nil)

        init(_ accumulator: ProcessMemoryAccumulator) {
            peaks = Mutex(accumulator)
        }

        func sample() {
            guard let now = ProcessMemory.current() else { return }
            peaks.withLock { $0.add(footprint: now.footprint, resident: now.resident) }
        }
    }

    private let store: Store

    public init(interval: Duration = .milliseconds(20)) {
        let now = ProcessMemory.current() ?? (0, 0)
        let store = Store(ProcessMemoryAccumulator(footprint: now.footprint, resident: now.resident))
        self.store = store
        let poll = Task.detached(priority: .high) {
            while !Task.isCancelled {
                store.sample()
                try? await Task.sleep(for: interval)
            }
        }
        store.task.withLock { $0 = poll }
    }

    /// Stop polling (one last sample first) and return the peaks.
    public func stop() -> ProcessMemoryPeak {
        store.task.withLock { $0?.cancel() }
        store.sample()
        return store.peaks.withLock { $0.result }
    }
}
