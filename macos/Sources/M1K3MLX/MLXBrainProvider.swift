//
//  MLXBrainProvider.swift
//  M1K3MLX
//
//  On-device generation via MLX (Metal), behind the same InferenceProvider seam as
//  AppleFoundationModelsProvider. This one class runs EVERY MLX brain — Qwen3 (Lil),
//  LFM2.5 (pocket Mini), Gemma 4 (Big) — in-process, no server, no cloud. The model
//  family is data (the `modelID` each call site passes from `BrainTier`), not the type.
//
//  History: born 2026-06-06 as `MLXGemmaProvider`, when Gemma was the only model it
//  had run. The family-specific behaviour that remains is keyed on the model id or the
//  downloaded config/template (tool-call dialect, think traits, KV allow-list, sliding
//  window), never on this type's name.
//
//  Default model: the no-argument init still resolves gemma-3-1b-it (QAT 4-bit, ~1GB),
//  a June fossil only the fast-tier tests lean on — every shipping call site passes a
//  `modelID`. Changing it is a behaviour change and was left out of the rename.
//
//  Streaming contract: MLX yields *delta* chunks (incremental text). ChatSession's
//  fold normalises that against AFM's cumulative snapshots, so both render right.
//
//  Signed: Kev + claude-opus-4-8, 2026-06-06, Confidence 0.65, Prior: Unknown
//  Context: First MLXLLM generation in the M1K3 / prior-project family — the PLAN's
//  flagged Phase-2 risk ("confirm MLXLLM runs Gemma cleanly"). Compiles; runtime
//  generation pending on-device verification.
//
//  Review: Kev + claude-opus-4-8, 2026-06-06, Confidence 0.8 — added
//  `ModelPreloading` conformance + `prepare(progress:)` and threaded
//  `loadContainer`'s `progressHandler` through `ensureLoaded`, so the ~1GB first
//  download reports a 0...1 fraction to the UI instead of stalling silently. The
//  progress path is still verify-by-launch (MLX only runs from the .app).
//
//  Review: Kev + claude-opus-4-8, 2026-06-08, Confidence 0.85 - replaced the
//  check-then-act NSLock cache with a SingleFlightLoader actor. The old
//  ensureLoaded read the cache under the lock, RELEASED it, then ran the slow
//  load unlocked, so a Settings preload racing the first generate could both pass
//  the nil-check and download the container twice. The loader coalesces them into
//  one load (proven Metal-free in SingleFlightLoaderTests).
//  Review: Kev + claude-fable-5, 2026-06-12, Confidence 0.8 — repetitionPenalty
//  1.1 / repetitionContextSize 64 as the degenerate-loop guard (values pinned
//  in tests; effect on think-phase + FACT-line distillation is verify-at-⌘R).
//  Review: Kev + claude-fable-5, 2026-07-15, Confidence 0.9 — Ternary-Bonsai-8B
//  joins the quantized-KV allow-list by exact size id (dense Qwen3 under the
//  brand: Qwen3Model → attentionWithCacheUpdate, verified vs the HF config).
//  The unverified Qwen3.6-based 27B keeps the crash-safe default, test-pinned.
//  Review: Kev + claude-fable-5, 2026-07-16, Confidence 0.9 — the 2507 line
//  EXCLUDED from the thinking toggle: Qwen split the refresh into fixed-mode
//  variants and dropped enable_thinking from both templates (verified vs HF);
//  the Instruct variant is the wired lil, so an over-claimed toggle would ship
//  a dead reasoning picker. Stock qwen3 keeps the toggle, test-pinned both ways.
//  Review: Kev + claude-fable-5, 2026-07-16 (evening), Confidence 0.85 — the
//  torn-cache pre-load tripwire (ModelCacheIntegrity.healBeforeLoad) inside
//  the retry operation: a partial model dir crashed the process in mlx-swift's
//  quantize (swift_unexpectedError; stack-evidenced). Directory via HubApi's
//  own localRepoLocation (the LocalModelInventory never-drift rule); resumable
//  .incomplete downloads are protected from the heal (review catch).
//  Review: Kev + claude-fable-5, 2026-08-15 — releaseModel() added (full
//  unload incl. the container via SingleFlightLoader.reset) for the escalated
//  deep dive's parked-brain memory story (PR #130). Idle-only by doc contract.
//  Confidence 0.85 — Metal half is verify-by-launch per the metallib wall.
//  Review: Kev + claude-fable-5.1, 2026-09-06, Confidence 0.85 — PR #232: `systemBlockIDs`
//  renders the persona seed through `MLXToolMapping.seedInputs`, the same seam the live
//  turn uses, so an lfm2 seed carries the self-rendered tool block (swift-jinja's sorted-key
//  `tojson` sidestepped) and stays a true token-prefix of what the model sees.
//  Review: Kev + claude-fable-5.1, 2026-09-06 (evening), Confidence 0.85 — the plain
//  paths no longer hand the persona seed to `ChatSession(cache:)`: upstream renders
//  the next turn ALONE, and on LFM2's BOS-opening template that put a second
//  start-of-text after the cached persona — pocket lost its rules on every plain
//  turn (security 0/14). Seeded turns now run `runSeededPlainTurn` (one
//  [system, user] render, suffix prefill — the tool path's shape); the unseeded
//  fallback keeps the inline-instructions ChatSession. Byte-replay proven.
//  Review: Kev + claude-fable-5.1, 2026-09-10, Confidence 0.8 — #264: the dialect is re-read from
//  config.json after the loader succeeds (`resolveDialectAfterLoad`), filling a nil only; the init
//  resolution logs its source. `resolvedToolCallFormat` is now computed over the two. Not touched:
//  the think-template flags are still keyed on the repo NAME (the other half of #264).
//  Review: Kev + claude-fable-5.1, 2026-09-10 (later), Confidence 0.8 — #264 second half: the think
//  traits are `thinkTraitsByName` for a family the dialect heuristic knows (unchanged answers), else nil and
//  `ChatTemplateTraits` read off the downloaded template after the first load (fill-only, behind the same
//  lock). `preOpensThinkTemplate` / `supportsThinkingToggle` / `thinkPrefixNeeded` are computed over the two.
//  Review: Kev + claude-fable-5.1, 2026-09-18, Confidence 0.9 — RENAMED `MLXGemmaProvider` →
//  `MLXBrainProvider` (PLAN.md's queued misnomer fix: two of the three tiers it serves are not Gemma), with
//  its four extension files and the test file; `RuntimeOption.mlxGemma` → `.mlx`; the default diagnostics
//  `name` "mlx-gemma" → "mlx-brain" (checked: no store, eval JSON or router reads it). Mechanical — no
//  behaviour change; the header above was rewritten because it still described a Gemma-only provider.
//  Left alone on purpose: `Gemma4TemplateFix` (really Gemma-specific; the MTP and vision spikes are retired),
//  dated records under scratch/ and ADR 0001, and the fossil default configuration.
//  Review: Kev + claude-opus-5-5, 2026-09-23, Confidence 0.85 — sampling rides a SamplingProfile
//  (M1K3Inference): `house` = the old 1.1/64 loop guard + upstream defaults, still the default;
//  M1K3_SAMPLING picks the model-card arm for the Lil personality A/B.
//  Review: Kev + claude-opus-5-5, 2026-09-26 — plain generations honour `InferenceIntent.instructions`:
//  the override replaces the persona and skips the persona seed (summaries carry no persona on Lil/Big).
//  Interactive turns are unchanged (the override is nil). Confidence 0.8 (verify-by-launch on a call).
//  `templateSupportsThinkingToggle` delegates to M1K3Inference's ThinkingToggleSupport (moved verbatim,
//  so Settings can ask it); the MLX tests still pin it.
//  Review: Kev + claude-opus-5-5, 2026-09-26, Confidence 0.8 — prefill chunking left the llama-only
//  caller-capacity branch: gemma-4's measured 1024 step (and the `prefillStepSize` override) had sat
//  inside it since #116, so Big never got them. Now `prefillStepSize(for:override:)`, pinned in the
//  tests. The −8.5% is a 2026-08 number on an older pin (no window clamp now, balanced chunking):
//  re-measure owed by launch. Same PR: a cache with an untrimmable layer (LFM2) seeds by
//  `prefillExactly` — forward-only, no sampled token — and every seed records `exact`.
//  Review: Kev + claude-fable-5.1, 2026-09-29, Confidence 0.8 — model auditions: `init(modelDirectory:)`
//  loads a folder (AuditionStore) with the registry's extras for its `org/repo` name; `configDirectory`
//  points the config and template reads at that folder, and the torn-cache heal skips it (the heal
//  deletes and re-downloads, which would destroy an audition). Hub-id loads are unchanged.
//  Review: Kev + claude-opus-5-5, 2026-10-07, Confidence 0.8 — every generation entry (`generate`, both
//  streams, `continueToolTurn`) holds `GenerationActivity`: with the display asleep macOS throttled the
//  process 10–35× (the overnight bake-off). Verify-by-launch with the display off owed.
//  Review: same day (#498 review follow-up) — the three entry points name themselves (`M1K3 generate` /
//  `stream` / `raw stream`) so `pmset -g assertions` tells them apart.
//  Review: Kev + claude-opus-5-5, 2026-10-07, Confidence 0.8 — Qwen3.5-4B (exact id) routes through MLXVLM:
//  its conversion ships the vision tower and `qwen3_5` is MLXVLM.Qwen35 in our pin. LAUNCH-PROVEN
//  (docs/evals/2026-10-07-qwen35-vlm-proof-x1-ac.json): vision 14/16 (Big's baseline 14/16), tool-use 9/10
//  on the VLM path, own peak 4.56 GB (+0.5 GB over text-only). The ×3 all-kinds column is still owed.
//  Review: Kev + claude-opus-5-5, 2026-10-07 (exact seed), Confidence 0.85 — a hybrid with kvBits
//  (Qwen3.5) now seeds by `prefillExactly`, which takes and returns the `LMOutput.State` that belongs
//  with the cache; the persona slot stores it.
//  Review: Kev + claude-opus-5-5, 2026-10-09 — note only: the 2026-07-16 entry's "the Instruct variant
//  is the wired lil" is superseded. Lil is Qwen3.5-4B since 2026-10-08 (#517), which reads the toggle.
//  Review: Kev + claude-fable-5.1, 2026-10-09 — the sliding window is read from config.json
//  (`slidingWindow(forModelID:configDirectory:)`); the name-keyed 1024 is the pre-load fallback. E4B is 512.
//  Review: same day (#522 review fold) — `prefixIsReusable(tokens:window:)` IS the gate renderPersonaPrefix
//  ships (the id-keyed overloads had no production caller); the config read is a flatMap. 12B stays 1024.
//  Review: Kev + claude-fable-5.1, 2026-10-11 — `effectiveThinking` (#555): the template switch and the synthetic
//  opener read the turn's `InferenceIntent.thinking` over the construction flag.
//  Review: Kev + claude-opus-5.5, 2026-10-11 — comment only: the retired MTP/vision spikes no longer named as live. Confidence 0.9.
//  Review: Kev + claude-opus-5-5, 2026-10-16 — the persona seed past gemma's sliding window is built again,
//  EXACT (`seedBuild` takes the window), for the plain path to append to: `prefixIsReusable` became
//  `prefixWorthBuilding(…wrappedSeeds:)` behind `-wrappedPersonaSeed NO`. Live voice turns paid ~1.9k tokens
//  of prefill each (12–16 s on M1 Max). Confidence 0.75 until the live A/B.
//  Review: Kev + claude-opus-5-5, 2026-10-18 — sampling per generation: `generateParameters` lays the turn's
//  profile (`SamplingProfile.resolve(…thinking: effectiveThinking)`) over the fixed base, so `card-mode`
//  samples a thinking turn on the card's thinking recipe and a straight turn on its instruct one. With no
//  `card-mode` both profiles are the one the init resolved: no behaviour change. Confidence 0.8.
//  Review: Kev + claude-opus-5-5, 2026-10-18 — `thinkBudgetRequest`: the budget-forcing arm (`-thinkBudgetTokens N`,
//  ThinkBudget) read once at init; the unseeded session forces `</think>` at the budget like the seeded turn
//  (MLXBrainProvider+ThinkBudget). Off when absent: no behaviour change. Confidence 0.75, verify-by-launch owed.
//  Review: Kev + claude-opus-5-5, 2026-10-18 — `thinkWaitPenaltyRequest`: the NoWait arm (`-thinkWaitPenalty P`),
//  read once at init beside the budget and composed into the same components. Off when absent. Confidence 0.75.
//  Review: Kev + claude-opus-5-5, 2026-10-19 — the budget is Lil's by default now (exact id, through
//  `ThinkBudget.request(from:modelID:)`; argv overrides, 0 is off), and NoWait reads its words at init too
//  (`-thinkWaitWords`). Confidence 0.8.
//  Review: same day (pre-push review fold) — the init takes `defaults` (argv's domain, `.standard` in the app) so a
//  test can give a brain a budget, and the budget notice says whether the template lets it force or leaves it inert.
//  The per-generation sampling Review above missed one change: `apply` sets the presence window to the profile's 64,
//  where the library's 20 applied before, so the legacy `card-presence` arm samples a wider window. Confidence 0.8.
//  Review: Kev + claude-opus-5-5, 2026-10-19 — `apply` is internal so a test pins it whole (#643's review couldn't
//  confirm the presence window from the diff). Comment and access only. Confidence 0.9.
//  Review: Kev + claude-opus-5-5, 2026-10-19 — the raw route (Brain at Home) forces the budget too, through
//  `rawSessionPlan`: #643 wired the two plain sessions and missed this one, so a phone on the Mac's Lil thought to
//  the 4,096 cap (the bare-generate arms: 9 of 24 empty, thoughts to 17.7k chars). Still no instructions, seed or
//  tools. Verify-by-launch owed from a paired iPhone (`raw: thinking budget 1024 tokens` per generation).
//  Confidence 0.75.
//  Review: same day (pre-push review fold) — the raw route's coupling comment says the race needs both changes.
//  Review: Kev + claude-opus-5-5, 2026-10-20 — swap speed (1.1.1/537: Lil took 45 s to wake, the first turn 71 s).
//  `retire()` drops a swapped-out brain for good (the loader refuses, so a straggling warm can't reload it); and
//  the tokenizer is captured once at load, so `tokenCount`/`templatedTokenCount` stop queueing on the container
//  lock behind a persona prefill (the grounding cap waited 48.8 s there). Verify-by-launch owed. Confidence 0.75.
//  Review: Kev + claude-opus-5.5, 2026-10-26 (#696) — `logGenerationInfo` also reports `prefilledTokens:
//  info.promptTokenCount` (this call's prefill) for the energy ledger; `promptTokens` keeps the true context.
//  Known under-count: a checkpoint-mode tool send reports 1 here, its real prefill is the reuse line's `extend`.
//  Confidence 0.85.
//  Review: Kev + claude-opus-5.5, 2026-10-26 (#696 pre-push review fold) — the reported metrics are built by a pure
//  `generationMetrics(for:model:totalContextTokens:)`, pinned in MLXBrainProviderTests (the context / prefill split
//  had no test), and carry `modelID: model`, so the energy ledger bills the model that ran, not the picker's brain.
//  `logGenerationInfo`'s signature and every call site are unchanged. Confidence 0.85.
//  Review: Kev + claude-opus-5.5, 2026-10-28 — `templatePreOpensThink` names `qwen3.6`: Qwen3.6 (qwen3_5_moe)
//  opens `<think>\n` in its generation prompt like 3.5, and the qwen3 name pin otherwise streamed its thoughts as
//  the answer. Harvested from the MoE Big audition (spike 34f4dae7; Qwen3.6-35B-A3B ran in-app 2026-10-25,
//  docs/evals/2026-10-24-moe-big/). Confidence 0.85.

//  Review: Kev + claude-opus-5.5, 2026-11-16 (#858) — every generation entry, the persona prefill and the weights load now runs inside MLXGuardedEvaluation, so a GPU submit refused in the background throws instead of trapping. Confidence 0.7; verify-by-launch on a phone.
//  Review: Kev + claude-opus-5.5, 2026-11-17 (#862) — `evaluating`: true while any brain evaluation runs (MLXEvaluationCounter), read by the phone's background shed. Confidence 0.85.
//  Review: Kev + claude-opus-5.5, 2026-11-18 — usesVLMLoadPath matches Lil by its lineage (WeightsRefresh) instead
//  of the one literal id, so the predecessor Lil still sees until the update is taken.
//  Review: Kev + claude-opus-5-5, 2026-11-28 — mlx-swift-lm 3.33.0: every loaded container drops its
//  reasoningConfig (RawGenerationStream) so thinking stays in `.chunk` as on 3.32. Confidence 0.8 until the
//  Lil/Big chateval controls run on the bump.
//  Review: Kev + claude-opus-5-5, 2026-11-28 — `liquidFamily` + `lfm3PocketWiring` resolved at init beside the dialect;
//  every seed render passes the family. Confidence 0.8.
//  Review: Kev + claude-opus-5-5, 2026-11-29 — `lfm3PocketWiring` removed: the A/B arm lost (190 → 174 of 225),
//  so LFM3 takes the standard wiring. Confidence 0.9.
//  Review: Kev + claude-opus-5-5, 2026-11-29 — the controls ran (Big/Lil/Pocket A-B-B-A, thinking on the same
//  turns, docs/evals/2026-11-28-mlx-333): the seam holds. Both loads take `progress: .download` (the
//  progressHandler overload is deprecated in 3.33 and only forwarded to it). Confidence 0.85.
//  Review: Kev + claude-opus-5-6, 2026-12-27 — an `InferenceIntent.exact` generation samples `SamplingProfile.exact`. Confidence 0.85.
//  Review: Kev + claude-opus-5-6, 2026-12-28 — `sharedRead` (one reading for the web check and the answer); `prefillOutput` is `prefillExactly` with its last odds. Confidence 0.85.
//  Review: Kev + claude-opus-5-6, 2026-12-28 — `linePrefix`: the web pick's instructions, kept read (`OneLineAnswering`). Confidence 0.85.
import Foundation
import Hub
import M1K3Inference
import MLX
import MLXLLM
import MLXLMCommon
import MLXVLM
import os

/// Model-load diagnostics. File-scope so the load closure (which runs off the
/// provider's isolation) can log retries without capturing `self`.
private let mlxLoadLog = Logger(subsystem: "app.m1k3", category: "mlx-load")

/// Per-generation latency diagnostics: prompt size, prefill time (the real
/// time-to-first-token driver), and decode throughput. Stream with:
///   log stream --predicate 'subsystem == "app.m1k3" AND category == "ttft"'
/// Internal (unlike mlxLoadLog above) BY DESIGN — shared with
/// MLXToolCalling.swift and the prompt-cache persistence extension.
let mlxTTFTLog = Logger(subsystem: "app.m1k3", category: "ttft")

/// Log one generation's completion metrics. Free function taking only params
/// (the swiftformat↔Logger autoclosure landmine: never interpolate members).
/// Internal by design — called from MLXToolCalling.swift too.
func logGenerationInfo(
    _ info: GenerateCompletionInfo, label: String, model: String,
    totalContextTokens: Int? = nil
) {
    let promptTokens = info.promptTokenCount
    let prefillMS = Int(info.promptTime * 1000)
    let decodeTokens = info.generationTokenCount
    let tokensPerSecond = Int(info.tokensPerSecond)
    // model id included so timings stay attributable after a mid-session brain swap.
    mlxTTFTLog.notice(
        "\(label, privacy: .public) [\(model, privacy: .public)]: prompt=\(promptTokens)tok prefill=\(prefillMS)ms decode=\(decodeTokens)tok @\(tokensPerSecond)tok/s"
    )
    GenerationMetricsReporter.report(
        generationMetrics(for: info, model: model, totalContextTokens: totalContextTokens)
    )
}

/// The metrics one generation reports. Pure, so the split is pinned in tests.
/// The user-facing readout wants TRUE context (window pressure) as
/// `promptTokens`: with the persona-prefix KV cache warm, promptTokenCount is
/// only the suffix past the cache, and a fully-grounded turn read "2%" while
/// actually carrying ~1.3K cached persona tokens. Callers that know the full
/// rendered length pass it. The energy ledger wants the opposite: this call's
/// own prefill, `prefilledTokens`, so the cached persona is not billed again on
/// every turn. `modelID` is the model that ran, for the ledger's attribution.
func generationMetrics(
    for info: GenerateCompletionInfo, model: String, totalContextTokens: Int?
) -> GenerationMetrics {
    GenerationMetrics(
        promptTokens: totalContextTokens ?? info.promptTokenCount,
        generationTokens: info.generationTokenCount,
        tokensPerSecond: info.tokensPerSecond,
        prefilledTokens: info.promptTokenCount,
        modelID: model
    )
}

/// `@unchecked Sendable`: model loading is coalesced through a `SingleFlightLoader`
/// actor and the loaded `ModelContainer` is itself an isolation actor; the two
/// post-load fills (the late dialect and the late think traits, #264) sit
/// behind `lateDialectLock`; everything else is immutable.
public final class MLXBrainProvider: InferenceProvider, ModelPreloading, @unchecked Sendable {
    /// True while any brain evaluation is running in this process (every brain, every path: the chat turn, a title,
    /// a distillation, a look). The phone's background shed waits on it (#862).
    public static var evaluating: Bool {
        MLXEvaluationCounter.shared.any
    }

    /// Called on any thread when `evaluating` changes; read it again for the value. One observer, set at launch.
    public static func onEvaluatingChange(_ handler: @escaping @Sendable () -> Void) {
        MLXEvaluationCounter.shared.onChange(handler)
    }

    public let name: String

    /// Everything but sampling, fixed at init (token cap, KV, prefill).
    private let baseGenerateParameters: GenerateParameters
    /// The sampling for a thinking and a straight generation (identical unless `card-mode`).
    private let thinkingSampling: SamplingProfile
    private let straightSampling: SamplingProfile
    /// Budget forcing, read once at init: Lil's shipping budget, or argv's (`-thinkBudgetTokens N`); nil is off.
    let thinkBudgetRequest: ThinkBudget.Request?
    /// The NoWait arm (`-thinkWaitPenalty P`), read once at init; nil (the default) is off.
    let thinkWaitPenaltyRequest: Float?
    /// The words NoWait pushes down (`-thinkWaitWords`), read once at init.
    let thinkWaitWords: [String]

    /// The parameters for THIS generation: the base plus the sampling of the turn's
    /// thinking decision (`effectiveThinking`, the responder's `InferenceIntent.thinking`).
    var generateParameters: GenerateParameters {
        var params = baseGenerateParameters
        Self.apply(
            InferenceIntent.exact ? .exact : effectiveThinking ? thinkingSampling : straightSampling, to: &params
        )
        return params
    }

    /// Internal for the pin (MLXBrainProviderTests.samplingAppliesEveryField): every profile field, and the
    /// presence window follows the repetition window (since df548535; mlx's own default, 20, before).
    static func apply(_ sampling: SamplingProfile, to params: inout GenerateParameters) {
        params.temperature = sampling.temperature
        params.topP = sampling.topP
        params.topK = sampling.topK
        params.minP = sampling.minP
        params.repetitionPenalty = sampling.repetitionPenalty
        params.repetitionContextSize = sampling.repetitionContextSize
        params.presencePenalty = sampling.presencePenalty
        params.presenceContextSize = sampling.repetitionContextSize
    }

    private let loader: SingleFlightLoader<ModelContainer>
    /// The loaded model's tokenizer, captured once when the container is built (the container lock is free then).
    /// Counting tokens through `container.perform` queued behind any prefill holding the lock — a persona warm
    /// holds it for its whole build, so the first turn's grounding cap waited 48.8 s (2026-10-20). The tokenizer is
    /// `Sendable` and encoding is read-only, so counts read it straight. Cleared on `releaseModel`/`retire`.
    private let tokenizerSlot: OSAllocatedUnfairLock<(any Tokenizer)?>
    /// The native tool-call dialect resolved at init from the model family
    /// (Gemma → .gemma, Qwen/Llama → .json, …) — config.json's model_type when
    /// the repo is already on disk, else the name heuristic. nil → not yet known.
    let initialToolCallFormat: ToolCallFormat?
    /// The Liquid template family (LFM2 / LFM3) from config.json's model_type or the name, nil for every
    /// other family: picks the self-rendered `<tools>` block (templateInputs) and, for LFM3, the A/B below.
    let initialLiquidFamily: MLXToolMapping.LiquidFamily?
    /// Filled with the late dialect when init could not tell (a renamed repo not yet on disk).
    private var lateLiquidFamily: MLXToolMapping.LiquidFamily?
    var liquidFamily: MLXToolMapping.LiquidFamily? {
        if let initialLiquidFamily { return initialLiquidFamily }
        lateDialectLock.lock()
        defer { lateDialectLock.unlock() }
        return lateLiquidFamily
    }

    /// Filled once by `resolveDialectAfterLoad` when init could not decide (the
    /// weights were not downloaded yet and the name carried no family word).
    /// Guarded: `ensureLoaded` runs off the provider's isolation.
    private let lateDialectLock = NSLock()
    private var lateToolCallFormat: ToolCallFormat?
    private var lateDialectChecked = false
    /// The dialect in force. nil means "no known dialect" → `supportsToolCalls`
    /// is false and the agent uses the ReAct floor.
    var resolvedToolCallFormat: ToolCallFormat? {
        if let initialToolCallFormat { return initialToolCallFormat }
        lateDialectLock.lock()
        defer { lateDialectLock.unlock() }
        return lateToolCallFormat
    }

    /// Whether output needs a synthetic `<think>` opener: the model's chat
    /// template PRE-OPENS `<think>` in the generation prompt (Qwen3.5), so the
    /// model emits only the CLOSING tag — prepending the opener keeps the
    /// downstream reasoning split seeing a well-formed pair. Effective flag:
    /// template AND `thinkingEnabled` (a disabled-thinking prompt emits no tags).
    var thinkPrefixNeeded: Bool {
        effectiveThinking && preOpensThinkTemplate
    }

    /// The thinking flag in force for THIS generation: the turn's decision
    /// (`InferenceIntent.thinking`, set by the responder) over the construction
    /// flag. The app builds Lil thinking-on; before #555 only the tool session
    /// took the per-turn decision and every plain or synthesis generation thought
    /// without limit on Auto.
    var effectiveThinking: Bool {
        InferenceIntent.thinking ?? thinkingEnabled
    }

    /// The think traits decided at init from the repo NAME — for a family the
    /// dialect heuristic knows. nil = unknown family: the template on disk
    /// answers after the first load (`resolveThinkTraitsAfterLoad`, #264).
    let initialThinkTraits: ChatTemplateTraits?
    private var lateThinkTraits: ChatTemplateTraits? // guarded by lateDialectLock
    private var lateThinkTraitsChecked = false // guarded by lateDialectLock
    /// The traits in force; an unknown family before its first load has none
    /// (no synthetic opener, no toggle — the safe floor).
    private var thinkTraits: ChatTemplateTraits? {
        if let initialThinkTraits { return initialThinkTraits }
        lateDialectLock.lock()
        defer { lateDialectLock.unlock() }
        return lateThinkTraits
    }

    /// Reasoning on/off for models whose template supports `enable_thinking`
    /// (Qwen3.5). Default on — M1K3 surfaces reasoning, it doesn't hide it.
    /// `false` renders the empty think pair into the prompt (the model skips
    /// straight to the answer — a large TTFT lever for a future fast-mode
    /// toggle) and disables the synthetic prefix.
    let thinkingEnabled: Bool
    /// Whether the family's template understands `enable_thinking` at all.
    /// (Internal: the tool-calling extension reads it for per-turn fast mode.)
    var supportsThinkingToggle: Bool {
        thinkTraits?.supportsThinkingToggle ?? false
    }

    /// Whether the template pre-opens a `<think>` tag (Qwen3.5, Ornith) — distinct
    /// from toggle support. Read by the tool path to decide the synthetic opener.
    var preOpensThinkTemplate: Bool {
        thinkTraits?.preOpensThink ?? false
    }

    /// The model id this provider was built for — keys the persona prefix.
    /// Public so the app can skip a redundant `selectBrain` reload when the active
    /// provider already serves this model.
    public let modelIdentifier: String
    /// Where this model's config.json and chat template live: the audition folder for
    /// a directory load, else the LLM store's path for the hub id.
    let configDirectory: URL?
    /// What this provider was loaded FROM: the hub id, or `dir:<folder>` for a folder
    /// load. The reselect no-op compares this, because an audition can carry the very
    /// name of the stock model it stands in for.
    public var sourceKey: String {
        configDirectory.map(AuditionStore.sourceKey(for:)) ?? modelIdentifier
    }

    /// Per-(tools × persona) prefilled system-block KV prefix; turns start
    /// from copies instead of re-prefilling the persona every time.
    let personaPrefix = PersonaPrefixCache()
    /// The last turn's end-of-turn KV cache — the cross-TURN seed, so a
    /// continuing conversation reuses past the persona instead of
    /// re-prefilling its own history every turn. See ConversationTailCache.
    let conversationTail = ConversationTailCache()
    /// A web page read once for the check and the answer after it (`SharedReading`).
    let sharedRead = SharedReadSlot()
    /// The web pick's instructions, kept read (`OneLineAnswering`).
    let linePrefix = PersonaPrefixCache(capacity: 2)
    /// Coalesces concurrent builds of the SAME prefix. Measured 2026-08-09:
    /// without it, several callers miss the cache together, serialise on the
    /// ModelContainer, and each pays a full ~13s prefill for a prefix the
    /// first one was already building. A bigger cache cannot fix that — every
    /// entrant missed before the first store existed.
    private let prefixBuilds = SingleFlight<PersonaCacheKey, Bool>()

    /// The default generation ceiling, NOT a target — the model stops at EOS
    /// naturally, so this is free for short replies. Reasoning models (Qwen3)
    /// spend hundreds of tokens in <think> before the tool call / answer; the
    /// old 512 cap cut them off mid-thought. 4096 leaves room to think, act,
    /// AND answer across an agent iteration. ⚠️ `HistoryBudgetPolicy.
    /// generationTokenCap`'s `defaultCap` mirrors this figure across the
    /// Chat↔MLX module boundary — an equality test pins them together (116-F1).
    public static let defaultMaxTokens = 4096

    public init(
        configuration: ModelConfiguration = LLMRegistry.gemma3_1B_qat_4bit,
        maxTokens: Int = MLXBrainProvider.defaultMaxTokens,
        name: String = "mlx-brain",
        thinkingEnabled: Bool = true,
        defaults: UserDefaults = .standard
    ) {
        var params = GenerateParameters()
        params.maxTokens = maxTokens
        // Degenerate-loop guard: penalise tokens repeated within the recent
        // window so a confabulating small model can't lock into a verbatim
        // loop. 1.1 is the widely-used mild setting; heavier (≥1.2) measurably
        // distorts tool-call JSON and citation tokens. 64 tokens of context
        // (default is 20) reaches sentence-length loops; true mid-generation
        // loop DETECTION is deferred until per-token cancellation exists —
        // without it a detector could watch a loop but not stop it.
        //
        // Sampling (2026-09-23): the loop guard above now rides a SamplingProfile —
        // `house` is exactly the old 1.1/64 plus mlx-swift-lm's defaults (0.6 /
        // top-p 1.0 / top-k off), and stays the default; M1K3_SAMPLING picks an
        // experiment arm (the model card's sampling) for the evals.
        // Since 2026-10-18 the profile is chosen per generation (`generateParameters`):
        // `card-mode` gives a thinking turn and a straight turn their own card recipe.
        let environment = ProcessInfo.processInfo.environment
        let thinking = SamplingProfile.resolve(modelID: configuration.name, environment: environment, thinking: true)
        let straight = SamplingProfile.resolve(modelID: configuration.name, environment: environment, thinking: false)
        thinkingSampling = thinking
        straightSampling = straight
        if thinking != .house || straight != .house {
            let think = "t=\(thinking.temperature) k=\(thinking.topK) pres=\(thinking.presencePenalty ?? 0)"
            let plain = "t=\(straight.temperature) k=\(straight.topK) pres=\(straight.presencePenalty ?? 0)"
            mlxLoadLog.notice(
                "sampling \(configuration.name, privacy: .public): thinking \(think, privacy: .public) · straight \(plain, privacy: .public)"
            )
        }
        if Self.supportsQuantizedKVCache(for: configuration) {
            // 8-bit quantized KV: halves per-token KV memory and, since decode is
            // memory-bandwidth-bound, speeds long transcripts. Replaces the
            // maxKVSize rotation backstop for these families — maxKVSize must stay
            // nil because upstream quantizes only KVCacheSimple (RotatingKVCache.
            // toQuantized() is an unimplemented fatalError), so setting both
            // silently disables kvBits. The rotation cap was sized to never fire
            // (and would rotate the prompt out — a silent quality cliff — if it
            // did); growth stays bounded in practice by the per-turn session
            // lifecycle + maxTokens.
            params.kvBits = 8
            params.kvGroupSize = 64
            params.quantizedKVStart = 0
        } else if Self.supportsCallerKVCapacity(for: configuration) {
            // Hard-bound KV-cache growth (the cache rotates past this) so a long
            // agent transcript can't balloon memory without limit. The 4096
            // maxTokens above is only this class's DEFAULT: the live app caps a
            // rotating-KV tier (gemma/big) at HistoryBudgetPolicy.
            // rotatingGenerationTokenCap (2048) so prefill + decode fit 8192
            // together — an uncapped 4096 decode can cross the window mid-answer
            // and silently rotate the persona/grounding head out.
            //
            // ALLOW-LISTED families only (today: llama alone). Most
            // architectures own their cache geometry and ignore a requested
            // capacity — see supportsCallerKVCapacity for the list and why the
            // default is "no capacity".
            params.maxKVSize = 8192
        }
        // PREFILL CHUNKING — its own decision, OUTSIDE the cache-geometry branches
        // above. Until 2026-09-26 this block sat inside the llama-only
        // caller-capacity branch, so the gemma-4 step it was measured for never
        // reached gemma-4 (Big) and the override reached no shipping tier.
        // See prefillStepSize(for:override:).
        params.prefill.stepSize = Self.prefillStepSize(
            for: configuration,
            override: UserDefaults.standard.integer(forKey: "prefillStepSize")
        )
        baseGenerateParameters = params
        // Budget forcing (2026-10-18; Lil's by default since 2026-10-19): argv overrides for any brain whose
        // template pre-opens `<think>` (the notice below says which).
        thinkBudgetRequest = ThinkBudget.request(from: defaults, modelID: configuration.name)
        thinkWaitPenaltyRequest = ThinkBudget.NoWait.penalty(from: defaults)
        thinkWaitWords = ThinkBudget.NoWait.words(from: defaults)
        if let penalty = thinkWaitPenaltyRequest {
            mlxLoadLog.notice("nowait \(configuration.name, privacy: .public): penalty \(penalty)")
        }
        self.name = name

        // Resolve the model's native tool-call dialect and bake it into the
        // configuration. `ToolCallFormat.infer` matches model_type == "gemma"
        // EXACTLY, so Gemma-3/3n (and Qwen) would silently fall back to .json
        // and never parse — we set the format explicitly per model family.
        let localDirectory = Self.localDirectory(of: configuration)
        configDirectory = localDirectory
        let modelType = localDirectory.map(LocalModelConfig.modelType(inDirectory:))
            ?? LocalModelConfig.modelType(forRepoID: configuration.name)
        let resolved = Self.resolveToolCallFormat(for: configuration, modelType: modelType)
        initialToolCallFormat = resolved
        initialLiquidFamily = MLXToolMapping.liquidFamily(modelType: modelType, name: configuration.name)
        let source = Self.dialectSource(
            explicit: configuration.toolCallFormat,
            byType: modelType.flatMap(Self.toolCallFormat(forModelType:)),
            resolved: resolved
        )
        mlxLoadLog.notice(
            "tool dialect for \(configuration.name, privacy: .public): \(String(describing: resolved), privacy: .public) (source: \(source, privacy: .public))"
        )
        self.thinkingEnabled = thinkingEnabled
        modelIdentifier = configuration.name
        // Toggle support is the WHOLE Qwen3 family — NOT tied to the 3.5-only
        // pre-open check (the conflation that disabled fast mode after #94).
        // Both by NAME for a known family; an unknown family (no family word,
        // e.g. "Ornith") reads its template after the load (#264).
        initialThinkTraits = Self.thinkTraitsByName(for: configuration)
        if let request = thinkBudgetRequest {
            let applies = initialThinkTraits.map { $0.preOpensThink ? "forces" : "inert: no pre-opened <think>" }
                ?? "decided after the load"
            let budget = "\(request.tokens) tokens, transition \(request.transition.rawValue) (\(applies))"
            mlxLoadLog.notice("thinking budget \(configuration.name, privacy: .public): \(budget, privacy: .public)")
        }
        let loadConfiguration: ModelConfiguration = {
            var config = configuration
            if let resolved { config.toolCallFormat = resolved }
            return config
        }()

        // Single-flight the container load so a Settings preload racing the first
        // generate share ONE ~1GB download instead of each kicking off their own.
        // Retry on transient network failures: a HuggingFace CDN timeout would
        // otherwise kill the turn, but the download is resumable so each retry
        // continues the cached partial rather than restarting.
        let tokenizerSlot = OSAllocatedUnfairLock<(any Tokenizer)?>(initialState: nil)
        self.tokenizerSlot = tokenizerSlot
        loader = SingleFlightLoader { progress in
            let container = try await withRetry(
                onRetry: { attempt, error in
                    let reason = error.localizedDescription
                    mlxLoadLog.notice(
                        "model load attempt \(attempt) failed (\(reason, privacy: .public)); retrying"
                    )
                },
                operation: {
                    // Pre-load tripwire (2026-07-16): a torn cache dir (index
                    // promising shards the disk doesn't back) reaches mlx-swift's
                    // quantize pass and dies as swift_unexpectedError — a process
                    // death, not a thrown load failure. Heal (delete → HubApi
                    // re-downloads) BEFORE the loader can read it; inside the
                    // retry so a failed attempt re-checks. Directory via HubApi's
                    // OWN path resolution (the LocalModelInventory rule: detection
                    // and download must never drift).
                    // Never on a directory load: the heal deletes a torn folder for
                    // HubApi to re-fetch, and an audition has no download to fall back on.
                    if localDirectory == nil {
                        ModelCacheIntegrity.healBeforeLoad(
                            directory: HubApiDownloader.llmDefault.hub
                                .localRepoLocation(Hub.Repo(id: loadConfiguration.name))
                        )
                    }
                    // Route to the factory this checkpoint is proven on. Both
                    // produce the SAME ModelContainer type, so everything
                    // downstream (persona prefix, tool sessions, generate) is
                    // factory-agnostic; the VLM path additionally keeps the
                    // vision tower resident (image input + future MTP drafter).
                    // The weights' first evaluation can land after a background exit (the load itself
                    // is never cancelled): a refused GPU submit throws here, it does not trap (#858).
                    if Self.usesVLMLoadPath(for: loadConfiguration) {
                        return try await MLXGuardedEvaluation.run {
                            try await VLMModelFactory.shared.loadContainer(
                                from: HubApiDownloader.llmDefault,
                                using: TransformersTokenizerLoader(),
                                configuration: loadConfiguration,
                                progress: .download { prog in progress(prog.fractionCompleted) }
                            )
                        }
                    }
                    return try await MLXGuardedEvaluation.run {
                        try await LLMModelFactory.shared.loadContainer(
                            from: HubApiDownloader.llmDefault,
                            using: TransformersTokenizerLoader(),
                            configuration: loadConfiguration,
                            progress: .download { prog in progress(prog.fractionCompleted) }
                        )
                    }
                }
            )
            // mlx-swift-lm 3.33 would route thinking onto `.reasoning`, which every loop here drops:
            // keep 3.32's raw stream (RawGenerationStream.swift) before anyone generates.
            await container.update { $0.configuration = RawGenerationStream.configuration($0.configuration) }
            // Read while nothing else can hold the lock: the container was built a moment ago and nobody has it yet.
            let tokenizer = await container.tokenizer
            tokenizerSlot.withLock { $0 = tokenizer }
            return container
        }
    }

    /// Convenience: point at any HuggingFace model id (e.g. a locally-cached
    /// model) without the caller importing MLXLLM's ModelConfiguration.
    /// Uses the upstream registry entry when one exists — that carries model
    /// metadata a bare id misses (Gemma 4 needs extraEOSTokens ["<turn|>"]);
    /// unknown ids fall back to a plain configuration.
    public convenience init(
        modelID: String,
        maxTokens: Int = MLXBrainProvider.defaultMaxTokens,
        name: String = "mlx-brain",
        thinkingEnabled: Bool = true,
        defaults: UserDefaults = .standard
    ) {
        self.init(
            configuration: LLMRegistry.shared.configuration(id: modelID),
            maxTokens: maxTokens,
            name: name,
            thinkingEnabled: thinkingEnabled,
            defaults: defaults
        )
    }

    /// Load a model from a folder (an audition): the downloader is never consulted.
    /// mlx-swift-lm names a directory model by its last two path components, so an
    /// `<org>/<repo>` folder keeps every name-keyed decision; the upstream registry's
    /// extras for that name (gemma-4's `<turn|>` end token) are carried over.
    public convenience init(
        modelDirectory: URL,
        maxTokens: Int = MLXBrainProvider.defaultMaxTokens,
        name: String = "mlx-brain",
        thinkingEnabled: Bool = true
    ) {
        var configuration = ModelConfiguration(directory: modelDirectory)
        let registered = LLMRegistry.shared.configuration(id: configuration.name)
        configuration.extraEOSTokens = registered.extraEOSTokens
        if let format = registered.toolCallFormat { configuration.toolCallFormat = format }
        self.init(configuration: configuration, maxTokens: maxTokens, name: name, thinkingEnabled: thinkingEnabled)
    }

    /// The folder a directory configuration loads from; nil for a hub id.
    static func localDirectory(of configuration: ModelConfiguration) -> URL? {
        if case let .directory(url) = configuration.id { return url }
        return nil
    }

    /// True on this target by construction: macOS 26 / Apple Silicon always has
    /// the Metal GPU MLX needs. The model itself downloads lazily on first use,
    /// so availability here means "this backend can serve", not "weights present".
    public var isAvailable: Bool {
        true
    }

    /// Warm the model ahead of the first turn, reporting download progress, so
    /// the runtime picker can show a real bar instead of a silent ~1GB stall.
    /// No-ops fast once the container is cached.
    public func prepare(progress: @escaping @Sendable (Double) -> Void) async throws {
        _ = try await ensureLoaded(progress: progress)
    }

    /// Fully unload this provider: everything `releaseMemory()` frees PLUS the
    /// model container itself (weights). `releaseMemory()` alone cannot shrink
    /// a parked provider below its weight footprint — the SingleFlightLoader
    /// caches the container for the object's lifetime — which is exactly wrong
    /// for the escalated deep dive, where the parked front brain must not sit
    /// beside Big against the process-global back-pressure ceiling (#130
    /// review catch). The provider stays fully usable: the next generate's
    /// `ensureLoaded` re-runs the loader and reloads from disk.
    ///
    /// Only for a provider that is IDLE — evicting under an in-flight
    /// generation would not crash (ARC keeps the container alive through the
    /// generation) but the memory would not actually return until it finishes.
    public func releaseModel() async {
        // Slot first: a reload landing in the reset's actor hop refills it, and must not be wiped after.
        tokenizerSlot.withLock { $0 = nil }
        await loader.reset()
        personaPrefix.invalidate()
        conversationTail.invalidate()
        sharedRead.invalidate()
        linePrefix.invalidate()
        MLXMemoryBudget.reclaim(label: "releaseModel")
    }

    /// Drop this provider for good — a brain swapped out. Unlike `releaseModel()` nothing ever loads again: the
    /// loader refuses a cold load (`SingleFlightLoaderRetired`) and cancels one still running, so a straggling warm
    /// on the outgoing brain can't pull its weights back beside the new brain. A turn still running on it keeps the
    /// loaded container and finishes; the weights go when the provider does. The caller cancels the provider's
    /// persona warm first. Never for a deep dive's parked brain — that one comes back, and parks with `releaseModel()`.
    public func retire() async {
        await loader.retire()
        personaPrefix.invalidate()
        conversationTail.invalidate()
        sharedRead.invalidate()
        linePrefix.invalidate()
        MLXMemoryBudget.reclaim(label: "retire \(modelIdentifier)")
    }

    /// Eagerly release cached Metal state (persona KV prefix) and return
    /// freed buffers to the OS. Call before dropping a provider (brain swap)
    /// so its Metal allocations don't linger in the freed-buffer pool.
    /// Safe to call while a generation is in flight — `PersonaPrefixCache`
    /// holds a lock during snapshot copy, and ARC keeps the copied KV arrays
    /// alive through the generation independent of this invalidation.
    public func releaseMemory() {
        personaPrefix.invalidate()
        conversationTail.invalidate()
        sharedRead.invalidate()
        linePrefix.invalidate()
        MLXMemoryBudget.reclaim(label: "releaseMemory")
    }

    public func generate(prompt: String) async throws -> String {
        // Held so macOS doesn't throttle the turn when the display sleeps (GenerationActivity).
        try await MLXGuardedEvaluation.during("M1K3 generate") {
            try await generateHeld(prompt: prompt)
        }
    }

    private func generateHeld(prompt: String) async throws -> String {
        let container = try await ensureLoaded()
        // Return cached Metal buffers after every generation — without this the
        // process-global MLX cache holds each generation's peak forever.
        defer { MLXMemoryBudget.reclaim(label: "generate") }
        let key = toolTurnCacheKey(toolNames: [])
        // An instructions override never rides the persona seed: the seed IS the persona.
        if InferenceIntent.instructions == nil,
           let seed = await personaPrefixSnapshot(container: container, specs: nil, toolNames: [], key: key)
        {
            // Seeded: ONE [system, user] render, prefill past the seed — never a
            // lone user render on the cache (the double-BOS bug, see the extension).
            let collected = OSAllocatedUnfairLock(initialState: "")
            try await runSeededPlainTurn(
                container: container, seed: seed, persona: key.personaText, prompt: prompt, label: "generate"
            ) { piece in
                collected.withLock { $0 += piece }
            }
            return Self.normaliseThinkPrefix(collected.withLock { $0 }, preOpened: thinkPrefixNeeded)
        }
        let session = await makeUpstreamSession(container, label: "generate")
        var raw = ""
        for try await event in session.streamDetails(to: prompt, images: [], videos: []) {
            if let piece = event.chunk { raw += piece }
            if let info = event.info {
                logGenerationInfo(info, label: "generate", model: modelIdentifier)
            }
        }
        return Self.normaliseThinkPrefix(raw, preOpened: thinkPrefixNeeded)
    }

    public func generateStreaming(prompt: String) -> AsyncStream<String> {
        AsyncStream { continuation in
            let task = Task {
                await GenerationActivity.shared.during("M1K3 stream") {
                    // Runs on every exit — completion, error, and cancellation via
                    // onTermination (cancel makes the stream loop throw into catch).
                    defer { MLXMemoryBudget.reclaim(label: "generateStreaming") }
                    do { try await MLXGuardedEvaluation.run {
                        let container = try await ensureLoaded()
                        // Qwen3.5's template pre-opens <think>, so the stream's
                        // first real token is already chain-of-thought — surface
                        // the opener so live reasoning splitting engages from
                        // token one instead of after the closing tag.
                        if thinkPrefixNeeded { continuation.yield("<think>") }
                        let key = toolTurnCacheKey(toolNames: [])
                        if InferenceIntent.instructions == nil,
                           let seed = await personaPrefixSnapshot(
                               container: container, specs: nil, toolNames: [], key: key
                           )
                        {
                            try await runSeededPlainTurn(
                                container: container, seed: seed, persona: key.personaText, prompt: prompt, label: "stream"
                            ) { piece in
                                continuation.yield(piece)
                            }
                        } else {
                            let session = await makeUpstreamSession(container, label: "stream")
                            for try await event in session.streamDetails(to: prompt, images: [], videos: []) {
                                if let chunk = event.chunk { continuation.yield(chunk) }
                                if let info = event.info {
                                    logGenerationInfo(info, label: "stream", model: modelIdentifier)
                                }
                            }
                        }
                        continuation.finish()
                    } } catch {
                        // Per the InferenceProvider contract, errors terminate the
                        // stream rather than throwing. A user "stop" cancels the task
                        // (see onTermination) and lands here as CancellationError —
                        // that's normal, so only a genuine failure is worth an error
                        // line (else every stop emits a false error).
                        if !(error is CancellationError) {
                            // ttft, not mlx-load: this is a RUNTIME generation
                            // failure — filtering the load/swap category shouldn't
                            // surface it, and generation telemetry should.
                            mlxTTFTLog.error("""
                            generateStreaming failed [\(self.modelIdentifier, privacy: .public)]: \
                            \(error.localizedDescription, privacy: .public)
                            """)
                        }
                        continuation.finish()
                    }
                }
            }
            continuation.onTermination = { _ in task.cancel() }
        }
    }

    func ensureLoaded(
        progress: @escaping @Sendable (Double) -> Void = { _ in }
    ) async throws -> ModelContainer {
        // Bound the process-global Metal cache BEFORE any MLX work can run.
        MLXMemoryBudget.applyOnce()
        let container = try await loader.value(progress: progress)
        MLXMemoryBudget.settle(label: "loaded \(modelIdentifier)") // per-tier: the limit follows the resident brain
        resolveDialectAfterLoad()
        resolveThinkTraitsAfterLoad()
        return container
    }

    /// #264, second half: for a family the name heuristic does not know, the
    /// think traits come from the downloaded template — read once after the
    /// first successful load, fill-only (a known family keeps its pinned answer;
    /// gemma-4's template mentions enable_thinking and must stay as measured).
    private func resolveThinkTraitsAfterLoad() {
        guard initialThinkTraits == nil else { return }
        lateDialectLock.lock()
        defer { lateDialectLock.unlock() }
        guard !lateThinkTraitsChecked else { return }
        lateThinkTraitsChecked = true
        let id = modelIdentifier
        let template = configDirectory.map(LocalModelConfig.chatTemplate(inDirectory:))
            ?? LocalModelConfig.chatTemplate(forRepoID: id)
        guard let traits = Self.lateThinkTraits(initial: nil, templateOnDisk: template) else {
            mlxLoadLog.notice("think traits for \(id, privacy: .public): no readable template after load → no opener, no toggle")
            return
        }
        lateThinkTraits = traits
        mlxLoadLog.notice(
            "think traits for \(id, privacy: .public) read from template: preOpens=\(traits.preOpensThink) toggle=\(traits.supportsThinkingToggle)"
        )
    }

    /// #264: a repo with no family word in its name and no config.json on disk
    /// at construction resolved to nil and ran every turn on the ReAct floor —
    /// even after the loader had fetched the config that names the dialect.
    /// Now the config is read once more after the first successful load; it
    /// can only fill a nil (see `lateToolCallFormat`). Logged either way.
    private func resolveDialectAfterLoad() {
        guard initialToolCallFormat == nil else { return }
        lateDialectLock.lock()
        defer { lateDialectLock.unlock() }
        guard !lateDialectChecked else { return }
        lateDialectChecked = true
        let id = modelIdentifier
        let modelType = configDirectory.map(LocalModelConfig.modelType(inDirectory:))
            ?? LocalModelConfig.modelType(forRepoID: id)
        guard let late = Self.lateToolCallFormat(initial: nil, modelTypeOnDisk: modelType) else {
            mlxLoadLog.notice(
                "tool dialect for \(id, privacy: .public) still unresolved after load (model_type: \(modelType ?? "none", privacy: .public)) → ReAct floor"
            )
            return
        }
        lateToolCallFormat = late
        lateLiquidFamily = Self.lateLiquidFamily(initial: initialLiquidFamily, modelTypeOnDisk: modelType, name: id)
        mlxLoadLog.notice(
            "tool dialect for \(id, privacy: .public) resolved after load: \(String(describing: late), privacy: .public) (source: config)"
        )
    }

    /// One-shot upstream session for the UNSEEDED plain-chat paths: the persona
    /// rides inline as instructions, so upstream renders [system, user] as one
    /// template pass. The seeded case no longer goes through ChatSession at
    /// all — `ChatSession(cache:)` renders each new turn alone, which on a
    /// BOS-opening template (LFM2) planted a second start-of-text after the
    /// cached persona and erased it (see MLXBrainProvider+SeededPlainTurn).
    /// The system turn a plain generation carries: the override when the task set
    /// one (`InferenceIntent.withInstructions` — summaries), else the persona.
    static func plainTurnInstructions(override: String?, variant: PersonaVariant) -> String {
        override ?? M1K3Persona.compactPrompt(for: variant)
    }

    private func makeUpstreamSession(_ container: ModelContainer, label: String) async -> ChatSession {
        let parameters = generateParameters
        // The thinking arms ride this path too, so an unseeded turn isn't the one that runs long.
        var components = GenerationComponents()
        let budget = thinkBudgetTokens(parameters: parameters)
        let waitPenalty = thinkWaitPenalty()
        if budget != nil || waitPenalty != nil {
            components = await thinkingComponents(
                budget: budget, waitPenalty: waitPenalty, tokenizer: container.tokenizer, label: label
            )
        }
        let session = ChatSession(
            container,
            instructions: Self.plainTurnInstructions(override: InferenceIntent.instructions, variant: personaVariant),
            generateParameters: parameters,
            components: components
        )
        if let context = thinkingAdditionalContext {
            session.additionalContext = context
        }
        return session
    }

    /// Get-or-build the persona prefix for this model + tool set. Best-effort:
    /// any failure (no template tokenizer, render error) returns nil and the
    /// caller falls back to sending the system turn as a normal message.
    func personaPrefixSnapshot(
        container: ModelContainer,
        specs: [ToolSpec]?,
        toolNames: [String],
        key: PersonaCacheKey? = nil
    ) async -> PersonaPrefixSnapshot? {
        do {
            return try await buildPersonaPrefixSnapshot(
                container: container, specs: specs, toolNames: toolNames, key: key
            )
        } catch {
            let reason = String(describing: error)
            mlxLoadLog.notice("persona prefix unavailable — sending system turn inline (\(reason, privacy: .public))")
            return nil
        }
    }

    /// THE key for this provider's cached prefixes — persona AND conversation
    /// tail share it (one derivation, so the tail can never seed a turn whose
    /// persona/tools render differs from what its arrays hold).
    func toolTurnCacheKey(toolNames: [String]) -> PersonaCacheKey {
        PersonaCacheKey(
            modelID: modelIdentifier,
            toolNames: toolNames,
            // Exemplars ride the CACHED render — they cost once per launch,
            // not per turn. The fallback (inline instructions) stays compact.
            personaText: M1K3Persona.systemPrompt(variant: personaVariant)
        )
    }

    /// The throwing core of the prefix build — the kv-persist probe calls this
    /// directly so failures surface with their REAL error, not the app path's
    /// swallowed best-effort nil.
    ///
    /// `key` skips a redundant re-derivation when the caller already computed
    /// it (makeToolTurnSession derives it to probe the conversation tail);
    /// nil derives it here — the two paths cannot disagree, it's one function.
    func buildPersonaPrefixSnapshot(
        container: ModelContainer,
        specs: [ToolSpec]?,
        toolNames: [String],
        key precomputed: PersonaCacheKey? = nil
    ) async throws -> PersonaPrefixSnapshot? {
        let key = precomputed ?? toolTurnCacheKey(toolNames: toolNames)
        if let hit = personaPrefix.snapshot(for: key) { return hit }
        // Background housekeeping (titles, follow-ups, distillation) may USE a
        // cached prefix but must never BUILD one: on 2026-08-09 a 64-token
        // title rendered its own prefix, took the only slot, and cost the next
        // interactive turn 16-19s of re-prefill. The cache is two slots now, so
        // this is the belt to that pair of braces — capacity holds only while
        // prefixes outnumber slots, and the key includes the TOOL SET, so that
        // count is not fixed at two. Sending the persona inline costs this one
        // small call a little; taking the slot cost the next real turn a lot.
        if InferenceIntent.isBackgroundUtility { return nil }
        // Single-flight the BUILD, then let every caller take its OWN snapshot.
        //
        // Coalescing the RESULT would be a correctness bug, not just a shortcut:
        // a snapshot hands over live KVCache arrays that the caller's decode
        // mutates, so concurrent turns sharing one snapshot would corrupt each
        // other. `snapshot(for:)` deep-copies per caller — that has to stay
        // per caller. What is wasteful to repeat is the 13-second PREFILL, and
        // that is what this deduplicates.
        _ = try await prefixBuilds.run(key) { [self] in
            // A build that finished while we queued makes this free. `contains`,
            // not `snapshot`: this only needs to know whether one landed, and a
            // snapshot here would deep-copy a ~2k-token prefix to discard it.
            if personaPrefix.contains(key) { return true }
            try await renderPersonaPrefix(container: container, specs: specs, key: key)
            return true
        }
        return personaPrefix.snapshot(for: key)
    }

    /// The actual prefill: renders the system block, prefills it, and STORES it.
    /// Only ever entered once per key at a time (see the coalescer above).
    func renderPersonaPrefix(
        container: ModelContainer,
        specs: [ToolSpec]?,
        key: PersonaCacheKey,
        into store: PersonaPrefixCache? = nil
    ) async throws {
        let persona = key.personaText

        let parameters = generateParameters
        // `@unchecked Sendable` box: the cache arrays are evaluated by the
        // prefill generation before crossing isolation (the same contract
        // MLXToolTurnSession relies on for its per-turn cache).
        struct PrefixBox: @unchecked Sendable {
            let cache: [KVCache]
            let tokenIDs: [Int]
            var exact = false
            var state: LMOutput.State?
        }
        // Resolved OUTSIDE the closure: touching `self.configuration` inside it
        // makes the closure async and `perform`'s overload no longer matches.
        let reusableWindow = Self.slidingWindow(forModelID: modelIdentifier, configDirectory: configDirectory)
        let wrappedSeeds = Self.wrappedPersonaSeedsEnabled()
        let built: PrefixBox = try await MLXGuardedEvaluation.run { try await container.perform { context in
            // System-block token ids, no assistant opener. Lenient templates
            // render a system-only array; strict ones (Qwen3.5) reject it and
            // need the two-probe boundary slice — see systemBlockIDs.
            let ids = try self.systemBlockIDs(context: context, persona: persona, specs: specs)
            // Tokenising is cheap; the prefill is not. If the prefix cannot
            // survive this model's sliding window, stop HERE — building it
            // burns seconds of GPU for a cache the cross-turn gate will veto
            // on every single turn.
            // An EMPTY box is the "declined" signal — keeping the closure's
            // return type unchanged keeps `perform`'s overload resolution happy.
            guard Self.prefixWorthBuilding(
                tokens: ids.count, window: reusableWindow, wrappedSeeds: wrappedSeeds
            ) else {
                return PrefixBox(cache: [], tokenIDs: [])
            }
            let cache = try context.model.newCache(parameters: parameters)
            let build = SeededPlainTurn.seedBuild(
                freshLayersTrimmable: cache.map(\.isTrimmable), slidingWindow: reusableWindow,
                wrappedSeeds: wrappedSeeds
            )
            if build == .exactPrefill {
                // A recurrent layer (LFM2's, Qwen3.5's MambaCache) can never be
                // trimmed, so the sampled position of the generate-and-trim build
                // below would stay in the seed for good and no turn could append
                // to it (pocket re-prefilled every plain turn, #240). Prefill
                // forward only: the cache ends holding exactly `ids`, and the
                // state it hands back (Qwen3.5-VL's rope delta) rides with it.
                let state = try Self.prefillExactly(
                    ids, into: cache, state: nil, parameters: parameters, model: context.model
                )
                return PrefixBox(cache: cache, tokenIDs: ids, exact: true, state: state)
            }
            // Prefill: run a 1-token generation over the prefix, then trim
            // the cache back to exactly the prompt (the sampled token must
            // not pollute the reusable prefix).
            var prefill = parameters
            prefill.maxTokens = 1
            let stream = try MLXLMCommon.generate(
                input: LMInput(tokens: MLXArray(ids)),
                cache: cache,
                parameters: prefill,
                context: context
            )
            for await _ in stream {}
            // Trim the sampled token back off — but only on a linear cache. If a
            // long persona overran a sliding window the cache wrapped, and
            // trimming a wrapped RotatingKVCache underflows its rotation pointer
            // (the temporalOrder crash). A wrapped prefix can't be linearly
            // reused anyway; leave it untrimmed — the cross-turn gate rejects a
            // non-trimmable seed downstream, so it just re-prefills, never reuses.
            // Since 2026-10-16 a windowed model only lands here with the kill switch
            // on (`-wrappedPersonaSeed NO`); otherwise it takes the exact build above.
            let trimmed = CrossTurnCacheReuse.cacheReusable(layersTrimmable: cache.map(\.isTrimmable))
            if trimmed {
                for layer in cache {
                    let extra = layer.offset - ids.count
                    if extra > 0 { _ = layer.trim(extra) }
                }
            }
            return PrefixBox(cache: cache, tokenIDs: ids, exact: trimmed)
        } }
        guard !built.tokenIDs.isEmpty else {
            mlxTTFTLog.notice(
                "persona prefix SKIPPED — longer than the sliding window, so no turn could reuse it"
            )
            return
        }
        (store ?? personaPrefix).store(built.cache, tokenIDs: built.tokenIDs, exact: built.exact, state: built.state, for: key)
        let tokens = built.tokenIDs.count
        // Key fingerprint stays in the line: this log is the ONLY way to tell a
        // legitimate second prefix (a different tool palette) from the same one
        // being rebuilt — the distinction that separated a cache-capacity bug
        // from a cache STAMPEDE on 2026-08-09, and they want opposite fixes.
        mlxTTFTLog.notice(
            "persona prefix built: \(tokens)tok key=\(key.hashValue, privacy: .public) tools=[\(key.toolsFingerprint, privacy: .public)]"
        )
    }

    /// Prefill `ids` into `cache` without sampling — the cache ends holding
    /// exactly `ids.count` positions. The model's own chunked `prepare` does
    /// all but the remainder it hands back; one forward over that remainder
    /// finishes the prompt, and its logits are discarded instead of sampled.
    /// Mirrors TokenIterator's prepare + first step, minus the token — and minus
    /// its KVCachePlan: nothing is quantized here, so a kvBits family's seed is
    /// stored full-precision and the turn's iterator quantizes it after its own
    /// prepare. The processed-token timeline is not lost: the turn's `generate`
    /// rebuilds its KVCacheStorage and infers the count from the attention
    /// leaves' offsets.
    ///
    /// `state`: the state that belongs with `cache` as handed in — nil on a fresh
    /// cache, the checkpoint's own when extending one (MLXVLM's Qwen3.5 throws
    /// `missingState` on a warm cache without it, and its forward PRECONDITIONS
    /// on it, so both calls below must carry it). Returns the state that belongs
    /// with the cache now.
    @discardableResult
    static func prefillExactly(
        _ ids: [Int], into cache: [KVCache], state: LMOutput.State?,
        parameters: GenerateParameters, model: any LanguageModel
    ) throws -> LMOutput.State? {
        try prefillOutput(ids, into: cache, state: state, parameters: parameters, model: model).state
    }

    /// `prefillExactly`, with what the model said after the last token: the odds a yes-or-no question reads
    /// (`MLXBrainProvider+SharedRead`).
    static func prefillOutput(
        _ ids: [Int], into cache: [KVCache], state: LMOutput.State?,
        parameters: GenerateParameters, model: any LanguageModel
    ) throws -> LMOutput {
        let input = LMInput(tokens: MLXArray(ids))
        let output: LMOutput
        switch try model.prepare(input, cache: cache, state: state, prefill: parameters.prefill) {
        case let .tokens(remaining):
            output = withPreparedCache(cache, lengths: remaining.sequenceLengths) {
                model(remaining[text: .newAxis], cache: cache.isEmpty ? nil : cache, state: state)
            }
        case let .logits(result):
            output = result
        }
        eval(output.logits)
        eval(cache.flatMap { $0.innerState() })
        return output
    }

    /// System-block token ids for the persona prefill (no assistant opener).
    ///
    /// Lenient templates (gemma) render a system-only message array directly.
    /// Strict ones (Qwen3.5) raise "No user query found in messages" on a
    /// system-only array — so on that throw we bracket the system block behind
    /// two throwaway user turns whose first content token differs, and slice at
    /// the boundary the subtraction locates (SystemBlockBoundary). The shared
    /// user header cancels in the subtraction, so even a leading-space
    /// tokenisation artifact is harmless. An unresolvable boundary re-throws the
    /// original error → the caller sends the system turn inline (correct, just
    /// unoptimised). A wrong boundary is never returned.
    func systemBlockIDs(
        context: ModelContext,
        persona: String,
        specs: [ToolSpec]?
    ) throws -> [Int] {
        guard let upstream = (context.tokenizer as? TransformersTokenizerAdapter)?.upstream else {
            throw InferenceError.generationFailed("no template tokenizer for persona prefix")
        }
        func render(_ messages: [[String: String]], tools: [ToolSpec]?) throws -> [Int] {
            try upstream.applyChatTemplate(
                messages: messages,
                chatTemplate: nil,
                addGenerationPrompt: false,
                truncation: false,
                maxLength: nil,
                tools: tools
            )
        }
        // Same seam as the live turn (lfm2 carries its tools in the system text).
        let seed = MLXToolMapping.seedInputs(
            persona: persona, specs: specs, format: resolvedToolCallFormat ?? .json, liquid: liquidFamily
        )
        let renderSpecs = seed.specs
        let system: [String: String] = ["role": "system", "content": seed.system]
        do {
            return try render([system], tools: renderSpecs)
        } catch {
            let userA: [String: String] = ["role": "user", "content": "x"]
            let userB: [String: String] = ["role": "user", "content": "7"]
            // Probes carry the SAME tools (R) / none (U) as the persona render,
            // so the user-header length the subtraction removes is exact.
            let renderA = try render([system, userA], tools: renderSpecs)
            let renderB = try render([system, userB], tools: renderSpecs)
            let userOnlyA = try render([userA], tools: nil)
            let userOnlyB = try render([userB], tools: nil)
            guard let length = SystemBlockBoundary.systemBlockLength(
                renderA: renderA,
                renderB: renderB,
                userOnlyA: userOnlyA,
                userOnlyB: userOnlyB
            ) else {
                mlxLoadLog.notice("persona prefix: system-block boundary unresolved — inline system turn")
                throw error
            }
            return Array(renderA.prefix(length))
        }
    }

    /// Template context for the `enable_thinking` switch. nil when thinking is
    /// on (the template's default) or the family has no such switch.
    var thinkingAdditionalContext: [String: any Sendable]? {
        guard supportsThinkingToggle, !effectiveThinking else { return nil }
        return ["enable_thinking": false]
    }

    /// Self-test diagnostics: how the chat template renders for `prompt` on
    /// this model — token count, the rendered text, and EOS metadata. Used by
    /// the headless self-test to debug template/tokenizer regressions; not a
    /// production code path.
    public func templateDebugDescription(prompt: String) async -> String {
        do {
            let container = try await ensureLoaded()
            return try await container.perform { context in
                let noTools: [[String: any Sendable]]? = nil
                let noContext: [String: any Sendable]? = nil
                let ids = try context.tokenizer.applyChatTemplate(
                    messages: [["role": "user", "content": prompt]],
                    tools: noTools,
                    additionalContext: noContext
                )
                let rendered = context.tokenizer.decode(tokenIds: ids, skipSpecialTokens: false)
                let eos = context.tokenizer.eosToken ?? "nil"
                return "ids=\(ids.count) eos=\(eos) rendered=[\(rendered.suffix(160))]"
            }
        } catch {
            return "template debug failed: \(error)"
        }
    }

    /// REAL token count for `text` through this model's own tokenizer — the
    /// ground truth the prompt-size instrument exists to produce, replacing the
    /// char≈token estimates that every context guarantee currently rests on
    /// (HistoryBudgetPolicy assumes 3.5 chars/token and names real counting as
    /// a deferred [SPIKE]; DocumentChunker implies 4).
    ///
    /// Deliberately RAW `encode` — no chat template. Two reasons: the caller
    /// measures prompt SECTIONS, and per-section template overhead would be
    /// counted once per section, inflating the total and breaking the
    /// "components re-sum to the whole" invariant; and the wrapper's cost is
    /// itself measurable as (templated whole − sum of raw sections).
    ///
    /// nil (never 0) when the model can't be loaded — a confident zero would
    /// read as "measured, and free".
    public func tokenCount(_ text: String) async -> Int? {
        guard let tokenizer = await loadedTokenizer() else { return nil }
        return tokenizer.encode(text: text).count
    }

    /// The tokenizer without the container lock: loads the model if needed (the slot fills at load), then reads
    /// the slot — or, if a release emptied it under a cached container, the container's own (one locked read).
    /// nil when the model can't be loaded.
    private func loadedTokenizer() async -> (any Tokenizer)? {
        let container: ModelContainer
        do {
            container = try await ensureLoaded()
        } catch {
            return nil
        }
        if let tokenizer = tokenizerSlot.withLock({ $0 }) { return tokenizer }
        return await container.tokenizer
    }

    /// Token count for `text` WITH the chat template applied — the true cost of
    /// a fully-assembled prompt, wrapper included. Pair with `tokenCount` to
    /// attribute the difference to template overhead.
    public func templatedTokenCount(_ text: String) async -> Int? {
        guard let tokenizer = await loadedTokenizer() else { return nil }
        let noTools: [[String: any Sendable]]? = nil
        let noContext: [String: any Sendable]? = nil
        return try? tokenizer.applyChatTemplate(
            messages: [["role": "user", "content": text]],
            tools: noTools,
            additionalContext: noContext
        ).count
    }
}

// MARK: - Reasoning-template normalisation

extension MLXBrainProvider {
    /// Whether the model family's chat template pre-opens `<think>` in the
    /// generation prompt, so the model emits only the CLOSING tag. Verified in
    /// Qwen3.5's chat_template.jinja (both 2B and 9B). Qwen3 re-emits its own
    /// opening tag in the output, so it is deliberately NOT listed.
    static func templatePreOpensThink(for configuration: ModelConfiguration) -> Bool {
        let modelName = configuration.name.lowercased()
        // Bonsai-27B is qwen3_5 under a brand id with no qwen spelling — its
        // template ends the generation prompt with an opened <think> (verified
        // against the HF chat_template.jinja 2026-07-17). Exact size id, per
        // the #41 doctrine: the 8B is dense Qwen3 and must NOT match.
        // Qwen3.8 (Aug 2026) carries the same generation block — verified on
        // the on-disk chat_template.jinja 2026-09-10 (#264 review). Qwen3.6
        // (qwen3_5_moe) too: its HF template opens `<think>\n` (read 2026-10-24).
        return modelName.contains("qwen3.5") || modelName.contains("qwen3_5")
            || modelName.contains("qwen3-5") || modelName.contains("qwen3.8")
            || modelName.contains("qwen3.6") || modelName.contains("ternary-bonsai-27b")
    }

    /// Whether the family's chat template understands the `enable_thinking` switch
    /// — i.e. fast mode can suppress the think phase by rendering
    /// `enable_thinking:false`. This spans the WHOLE Qwen3 family (3 AND 3.5);
    /// keep it DISTINCT from `templatePreOpensThink` (a 3.5-only quirk about
    /// pre-opening the `<think>` tag). Conflating the two is what silently disabled
    /// fast mode after the dense-Qwen3 swap (#94): plain Qwen3 toggles thinking but
    /// does not pre-open, so tying toggle-support to the pre-open check meant
    /// `enable_thinking:false` was never sent and the model thought on every turn.
    static func templateSupportsThinkingToggle(for configuration: ModelConfiguration) -> Bool {
        // The name rule lives in M1K3Inference so Settings can ask it too.
        ThinkingToggleSupport.readsToggle(modelName: configuration.name)
    }

    /// The think traits by NAME, for exactly the families the two rules above
    /// pin: the Qwen3 line (every spelling), Bonsai, and gemma-4 (measured — its
    /// template mentions enable_thinking, the shipped tier stays as tested;
    /// scoped to the exact generation like the sibling predicates, so a gemma-3
    /// class checkpoint reads its own template). nil for anything else (llama,
    /// lfm2, mistral, an unknown brand), so the template on disk answers after
    /// the load (#264). NOT the dialect's family list: that is broader than what
    /// these rules were verified on (review).
    static func thinkTraitsByName(for configuration: ModelConfiguration) -> ChatTemplateTraits? {
        let name = configuration.name.lowercased()
        guard name.contains("qwen3") || name.contains("ternary-bonsai")
            || name.contains("gemma-4") || name.contains("gemma4") else { return nil }
        return ChatTemplateTraits(
            preOpensThink: templatePreOpensThink(for: configuration),
            supportsThinkingToggle: templateSupportsThinkingToggle(for: configuration)
        )
    }

    /// The post-load half: fills a nil from the template text, never moves a
    /// name-decided answer (the same rule as `lateToolCallFormat`).
    /// The family's post-load half, the dialect's rule: fills a nil from config.json, never moves an answer.
    static func lateLiquidFamily(
        initial: MLXToolMapping.LiquidFamily?, modelTypeOnDisk: String?, name: String
    ) -> MLXToolMapping.LiquidFamily? {
        guard initial == nil, let modelTypeOnDisk else { return nil }
        return MLXToolMapping.liquidFamily(modelType: modelTypeOnDisk, name: name)
    }

    static func lateThinkTraits(initial: ChatTemplateTraits?, templateOnDisk: String?) -> ChatTemplateTraits? {
        guard initial == nil else { return nil }
        return templateOnDisk.flatMap(ChatTemplateTraits.init(template:))
    }

    /// Whether the model this provider serves can consume attached images —
    /// true exactly when it loads through the VLM factory (vision tower
    /// resident). Read by the tool-session mapping to decide whether images
    /// ride the chat render or are dropped.
    public var supportsImageInput: Bool {
        Self.usesVLMLoadPath(for: ModelConfiguration(id: modelIdentifier))
    }

    /// Whether this checkpoint loads through VLMModelFactory (vision tower +
    /// audio embedder resident) instead of MLXLLM's text-only strip.
    ///
    /// Exact-id allow-list on purpose (the supportsQuantizedKVCache pattern):
    /// gemma-4-12B is PROVEN to load + generate under MLXVLM on-device
    /// (GemmaVisionSpike 2026-07-14, GemmaMTPSpike 2026-07-19 — RAM ≈ the
    /// text-only load's), and the VLM path is what unlocks image input and,
    /// once upstream wires Gemma4Unified's MTP entry point, the speculative
    /// drafter. e4b (uniform 4-bit, exact id) routes here too: it is model_type
    /// `gemma4` → MLXVLM.Gemma4, and upstream #384 (2026-07-15, in our pin) made
    /// its 18 KV-shared layers stop demanding v_proj — the 2026-07-14 keyNotFound
    /// predates that. e2b (exact id, 2026-10-09) is the same `gemma4`
    /// architecture with vision + audio configs, routed for the mobile audition. Other e4b conversions
    /// stay off (OptiQ has no embed_vision projector or processor config). Qwen3.5-4B (exact id) is natively
    /// multimodal: the conversion ships its vision tower and `qwen3_5` is
    /// MLXVLM.Qwen35 in our pin (2026-10-07). Unknown ids default to the LLM factory.
    static func usesVLMLoadPath(for configuration: ModelConfiguration) -> Bool {
        let name = configuration.name.lowercased()
        return name.contains("gemma-4-12b") || name == "mlx-community/gemma-4-e4b-it-4bit"
            || name == "mlx-community/gemma-4-e2b-it-4bit"
            // Lil by its lineage (WeightsRefresh): the current repo AND the predecessor it loads until the update,
            // so the fallback still sees. Exact ids, never the family.
            || BrainTier.lil.lineageContains(name)
    }

    /// Allow-list of families whose attention routes through upstream's
    /// `attentionWithCacheUpdate` dispatcher (handles `QuantizedKVCache` via
    /// `updateQuantized`). Gemma3nText and Gemma4Text call
    /// `cache.update(keys:values:)` directly — an upstream fatalError on a
    /// quantized cache — so they (and unknown families) stay unquantized.
    /// Verified against the model sources at mlx-swift-lm 3.31.3; re-audit on
    /// any version bump.
    static func supportsQuantizedKVCache(for configuration: ModelConfiguration) -> Bool {
        let modelName = configuration.name.lowercased()
        // "qwen3" covers Qwen3 and every Qwen3.5 spelling; "gemma-3-" cannot
        // match gemma-3n ids ("gemma-3n…" has no trailing dash after the 3).
        // Ternary-Bonsai-8B (prism-ml) is dense Qwen3 under a brand id —
        // model_type "qwen3" → Qwen3Model → attentionWithCacheUpdate, so
        // quantized KV routes safely (verified against the 8B config 2026-07-15).
        // The 27B is qwen3_5 (config verified 2026-07-17): Qwen35Model's
        // full-attention layers route through attentionWithCacheUpdate too
        // (Qwen35.swift:367, re-audited at 3.31.4), and quantized KV ran in
        // production on this arch when lil was Qwen3.5-4B — the old
        // unverified-default exclusion lifts. Still exact size ids on purpose.
        return modelName.contains("qwen3") || modelName.contains("gemma-3-")
            || modelName.contains("ternary-bonsai-8b")
            || modelName.contains("ternary-bonsai-27b")
    }

    /// Whether this model benefits from a window-sized prefill chunk.
    ///
    /// True for gemma-4, measured: its own default chunk is smaller than its
    /// sliding window and costs ~8.5% of every turn's prefill. Deliberately a
    /// narrow allow-list rather than a default for everything — the sibling
    /// `supportsCallerKVCapacity` has now been broken twice by unscoped family
    /// assumptions, and an unmeasured model deserves upstream's choice, not
    /// ours.
    static func prefersWindowSizedPrefill(for configuration: ModelConfiguration) -> Bool {
        configuration.name.lowercased().contains("gemma-4")
    }

    /// The prefill chunk ceiling to request, or nil for upstream's per-model
    /// default (512 on the generic and gemma-4 text paths at e3d4a20e).
    ///
    /// Measured 2026-08-09 on an M1 Max (powermode 0), gemma-4, same 2357-token
    /// prompt every run:
    ///
    ///   upstream default   14333 / 14254 ms   (two runs, <0.6% apart)
    ///   stepSize 1024      13092 ms           -8.5%
    ///   stepSize 2048      13074 ms           -8.5%  (then clamped to 1024)
    ///   unchunked          14513 ms           +1.5%  — bigger is NOT better
    ///
    /// Upstream has since stopped clamping gemma-4's step to its window, and
    /// #470 made chunking "balanced" (the fewest equal chunks under the
    /// ceiling), so the −8.5% is a 2026-08 figure that owes a re-measure here.
    ///
    /// Why it matters more than it looks: gemma-4's 1024-token sliding window
    /// wraps on every real turn, which vetoes cross-turn reuse (MLXToolCalling's
    /// `reusable` gate) — every Big turn re-prefills the whole prompt, so prefill
    /// throughput is the lever. Qwen (Lil) has no sliding window and reuse works
    /// there; it keeps upstream's default until someone measures it.
    ///
    /// `override` is the operator escape hatch for the next measurement pass —
    /// `defaults write app.m1k3 prefillStepSize -int 2048` — and wins for every
    /// family; 0 (the unset default) means no override.
    static func prefillStepSize(for configuration: ModelConfiguration, override: Int) -> Int? {
        if override > 0 { return override }
        return prefersWindowSizedPrefill(for: configuration) ? 1024 : nil
    }

    /// A model's attention window, when it is SMALLER than its context length —
    /// i.e. a sliding window that the KV cache rotates through.
    ///
    /// Name-keyed, so it is the PRE-LOAD fallback only: gemma-4 12B slides at 1024
    /// but E4B's config says 512 — `slidingWindow(forModelID:configDirectory:)`
    /// reads config.json first. Nil means "no sliding window" (dense or hybrid
    /// attention, e.g. Qwen3.5), where a cached prefix stays linearly trimmable
    /// (or, for recurrent layers, is built by exact prefill) and reuse works.
    static func slidingWindow(forModelID modelID: String) -> Int? {
        modelID.lowercased().contains("gemma-4") ? 1024 : nil
    }

    /// The window from the model's own config.json (the folder, else the LLM
    /// store's path for the hub id), falling back to the name before the first
    /// download when there is no config on disk.
    static func slidingWindow(forModelID modelID: String, configDirectory: URL?) -> Int? {
        // flatMap, not map: `map` would be `Int??`, and a folder with no readable
        // config.json must read as "no config" (fall through), not `.some(nil)`.
        let fromConfig = configDirectory.flatMap(LocalModelConfig.slidingWindow(inDirectory:))
            ?? LocalModelConfig.slidingWindow(forRepoID: modelID)
        return fromConfig ?? slidingWindow(forModelID: modelID)
    }

    /// Whether a persona prefix of `tokens` can ever be REUSED on this model.
    ///
    /// Measured 2026-08-09: a prefix longer than the sliding window wraps the
    /// rotating KV cache, `isTrimmable` goes false, and MLXToolCalling's
    /// `reusable` gate vetoes cross-turn reuse — permanently, for every turn.
    /// On gemma-4 the persona is ~1878 tokens against a 1024 window, so it is
    /// ALWAYS in that regime, and building it cost 12.5 SECONDS of prefill per
    /// launch and per brain swap to produce a cache nothing could ever use.
    ///
    /// The old code documented this ("a wrapped prefix can't be linearly reused
    /// anyway") and built it regardless. Knowing it is wasted is not the same as
    /// not doing it.
    ///
    /// `window` is the resolved sliding window (`slidingWindow(forModelID:configDirectory:)`);
    /// nil means dense attention, where any prefix stays trimmable. This is the
    /// predicate `renderPersonaPrefix` ships, so it is the one the tests pin.
    ///
    /// 2026-10-16: built EXACT (`SeededPlainTurn.seedBuild` on a windowed model), a
    /// prefix past the window IS reusable on the plain path, which only appends to a
    /// copy and never trims (proved on Big by `wrappedSeedEquivalenceProbe`). So it is
    /// built while `wrappedSeeds` is on; `-wrappedPersonaSeed NO` restores the decline.
    static func prefixWorthBuilding(tokens: Int, window: Int?, wrappedSeeds: Bool) -> Bool {
        guard let window else { return true }
        return tokens <= window || wrappedSeeds
    }

    /// The argv kill switch and A/B arm: `M1K3 -wrappedPersonaSeed NO`.
    static func wrappedPersonaSeedsEnabled(
        arguments: [String: Any] = UserDefaults.standard.volatileDomain(forName: UserDefaults.argumentDomain)
    ) -> Bool {
        guard let raw = arguments["wrappedPersonaSeed"] as? String else { return true }
        return !["no", "0", "false", "off"].contains(raw.lowercased())
    }

    /// Whether a caller-requested KV capacity (`maxKVSize`) means anything for
    /// this model — i.e. whether it rides upstream's DEFAULT `newCache`, which
    /// builds one `RotatingKVCache(.requested)` per layer.
    ///
    /// **An ALLOW-list, defaulting to false.** 27 of upstream's models override
    /// `newCache` to build their own per-layer geometry and ignore
    /// `parameters` outright — Gemma4Text (`StandardKVCache` for
    /// `full_attention` layers, modelNative `RotatingKVCache(slidingWindow)`
    /// for the rest) and LFM2Model (`KVCacheSimple` + `MambaCache`) are both in
    /// that set, as are the Mamba/Jamba/Granite/Nemotron/Qwen3Next hybrids. For
    /// every one of them our 8192 backstop was **always a silent no-op**.
    ///
    /// mlx-swift-lm's typed KV-cache validation (#453, 2026-08-05) turned that
    /// silent no-op into a hard throw —
    /// `incompatibleCapacity(expected: 8192, count: 8)`. It took gemma-4
    /// tool-use from 5/5 to **0/5**, and then took LFM2.5 from a real
    /// evaluation to **0/44** even after its weights loaded cleanly. The first
    /// cut of this predicate was a DENY-list with a permissive default, which
    /// is what let LFM2.5 through; the asymmetry says otherwise:
    ///
    /// - wrongly REQUESTING a capacity → the model fails outright, every turn;
    /// - wrongly OMITTING one → we forgo a rotation backstop that the per-turn
    ///   session lifecycle and `maxTokens` already bound in practice.
    ///
    /// So an unproven family gets no capacity — the same crash-safe-over-fast
    /// shape as `supportsQuantizedKVCache`. Add a family here only after
    /// confirming it has no `newCache` override in mlx-swift-lm.
    static func supportsCallerKVCapacity(for configuration: ModelConfiguration) -> Bool {
        let modelName = configuration.name.lowercased()
        // ⚠️ VERSION-SCOPED ON PURPOSE. Llama-3 has no newCache override
        // (verified against mlx-swift-lm at revision c97539da) — it takes
        // upstream's default, which honours a requested capacity by building
        // RotatingKVCache(.requested) per layer.
        //
        // The prefix is "llama-3", not "llama", because this function has now
        // been broken TWICE by exactly that kind of unscoped family assumption:
        // Gemma-3 honoured the capacity, Gemma-4 silently stopped, and LFM2
        // never did. A future Llama-4 (or a vision/guard/MoE variant) could
        // add a newCache override the same way and would be matched silently
        // by a bare "llama". It also avoids matching an id containing
        // "ollama". **Audit `newCache` upstream before adding a family here.**
        return modelName.contains("llama-3")
    }

    /// Prepend the synthetic `<think>` opener exactly once so downstream
    /// reasoning splitting always sees a well-formed pair. No-op when the
    /// template didn't pre-open, the text already opens one, or there is no
    /// text at all.
    static func normaliseThinkPrefix(_ text: String, preOpened: Bool) -> String {
        guard preOpened, !text.isEmpty, !text.hasPrefix("<think>") else { return text }
        return "<think>" + text
    }
}

// MARK: - Raw (persona-free) completion — Brain at Home /v1/generate

/// A completion with NOTHING in context but the caller's prompt: no persona
/// KV seed, no instructions, no tools, no conversation tail. Built for the
/// Brain at Home raw route — a network-reachable session primed with the
/// persona (About-the-user block included) is a prefix-extraction surface,
/// so raw-ness is structural, not filtered (2026-08-19 audit, finding 1).
extension MLXBrainProvider: RawCompletionProviding {
    /// The raw session's inputs, decided together so the thinking budget is planned from the cap the session
    /// runs with: mlx-swift-lm throws at generation time when the cap can't hold the budget and its answer floor,
    /// and the raw route turns a throw into an empty stream.
    struct RawSessionPlan {
        let parameters: GenerateParameters
        let thinkBudget: Int?
        let waitPenalty: Float?
        let additionalContext: [String: any Sendable]?
    }

    /// The plan for one raw generation. A remote caller may SHORTEN it, never lengthen it past this provider's cap.
    /// The forced close and NoWait are the plain turn's (#643), so the host bounds a remote thought itself: the
    /// phone's cut never sees one (this route streams no `<think>` opener). Constant transition text only; nothing
    /// from the persona or the user joins the context.
    func rawSessionPlan(maxTokens: Int?) -> RawSessionPlan {
        var parameters = generateParameters
        if let requested = maxTokens {
            let cap = parameters.maxTokens ?? Self.defaultMaxTokens
            parameters.maxTokens = min(max(1, requested), cap)
        }
        return RawSessionPlan(
            parameters: parameters,
            thinkBudget: thinkBudgetTokens(parameters: parameters),
            waitPenalty: thinkWaitPenalty(),
            additionalContext: thinkingAdditionalContext
        )
    }

    public func generateRawStreaming(prompt: String, maxTokens: Int?) -> AsyncStream<String>? {
        AsyncStream { continuation in
            let task = Task {
                await GenerationActivity.shared.during("M1K3 raw stream") {
                    defer { MLXMemoryBudget.reclaim(label: "generateRawStreaming") }
                    do { try await MLXGuardedEvaluation.run {
                        let container = try await ensureLoaded()
                        let plan = rawSessionPlan(maxTokens: maxTokens)
                        let components = plan.thinkBudget == nil && plan.waitPenalty == nil
                            ? GenerationComponents()
                            : await thinkingComponents(
                                budget: plan.thinkBudget, waitPenalty: plan.waitPenalty,
                                tokenizer: container.tokenizer, label: "raw"
                            )
                        // instructions: nil and no cache seed — the raw contract. If this route streamed a
                        // `<think>` opener AND the device ran a plain route on Home, the device's cut would race
                        // this close: the change that completes that pair carries the budget (HomeBrainProvider).
                        let session = ChatSession(container, generateParameters: plan.parameters, components: components)
                        if let context = plan.additionalContext {
                            session.additionalContext = context
                        }
                        for try await event in session.streamDetails(to: prompt, images: [], videos: []) {
                            if let chunk = event.chunk { continuation.yield(chunk) }
                            if let info = event.info {
                                logGenerationInfo(
                                    info, label: "raw", model: modelIdentifier,
                                    totalContextTokens: info.promptTokenCount
                                )
                            }
                        }
                        continuation.finish()
                    } } catch {
                        if !(error is CancellationError) {
                            mlxTTFTLog.error("""
                            generateRawStreaming failed [\(self.modelIdentifier, privacy: .public)]: \
                            \(error.localizedDescription, privacy: .public)
                            """)
                        }
                        continuation.finish()
                    }
                }
            }
            continuation.onTermination = { _ in task.cancel() }
        }
    }
}
