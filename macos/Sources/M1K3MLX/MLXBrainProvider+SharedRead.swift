//
//  MLXBrainProvider+SharedRead.swift
//  M1K3MLX
//
//  One reading of the page text for the web check and the answer (`SharedReading`). From the persona seed: read what the
//  two prompts share, keep a copy of the caches there, then read the question and look at the next word's odds. The
//  answer's own turn (`runSeededPlainTurn`) takes the copy and reads only its rules.
//
//  The answer's prompt doesn't change by a character. Its words can: the text is read in different-sized pieces, and the
//  rounding moves the next word's scores by about 0.14, no more than reading the prompt without the persona seed does
//  (0.16). Greedy, 9 of 12 answers opened with the same words and the other three said the same thing another way.
//
//  From a page in hand to the first word: 2.35 s, against 3.47 s with two readings (12 real searches, Kev's Mac, 2026-12-28).
//
//  Lil only. The cut the odds are read against (`LookupCheck.sharedCut`) was measured on it, under this persona.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-28, Confidence 0.8. Prior: none (new file).

import Foundation
import M1K3Inference
import MLX
import MLXLMCommon

extension MLXBrainProvider: SharedReading {
    public func yesOverNo(after shared: String, asking question: String, next: String) async -> Double? {
        guard SharedRead.applies(
            modelID: modelIdentifier, instructions: InferenceIntent.instructions, enabled: SharedRead.isEnabled()
        ) else { return nil }
        let round = sharedRead.begin()
        defer { MLXMemoryBudget.reclaim(label: "sharedRead") }
        do {
            return try await MLXGuardedEvaluation.during("M1K3 check") {
                try await readOnce(shared: shared, question: question, next: next, round: round)
            }
        } catch {
            if !(error is CancellationError) {
                mlxTTFTLog.error("shared read failed: \(String(describing: error), privacy: .public)")
            }
            return nil
        }
    }

    public func forgetReading() {
        sharedRead.invalidate()
    }

    private func readOnce(shared: String, question: String, next: String, round: Int) async throws -> Double? {
        let container = try await ensureLoaded()
        let key = toolTurnCacheKey(toolNames: [])
        guard let seed = await personaPrefixSnapshot(container: container, specs: nil, toolNames: [], key: key), seed.exact else {
            return nil
        }
        let seedInputs = MLXToolMapping.seedInputs(
            persona: key.personaText, specs: nil, format: resolvedToolCallFormat ?? .json, liquid: liquidFamily
        )
        let parameters = generateParameters
        let thinking = thinkingAdditionalContext
        struct Seed: @unchecked Sendable { let snapshot: PersonaPrefixSnapshot }
        struct Read: @unchecked Sendable { let kept: PersonaPrefixSnapshot; let odds: Double; let asked: Int }
        let box = Seed(snapshot: seed)

        let read: Read? = try await container.perform { context in
            func render(_ user: String) async throws -> [Int] {
                try await context.processor.prepare(input: UserInput(
                    chat: [
                        Chat.Message(role: .system, content: seedInputs.system),
                        Chat.Message(role: .user, content: user),
                    ],
                    tools: seedInputs.specs, additionalContext: thinking
                )).text.tokens.asArray(Int.self)
            }
            let check = try await render(shared + "\n\n" + question)
            let answer = try await render(shared + "\n\n" + next)
            let from = box.snapshot.tokenIDs
            guard let split = SharedRead.split(check: check, answer: answer, seed: from) else { return nil }
            let words = { (list: [String]) in
                list.compactMap { context.tokenizer.encode(text: $0, addSpecialTokens: false).first }
            }
            let yes = words(["yes", "Yes"]), no = words(["no", "No"])
            guard yes.count == 2, no.count == 2, Set(yes).isDisjoint(with: no) else { return nil }

            let cache = box.snapshot.cache
            let state = try Self.prefillExactly(
                Array(check[from.count ..< split]), into: cache, state: box.snapshot.state,
                parameters: parameters, model: context.model
            )
            try Task.checkCancellation()
            let kept = PersonaPrefixSnapshot(
                cache: cache.map { $0.copy() }, tokenIDs: Array(check[..<split]), exact: true, state: state
            )
            let output = try Self.prefillOutput(
                Array(check[split...]), into: cache, state: state, parameters: parameters, model: context.model
            )
            let last = output.logits[0, -1].asType(.float32)
            let odds = logSumExp(last[MLXArray(yes)]) - logSumExp(last[MLXArray(no)])
            return Read(kept: kept, odds: Double(odds.item(Float.self)), asked: check.count - split)
        }
        guard let read, read.odds.isFinite else { return nil }
        try Task.checkCancellation()
        sharedRead.keep(read.kept, from: round)
        mlxTTFTLog.notice(
            "shared read: \(read.kept.tokenCount - seed.tokenCount) tok kept for the answer, \(read.asked) tok asked"
        )
        return read.odds
    }
}
