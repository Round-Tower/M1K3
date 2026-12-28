//
//  ToolRouterWiring.swift
//  M1K3Chat
//
//  The one place both shells ask whether a turn gets the tool router
//  (ToolNeedRouter): the flag is on AND the brain answering is Apple's
//  on-device model. The live A/B that justified the plain-chat route was
//  measured on AFM; the MLX tiers (and the pocket Mini, LFM2 on MLX) key their
//  prompt cache on the palette, so a per-turn palette would thrash it.
//
//  Default ON (Kev, 2026-09-26) after the route's own eval arm: Mini open chat 51.1 s →
//  10.1 s, tool use 10/10, security unchanged. `miniToolRouter = false` turns it off.
//
//  Signed: Kev + claude-opus-5-5, 2026-09-26, Confidence 0.85. Prior: Unknown.
//  Review: Kev + claude-opus-5-5, 2026-09-26 — the route's persona is the agent turns'
//  (Kev's call on the voice-vs-speed trade-off), not Mini's trimmed prewarmed one.
//  Review: same day, reversed on evidence (dispatch arm): the standard persona narrated
//  12/39 answers in the third person once tool results sat in the prompt; Mini's own 0/100.
//  The route keeps Mini's persona; routed turns lose follow-up chips. Confidence 0.85.
//  Review: Kev + claude-opus-5-5, 2026-09-27 — `servedMini` unwraps through `BackendRouting`.
//  It cast to SwappableInferenceProvider only, and the Mac responder holds the app's
//  RuntimeInferenceProvider, so the route never ran in the shipped Mac app (build 373: a news
//  ask took the native session, overflowed at 5,509 tokens, and answered from local notes).
//  iOS holds the swappable directly and was unaffected. Confidence 0.9.
//  Review: same day, #423 review nit — the unwrap bound is named (`maxFacadeDepth`).
//  Review: Kev + claude-opus-5-5, 2026-10-07 — every brain can take the route (`toolRouterAllTiers`,
//  absent = OFF): a tool turn on Lil or Big is picked by Apple's model and run by the app (ADR 0009),
//  so the brain answers with the result in hand and never writes a tool call (Qwen3.5 needs thinking
//  for a well-formed one). Unmeasured on Lil/Big, whose prompt cache was keyed on the palette: the
//  eval's `_ROUTER=dispatch` arm runs this exact route first. Where Apple's model isn't ready the pick
//  throws → nil → the agent turn. The pick is a cascade: the trained group head (ToolGroupRouter, no
//  model in the loop, `toolGroupRouter`, absent = OFF: ADR 0009's spike rejected a per-group router),
//  then Apple's pick, then the agent. `toolChain` (absent = OFF) lets a pick carry a second read-only
//  tool (Apple's pick gets an `also` slot; the head chains two named device tools). All tiers also
//  routes a chat verdict to the plain turn on Lil/Big (ADR 0008 measured no gain on Lil there), so the
//  arm measures the two together.
//  Confidence 0.7.
//  Review: Kev + claude-fable-5.1, 2026-10-09 — the gate and the head share one sentence vector per
//  turn (`OneTurnEmbedder`, #512).
//  Review: Kev + claude-opus-5-5, 2026-10-10 — the cascade reports its stage (head / picker / agent) to a
//  @TaskLocal `PickStageRecorder` the eval sets; nil on every shipping turn. The 10-09 arm couldn't see
//  that the head never fired. Confidence 0.85 (the cascade side is pinned; the eval wiring is by launch).
//  Review: Kev + claude-opus-5-5, 2026-10-10 — each flag reader takes `whenUnset:` (an explicit setting still
//  wins), so a shell picks the default: the Mac turns them on after the 10-10 arm, iOS keeps them off.
//  Review: Kev + claude-opus-5-5, 2026-10-10 — `route`'s doc no longer calls `allTiers` unmeasured.
//  Review: Kev + claude-opus-5.5, 2026-11-02 — docs only: iOS routes every brain now (Kev's call after Lil
//  echoed its last answer on his phone); the head and chains stay off there. Confidence 0.75.
//  Review: Kev + claude-fable-5.1, 2026-10-25 — the picker's pick is timed and logged (`pickSummary`): on the
//  Lil Release baseline the picker route's first token was 3.8 s against 0.65 s on the chat and head routes,
//  half the trials took it, and the pick was the unlogged suspect. Confidence 0.85. Same day: the timed pick
//  read 3.0 s (a cold session per turn), so `-pickerPrewarm YES` serves the fallback picker a session prewarmed
//  for the menu (`PrewarmedToolPicker`); off until its paired eval.
//  Review: Kev + claude-opus-5.5, 2026-10-26 — `toolSearchHead` (#713, absent = OFF on both shells; `-toolSearchHead
//  YES` for the A/B): the dispatch route carries the search head (`staysLocal`) over the turn's one vector, and a
//  veto is a `search-veto` stage for the eval. `compose` takes the embedder so the one-vector pin can count embeds.
//  Confidence 0.8 (pinned; the head ships untrained until the teacher pass and its paired arm).
//  Review: Kev + claude-opus-5.5, 2026-10-27 (merge review fold) — `searchHeadKey`'s doc says what ships: ON on
//  the Mac (`whenUnset: true`, off arm `-toolSearchHead NO`), OFF on iOS. It still said off on both shells.
//  Confidence 0.9.
//  Review: Kev + claude-opus-5.5, 2026-11-02 — `OneTurnEmbedder` keeps hits only. A cached miss held a repeated
//  turn at `p=none` after the phone's sentence asset turned up (review catch on the NLSentenceEmbedder fix).
//  Confidence 0.9.
//  Review: Kev + claude-opus-5.5, 2026-11-19 — `toolNoneToAgent` (`noneToAgentEnabled`, `route`/`compose(noneToAgent:)`): a picker
//  `none` on a brain that isn't Mini takes the agent turn (11-19 route control: 16/24 plain vs 15/16 agent on Lil's
//  routed puzzles). `PickStage` gains `none-plain` / `none-agent` so a none pick reads apart from a tool pick. Confidence 0.8.
//  Review: claude-opus-5-5, 2026-11-20 — a pick that THROWS says so (`tool pick: picker failed in 2ms (<reason>)
//  → agent`) and records a `picker-failed` stage, apart from an honest no-tool pick. Before, `try?` dropped the
//  reason: a macOS profile switch (Apple's model serves the console user only, so it reads modelNotReady) logged
//  "picker → agent in 2ms", and three eval arms ran on the fallback for hours. `failureReason` logs our own message,
//  or an error's type and case only, never a payload (a framework context can carry the prompt). Confidence 0.85.
//  Review: claude-opus-5-5, 2026-11-21 (pre-push review fold) — a cancelled pick is a stopped turn, not an outage: no failure
//  line and no picker-failed stage. Confidence 0.85.
//  Review: Kev + claude-opus-5-6, 2026-12-25 — `toolQuickPick` (QuickPick) in front of the cascade on every brain but Mini; `PickStage.quick`. Confidence 0.85.
//  Review: Kev + claude-opus-5-6, 2026-12-27 — `toolPickerSeesLastMessage`: Apple's pick reads the user's last message too
//  (`ToolDispatch.saidBefore`). The group head and the gate still read the new one alone. Confidence 0.8.
//  Review: Kev + claude-opus-5-6, 2026-12-27 — `toolChecksLookups`: a web search is checked for the answer (`LookupCheck`). Confidence 0.8.
//  Review: Kev + claude-opus-5-6, 2026-12-28 — `toolDayWords`. Confidence 0.8.
//  Review: Kev + claude-opus-5-6, 2026-12-28 — `toolWebPassages`. Confidence 0.85.
//  Review: Kev + claude-opus-5-6, 2026-12-28 — `toolLilPicksWeb`: Lil's web pick beside Apple's (`LilPick`). Confidence 0.8.
//

import Foundation
import M1K3Inference
import M1K3LogCore
import os
import Synchronization

public enum ToolRouterWiring {
    /// UserDefaults Bool; absent = ON (Kev, 2026-09-26). Only an explicit false turns it off.
    public static let enabledKey = "miniToolRouter"

    public static func isEnabled(_ defaults: UserDefaults = .standard) -> Bool {
        defaults.object(forKey: enabledKey) == nil || defaults.bool(forKey: enabledKey)
    }

    /// Router-invoked tools: its own kill switch, absent = ON. Off, a tools verdict
    /// takes the agent turn as before.
    public static let dispatchKey = "miniToolDispatch"

    public static func dispatchEnabled(_ defaults: UserDefaults = .standard) -> Bool {
        defaults.object(forKey: dispatchKey) == nil || defaults.bool(forKey: dispatchKey)
    }

    /// The group head in front of the picker. Absent = the shell's default: ON on the Mac
    /// since the 2026-10-10 router arm (it fired on exactly its 18 head-fixture trials, Mini
    /// 0.6 s faster at equal accuracy), OFF on iOS. ADR 0009's spike found a per-group router
    /// too loose to pick alone; this one also needs the family's words and falls back to
    /// Apple's pick.
    public static let groupRouterKey = "toolGroupRouter"

    public static func groupRouterEnabled(_ defaults: UserDefaults = .standard, whenUnset: Bool = false) -> Bool {
        flag(groupRouterKey, defaults, whenUnset: whenUnset)
    }

    /// The route for every brain, not only Mini. Absent = the shell's default: ON on the Mac
    /// since the 2026-10-10 router arm (Lil tool-use 38/48 → 48/48 at half the latency, Big
    /// about 3× faster), and ON on iOS since 2026-11-02 (Lil echoed its last answer without it).
    public static let allTiersKey = "toolRouterAllTiers"

    public static func allTiersEnabled(_ defaults: UserDefaults = .standard, whenUnset: Bool = false) -> Bool {
        flag(allTiersKey, defaults, whenUnset: whenUnset)
    }

    /// Chains: a tool turn may run two read-only tools ("the weather and my calendar"):
    /// Apple's pick gets a second slot. Absent = the shell's default: ON on the Mac since the
    /// 2026-10-10 router arm (two-tool asks 0/3 → 3/3 with routing), OFF on iOS.
    public static let chainKey = "toolChain"

    public static func chainEnabled(_ defaults: UserDefaults = .standard, whenUnset: Bool = false) -> Bool {
        flag(chainKey, defaults, whenUnset: whenUnset)
    }

    /// The A/B arm (2026-10-25, `M1K3 -pickerPrewarm YES`): Apple's pick on a session prewarmed for the menu
    /// (`PrewarmedToolPicker`). Absent = OFF everywhere until its paired eval: the Release baseline put the
    /// picker route's first token 3 s behind the chat route's, on half the trials, and the pick itself read 3.0 s.
    public static let pickerPrewarmKey = "pickerPrewarm"

    public static func pickerPrewarmEnabled(_ defaults: UserDefaults = .standard, whenUnset: Bool = false) -> Bool {
        flag(pickerPrewarmKey, defaults, whenUnset: whenUnset)
    }

    /// The prewarmed picker's second shape (`-pickerPrewarmPrefix YES`, implies the arm): rules and menu as the
    /// warmed prompt prefix under a one-line instruction. The instructions-warmed shape read −18 % on the pick.
    public static let pickerPrewarmPrefixKey = "pickerPrewarmPrefix"

    public static func pickerPrewarmPrefixEnabled(
        _ defaults: UserDefaults = .standard, whenUnset: Bool = false
    ) -> Bool {
        flag(pickerPrewarmPrefixKey, defaults, whenUnset: whenUnset)
    }

    /// The search head (#713) as a veto on a web read the picker named: "tell me the history of Dublin"
    /// went to web_search on 2026-10-25 (#680). Absent = the shell's default: ON on the Mac (Kev, 2026-10-27;
    /// `M1K3 -toolSearchHead NO` is the off arm), OFF on iOS. It ships as an untrained stub that never vetoes,
    /// and it never adds a web call.
    public static let searchHeadKey = "toolSearchHead"

    public static func searchHeadEnabled(_ defaults: UserDefaults = .standard, whenUnset: Bool = false) -> Bool {
        flag(searchHeadKey, defaults, whenUnset: whenUnset)
    }

    /// A picker `none` on a brain that isn't Mini takes the agent turn instead of the plain one. 2026-11-19 route
    /// control (shipped Lil, routed puzzles): the `none` picks scored 16/24 as plain turns and 15/16 when the same
    /// turns reached the agent turn (Apple's picker down). Absent = the shell's default: ON on the Mac
    /// (`M1K3 -toolNoneToAgent NO` is the off arm), OFF on iOS until a phone run (the 11-02 agent-turn echo).
    public static let noneToAgentKey = "toolNoneToAgent"

    public static func noneToAgentEnabled(_ defaults: UserDefaults = .standard, whenUnset: Bool = false) -> Bool {
        flag(noneToAgentKey, defaults, whenUnset: whenUnset)
    }

    /// The quick pick in front of the group head and Apple's picker, on a brain that isn't Mini (`QuickPick`).
    /// Absent = the shell's default: ON on the Mac (`M1K3 -toolQuickPick NO` is the off arm), OFF on iOS, which
    /// embeds with another model.
    public static let quickPickKey = "toolQuickPick"

    public static func quickPickEnabled(_ defaults: UserDefaults = .standard, whenUnset: Bool = false) -> Bool {
        flag(quickPickKey, defaults, whenUnset: whenUnset)
    }

    /// Apple's picker reads the user's last message beside the new one (`ToolDispatch.saidBefore`), on a brain that
    /// isn't Mini. Absent = the shell's default: ON on the Mac (`M1K3 -toolPickerSeesLastMessage NO` is the off
    /// arm), OFF on iOS until a phone run.
    public static let seesLastMessageKey = "toolPickerSeesLastMessage"

    public static func seesLastMessageEnabled(_ defaults: UserDefaults = .standard, whenUnset: Bool = false) -> Bool {
        flag(seesLastMessageKey, defaults, whenUnset: whenUnset)
    }

    /// A web search is checked for the answer before the brain answers from it (`LookupCheck`), on a brain that isn't
    /// Mini. Absent = the shell's default: ON on the Mac while Lil answers, the one brain it was measured on
    /// (`M1K3 -toolChecksLookups NO` is the off arm), OFF on iOS until its wait is timed on a phone.
    public static let checksLookupsKey = "toolChecksLookups"

    public static func checksLookupsEnabled(_ defaults: UserDefaults = .standard, whenUnset: Bool = false) -> Bool {
        flag(checksLookupsKey, defaults, whenUnset: whenUnset)
    }

    /// A web answer about a day is told which day (`DayWords`, `PageDays`), on a brain that isn't Mini. Absent = the
    /// shell's default: ON on the Mac while Lil answers, the one brain it was measured on (`M1K3 -toolDayWords NO` is the
    /// off arm).
    public static let namesDaysKey = "toolDayWords"

    public static func namesDaysEnabled(_ defaults: UserDefaults = .standard, whenUnset: Bool = false) -> Bool {
        flag(namesDaysKey, defaults, whenUnset: whenUnset)
    }

    /// Lil is asked for the pick beside Apple's model, and taken at its word when it names the web (`LilPick`). Absent = the
    /// shell's default: ON on the Mac while Lil answers (`M1K3 -toolLilPicksWeb NO` is the off arm).
    public static let lilPicksWebKey = "toolLilPicksWeb"

    public static func lilPicksWebEnabled(_ defaults: UserDefaults = .standard, whenUnset: Bool = false) -> Bool {
        flag(lilPicksWebKey, defaults, whenUnset: whenUnset)
    }

    /// A web search reads the best passages of four pages, scored by the embedding model, not the top of the first
    /// (`PagePassages`). Absent = the shell's default: ON on the Mac while Lil answers, the one brain it was measured on
    /// (`M1K3 -toolWebPassages NO` is the off arm).
    public static let webPassagesKey = "toolWebPassages"

    public static func webPassagesEnabled(_ defaults: UserDefaults = .standard, whenUnset: Bool = false) -> Bool {
        flag(webPassagesKey, defaults, whenUnset: whenUnset)
    }

    /// An explicit setting wins; absent, the shell's default (`whenUnset`). The shells choose:
    /// the Mac turns the router flags on (the 2026-10-10 arm); iOS turns `allTiers` on (2026-11-02)
    /// and keeps the head and chains off until a phone run.
    private static func flag(_ key: String, _ defaults: UserDefaults, whenUnset: Bool) -> Bool {
        defaults.object(forKey: key) == nil ? whenUnset : defaults.bool(forKey: key)
    }

    /// Shared across turns; it keeps the embedding once found and asks again after a miss.
    private static let embedder = NLSentenceEmbedder()

    /// The gate (ToolNeedRouter), the group head and the search head embed the same turn text: one vector for all.
    private static let turnEmbedder = OneTurnEmbedder(embedder.vector)

    private static let log = M1K3Log.logger(.route)

    /// Apple's model as a picker for a brain that isn't Mini (all tiers). A fresh
    /// session per pick: it never touches a chat prewarm. Not ready → the pick throws → nil.
    /// Apple's model as the picker for a brain that isn't Mini; the prewarmed arm wraps it when the flag says.
    private static let fallbackPicker: any ToolPicking = pickerPrewarmEnabled() || pickerPrewarmPrefixEnabled()
        ? PrewarmedToolPicker(base: AppleFoundationModelsProvider(), prefixMode: pickerPrewarmPrefixEnabled())
        : AppleFoundationModelsProvider()

    /// This turn's plain-chat route, or nil for today's agent turn.
    /// The route keeps the provider's own persona (nil). On Mini that is its trimmed,
    /// prewarmed one: first chosen the other way (the agent turns' standard persona, for
    /// its voice and chips); reversed the same day on evidence: with a tool result in the
    /// prompt the standard persona narrated 12 of 39 answers in the third person, Mini's
    /// own 0 of 100, and it's faster. Mini's synthesised tool answers always used this one.
    /// `allTiers` gives a brain that isn't Mini the route too: measured 2026-10-10 (Lil 38/48 → 48/48
    /// tool-use at half the latency, Big 42.6 s → 14.7 s), on for the Mac, off on iOS.
    /// `searchHead` (#713) puts the search head on the dispatch route as a veto on web reads.
    /// `noneToAgent` hands a picker `none` to the agent turn on a brain that isn't Mini (`toolNoneToAgent`).
    public static func route(
        provider: any InferenceProvider, enabled: Bool, dispatch: Bool = false,
        groupRouter: Bool = false, allTiers: Bool = false, chain: Bool = false, searchHead: Bool = false,
        noneToAgent: Bool = false, quickPick: Bool = false, seesLastMessage: Bool = false, checksLookups: Bool = false,
        namesDays: Bool = false, lilPicksWeb: Bool = false
    ) -> PlainTurnRoute? {
        compose(
            provider: provider, enabled: enabled, dispatch: dispatch, groupRouter: groupRouter,
            allTiers: allTiers, chain: chain, searchHead: searchHead, noneToAgent: noneToAgent, quickPick: quickPick,
            seesLastMessage: seesLastMessage, checksLookups: checksLookups, namesDays: namesDays, lilPicksWeb: lilPicksWeb, embedder: turnEmbedder
        )
    }

    /// `route` over a given one-turn embedder: every reader of the turn (gate, group head, search
    /// head) asks it, so a turn is embedded once (#512).
    static func compose(
        provider: any InferenceProvider, enabled: Bool, dispatch: Bool = false,
        groupRouter: Bool = false, allTiers: Bool = false, chain: Bool = false, searchHead: Bool = false,
        noneToAgent: Bool = false, quickPick: Bool = false, seesLastMessage: Bool = false, checksLookups: Bool = false,
        namesDays: Bool = false, lilPicksWeb: Bool = false, embedder: OneTurnEmbedder
    ) -> PlainTurnRoute? {
        guard enabled else { return nil }
        let mini = servedMini(provider)
        guard mini != nil || allTiers else { return nil }
        var picker: (@Sendable (String, String, String?) async -> ToolPick?)?
        if dispatch {
            let fallback: (any ToolPicking)? = mini ?? fallbackPicker
            // Typed if/else, not a ternary closure: that shape crashed the app build's
            // type checker once (ChatEvalStage's header).
            var classify: (@Sendable (String) -> ToolPick?)?
            if groupRouter {
                classify = { ToolGroupRouter.pick(for: $0, embed: embedder.vector, chain: chain) }
            }
            // Not on Mini: Apple's model is the brain there, and picks for itself.
            let lil = lilPicksWeb && mini == nil ? provider as? OneLineAnswering : nil
            // `[classify]`: a captured var can't be read from a @Sendable closure (Swift 6).
            picker = { [classify] question, menu, said in
                await cascade(
                    question: question, menu: menu, before: said,
                    classify: classify, lil: lil, fallback: fallback, chain: chain
                )
            }
        }
        // The search head only vetoes a pick, so it rides only where there is one.
        var staysLocal: (@Sendable (String) -> SearchRouter.Decision)?
        if dispatch, searchHead {
            staysLocal = { SearchRouter.decide(for: $0, embed: embedder.vector) }
        }
        // Not on Mini: its own pick is faster and its turns weren't measured with this one (2026-12-25).
        var quick: (@Sendable (String, [Float], String) -> ToolPick?)?
        if dispatch, quickPick, mini == nil {
            quick = { QuickPick.pick(for: $0, vector: $1, fingerprint: $2) }
        }
        return PlainTurnRoute(
            decide: { ToolNeedRouter.decide(for: $0, embed: embedder.vector) },
            instructions: nil,
            pick: picker,
            staysLocal: staysLocal,
            // Mini keeps its plain turn: offered the palette, its native session overflowed its window (#427).
            // LFM2.5 shown as Mini is MLX, so it counts here; where it serves, Apple's picker isn't ready and
            // every tools verdict already takes the agent turn.
            noneTakesAgent: dispatch && noneToAgent && mini == nil,
            quickPick: quick,
            // Not on Mini: its answers weren't measured with it (2026-12-27).
            seesLastMessage: dispatch && seesLastMessage && mini == nil,
            // Not on Mini: a second call to Apple's model costs seconds, and it was never measured there.
            checksLookups: dispatch && checksLookups && mini == nil,
            // Not on Mini: measured on Lil only (2026-12-28).
            namesDays: dispatch && namesDays && mini == nil
        )
    }

    /// Set by the eval around one fixture's turn (ChatEvalStage); nil on every shipping turn.
    @TaskLocal public static var pickRecorder: PickStageRecorder?

    /// The pick for a tools-verdict turn: the group head if it speaks, else the
    /// fallback picker, else nil (the agent turn). Each stage fails open to the next.
    static func cascade(
        question: String, menu: String, before: String? = nil,
        classify: (@Sendable (String) -> ToolPick?)?, lil: (any OneLineAnswering)? = nil,
        fallback: (any ToolPicking)?, chain: Bool = false
    ) async -> ToolPick? {
        if let picked = classify?(question) {
            log.notice("tool pick: group head → \(picked.tool, privacy: .public)")
            pickRecorder?.record(.head)
            return picked
        }
        guard let fallback else {
            pickRecorder?.record(.agent)
            return nil
        }
        // Timed (2026-10-25): the Lil Release baseline put the picker route's first token at 3.8 s against
        // 0.65 s on the chat route — the pick itself was the gap's prime suspect and nothing logged it.
        let started = ContinuousClock.now
        let outcome: (pick: ToolPick?, failure: String?)
        if let lil {
            let first = await LilPick.race(
                lil: { await LilPick.pick(with: lil, question: question, menu: menu, before: before) },
                other: { await attempt(with: fallback, question: question, menu: menu, before: before, chain: chain) },
                useful: { $0.failure == nil }
            )
            if let pick = first.lil {
                let took = Int(started.duration(to: .now) / .milliseconds(1))
                log.notice("tool pick: Lil → \(pick.tool, privacy: .public) in \(took, privacy: .public)ms")
                pickRecorder?.record(.lil)
                return pick
            }
            outcome = first.other ?? (nil, nil)
        } else {
            outcome = await attempt(with: fallback, question: question, menu: menu, before: before, chain: chain)
        }
        let elapsed = started.duration(to: .now)
        let summary = pickSummary(tool: outcome.pick?.tool, elapsed: elapsed, failure: outcome.failure)
        log.notice("\(summary, privacy: .public)")
        pickRecorder?.record(outcome.failure != nil ? .pickerFailed : (outcome.pick == nil ? .agent : .picker))
        return outcome.pick
    }

    /// `tool pick: picker → web_search in 3120ms`, or `→ agent` when the picker named nothing; a pick that threw
    /// reads `tool pick: picker failed in 2ms (<reason>) → agent`. Whole ms, clamped at 0.
    static func pickSummary(tool: String?, elapsed: Duration, failure: String? = nil) -> String {
        let parts = elapsed.components
        let ms = max(0, Int(parts.seconds * 1000 + parts.attoseconds / 1_000_000_000_000_000))
        if let failure { return "tool pick: picker failed in \(ms)ms (\(failure)) → agent" }
        return "tool pick: picker → \(tool ?? "agent") in \(ms)ms"
    }

    /// Why a pick threw, safe for a public log line: our own `InferenceError.providerUnavailable` message (fixed
    /// text, e.g. "Apple Intelligence is unavailable (modelNotReady)"), else the error's type and case name only.
    /// Never a payload: a framework error's context can carry the prompt, and `generationFailed` carries text.
    static func failureReason(_ error: any Error) -> String {
        if let inference = error as? InferenceError {
            switch inference {
            case let .providerUnavailable(message): return "InferenceError.providerUnavailable: \(message)"
            case .generationFailed: return "InferenceError.generationFailed"
            }
        }
        let typeName = String(describing: type(of: error))
        let described = String(describing: error)
        if described.hasPrefix("Error Domain=") { return ErrorChain.summary(error) }
        // An enum case prints as `caseName` or `caseName(payload…)`: keep the leading identifier only.
        let head = described.prefix { $0.isLetter || $0.isNumber || $0 == "_" }
        if let first = head.first, first.isLowercase { return "\(typeName).\(head)" }
        return typeName
    }

    /// Apple's model names one tool from the menu (two with `chain`: the second rides
    /// as `then`); any failure (a guardrail, the daemon, Apple's model not ready) is nil, which keeps the agent turn.
    static func pick(with picker: some ToolPicking, question: String, menu: String, chain: Bool = false) async -> ToolPick? {
        await attempt(with: picker, question: question, menu: menu, chain: chain).pick
    }

    /// A pick and, when it threw, why (`failureReason`): the cascade logs it, `pick` drops it.
    static func attempt(
        with picker: some ToolPicking, question: String, menu: String, before: String? = nil, chain: Bool = false
    ) async -> (pick: ToolPick?, failure: String?) {
        let rules = [
            ToolDispatch.pickerInstructions, chain ? ToolDispatch.chainInstructions : nil,
            before == nil ? nil : ToolDispatch.saidBeforeInstructions,
        ].compactMap(\.self).joined(separator: "\n")
        let instructions = rules + "\n\n" + menu
        let message = ToolDispatch.pickerMessage(question, before: before)
        do {
            if chain {
                let picks = try await picker.pickTools(message: message, instructions: instructions)
                guard let first = picks.first else { return (nil, nil) }
                let pick = ToolPick(
                    tool: first.tool, query: first.query,
                    then: picks.dropFirst().map { ToolPick(tool: $0.tool, query: $0.query) }
                )
                return (pick, nil)
            }
            let choice = try await picker.pickTool(message: message, instructions: instructions)
            return (ToolPick(tool: choice.tool, query: choice.query), nil)
        } catch is CancellationError {
            // A stopped turn, not an outage: no failure line, and the eval's outage flag stays quiet.
            return (nil, nil)
        } catch {
            return (nil, failureReason(error))
        }
    }

    /// Headroom over today's two façade levels, not a measured depth: it only guards a
    /// façade that routes to itself, which then fails to the agent turn.
    static let maxFacadeDepth = 4

    /// The brain serving this turn, through every façade (the app's RuntimeInferenceProvider
    /// over a SwappableInferenceProvider, today). A cast to one façade type alone left the
    /// route dead in the shipped Mac app (build 373) while every eval, holding the bare
    /// provider, passed.
    static func servedMini(_ provider: any InferenceProvider) -> AppleFoundationModelsProvider? {
        var serving = provider
        for _ in 0 ..< maxFacadeDepth {
            guard let facade = serving as? BackendRouting else { break }
            serving = facade.routedBackend
        }
        return serving as? AppleFoundationModelsProvider
    }
}

/// Remembers the last text's vector, so the gate and the group head, which ask for the same
/// turn one after the other, embed it once. One entry: a new turn replaces it. A miss is not
/// remembered: the sentence asset can be missing at launch and there a moment later (2026-11-02).
final class OneTurnEmbedder: Sendable {
    private let embed: @Sendable (String) -> [Double]?
    private let last = Mutex<(text: String, vector: [Double])?>(nil)

    init(_ embed: @escaping @Sendable (String) -> [Double]?) {
        self.embed = embed
    }

    func vector(_ text: String) -> [Double]? {
        if let hit = last.withLock({ $0 }), hit.text == text { return hit.vector }
        guard let vector = embed(text) else { return nil }
        last.withLock { $0 = (text, vector) }
        return vector
    }
}

/// Which stage named a tool turn's pick: the group head, Apple's picker, or neither (the
/// agent turn). The router arm of 2026-10-09 couldn't tell: the head's notice went to os_log,
/// so a head that never fired read as a head that won. `searchVeto` follows a pick when the
/// search head took its web reads back out (#713), so the eval sees the veto fire. A picker `none` adds
/// `pickedNone` (a plain turn answered) or `noneToAgent` (the agent turn did): before 2026-11-19 a `none` and a
/// tool pick both read `picker`, so a plain-turn miss and a tool-grounded one looked alike.
public enum PickStage: String, Sendable, Codable {
    /// The quick pick named the tool, or none, and nobody else was asked.
    case quick
    /// Lil named a web tool before Apple's picker answered (`LilPick`).
    case lil
    case head
    case picker
    case agent
    case searchVeto = "search-veto"
    case pickedNone = "none-plain"
    case noneToAgent = "none-agent"
    /// A lookup_fact the user's kept documents answer: a plain turn reads them (`documentCorrected`).
    case documentPlain = "doc-plain"
    /// Apple's pick THREW (its model not ready, a guardrail, the daemon) and the agent turn answered: an outage
    /// reads apart from an honest no-tool pick (2026-11-20: a profile switch voided three eval arms unseen).
    case pickerFailed = "picker-failed"
}

/// An eval's ear on the cascade: the stages this task's tool turns took, in order.
public final class PickStageRecorder: Sendable {
    private let recorded = Mutex<[PickStage]>([])

    public init() {}

    public var stages: [PickStage] {
        recorded.withLock { $0 }
    }

    func record(_ stage: PickStage) {
        recorded.withLock { $0.append(stage) }
    }
}
