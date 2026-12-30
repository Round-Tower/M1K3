//
//  HistoryBudgetPolicy.swift
//  M1K3Chat
//
//  Brain-aware sizing for the conversation replay (the long-context work). The
//  per-message text replay (HistoryWindow) is correct-by-construction — nothing
//  to invalidate — but how WIDE it can safely go is a per-tier fact, not a knob:
//    • dense Qwen3 (lil) holds a ~32K window in an unbounded KVCacheSimple —
//      a wide replay costs memory, never truncates.
//    • gemma-4-12B (big) holds a HARD RotatingKVCache(maxSize: 8192) — a prompt
//      over the window silently rotates the persona/grounding HEAD out during
//      prefill, answering off-persona and ungrounded with NO error. So `big`
//      MUST be clamped below 8192 (with margin for the char≈token estimate).
//
//  This pure policy turns a tier + the fixed-prompt reserve into a
//  `HistoryWindow.Budget`. It keeps `perTurnChars ≤ totalChars` so the rendered
//  block is provably ≤ totalChars (the rotating-KV clamp invariant), and caps the
//  replay at a latency ceiling so re-prefill cost stays bounded (replay prefill
//  does not amortize — the honest tradeoff for skipping KV persistence).
//
//  The char≈token ratio is a heuristic (the safety net is the conservative ratio
//  + the rotating margin + the on-device SelfTest verify that gemma's head never
//  rotates). Tune `charsPerToken`/`defaultLatencyCeilingTokens` from the ttft-log
//  token counts — the named [SPIKE].
//
//  Signed: Kev + claude-opus-4-8, 2026-06-30, Confidence 0.8 (the gemma-8192
//  clamp invariant is TDD-pinned; the real-token guarantee for dense/URL text is
//  the verify-owed the margin hedges). Prior: the long-context design memo.
//  Review: Kev + claude-fable-5, 2026-07-02, Confidence 0.85 — added
//  rotatingGenerationTokenCap + generationTokenCap(for:): the budget above
//  bounds PREFILL only, so the live provider's DECODE must be capped to the
//  same figure the budget reserves (the uncapped 4096 default crossed gemma's
//  window mid-answer and silently rotated the persona head out — the #112
//  review blocker). perTurn/maxTurns now reference HistoryWindow's constants
//  (one home, no silent divergence). Review-debt paydown: #112-1, #112-3.
//  Review: Kev + claude-fable-5.1, 2026-09-06 — margin + generation cap key on `hasClampedContext` (Big AND pocket)
//  rather than the cache mechanism — pocket's 8k window is the 3.5 GB device's jetsam budget, and without the cap a
//  long chat plus a 4096-token decode could ask an unbounded KVCacheSimple for ~10k tokens (PR #234 review 4).
//  Confidence now 0.85.
//
//  Review: Kev + claude-opus-5-5, 2026-09-27, Confidence 0.85 — `measuredMiniBudget` sizes to the device window
//  (`windowTokens`, default MiniContextWindow.current) and subtracts grounding's gain above its 4,096
//  baseline, so a bigger window adds no overcommit. Byte-identical at 4,096.
//
//  Review: Kev + claude-opus-5-5, 2026-10-16, Confidence 0.75 — `spokenBigBudget`: a voice turn on Big replays
//  about four exchanges. The voice rig measured the replay at ~70% of a steady-state spoken prompt (9–10 s of
//  prefill before the first word). Kev's call after the measurement: cap it, Big only, argv kill switch.
//  Open: does a follow-up four exchanges back still land? Re-run the rig's history script with the cap.
//  Review: Kev + claude-opus-5-5, 2026-10-17 — the Open answered no (#626: a once-said fact was evicted and Big
//  confabulated). Kev picked the proper fix: `spokenBigBudget` carries a 600-char earlier-user trace
//  (HistoryWindow), threaded through the spoken merge inside the typed window. Confidence 0.7 until the probe.
//  Review: Kev + claude-fable-5.1, 2026-10-26, Confidence 0.75 — `defaultEvictionBlockTurns` (6) rides every MLX
//  budget and survives the spoken merge and the image reserve; Mini's windows stay at one. The block is what lets the
//  cross-turn tail checkpoint (#687) keep paying past the 16-turn window (design doc §2a); `-historyEvictionBlock N`.
//  Challenger fold (same day): spoken Big's block is 4 (its 8-turn ceiling would keep two exchanges one message in
//  three at 6), and the distillation trigger reads `minimumKeptTurns`, not the ceiling.
//  Review: Kev + claude-opus-5-5, 2026-11-29 — typed turns on the MLX tiers carry the earlier-user trace too
//  (`typedEarlierUserChars`, 600), carved out of the window they had, so no prompt grows. The iPhone soak's
//  "What did I ask you first in this chat?" came after the 16-turn ceiling had dropped the opener; the trace now
//  pins it (HistoryWindow). Mini keeps none. Confidence 0.75 (the soak replay measures the answer).

import Foundation
import M1K3Inference

public enum HistoryBudgetPolicy {
    /// Chars-per-token estimate. Conservative for English PROSE (real ≈4 chars/
    /// token, so a char budget maps to FEWER tokens than the model counts — the
    /// safe direction). The RESIDUAL RISK is the other way: dense code/URL/CJK
    /// text tokenizes DENSER (≈3 / ≈1 chars/token), so the same chars cost MORE
    /// tokens than estimated — on a rotating tier that eats into the window. The
    /// `rotatingSafetyMarginTokens` buffer hedges the common (code) case; CJK and
    /// the hard guarantee need real token counting (the deferred provider seam /
    /// [SPIKE]). The on-device SelfTest fixture should include a code-paste turn.
    static let charsPerToken = 3.5
    /// Don't re-prefill the whole conversation every turn even when the model
    /// could hold it: cap the replay so TTFT stays bounded (replay prefill does
    /// not amortize). The wide-context tiers hit this before their real window.
    public static let defaultLatencyCeilingTokens = 8000
    /// Head-room subtracted on a rotating-KV tier to absorb the char≈token
    /// estimate error, so gemma's 8192 window isn't crossed in practice. 1024
    /// (≈3600 chars of buffer) covers a moderate code paste in the replay at the
    /// worst-case ≈3 chars/token; a CJK-heavy replay still needs real token
    /// counting (named residual — the gemma cliff is silent, so we over-reserve).
    static let rotatingSafetyMarginTokens = 1024
    /// Generation cap for the LIVE chat provider on a rotating-KV tier. The
    /// budget above only bounds PREFILL; gemma's 8192 window holds only if
    /// prefill + decode fit together, so the decode side must be capped to the
    /// same figure the budget reserves. An uncapped 4096 default crosses the
    /// window ~3K tokens into a routine long answer and silently rotates the
    /// persona/grounding head out. (The eval harness already ran at 2048; this
    /// aligns the live path with it.)
    public static let rotatingGenerationTokenCap = 2048

    /// The live shells' inputs to `budget(for:reservedTokens:generationTokens:)`
    /// — ONE home for both composition roots (Mac `AppEnvironment`, iOS
    /// `AppCore`), so a tune cannot drift between them (PR #234 review 16).
    /// `liveReserveTokens`: the non-history prompt (persona + exemplars ~1130,
    /// tools ~600, grounding ~1100, goal ~170) — a verify-by-launch estimate;
    /// `liveGenerationReserveTokens`: the decode headroom the window is sized
    /// against, equal to the clamped-context cap so prefill + decode fit together.
    public static let liveReserveTokens = 3000
    public static let liveGenerationReserveTokens = 2048

    /// Apple Foundation Models (mini) has its own ~4K window. Before macOS 26.4
    /// the real effective budget was unmeasured (the [SPIKE]). `conservativeMiniBudget`
    /// is the old fixed replay — wider per-turn than the legacy 6×400 (less answer
    /// mangling) but well under the window. Still the fallback when no measured
    /// token count is available.
    ///
    /// ⚠️ This comment used to add "and fails LOUDLY on overflow". It does NOT,
    /// and that belief has now caused two bugs. AFM throws on overflow from
    /// `generate`, but `generateStreaming` — the live chat path — could only
    /// end the stream, so an overflow arrived as an ordinary empty answer. The
    /// same belief exempted Mini from `GroundingBudget` entirely until #101.
    /// As of 2026-08-09 the throw is at least CLASSIFIED and logged
    /// (`AFMFailure`), but it is still not loud to the caller. Size for Mini as
    /// if a miss is silent, because it is.
    public static let conservativeMiniBudget = HistoryWindow.Budget(
        totalChars: 3000, perTurnChars: 750, maxTurns: 8
    )

    /// The [SPIKE] RESOLVED (Golden Gate, 2026-09-12): a budget for Mini computed
    /// from EXACT token counts via `SystemLanguageModel.tokenCount(for:)`. The
    /// caller measures the real persona + tools + grounding cost in tokens at
    /// launch (or brain switch) and passes it here — no `charsPerToken` heuristic
    /// on the reserve side. The result-to-chars conversion still uses
    /// `charsPerToken` (the history window is char-addressed), but that direction
    /// is SAFE: a conservative ratio means we budget FEWER chars than really fit,
    /// so the window is never crossed.
    ///
    /// Measured on macOS 27.0: the real M1K3 persona alone is 1,466 tokens
    /// (5,920 chars) — 36% of Mini's 4,096-token window. With a 1,024-token
    /// generation reserve, Mini goes from ~857 tokens of replay (the conservative
    /// heuristic) to ~1,606 tokens (~5,621 chars) — a 1.9× uplift. The early
    /// standalone probe used a compact 214-token test persona and claimed 3×;
    /// the live launch log corrected it.
    ///
    /// `windowTokens`: the device's AFM window (`MiniContextWindow`, 2026-09-27).
    /// Whatever Mini's grounding gains above its 4,096 baseline comes out of the
    /// replay here, so a bigger window adds no overcommit the floor didn't have.
    public static func measuredMiniBudget(
        reservedTokens: Int,
        generationTokens: Int = 1024,
        windowTokens: Int = MiniContextWindow.current
    ) -> HistoryWindow.Budget {
        let groundingGain = max(
            0, GroundingBudgetPolicy.miniTokens(windowTokens: windowTokens) - GroundingBudgetPolicy.miniTokenBudget
        )
        let available = max(
            0, windowTokens - reservedTokens - generationTokens - groundingGain
        )
        let totalChars = Int(Double(available) * charsPerToken)
        let perTurnChars = min(HistoryWindow.maxCharsPerTurn, totalChars)
        return HistoryWindow.Budget(
            totalChars: totalChars, perTurnChars: perTurnChars, maxTurns: HistoryWindow.maxTurns
        )
    }

    /// What Mini's prompt is counted as at least, though it is about 100 tokens since 2026-12-29 (1,065 before). The replay is
    /// sized in English characters, and Russian or Arabic takes about twice the tokens: handing the whole saving to the
    /// replay could overflow the window, which on Mini is an empty answer. The room goes to the answer instead.
    public static let miniReserveFloor = 1065

    /// Replay chars surrendered per attached image: an image's vision soft
    /// tokens ride the SAME window as everything else, and the only tier
    /// that sees images (Big) is the one whose rotating cache overflows
    /// SILENTLY. ~265 prompt tokens/image measured on gemma-4-12B
    /// (GemmaVisionSpike, 2026-07-14); 300 tokens × charsPerToken is the
    /// conservative reserve. Review fold, PR #62.
    public static let imageReserveCharsPerImage = Int(300 * charsPerToken)

    /// The replay budget for a tier, reserving room for the fixed prompt (persona
    /// + tools + grounding + goal, in `reservedTokens`) and the generation
    /// headroom (`generationTokens`). On a clamped-context tier (Big's rotating
    /// KV, pocket's self-imposed 8k — `hasClampedContext`) the result is
    /// hard-clamped with margin so the TOTAL prompt provably stays under the
    /// window. The latency ceiling caps the replay on the wide tiers.
    public static func budget(
        for tier: BrainTier,
        reservedTokens: Int,
        generationTokens: Int,
        latencyCeilingTokens: Int = defaultLatencyCeilingTokens,
        evictionBlockTurns: Int = defaultEvictionBlockTurns,
        earlierUserChars: Int = typedEarlierUserChars
    ) -> HistoryWindow.Budget {
        let margin = tier.hasClampedContext ? rotatingSafetyMarginTokens : 0
        let contextTokens = max(
            0, tier.approximateContextTokens - reservedTokens - generationTokens - margin
        )
        let historyTokens = min(contextTokens, max(0, latencyCeilingTokens))
        let windowChars = Int(Double(historyTokens) * charsPerToken)
        // The trace is carved out of the window, never added to it: the block stays within what it had.
        let trace = min(max(0, earlierUserChars), windowChars / 4)
        let totalChars = windowChars - trace
        // Per-turn fidelity cap and turn ceiling are HistoryWindow's own
        // constants — one home, so tuning the window can't strand the policy.
        let perTurnChars = min(HistoryWindow.maxCharsPerTurn, totalChars)
        return HistoryWindow.Budget(
            totalChars: totalChars, perTurnChars: perTurnChars, maxTurns: HistoryWindow.maxTurns,
            // Pocket is the phone's tier, and the cross-turn tail checkpoint is desktop-only: a block
            // there would cost context for nothing (review fold, 2026-10-26).
            evictionBlockTurns: tier == .pocket ? 1 : evictionBlockTurns,
            earlierUserChars: trace
        )
    }

    /// The Mac's MLX tiers evict replayed history in blocks of six turns (three exchanges): the
    /// window's start then holds for three messages, and the cross-turn tail checkpoint (#687) keeps
    /// the conversation's KV prefix on the third of them (one in three, measured 2026-10-26: the LCP
    /// cut lags a render) instead of never. The price is up to five fewer turns right after a
    /// boundary. Mini keeps the sliding window (AFM has no cache to carry), and so do pocket and the
    /// mobile shell (no tail checkpoint there). `-historyEvictionBlock N` overrides (0/1 = off).
    public static let defaultEvictionBlockTurns = 6
    /// The widest block the argv override accepts (`Budget.init` clamps to the ceiling anyway).
    public static let maxEvictionBlockTurns = 64

    /// The argv override for `defaultEvictionBlockTurns` (`M1K3 -historyEvictionBlock 8`; 0, 1 or
    /// NO turn block eviction off), read the way the other in-app A/B overrides are.
    public static func evictionBlockTurns(
        arguments: [String: Any] = UserDefaults.standard.volatileDomain(forName: UserDefaults.argumentDomain)
    ) -> Int {
        // A numeric argv value can arrive as a String or an NSNumber, depending on how the domain parsed it.
        if let number = arguments["historyEvictionBlock"] as? NSNumber {
            return min(max(1, number.intValue), maxEvictionBlockTurns)
        }
        guard let raw = arguments["historyEvictionBlock"] as? String else { return defaultEvictionBlockTurns }
        if ["no", "false", "off"].contains(raw.lowercased()) { return 1 }
        guard let n = Int(raw) else { return defaultEvictionBlockTurns }
        return min(max(1, n), maxEvictionBlockTurns)
    }

    /// Tier-optional variant that OWNS the mini/unknown guard: nil (an unknown
    /// persisted brain string) and .mini both get the fixed conservative replay
    /// — AFM manages its own ~4K window and the MLX-sized reserves would zero
    /// it out — everything else delegates to `budget(for:reservedTokens:...)`.
    /// Composition roots call this one-liner instead of re-implementing the
    /// guard (112 review nit: brain routing belongs in the package, not app glue).
    ///
    /// `measuredMiniReserveTokens`: when the caller has measured the real fixed-
    /// prompt cost via `SystemLanguageModel.tokenCount(for:)` (macOS 26.4+),
    /// pass it here and Mini gets the measured budget instead of the conservative
    /// fallback — the [SPIKE] resolved. Nil = the old conservative path.
    ///
    /// `spoken`: a voice-mode turn. On Big it takes `spokenBigBudget` (the
    /// tighter of the two, field by field); every other tier is unchanged.
    public static func budget(
        for tier: BrainTier?,
        reservedTokens: Int,
        generationTokens: Int,
        latencyCeilingTokens: Int = defaultLatencyCeilingTokens,
        measuredMiniReserveTokens: Int? = nil,
        spoken: Bool = false,
        evictionBlockTurns: Int = defaultEvictionBlockTurns
    ) -> HistoryWindow.Budget {
        guard let tier, tier != .mini else {
            if let measured = measuredMiniReserveTokens {
                return measuredMiniBudget(reservedTokens: measured, generationTokens: generationTokens)
            }
            return conservativeMiniBudget
        }
        let typed = budget(
            for: tier,
            reservedTokens: reservedTokens,
            generationTokens: generationTokens,
            latencyCeilingTokens: latencyCeilingTokens,
            evictionBlockTurns: evictionBlockTurns
        )
        guard spoken, tier == .big else { return typed }
        let total = min(typed.totalChars, spokenBigBudget.totalChars)
        return HistoryWindow.Budget(
            totalChars: total,
            perTurnChars: min(typed.perTurnChars, spokenBigBudget.perTurnChars, total),
            maxTurns: min(typed.maxTurns, spokenBigBudget.maxTurns),
            // Spoken Big keeps eight turns: a block of six would leave two exchanges one message in
            // three, so its block is four (six to eight kept, the tail hit on every other message).
            evictionBlockTurns: min(typed.evictionBlockTurns, spokenBigBudget.evictionBlockTurns),
            // The trace rides inside what the typed replay was allowed (the rotating-window clamp).
            earlierUserChars: min(spokenBigBudget.earlierUserChars, max(0, typed.totalChars - total))
        )
    }

    /// Big's replay on a SPOKEN turn: about four exchanges, where the typed window fills at about six
    /// (its 16-turn count cap never binds on Big's ~600-char spoken answers; the char budget does).
    ///
    /// Measured with the voice rig (2026-10-16, ten turns from a new chat, Big): Big's spoken
    /// answers run ~600 chars, so the typed ~7,400-char budget fills at twelve turns and then
    /// evicts the oldest every turn. At that point the replay is ~70% of the prompt, about
    /// 1,800 tokens and 9–10 s of prefill, all paid before the first word is spoken. Eight
    /// turns measured 4,186 chars at 8.6 s of prefill against 11–13 s with a full window.
    ///
    /// Big only: the other tiers have not been through the rig. Lil prefills far faster
    /// and Mini's replay is already small. Long-term memory is untouched; only how much of
    /// the conversation is replayed word for word shrinks. `-spokenHistoryCap NO` turns it off.
    ///
    /// "Spoken" is voice mode being ON, the flag the spoken grounding budget reads too: a turn
    /// typed while voice mode is on gets the cap as well.
    ///
    /// Evicted USER turns leave a trace (`earlierUserChars`, #626): with the cap alone, "my sister is
    /// coming" said once at turn 2 was gone by turn 8 and Big confabulated an answer. 600 chars is
    /// about 170 tokens, ~0.8 s of the ~3.8 s the cap saves, and holds 5–8 spoken user lines.
    /// The earlier-user trace on a typed turn (2026-11-29): the same 600 chars as spoken Big, about 170 tokens,
    /// taken from the replay's own window. Holds the chat's first message and the newest few evicted ones.
    public static let typedEarlierUserChars = 600

    public static let spokenBigBudget = HistoryWindow.Budget(
        totalChars: 4400, perTurnChars: HistoryWindow.maxCharsPerTurn, maxTurns: 8, evictionBlockTurns: 4,
        earlierUserChars: 600
    )

    /// The argv kill switch for `spokenBigBudget` (`M1K3 -spokenHistoryCap NO`), read the way
    /// the other in-app A/B overrides are: on macOS 27 `defaults write` never reaches the app.
    public static func spokenCapEnabled(
        arguments: [String: Any] = UserDefaults.standard.volatileDomain(forName: UserDefaults.argumentDomain)
    ) -> Bool {
        guard let raw = arguments["spokenHistoryCap"] as? String else { return true }
        return !["no", "0", "false", "off"].contains(raw.lowercased())
    }

    /// The `maxTokens` the app should construct the MLX provider with for
    /// `tier` — capped on a clamped-context tier, Big AND pocket (see
    /// `rotatingGenerationTokenCap`, named for the tier that first needed it),
    /// the provider's default elsewhere.
    public static func generationTokenCap(for tier: BrainTier, defaultCap: Int = 4096) -> Int {
        tier.hasClampedContext ? min(rotatingGenerationTokenCap, defaultCap) : defaultCap
    }
}
