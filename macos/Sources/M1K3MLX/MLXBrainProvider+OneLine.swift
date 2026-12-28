//
//  MLXBrainProvider+OneLine.swift
//  M1K3MLX
//
//  One short line under instructions that stay read (`OneLineAnswering`). The instructions are a seed like the persona's,
//  built once and kept apart from it: three of them (a first message's, a follow-up's, and a
//  question about M1K3, whose menu is shorter), about 500 tokens each, so they
//  never push a persona out of its slots.
//
//  Lil only: what it is asked was measured on it.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-28, Confidence 0.8. Prior: none (new file).

import Foundation
import M1K3Inference
import MLXLMCommon
import os

extension MLXBrainProvider: OneLineAnswering {
    /// A tool's name and a search. A line that needs more is dropped, not used cut: half a web address is another page.
    static let oneLineTokens = 40

    static func answersInOneLine(_ modelID: String) -> Bool {
        modelID == "mlx-community/Qwen3.5-4B-MLX-4bit"
    }

    public func oneLine(instructions: String, message: String) async -> String? {
        guard Self.answersInOneLine(modelIdentifier) else { return nil }
        defer { MLXMemoryBudget.reclaim(label: "oneLine") }
        do {
            return try await MLXGuardedEvaluation.during("M1K3 pick") {
                let container = try await ensureLoaded()
                let key = PersonaCacheKey(modelID: modelIdentifier, toolNames: [], personaText: instructions)
                try Task.checkCancellation()
                if !linePrefix.contains(key) {
                    let round = linePrefix.round
                    try await renderPersonaPrefix(container: container, specs: nil, key: key, into: linePrefix)
                    // Released while it was being read: don't leave it behind.
                    if linePrefix.round != round { linePrefix.invalidate() }
                }
                try Task.checkCancellation()
                guard let seed = linePrefix.snapshot(for: key) else { return nil }
                let line = OSAllocatedUnfairLock(initialState: "")
                let ranOut = try await InferenceIntent.withThinking(false) {
                    try await InferenceIntent.withExact {
                        try await runSeededPlainTurn(
                            container: container, seed: seed, persona: instructions, prompt: message, label: "pick",
                            maxTokens: Self.oneLineTokens
                        ) { piece in line.withLock { $0 += piece } }
                    }
                }
                return ranOut ? nil : line.withLock { $0 }
            }
        } catch {
            if !(error is CancellationError) {
                mlxTTFTLog.error("one line failed: \(String(describing: error), privacy: .public)")
            }
            return nil
        }
    }
}
