//
//  MLXBrainProvider+SeededPlainTurn.swift
//  M1K3MLX
//
//  The plain-chat turn (`generate` / `generateStreaming`) on a seeded persona
//  prefix — rendered as ONE `[system, user]` template pass and prefilled only
//  past the seed, the way MLXToolTurnSession has always done it.
//
//  Why not upstream `ChatSession(cache:)` any more: a raw cache carries no
//  transcript, so upstream renders each new turn ALONE (`[user]` through the
//  template — its own doc calls this "fragment-based continuation"). On a
//  template that opens with `bos_token` (LFM2, Llama) that puts a second
//  start-of-text right after the cached persona, and the model reads what
//  follows as a new document: pocket answered every leak fixture like a bare
//  base model (security 0/14, 1/7 reproduced) while the tool path — same
//  persona, same weights, whole-conversation render — held. Proven by byte
//  replay in mlx-lm: the extra token alone turns 18/35 into 1/7.
//  Qwen's template has no BOS, so Lil/Big never showed it (Big isn't seeded
//  at all — its persona overruns the sliding window). See SeededPlainTurnTests.
//
//  Signed: Kev + claude-fable-5.1, 2026-09-06, Confidence 0.85 (the slice is
//  pinned in SeededPlainTurnTests; the render + generate is verify-by-launch
//  through SelfTest security on pocket AND Lil — one seam for every seeded
//  MLX tier). Prior: Kev + claude-fable-5 (MLXBrainProvider plain paths).
//  Review: claude-fable-5.1, 2026-09-06 — PR #240 review 1: reuse now also
//  requires every seed layer trimmable (an untrimmed seed is one position
//  longer than its ids), mirroring MLXToolTurnSession's gate. Not academic:
//  LFM2's MambaCache is NEVER trimmable, so pocket's seed was always
//  untrimmed and the pre-fold reuse appended one token off; pocket now
//  prefills fresh every plain turn (~1 s on M1 Max) until the seed can be
//  built without the sampled token (follow-up issue). Confidence now 0.85.
//
//  Review: Kev + claude-opus-5-5, 2026-09-26, Confidence 0.75 — closes the #240 follow-up: the
//  reuse gate reads the seed's `exact` (vouched by the builder), and LFM2 seeds are now built by a
//  sample-free prefill, so pocket appends to its seed instead of re-prefilling (~1 s/turn on M1 Max).
//  Verify-by-launch owed: SelfTest security on pocket (the double-BOS regression lives here).
//  Review: Kev + claude-opus-5-5, 2026-10-07, Confidence 0.8 — reuse hands `generate` the seed's
//  `LMOutput.State`. Qwen3.5 (kvBits + MambaCache) now gets an exact seed, and on MLXVLM a warm
//  cache without its rope delta throws `missingState` at iterator init — so this ships with the seed
//  change or Lil's plain chat breaks (the challenger's catch). Verify-by-launch: a Lil plain turn.
//  Review: Kev + claude-fable-5.1, 2026-10-09 — `plan(seed:full:seedIsExact:)`: the argument was still
//  called `seedTrimmed` after 2026-09-26 made it the builder's `exact` (#509 follow-up). Rename only.
//  Review: Kev + claude-opus-5-5, 2026-10-16 — the not-exact log no longer blames a wrapped window: windowed
//  seeds are built exact now. Wording only.
//  Review: Kev + claude-opus-5-5, 2026-10-18 — both generate calls take the budget-forcing components
//  (`-thinkBudgetTokens`); empty components when it's off, so the default path is unchanged. Confidence 0.8.
//  Review: Kev + claude-opus-5-5, 2026-10-18 — and the NoWait arm's (`-thinkWaitPenalty`), through the same
//  `thinkingComponents`. Confidence 0.8.
//  Review: Kev + claude-opus-5-5, 2026-11-28 — the seed render passes the provider's `liquidFamily`. Confidence 0.9.
//  Review: Kev + claude-opus-5-6, 2026-12-28 — a turn starts from the web check's reading when there is one (`SharedReadSlot`). Confidence 0.8.
//  Review: Kev + claude-opus-5-6, 2026-12-28 — `maxTokens`, for a pick of one line. Confidence 0.9.

import Foundation
import MLX
import MLXLMCommon

extension MLXBrainProvider {
    /// Run one plain turn on `seed`. `onChunk` receives generated text as it
    /// streams; the whole render's token count is what the info line reports
    /// (the seed is part of the context the model sees, not free).
    /// Returns whether it stopped at the token limit, mid-sentence.
    @discardableResult
    func runSeededPlainTurn(
        container: ModelContainer,
        seed: PersonaPrefixSnapshot,
        persona: String,
        prompt: String,
        label: String,
        maxTokens: Int? = nil,
        onChunk: @escaping @Sendable (String) -> Void
    ) async throws -> Bool {
        // `persona` is the KEY's own text — the caller derives the key once and
        // hands both the snapshot and its text over, so a profile or date line
        // landing between the two reads cannot make the render disagree with
        // the seed. Same `seedInputs` on both sides: the full render's prefix is
        // the seed's ids by construction, not by luck.
        let seedInputs = MLXToolMapping.seedInputs(
            persona: persona, specs: nil, format: resolvedToolCallFormat ?? .json, liquid: liquidFamily
        )
        var turnParameters = generateParameters
        if let maxTokens { turnParameters.maxTokens = maxTokens }
        let parameters = turnParameters
        let thinkBudget = thinkBudgetTokens(parameters: parameters)
        let waitPenalty = thinkWaitPenalty()
        let thinkingContext = thinkingAdditionalContext
        let model = modelIdentifier
        let sharedRead = sharedRead
        // `@unchecked Sendable` box: the cache crosses into `perform` the way
        // MLXToolTurnSession's does. It is safe to move because it is already a
        // private deep copy — `PersonaPrefixCache.snapshot(for:)` `.copy()`s the
        // seed before this function is entered, so no other task holds it.
        struct SeedBox: @unchecked Sendable {
            let seed: PersonaPrefixSnapshot
        }
        let box = SeedBox(seed: seed)

        return try await container.perform { context in
            let prepared = try await context.processor.prepare(
                input: UserInput(
                    chat: [
                        Chat.Message(role: .system, content: seedInputs.system),
                        Chat.Message(role: .user, content: prompt),
                    ],
                    tools: seedInputs.specs,
                    additionalContext: thinkingContext
                )
            )
            let fullIDs = prepared.text.tokens.asArray(Int.self)
            // The web check may have read most of this prompt already (`yesOverNo`): start where it stopped.
            let kept = sharedRead.take(for: fullIDs)
            if let kept {
                mlxTTFTLog.notice("\(label, privacy: .public): shared read reused, \(kept.tokenCount) of \(fullIDs.count) tok")
            }
            let start = kept ?? box.seed
            let seedIDs = start.tokenIDs
            let seedExact = start.exact
            var cache: [KVCache]
            var input: LMInput
            // The state that belongs with `cache`: the seed's own on reuse (MLXVLM's
            // Qwen3.5 throws `missingState` continuing a warm cache without its rope
            // delta), nil on a fresh cache.
            var state: LMOutput.State?
            // The builder vouches for exactness (trimmed back, or prefilled
            // without a sampled token) — layer trimmability alone would veto an
            // exact recurrent seed that never needed trimming.
            switch SeededPlainTurn.plan(seed: seedIDs, full: fullIDs, seedIsExact: seedExact) {
            case let .reuse(prefixTokens):
                cache = start.cache
                state = start.state
                input = LMInput(tokens: MLXArray(Array(fullIDs[prefixTokens...])))
            case .fresh:
                // Correct, just unoptimised — and worth a line, because a seed
                // that stops being a prefix of its own render is the tojson /
                // persona-drift class of bug, not a normal turn. Decode either
                // side of the first divergence so the cause is readable in the
                // log (the tool path's seed-miss instrument, same idea).
                var at = 0
                while at < min(seedIDs.count, fullIDs.count), seedIDs[at] == fullIDs[at] {
                    at += 1
                }
                if !seedExact, at == seedIDs.count {
                    // An exact prefix on a seed its builder could not vouch exact:
                    // a sample-and-trim build that couldn't trim back. (Recurrent
                    // seeds since 2026-09-26 and windowed gemma seeds since
                    // 2026-10-16 are built exact and no longer land here.) Correct answer is
                    // a full prefill; say so without the divergence line, which
                    // would read as a bug.
                    mlxTTFTLog.notice(
                        """
                        \(label, privacy: .public): persona seed (\(seedIDs.count)tok) is not an exact \
                        cache (sampled, not trimmed back) — full prefill, no reuse
                        """
                    )
                    cache = try context.model.newCache(parameters: parameters)
                    input = prepared
                    break
                }
                let window = { (ids: [Int]) -> String in
                    let lo = max(0, at - 4), hi = min(ids.count, at + 8)
                    return lo < hi ? context.tokenizer.decode(tokenIds: Array(ids[lo ..< hi])) : ""
                }
                mlxTTFTLog.notice(
                    "\(label, privacy: .public): persona seed (\(seedIDs.count)tok) is not a prefix of the \(fullIDs.count)tok render — full prefill; diverges at \(at): seed […\(window(seedIDs), privacy: .public)…] render […\(window(fullIDs), privacy: .public)…]"
                )
                cache = try context.model.newCache(parameters: parameters)
                input = prepared
            }
            // The thinking arms (`-thinkBudgetTokens`, `-thinkWaitPenalty`): empty components when they're off.
            let components = thinkingComponents(
                budget: thinkBudget, waitPenalty: waitPenalty, tokenizer: context.tokenizer, label: label
            )
            let stream: AsyncStream<Generation>
            do {
                stream = try MLXLMCommon.generate(
                    input: input, cache: cache, state: state, parameters: parameters, context: context,
                    components: components
                )
            } catch let error as ContinuationStateError {
                // The model wanted state the seed lacked (its prefill handed none
                // back). Thrown at iterator init, before anything streamed: answer
                // from a full prefill instead of failing the turn.
                let reason = String(describing: error)
                mlxTTFTLog.notice(
                    "\(label, privacy: .public): seed reuse refused (\(reason, privacy: .public)) — full prefill"
                )
                cache = try context.model.newCache(parameters: parameters)
                input = prepared
                stream = try MLXLMCommon.generate(
                    input: input, cache: cache, parameters: parameters, context: context, components: components
                )
            }
            var ranOut = false
            for await event in stream {
                switch event {
                case let .chunk(piece):
                    onChunk(piece)
                case let .info(info):
                    ranOut = parameters.maxTokens.map { info.generationTokenCount >= $0 } ?? false
                    logGenerationInfo(info, label: label, model: model, totalContextTokens: fullIDs.count)
                default:
                    break
                }
            }
            return ranOut
        }
    }
}
