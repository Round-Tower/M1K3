//
//  MemoryStoreEveryMemoryTests.swift
//  M1K3MemoryTests
//
//  The iPhone's Memories list (2026-12-28). The store page says "You can read every memory", so the read
//  behind the list has no row budget: `allMemories` stops at 500 unless told otherwise, and a list built on
//  it would drop the oldest facts without saying so.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-28, Confidence 0.9 (red first, in-memory store). Prior: none (new file).
//

import Foundation
@testable import M1K3Memory
import Testing

struct MemoryStoreEveryMemoryTests {
    private let base = Date(timeIntervalSince1970: 1_754_480_000)
    private let vector: [Float] = [1, 0, 0, 0]

    @discardableResult
    private func remember(
        _ text: String, at seconds: TimeInterval, in store: MemoryStore, supersedes old: UUID? = nil
    ) throws -> Memory {
        let memory = Memory(kind: .note, text: text, source: "test", createdAt: base.addingTimeInterval(seconds))
        try store.remember(memory, embedding: vector, supersedes: old)
        return memory
    }

    @Test("every live memory comes back, past the 500 the review surfaces stop at")
    func noRowBudget() throws {
        let store = try MemoryStore()
        for index in 0 ..< 620 {
            try remember("fact \(index)", at: Double(index), in: store)
        }
        let every = try store.everyMemory()
        #expect(try every.count == store.liveCount())
        #expect(every.first?.text == "fact 619", "newest first")
        #expect(every.last?.text == "fact 0", "and the oldest is still there")
    }

    @Test("a corrected fact is left out: the list says what M1K3 believes now")
    func correctedFactsStayOut() throws {
        let store = try MemoryStore()
        let old = try remember("Works on Fridays", at: 1, in: store)
        try remember("Off on Fridays", at: 2, in: store, supersedes: old.id)
        #expect(try store.everyMemory().map(\.text) == ["Off on Fridays"])
    }

    @Test("facts filed in the same moment keep one order, latest filed first")
    func tiesAreSteady() throws {
        let store = try MemoryStore()
        for text in ["a", "b", "c"] {
            try remember(text, at: 5, in: store)
        }
        #expect(try store.everyMemory().map(\.text) == ["c", "b", "a"])
    }
}
