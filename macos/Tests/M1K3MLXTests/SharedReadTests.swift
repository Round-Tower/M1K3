//
//  SharedReadTests.swift
//  M1K3MLXTests
//
//  Where two prompts part, and the one-use slot that keeps the reading up to there. The reading itself needs the model:
//  it is compared by launch.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-28, Confidence 0.85. Prior: none (new file).
//  Review: Kev + claude-opus-5-6, 2026-12-28 — `oneLine`, the other thing only Lil is asked. Confidence 0.9.

import M1K3Inference
@testable import M1K3MLX
import MLXLMCommon
import Testing

struct SharedReadTests {
    @Test("the prompts part at the first different token, past the persona, with something left on both sides")
    func split() {
        let seed = [1, 2]
        #expect(SharedRead.split(check: [1, 2, 3, 4, 8, 9], answer: [1, 2, 3, 4, 7], seed: seed) == 4)
        #expect(SharedRead.split(check: [1, 2, 8], answer: [1, 2, 7], seed: seed) == nil, "only the persona is shared")
        #expect(SharedRead.split(check: [1, 2, 3], answer: [1, 2, 3, 7], seed: seed) == nil, "the check has nothing left")
        #expect(SharedRead.split(check: [1, 2, 3, 7], answer: [1, 2, 3], seed: seed) == nil, "the answer has nothing left")
        #expect(SharedRead.split(check: [5, 2, 3, 4], answer: [5, 2, 3, 7], seed: seed) == nil, "not this persona")
    }

    private func place(_ ids: [Int], exact: Bool = true) -> PersonaPrefixSnapshot {
        PersonaPrefixSnapshot(cache: [], tokenIDs: ids, exact: exact)
    }

    @Test("a kept place goes once, and only to a prompt that starts with it")
    func slot() {
        let slot = SharedReadSlot()
        #expect(slot.take(for: [1, 2, 3]) == nil)
        slot.keep(place([1, 2, 3]), from: slot.begin())
        #expect(slot.take(for: [1, 2, 9, 9]) == nil, "another prompt")
        #expect(slot.take(for: [1, 2, 3]) == nil, "nothing left to read")
        #expect(slot.take(for: [1, 2, 3, 4])?.tokenCount == 3, "a stranger's prompt didn't cost the answer its reading")
        #expect(slot.take(for: [1, 2, 3, 4]) == nil, "its caches are written into now")
        slot.keep(place([1, 2], exact: false), from: slot.begin())
        #expect(slot.take(for: [1, 2, 3]) == nil)
        slot.keep(place([1, 2]), from: slot.begin())
        slot.invalidate()
        #expect(slot.take(for: [1, 2, 3]) == nil)
    }

    @Test("a reading that finishes after the slot was cleared, or after a newer one began, isn't kept")
    func late() {
        let slot = SharedReadSlot()
        let stopped = slot.begin()
        slot.invalidate()
        slot.keep(place([1, 2]), from: stopped)
        #expect(slot.take(for: [1, 2, 3]) == nil)
        let first = slot.begin(), second = slot.begin()
        slot.keep(place([1, 2]), from: first)
        #expect(slot.take(for: [1, 2, 3]) == nil)
        slot.keep(place([1, 2]), from: second)
        #expect(slot.take(for: [1, 2, 3]) != nil)
    }

    @Test("Lil under its own persona, and not switched off: the cut was measured on nothing else")
    func applies() {
        let lil = "mlx-community/Qwen3.5-4B-MLX-4bit"
        #expect(BrainTier.lil.lineageContains(lil.lowercased()))
        #expect(SharedRead.applies(modelID: lil, instructions: nil, enabled: true))
        #expect(!SharedRead.applies(modelID: lil, instructions: "Someone else", enabled: true))
        #expect(!SharedRead.applies(modelID: lil, instructions: nil, enabled: false))
        #expect(!SharedRead.applies(modelID: "mlx-community/gemma-4-12B-it-4bit", instructions: nil, enabled: true))
    }

    @Test("a brain it wasn't measured on says it can't")
    func cannot() async {
        let big = MLXBrainProvider(modelID: "mlx-community/gemma-4-12B-it-4bit")
        #expect(await big.yesOverNo(after: "page", asking: "there?", next: "RULES") == nil)
    }

    @Test("the web pick's line is Lil's alone")
    func oneLine() async {
        #expect(MLXBrainProvider.answersInOneLine("mlx-community/Qwen3.5-4B-MLX-4bit"))
        let big = MLXBrainProvider(modelID: "mlx-community/gemma-4-12B-it-4bit")
        #expect(await big.oneLine(instructions: "rules", message: "hi") == nil)
    }

    @Test("the off arm", arguments: [("NO", false), ("off", false), ("YES", true)])
    func offArm(value: String, on: Bool) {
        #expect(SharedRead.isEnabled(arguments: ["sharedLookupRead": value]) == on)
        #expect(SharedRead.isEnabled(arguments: [:]))
    }
}
