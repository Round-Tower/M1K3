//
//  MLXBrainProviderTests.swift
//  M1K3MLXTests
//
//  Fast tier: protocol conformance + availability, no model load. Integration
//  tier (M1K3_MLX_INTEGRATION=1): actually downloads a model and generates — the
//  first real proof the MLXLLM path works end-to-end. Network + minutes.
//
//  Signed: Kev + claude-opus-4-8, 2026-06-06, Confidence 0.75, Prior: Unknown
//  Review: Kev + claude-fable-5.1, 2026-09-18, Confidence 0.9 — renamed with the class
//  (MLXGemmaProvider → MLXBrainProvider; it runs Qwen3, LFM2.5 and Gemma alike). The
//  default diagnostics label pinned below moved "mlx-gemma" → "mlx-brain"; nothing
//  persists or routes on it. No test logic changed.
//  Review: Kev + claude-opus-5-5, 2026-09-26, Confidence 0.9 — prefill step pins: gemma-4 gets 1024
//  whatever its cache geometry; the override wins for every family (red before the fix).
//  Review: Kev + claude-fable-5.1, 2026-10-09 — window pins per family from config.json (12B 1024, E4B 512,
//  Qwen3.5 nil); the lil id in the reuse pin re-pointed from Qwen3-2507 to the shipped Qwen3.5.
//  Review: Kev + claude-opus-5-5, 2026-10-06, Confidence 0.9 — E4B routing pins: the uniform 4-bit id
//  takes the VLM path; OptiQ, 8-bit and a local audition folder stay on the LLM path.
//  Review: same day (overnight) — Qwen3.5-4B's exact id joins the VLM allow-list; 2B stays text-only.
//  Review: Kev + claude-fable-5.1, 2026-10-09 — every `lil` in here is the shipped Qwen3.5-4B id (#517); the
//  2507 stays only where the test is ABOUT the 2507 (the thinking-toggle exclusion, text-only routing).
//  Review: Kev + claude-opus-5-5, 2026-10-19 — the sampling pin: one profile with every value distinct lands whole,
//  presence window included, and the default provider's window is the profile's 64, not mlx's 20. Confidence 0.9.
//  Review: same day (pre-push review fold) — the sampling pin's doc says which defaults it dodges (min-p 0 is the
//  library's; 37 is neither 20 nor 64).
//  Review: Kev + claude-fable-5.1, 2026-10-25 — pins `-conversationTailCheckpoint NO`, the cross-turn tail's kill switch.
//  Review: Kev + claude-opus-5.5, 2026-10-26 (#696 pre-push review fold) — pins the metrics one generation reports:
//  `promptTokens` the true context, `prefilledTokens` this call's own prefill (what the energy ledger prices; the
//  whole cached persona billed again on every turn was the over-count it exists to avoid), and `modelID` the model
//  that ran. Pure helper, no global reporter touched (GenerationMetricsTests owns that). Confidence 0.85.
//  Review: Kev + claude-opus-5.5, 2026-10-28 — `thinkTraitsByName` pins Qwen3.6 beside 3.8: the name-decided traits
//  were the bug path (a `false` the template read can never correct). Confidence 0.9.
//  Review: Kev + claude-opus-5.5, 2026-11-18 — every repo in Lil's lineage loads through MLXVLM; another org's pack
//  does not.
//  Review: Kev + claude-opus-5-6, 2026-12-27 — `exactSampling`. Confidence 0.9.

import Foundation
import M1K3Chat
import M1K3Inference
@testable import M1K3MLX
import MLXLMCommon
import Testing

struct MLXBrainProviderTests {
    /// Kev, 2026-09-26: summaries carry no persona on Lil/Big either. A call made
    /// under `InferenceIntent.withInstructions` gets exactly those instructions,
    /// never the persona and never the cached persona seed.
    @Test("an instructions override replaces the persona for that call only")
    func instructionsOverride() {
        #expect(MLXBrainProvider.plainTurnInstructions(override: "Summarise.", variant: .standard) == "Summarise.")
        let persona = MLXBrainProvider.plainTurnInstructions(override: nil, variant: .standard)
        #expect(persona.contains("ABSOLUTE RULES"))
    }

    @Test("conforms to InferenceProvider and is available on this target")
    func conformanceAndAvailability() {
        let provider: any InferenceProvider = MLXBrainProvider()
        #expect(provider.name == "mlx-brain")
        #expect(provider.isAvailable)
    }

    @Test("the provider's default generation ceiling matches HistoryBudgetPolicy's defaultCap (116-F1)")
    func defaultGenerationCeilingMatchesBudgetPolicy() {
        // The 4096 figure lives on BOTH sides of the Chat↔MLX boundary: the
        // policy's generationTokenCap(defaultCap:) mirrors this class's default.
        // If either moves alone, the window math silently models a value the
        // live provider never uses — this pin makes the drift loud.
        #expect(HistoryBudgetPolicy.generationTokenCap(for: .lil) == MLXBrainProvider.defaultMaxTokens)
        // And the rotating cap must stay UNDER the default (a cap that exceeds
        // the ceiling would be a no-op).
        #expect(HistoryBudgetPolicy.rotatingGenerationTokenCap < MLXBrainProvider.defaultMaxTokens)
    }

    @Test("caller KV capacity is an ALLOW-list — anything unproven owns its own geometry")
    func callerKVCapacityFamilyResolution() {
        // 27 of upstream's models override `newCache` and build their own
        // per-layer geometry, IGNORING `parameters` — Gemma4Text
        // (StandardKVCache + modelNative rotating) and LFM2Model
        // (KVCacheSimple + MambaCache) are both in that set. Since
        // mlx-swift-lm #453's typed KV validation, requesting a capacity such
        // a model cannot honour is a HARD THROW
        // (`incompatibleCapacity(expected: 8192, count: 8)`), not a silent
        // no-op — it took gemma-4 tool-use to 0/5 and LFM2.5 to 0/44.
        //
        // The asymmetry decides the default: wrongly REQUESTING a capacity
        // fails the model outright; wrongly OMITTING one only forgoes a
        // backstop that the per-turn session lifecycle + maxTokens already
        // bound. So this is an allow-list defaulting to false — the same
        // crash-safe-over-fast shape as supportsQuantizedKVCache.
        #expect(MLXBrainProvider.supportsCallerKVCapacity(
            for: ModelConfiguration(id: "mlx-community/Llama-3.2-1B-Instruct-4bit")
        ))
        // Version-scoped: this function has been broken twice by unscoped
        // family assumptions, so a hypothetical Llama-4 must NOT inherit the
        // allow-list entry — it has to be audited and added deliberately.
        #expect(!MLXBrainProvider.supportsCallerKVCapacity(
            for: ModelConfiguration(id: "mlx-community/Llama-4-Scout-4bit")
        ))
        // Architectures that own their geometry — every one of these throws.
        for id in [
            "mlx-community/gemma-4-12B-it-4bit",
            "mlx-community/gemma-4-e4b-it-4bit",
            "mlx-community/gemma-3n-E4B-it-lm-4bit",
            "mlx-community/LFM2.5-2.6B-4bit",
            "local/LFM2.5-2.6B-4bit-liquid",
        ] {
            #expect(
                !MLXBrainProvider.supportsCallerKVCapacity(for: ModelConfiguration(id: id)),
                "\(id) owns its KV geometry — must not be sent a capacity"
            )
        }
        // Unknown families default to NO capacity — the safe direction.
        #expect(!MLXBrainProvider.supportsCallerKVCapacity(
            for: ModelConfiguration(id: "mlx-community/some-unknown-model-4bit")
        ))
    }

    @Test("an LFM2 provider requests no caller capacity — the regression this fix exists for")
    func lfm2ProviderRequestsNoCacheOverrides() {
        // End-to-end through the real init, not just the static predicate:
        // LFM2 is the family that actually broke (0/44, incompatibleCapacity),
        // so the provider-level path deserves the same guard gemma-4 has.
        for id in ["mlx-community/LFM2.5-2.6B-4bit", "local/LFM2.5-2.6B-4bit-liquid"] {
            let provider = MLXBrainProvider(configuration: ModelConfiguration(id: id))
            #expect(provider.generateParameters.maxKVSize == nil, "\(id) must request no capacity")
            #expect(provider.generateParameters.kvBits == nil, "\(id) is not in the quantized allow-list")
        }
    }

    @Test("a gemma-4 provider requests neither quantized KV nor a caller capacity")
    func gemma4RequestsNoCacheOverrides() {
        let provider = MLXBrainProvider(
            configuration: ModelConfiguration(id: "mlx-community/gemma-4-12B-it-4bit")
        )
        // Both nil: quantized KV is unsafe for this family (raw cache.update)
        // and a capacity is rejected by upstream validation.
        #expect(provider.generateParameters.maxKVSize == nil)
        #expect(provider.generateParameters.kvBits == nil)
    }

    @Test("KV quantization is allow-listed per family — raw cache.update families are excluded")
    func kvQuantizationFamilyResolution() {
        // Safe: attention routes through upstream's attentionWithCacheUpdate
        // dispatcher, which handles QuantizedKVCache via updateQuantized.
        #expect(MLXBrainProvider.supportsQuantizedKVCache(
            for: ModelConfiguration(id: "mlx-community/Qwen3.5-2B-4bit")
        ))
        #expect(MLXBrainProvider.supportsQuantizedKVCache(
            for: ModelConfiguration(id: "mlx-community/Qwen3.5-9B-4bit")
        ))
        #expect(MLXBrainProvider.supportsQuantizedKVCache(
            for: ModelConfiguration(id: "mlx-community/gemma-3-1b-it-qat-4bit")
        ))
        // Unsafe: Gemma3nText/Gemma4Text call cache.update(keys:values:) raw,
        // which is an upstream fatalError on a quantized cache.
        #expect(!MLXBrainProvider.supportsQuantizedKVCache(
            for: ModelConfiguration(id: "mlx-community/gemma-4-e4b-it-4bit")
        ))
        #expect(!MLXBrainProvider.supportsQuantizedKVCache(
            for: ModelConfiguration(id: "mlx-community/gemma-3n-E4B-it-lm-4bit")
        ))
        // Unknown families default to NOT quantizing — crash-safe over fast.
        #expect(!MLXBrainProvider.supportsQuantizedKVCache(
            for: ModelConfiguration(id: "some/unknown-model")
        ))
        // The WIRED dense tier (lil): Qwen3 attention routes through
        // upstream's attentionWithCacheUpdate dispatcher (Qwen3.swift:84), which
        // handles QuantizedKVCache — unlike Gemma4Text's raw cache.update. So
        // quantized KV is SAFE for dense Qwen3 (verified vs mlx-swift-lm 3.31.3).
        #expect(MLXBrainProvider.supportsQuantizedKVCache(
            for: ModelConfiguration(id: "mlx-community/Qwen3-4B-4bit")
        ))
        #expect(MLXBrainProvider.supportsQuantizedKVCache(
            for: ModelConfiguration(id: "mlx-community/Qwen3-8B-4bit")
        ))
        // Ternary Bonsai 8B IS dense Qwen3 under the brand (model_type "qwen3" →
        // Qwen3Model → attentionWithCacheUpdate), so quantized KV is safe.
        #expect(MLXBrainProvider.supportsQuantizedKVCache(
            for: ModelConfiguration(id: "prism-ml/Ternary-Bonsai-8B-mlx-2bit")
        ))
        // Bonsai-27B is qwen3_5 under a brand id (config verified 2026-07-17).
        // The family's full-attention layers route through upstream's
        // attentionWithCacheUpdate dispatcher (Qwen35.swift:367, re-audited at
        // mlx-swift-lm 3.31.4) and quantized KV ran in production on the same
        // arch when lil was Qwen3.5-4B — safe, so the old unverified-default
        // exclusion lifts.
        #expect(MLXBrainProvider.supportsQuantizedKVCache(
            for: ModelConfiguration(id: "prism-ml/Ternary-Bonsai-27B-mlx-2bit")
        ))
    }

    @Test("Bonsai thinking toggle per size: the 8B template has no enable_thinking, the 27B's reads it")
    func bonsaiThinkingTogglePerSize() {
        // Unlike stock Qwen3, prism-ml's Bonsai chat template carries no
        // enable_thinking switch (verified against the HF template 2026-07-15) —
        // claiming toggle support would render a kwarg the template ignores and
        // silently break fast mode's expectations. Pin it off.
        #expect(!MLXBrainProvider.templateSupportsThinkingToggle(
            for: ModelConfiguration(id: "prism-ml/Ternary-Bonsai-8B-mlx-2bit")
        ))
        // The 27B DIFFERS: its qwen3_5 template reads enable_thinking (verified
        // against the HF chat_template.jinja 2026-07-17) — so it claims the
        // toggle and the reasoning picker stays a live control on this brain.
        #expect(MLXBrainProvider.templateSupportsThinkingToggle(
            for: ModelConfiguration(id: "prism-ml/Ternary-Bonsai-27B-mlx-2bit")
        ))
    }

    @Test("the 2507 line does NOT claim the thinking toggle — Instruct never thinks, Thinking always does")
    func qwen2507ThinkingTogglePinnedOff() {
        // Qwen split the 2507 refresh into two FIXED-mode variants; neither
        // template carries enable_thinking (verified against the HF template
        // 2026-07-16). The bare "qwen3" name-match would claim the toggle and
        // leave the Settings reasoning picker as a control that does nothing —
        // the dead-control rule says pin it off instead. The 2507 was the wired
        // Lil from 2026-07-16 to 2026-10-08; Lil is Qwen3.5-4B again (#517) and
        // keeps the toggle (thinkTraitsByNameGate). This pin still guards the
        // exclusion for the retired weights and any A/B override of them.
        #expect(!MLXBrainProvider.templateSupportsThinkingToggle(
            for: ModelConfiguration(id: "mlx-community/Qwen3-4B-Instruct-2507-4bit")
        ))
        #expect(!MLXBrainProvider.templateSupportsThinkingToggle(
            for: ModelConfiguration(id: "mlx-community/Qwen3-4B-Thinking-2507-4bit")
        ))
        // Stock (pre-2507) Qwen3 keeps the toggle — the exclusion must not
        // over-reach.
        #expect(MLXBrainProvider.templateSupportsThinkingToggle(
            for: ModelConfiguration(id: "mlx-community/Qwen3-4B-4bit")
        ))
        // And the 2507 line still rides the rest of the qwen3 family arms.
        #expect(MLXBrainProvider.supportsQuantizedKVCache(
            for: ModelConfiguration(id: "mlx-community/Qwen3-4B-Instruct-2507-4bit")
        ))
        #expect(MLXBrainProvider.resolveToolCallFormat(
            for: ModelConfiguration(id: "mlx-community/Qwen3-4B-Instruct-2507-4bit")
        ) == .json)
    }

    @Test("dialect resolved after load: config.json fills a nil, never overrides a resolved one (#264)")
    func lateDialectFromConfigOnDisk() {
        // The Ornith case: no family word in the repo name, config.json absent
        // at construction → nil → ReAct floor. Once the loader has the files,
        // model_type names the dialect.
        #expect(MLXBrainProvider.lateToolCallFormat(initial: nil, modelTypeOnDisk: "qwen3_5") == .qwen35)
        #expect(MLXBrainProvider.lateToolCallFormat(initial: nil, modelTypeOnDisk: "lfm2") == .lfm2)
        // Already resolved at init (by name or explicit config): the late read
        // must NOT move it — the persona-prefix cache was rendered in that dialect.
        #expect(MLXBrainProvider.lateToolCallFormat(initial: .json, modelTypeOnDisk: "qwen3_5") == nil)
        // Nothing to learn: no config, or an architecture we have not verified.
        #expect(MLXBrainProvider.lateToolCallFormat(initial: nil, modelTypeOnDisk: nil) == nil)
        #expect(MLXBrainProvider.lateToolCallFormat(initial: nil, modelTypeOnDisk: "qwen3_next") == nil)
    }

    @Test("think traits by name: known families answer, an unknown family defers to its template (#264)")
    func thinkTraitsByNameGate() {
        // Pinned tiers keep their name answers (byte-identical behaviour).
        #expect(MLXBrainProvider.thinkTraitsByName(for: ModelConfiguration(id: "mlx-community/Qwen3.5-4B-MLX-4bit"))
            == ChatTemplateTraits(preOpensThink: true, supportsThinkingToggle: true))
        #expect(MLXBrainProvider.thinkTraitsByName(for: ModelConfiguration(id: "mlx-community/Qwen3-4B-Instruct-2507-4bit-DWQ-2510"))
            == ChatTemplateTraits(preOpensThink: false, supportsThinkingToggle: false))
        #expect(MLXBrainProvider.thinkTraitsByName(for: ModelConfiguration(id: "mlx-community/gemma-4-12B-it-4bit"))
            == ChatTemplateTraits(preOpensThink: false, supportsThinkingToggle: false))
        // Qwen3.8 pre-opens like 3.5 (on-disk template, 2026-09-10) — the review's catch.
        #expect(MLXBrainProvider.thinkTraitsByName(for: ModelConfiguration(id: "mlx-community/Qwen3.8-27B-4bit"))
            == ChatTemplateTraits(preOpensThink: true, supportsThinkingToggle: true))
        // Qwen3.6 too (qwen3_5_moe): the qwen3 name pin said false, and the thoughts streamed as the answer.
        #expect(MLXBrainProvider.thinkTraitsByName(for: ModelConfiguration(id: "mlx-community/Qwen3.6-35B-A3B-4bit"))
            == ChatTemplateTraits(preOpensThink: true, supportsThinkingToggle: true))
        // No family word: nil, the template decides after the load.
        #expect(MLXBrainProvider.thinkTraitsByName(for: ModelConfiguration(id: "ornith-ai/Ornith-1.5-9B-MLX-4bit")) == nil)
        // A dialect-known family the think rules were never verified on also
        // defers — LFM2.5-2.6B's template pre-opens, the 1.2B's does not; the
        // file decides, not the name.
        #expect(MLXBrainProvider.thinkTraitsByName(for: ModelConfiguration(id: "mlx-community/LFM2.5-1.2B-Instruct-4bit")) == nil)
        #expect(MLXBrainProvider.thinkTraitsByName(for: ModelConfiguration(id: "mlx-community/Llama-3.2-1B-Instruct-4bit")) == nil)
        // Only gemma-4 was measured; a gemma-3 class checkpoint reads its template (review on #267).
        #expect(MLXBrainProvider.thinkTraitsByName(for: ModelConfiguration(id: "mlx-community/gemma-3-1b-it-qat-4bit")) == nil)
        #expect(MLXBrainProvider.thinkTraitsByName(for: ModelConfiguration(id: "mlx-community/gemma-3n-E4B-it-lm-4bit")) == nil)
    }

    @Test("late think traits fill a nil from the template, never move a name-decided answer")
    func lateThinkTraitsFillOnly() {
        // Raw string: the two-byte `\n` escapes are what the .jinja file holds.
        let ornithTail = #"""
        {%- if add_generation_prompt %}
            {{- '<|im_start|>assistant\n' }}
            {%- if enable_thinking is defined and enable_thinking is false %}
                {{- '<think>\n\n</think>\n\n' }}
            {%- else %}
                {{- '<think>\n' }}
            {%- endif %}
        {%- endif %}
        """#
        #expect(MLXBrainProvider.lateThinkTraits(initial: nil, templateOnDisk: ornithTail)
            == ChatTemplateTraits(preOpensThink: true, supportsThinkingToggle: true))
        let pinned = ChatTemplateTraits(preOpensThink: false, supportsThinkingToggle: false)
        #expect(MLXBrainProvider.lateThinkTraits(initial: pinned, templateOnDisk: ornithTail) == nil)
        #expect(MLXBrainProvider.lateThinkTraits(initial: nil, templateOnDisk: nil) == nil)
    }

    @Test("dialect source names where the resolution came from")
    func dialectSourceLabel() {
        #expect(MLXBrainProvider.dialectSource(explicit: .json, byType: nil, resolved: .json) == "explicit")
        #expect(MLXBrainProvider.dialectSource(explicit: nil, byType: .gemma4, resolved: .gemma4) == "config")
        #expect(MLXBrainProvider.dialectSource(explicit: nil, byType: nil, resolved: .json) == "name")
        #expect(MLXBrainProvider.dialectSource(explicit: nil, byType: nil, resolved: nil) == "none")
    }

    @Test("tool-turn thinking is decided per-turn, never from construction-time state")
    func toolTurnThinkingIsPerTurn() {
        // A toggle family that ALSO pre-opens (Qwen3.5): thinking ON ⇒ no
        // enable_thinking suppression + a pre-opened <think>; OFF ⇒
        // enable_thinking:false + no pre-open.
        let thinkOn = MLXBrainProvider.toolTurnThinkingDecision(
            turnThinking: true, supportsToggle: true, preOpensThink: true
        )
        #expect(thinkOn.context == nil)
        #expect(thinkOn.prefixNeeded)

        let thinkOff = MLXBrainProvider.toolTurnThinkingDecision(
            turnThinking: false, supportsToggle: true, preOpensThink: true
        )
        #expect(thinkOff.context?["enable_thinking"] as? Bool == false)
        #expect(!thinkOff.prefixNeeded)

        // THE FIX — dense Qwen3 (lil): toggles enable_thinking but does NOT
        // pre-open. Fast mode MUST suppress (enable_thinking:false), and a thinking
        // turn must NOT add a synthetic opener (the model emits its own <think>).
        let denseFast = MLXBrainProvider.toolTurnThinkingDecision(
            turnThinking: false, supportsToggle: true, preOpensThink: false
        )
        #expect(denseFast.context?["enable_thinking"] as? Bool == false)
        #expect(!denseFast.prefixNeeded)

        let denseThink = MLXBrainProvider.toolTurnThinkingDecision(
            turnThinking: true, supportsToggle: true, preOpensThink: false
        )
        #expect(denseThink.context == nil)
        #expect(!denseThink.prefixNeeded)

        // A non-toggle family (gemma) never suppresses and never pre-opens.
        let noToggleOn = MLXBrainProvider.toolTurnThinkingDecision(
            turnThinking: true, supportsToggle: false, preOpensThink: false
        )
        #expect(noToggleOn.context == nil)
        #expect(!noToggleOn.prefixNeeded)

        let noToggleOff = MLXBrainProvider.toolTurnThinkingDecision(
            turnThinking: false, supportsToggle: false, preOpensThink: false
        )
        #expect(noToggleOff.context == nil)
        #expect(!noToggleOff.prefixNeeded)
    }

    @Test("repetition penalty is mild and windowed — the degenerate-loop guard")
    func repetitionPenaltyPinned() {
        // 1.1 with a 64-token window suppresses verbatim loops without
        // distorting tool-call JSON or citation tokens (each repeats little
        // within 64 tokens). A silent edit toward ≥1.2 — where structured
        // output measurably degrades — should fail here, not at ⌘R.
        let provider = MLXBrainProvider()
        #expect(provider.generateParameters.repetitionPenalty == 1.1)
        #expect(provider.generateParameters.repetitionContextSize == 64)
        // House builds no presence processor; the window follows the profile's (mlx's own default is 20), which
        // shows the per-generation sampling ran.
        #expect(provider.generateParameters.presencePenalty == nil)
        #expect(provider.generateParameters.presenceContextSize == 64)
    }

    /// Every value distinct and off GenerateParameters' defaults, so a dropped or hard-coded line shows: every
    /// shipped profile has min-p 0, which is also the library's default, so a dropped min-p line passes the other
    /// tests; 37 differs from both the library's window (20) and the shipped one (64).
    @Test("a sampling profile lands whole on the generation's parameters, presence window included")
    func samplingAppliesEveryField() {
        let profile = SamplingProfile(
            temperature: 0.33, topP: 0.77, topK: 7, minP: 0.05,
            repetitionPenalty: 1.07, repetitionContextSize: 37, presencePenalty: 0.7
        )
        var params = GenerateParameters()
        MLXBrainProvider.apply(profile, to: &params)
        #expect(params.temperature == 0.33)
        #expect(params.topP == 0.77)
        #expect(params.topK == 7)
        #expect(params.minP == 0.05)
        #expect(params.repetitionPenalty == 1.07)
        #expect(params.repetitionContextSize == 37)
        #expect(params.presencePenalty == 0.7)
        #expect(params.presenceContextSize == 37)
        #expect(params.frequencyPenalty == nil)
    }

    /// 2026-12-27: at the chat's temperature a yes-or-no check flipped on close calls.
    @Test("an exact generation takes the likeliest token, unpenalised; the next one is back to the chat's sampling")
    func exactSampling() async {
        let lil = MLXBrainProvider(configuration: ModelConfiguration(id: "mlx-community/Qwen3.5-4B-MLX-4bit"))
        let exact = await InferenceIntent.withExact { lil.generateParameters }
        #expect(exact.temperature == 0 && exact.repetitionPenalty == nil && exact.presencePenalty == nil)
        #expect(lil.generateParameters.temperature == 0.6 && lil.generateParameters.repetitionPenalty == 1.1)
    }

    @Test("quantizing families carry kvBits; default-newCache families keep the rotation cap")
    func generateParametersPerFamily() {
        let qwen = MLXBrainProvider(configuration: ModelConfiguration(id: "mlx-community/Qwen3.5-2B-4bit"))
        #expect(qwen.generateParameters.kvBits == 8)
        #expect(qwen.generateParameters.kvGroupSize == 64)
        #expect(qwen.generateParameters.quantizedKVStart == 0)
        #expect(qwen.generateParameters.maxKVSize == nil)

        // gemma-4 gets NEITHER: quantized KV is unsafe (raw cache.update) and
        // a caller capacity is meaningless (its newCache ignores parameters).
        // This assertion used to read `maxKVSize == 8192` — pinning a bound
        // the model never honoured. See supportsCallerKVCapacity.
        let gemma4 = MLXBrainProvider(configuration: ModelConfiguration(id: "mlx-community/gemma-4-e4b-it-4bit"))
        #expect(gemma4.generateParameters.kvBits == nil)
        #expect(gemma4.generateParameters.maxKVSize == nil)

        // A family on upstream's default newCache still gets the real backstop.
        let llama = MLXBrainProvider(
            configuration: ModelConfiguration(id: "mlx-community/Llama-3.2-1B-Instruct-4bit")
        )
        #expect(llama.generateParameters.maxKVSize == 8192)
    }

    // 2026-09-26: the measured gemma-4 1024 step (−8.5% prefill, 2026-08-09) sat
    // inside the llama-only caller-capacity branch from the day it landed (#116,
    // four days after #107 took gemma-4 out of that branch) — Big never got it.
    @Test("prefill step: gemma-4 gets its measured 1024 whatever its cache geometry")
    func prefillStepReachesGemma4() {
        let big = MLXBrainProvider(configuration: ModelConfiguration(id: "mlx-community/gemma-4-12B-it-4bit"))
        #expect(big.generateParameters.prefill.stepSize == 1024)
        let e4b = MLXBrainProvider(configuration: ModelConfiguration(id: "mlx-community/gemma-4-e4b-it-4bit"))
        #expect(e4b.generateParameters.prefill.stepSize == 1024)
        // Unmeasured families keep upstream's choice — Lil (Qwen3.5-4B) included.
        let lil = MLXBrainProvider(
            configuration: ModelConfiguration(id: "mlx-community/Qwen3.5-4B-MLX-4bit")
        )
        #expect(lil.generateParameters.prefill.stepSize == nil)
    }

    @Test("prefill step: the operator override wins for every family, zero means unset")
    func prefillStepOverride() {
        let gemma = ModelConfiguration(id: "mlx-community/gemma-4-12B-it-4bit")
        let qwen = ModelConfiguration(id: "mlx-community/Qwen3-4B-Instruct-2507-4bit-DWQ-2510")
        #expect(MLXBrainProvider.prefillStepSize(for: qwen, override: 2048) == 2048)
        #expect(MLXBrainProvider.prefillStepSize(for: gemma, override: 256) == 256)
        #expect(MLXBrainProvider.prefillStepSize(for: gemma, override: 0) == 1024)
        #expect(MLXBrainProvider.prefillStepSize(for: qwen, override: 0) == nil)
    }

    @Test(
        "INTEGRATION: generates a non-empty response from a real Gemma",
        .enabled(if: ProcessInfo.processInfo.environment["M1K3_MLX_INTEGRATION"] == "1")
    )
    func generatesRealText() async throws {
        let provider = MLXBrainProvider(maxTokens: 64)
        let answer = try await provider.generate(prompt: "Reply with exactly one short sentence about seals.")
        #expect(!answer.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
    }

    @Test(
        "INTEGRATION: streams delta chunks that accumulate to a non-empty answer",
        .enabled(if: ProcessInfo.processInfo.environment["M1K3_MLX_INTEGRATION"] == "1")
    )
    func streamsRealText() async {
        let provider = MLXBrainProvider(maxTokens: 64)
        var collected = ""
        for await chunk in provider.generateStreaming(prompt: "Say hello in one word.") {
            collected += chunk
        }
        #expect(!collected.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
    }

    /// WeightsRefresh: until the person takes Lil's update, Lil loads its predecessor. It must still see.
    @Test("every repo in Lil's lineage (current and predecessor) loads through MLXVLM, case-blind")
    func lilLineageLoadsThroughVLM() {
        for id in BrainTier.lil.lineageMLXModelIDs {
            #expect(MLXBrainProvider.usesVLMLoadPath(for: ModelConfiguration(id: id)), "\(id) would lose vision")
            #expect(MLXBrainProvider.usesVLMLoadPath(for: ModelConfiguration(id: id.uppercased())))
        }
        #expect(!MLXBrainProvider.usesVLMLoadPath(
            for: ModelConfiguration(id: "lmstudio-community/Qwen3.5-4B-MLX-4bit")
        ), "another org's pack is not Lil's lineage")
    }

    @Test("VLM load path is exact-id allow-listed — only checkpoints PROVEN to load under MLXVLM")
    func vlmLoadPathResolution() {
        // gemma-4-12B loads under MLXVLM with the vision tower resident —
        // proven on-device twice (GemmaVisionSpike 2026-07-14: 7333MB peak;
        // GemmaMTPSpike 2026-07-19: 7789MB peak with a drafter beside it) and
        // text behaviour through the VLM container proven by three greedy
        // fixtures. The VLM path is what unlocks image input AND the MTP
        // drafter state emission (once upstream wires Gemma4Unified).
        #expect(MLXBrainProvider.usesVLMLoadPath(
            for: ModelConfiguration(id: "mlx-community/gemma-4-12B-it-4bit")
        ))
        // e4b (uniform 4-bit) loads under MLXVLM since upstream #384 (2026-07-15,
        // in our pin): it is model_type `gemma4` → MLXVLM.Gemma4, whose shared-KV
        // layers no longer demand v_proj. The 2026-07-14 keyNotFound predates the
        // fix. Exact id: the OptiQ conversion lacks embed_vision + processor
        // config and the 8-bit is unproven — family-wide routing would brick them.
        #expect(MLXBrainProvider.usesVLMLoadPath(
            for: ModelConfiguration(id: "mlx-community/gemma-4-e4b-it-4bit")
        ))
        #expect(!MLXBrainProvider.usesVLMLoadPath(
            for: ModelConfiguration(id: "mlx-community/gemma-4-e4b-it-OptiQ-4bit")
        ))
        // e2b (uniform 4-bit, exact id): same model_type `gemma4` with vision + audio configs
        // (config.json read 2026-10-09); auditionable as the mobile / Mini-vision candidate.
        #expect(MLXBrainProvider.usesVLMLoadPath(
            for: ModelConfiguration(id: "mlx-community/gemma-4-e2b-it-4bit")
        ))
        #expect(!MLXBrainProvider.usesVLMLoadPath(
            for: ModelConfiguration(id: "mlx-community/gemma-4-e2b-it-8bit")
        ))
        // Qwen3.5-4B (exact id): the conversion ships the vision tower (297 `vision_tower.*`
        // tensors, processor configs) and model_type `qwen3_5` is MLXVLM.Qwen35 in our pin.
        // Other Qwen3.5 sizes stay on the LLM path until a launch proves them.
        #expect(MLXBrainProvider.usesVLMLoadPath(
            for: ModelConfiguration(id: "mlx-community/Qwen3.5-4B-MLX-4bit")
        ))
        #expect(!MLXBrainProvider.usesVLMLoadPath(
            for: ModelConfiguration(id: "mlx-community/Qwen3.5-2B-4bit")
        ))
        // A directory audition is named "ParentDir/ModelDir": a local E4B folder takes
        // the LLM path (text-only, vision scores n/a) — the safe default (#497 review).
        #expect(!MLXBrainProvider.usesVLMLoadPath(
            for: ModelConfiguration(directory: URL(fileURLWithPath: "/tmp/auditions/gemma-4-e4b-it-4bit"))
        ))
        #expect(!MLXBrainProvider.usesVLMLoadPath(
            for: ModelConfiguration(id: "mlx-community/gemma-4-e4b-it-8bit")
        ))
        // Text-only families stay on the LLM factory untouched.
        #expect(!MLXBrainProvider.usesVLMLoadPath(
            for: ModelConfiguration(id: "mlx-community/gemma-3-1b-it-qat-4bit")
        ))
        #expect(!MLXBrainProvider.usesVLMLoadPath(
            for: ModelConfiguration(id: "mlx-community/Qwen3-4B-Instruct-2507-4bit")
        ))
        #expect(!MLXBrainProvider.usesVLMLoadPath(
            for: ModelConfiguration(id: "prism-ml/Ternary-Bonsai-8B-2bit-mlx")
        ))
        // Unknown ids default to the LLM factory — the known-good path.
        #expect(!MLXBrainProvider.usesVLMLoadPath(
            for: ModelConfiguration(id: "someorg/some-future-model-4bit")
        ))
    }

    @Test("the provider's live vision flag agrees with the load-path routing")
    func providerVisionFlagMatchesRouting() {
        // supportsImageInput is what actually gates images into the chat
        // render (imagesAllowed) — pin the thin wrapper, not just the static.
        #expect(MLXBrainProvider(modelID: "mlx-community/gemma-4-12B-it-4bit").supportsImageInput)
        #expect(!MLXBrainProvider(modelID: "mlx-community/Qwen3-4B-Instruct-2507-4bit").supportsImageInput)
        #expect(MLXBrainProvider(modelID: "mlx-community/gemma-4-e4b-it-4bit").supportsImageInput)
        #expect(!MLXBrainProvider(modelID: "mlx-community/gemma-4-e4b-it-OptiQ-4bit").supportsImageInput)
        #expect(MLXBrainProvider(modelID: "mlx-community/gemma-4-e2b-it-4bit").supportsImageInput)
        #expect(!MLXBrainProvider(modelID: "mlx-community/gemma-4-e2b-it-8bit").supportsImageInput)
        #expect(MLXBrainProvider(modelID: "mlx-community/Qwen3.5-4B-MLX-4bit").supportsImageInput)
        #expect(!MLXBrainProvider(modelID: "mlx-community/Qwen3.5-2B-4bit").supportsImageInput)
    }

    @Test("BrainTier.supportsImageInput can never drift from the VLM load-path allow-list")
    func tierVisionFlagMatchesLoadPath() {
        // Two sources of truth by construction (BrainTier is dependency-free,
        // the allow-list lives beside the factories) — this pin makes a future
        // Big model swap fail LOUDLY here instead of shipping an attach button
        // for a brain that can't see. Review fold, PR #62.
        for tier in BrainTier.allCases {
            guard let modelID = tier.mlxModelID else {
                // Mini gains supportsImageInput on macOS 27 via AFM vision
                // (Attachment API), not via an MLX VLM load path — skip it.
                if tier != .mini {
                    #expect(!tier.supportsImageInput)
                }
                continue
            }
            #expect(
                tier.supportsImageInput
                    == MLXBrainProvider.usesVLMLoadPath(for: ModelConfiguration(id: modelID))
            )
        }
    }

    /// Measured 2026-08-09: gemma-4's own prefill chunk is smaller than its
    /// sliding window and costs ~8.5% of every turn (14.29s → 13.09s on the
    /// same 2357-token prompt). Scoped to the family it was measured on —
    /// `supportsCallerKVCapacity` has been broken twice by unscoped family
    /// assumptions, and an unmeasured model deserves upstream's default.
    @Test("window-sized prefill is opt-IN per family, not a blanket default")
    func windowSizedPrefillIsScoped() {
        #expect(MLXBrainProvider.prefersWindowSizedPrefill(
            for: ModelConfiguration(id: "mlx-community/gemma-4-12B-it-4bit")
        ))
        // Lil (Qwen3.5-4B) has no sliding window and its prefix reuse rides the
        // exact-seed checkpoints (#509), so its prefill profile is a different
        // question — upstream's default stands.
        #expect(!MLXBrainProvider.prefersWindowSizedPrefill(
            for: ModelConfiguration(id: "mlx-community/Qwen3.5-4B-MLX-4bit")
        ))
        #expect(!MLXBrainProvider.prefersWindowSizedPrefill(
            for: ModelConfiguration(id: "mlx-community/Llama-3.2-3B-Instruct-4bit")
        ))
    }

    /// Measured 2026-08-09: on gemma-4 the persona prefix is ~1878 tokens
    /// against a 1024 sliding window, so it wraps, `isTrimmable` goes false,
    /// and MLXToolCalling's `reusable` gate vetoes reuse on EVERY turn. Building
    /// it cost 12.5 SECONDS of prefill per launch and per brain swap to produce
    /// a cache nothing could ever use. The old code documented that it was
    /// wasted and built it regardless — knowing is not the same as not doing.
    ///
    /// 2026-10-16: built EXACT (no sampled token, SeededPlainTurn.seedBuild), a wrapped seed is
    /// reusable after all on the plain path, which only ever appends to a copy, so it's built
    /// again unless `-wrappedPersonaSeed NO` turns that off (the A/B and the escape hatch).
    @Test("a prefix longer than the sliding window is built only while wrapped seeds are on")
    func prefixReusabilityFollowsTheWindow() {
        let big = "mlx-community/gemma-4-12B-it-4bit"
        #expect(MLXBrainProvider.slidingWindow(forModelID: big) == 1024)
        let bigWindow = MLXBrainProvider.slidingWindow(forModelID: big)
        for tokens in [1022, 1023, 1024, 1878] {
            #expect(MLXBrainProvider.prefixWorthBuilding(tokens: tokens, window: bigWindow, wrappedSeeds: true))
        }
        #expect(!MLXBrainProvider.prefixWorthBuilding(tokens: 1878, window: bigWindow, wrappedSeeds: false))
        #expect(MLXBrainProvider.prefixWorthBuilding(tokens: 1024, window: bigWindow, wrappedSeeds: false),
                "exactly the window fits")
        #expect(!MLXBrainProvider.prefixWorthBuilding(tokens: 1025, window: bigWindow, wrappedSeeds: false))

        // No sliding window on Lil (Qwen3.5-4B, the shipped id since #517): a
        // prefix of any size is worth building. Its MambaCache layers are never
        // trimmable, so the reuse itself rides the exact-seed checkpoints (#509)
        // rather than a trim — the window question is still the one asked here.
        let lil = "mlx-community/Qwen3.5-4B-MLX-4bit"
        #expect(MLXBrainProvider.slidingWindow(forModelID: lil) == nil)
        let lilWindow = MLXBrainProvider.slidingWindow(forModelID: lil)
        #expect(MLXBrainProvider.prefixWorthBuilding(tokens: 1878, window: lilWindow, wrappedSeeds: false))
    }

    @Test("-wrappedPersonaSeed NO turns wrapped seeds off; anything else leaves them on")
    func wrappedSeedKillSwitch() {
        #expect(!MLXBrainProvider.wrappedPersonaSeedsEnabled(arguments: ["wrappedPersonaSeed": "NO"]))
        #expect(MLXBrainProvider.wrappedPersonaSeedsEnabled(arguments: ["wrappedPersonaSeed": "YES"]))
        #expect(MLXBrainProvider.wrappedPersonaSeedsEnabled(arguments: [:]))
    }

    /// 2026-10-25: the cross-turn tail checkpoint's kill switch, same shape. Desktop only — this test
    /// bundle runs on the Mac, where the default is on.
    @Test("-conversationTailCheckpoint NO turns the cross-turn tail off; anything else leaves it on")
    func tailCheckpointKillSwitch() {
        #expect(!MLXBrainProvider.conversationTailCheckpointsEnabled(arguments: ["conversationTailCheckpoint": "NO"]))
        #expect(!MLXBrainProvider.conversationTailCheckpointsEnabled(arguments: ["conversationTailCheckpoint": "0"]))
        #expect(MLXBrainProvider.conversationTailCheckpointsEnabled(arguments: ["conversationTailCheckpoint": "YES"]))
        #expect(MLXBrainProvider.conversationTailCheckpointsEnabled(arguments: [:]))
    }

    /// The window comes from config.json, not the repo name.
    /// E4B's config says 512; the name-keyed 1024 was wrong for it.
    @Test("the sliding window is read from config.json per family; the name is only the pre-load fallback",
          arguments: [
              (#"{"model_type":"gemma4_unified","#
                  + #""text_config":{"model_type":"gemma4_unified_text","sliding_window":1024}}"#, 1024),
              (#"{"model_type":"gemma4","text_config":{"model_type":"gemma4_text","sliding_window":512}}"#, 512),
              (#"{"model_type":"gemma4_text","sliding_window":512}"#, 512),
              // Key absent: the loader's own per-arch default (unified 1024, else 512).
              (#"{"model_type":"gemma4_unified","text_config":{"model_type":"gemma4_unified_text"}}"#, 1024),
              (#"{"model_type":"gemma4","text_config":{"model_type":"gemma4_text"}}"#, 512),
          ])
    func windowFromConfig(json: String, expected: Int) {
        #expect(LocalModelConfig.slidingWindow(configJSON: Data(json.utf8)) == expected)
    }

    @Test("a non-gemma-4 config has no rotating window, even if it carries a sliding_window key")
    func nonGemmaConfigHasNoWindow() {
        let qwen35 = #"{"model_type":"qwen3_5","text_config":{"model_type":"qwen3_5_text"}}"#
        #expect(LocalModelConfig.slidingWindow(configJSON: Data(qwen35.utf8)) == nil)
        let qwen2 = #"{"model_type":"qwen2","sliding_window":4096,"use_sliding_window":false}"#
        #expect(LocalModelConfig.slidingWindow(configJSON: Data(qwen2.utf8)) == nil)
        #expect(LocalModelConfig.slidingWindow(configJSON: Data("not json".utf8)) == nil)
    }

    @Test("the config-aware overload prefers the config, falls back to the name, and keeps 12B at 1024")
    func overloadPrefersConfig() throws {
        let dir = FileManager.default.temporaryDirectory
            .appendingPathComponent("SlidingWindowTests-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: dir) }
        let e4b = "mlx-community/gemma-4-E4B-it-4bit"
        // No config on disk yet (pre-load): the name-keyed 1024.
        #expect(MLXBrainProvider.slidingWindow(forModelID: e4b, configDirectory: dir) == 1024)
        try #"{"model_type":"gemma4","text_config":{"model_type":"gemma4_text","sliding_window":512}}"#
            .write(to: dir.appendingPathComponent("config.json"), atomically: true, encoding: .utf8)
        let e4bWindow = MLXBrainProvider.slidingWindow(forModelID: e4b, configDirectory: dir)
        #expect(e4bWindow == 512)
        #expect(!MLXBrainProvider.prefixWorthBuilding(tokens: 600, window: e4bWindow, wrappedSeeds: false))
        #expect(MLXBrainProvider.prefixWorthBuilding(tokens: 512, window: e4bWindow, wrappedSeeds: false))

        // E2B's published config.json (google + mlx-community, read 2026-10-09): 512, 35 layers.
        let e2b = "mlx-community/gemma-4-e2b-it-4bit"
        let e2bWindow = MLXBrainProvider.slidingWindow(forModelID: e2b, configDirectory: dir)
        #expect(e2bWindow == 512)
        #expect(!MLXBrainProvider.prefixWorthBuilding(tokens: 600, window: e2bWindow, wrappedSeeds: false))

        try #"{"model_type":"gemma4_unified","text_config":{"model_type":"gemma4_unified_text","sliding_window":1024}}"#
            .write(to: dir.appendingPathComponent("config.json"), atomically: true, encoding: .utf8)
        let big = "mlx-community/gemma-4-12B-it-4bit"
        #expect(MLXBrainProvider.slidingWindow(forModelID: big, configDirectory: dir) == 1024)
    }

    /// Review fold (#522): `configDirectory.map(…)` was `Int??`, so a folder with no
    /// config.json read as `.some(nil)` and the name-keyed fallback could be skipped.
    @Test("a config-less folder falls back to the name: gemma-4 1024, anything else nil")
    func configlessFolderFallsBackToTheName() throws {
        let dir = FileManager.default.temporaryDirectory
            .appendingPathComponent("SlidingWindowTests-\(UUID().uuidString)")
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: dir) }
        let big = "mlx-community/gemma-4-12B-it-4bit"
        let lil = "mlx-community/Qwen3.5-4B-MLX-4bit"
        #expect(MLXBrainProvider.slidingWindow(forModelID: big, configDirectory: dir) == 1024)
        #expect(MLXBrainProvider.slidingWindow(forModelID: lil, configDirectory: dir) == nil)
        // Unreadable config (a directory where the file should be) is the same as absent.
        try FileManager.default.createDirectory(
            at: dir.appendingPathComponent("config.json"), withIntermediateDirectories: false
        )
        #expect(MLXBrainProvider.slidingWindow(forModelID: big, configDirectory: dir) == 1024)
    }

    @Test("a 12B-shaped config with a non-Int sliding_window takes the unified default, 1024")
    func nonIntegerWindowTakesTheDefault() {
        func twelveB(window: String) -> Data {
            Data((#"{"model_type":"gemma4_unified","text_config":{"model_type":"gemma4_unified_text","#
                    + #""sliding_window":"# + window + "}}").utf8)
        }
        #expect(LocalModelConfig.slidingWindow(configJSON: twelveB(window: #""1024""#)) == 1024)
        #expect(LocalModelConfig.slidingWindow(configJSON: twelveB(window: "null")) == 1024)
        #expect(LocalModelConfig.slidingWindow(configJSON: twelveB(window: "0")) == 1024)
        #expect(LocalModelConfig.slidingWindow(configJSON: twelveB(window: "768")) == 768, "an Int is honoured")
    }

    /// #696: the energy ledger prices `prefilledTokens`, so a regression to the true context would bill the
    /// cached ~2,444-token Lil persona on every generation. Built through the pure helper `logGenerationInfo`
    /// reports, never through GenerationMetricsReporter (process-wide; a second installer races its suite).
    @Test("a generation's metrics: true context, this call's own prefill, and the model that ran")
    func generationMetricsSplitContextFromPrefill() {
        let info = GenerateCompletionInfo(
            promptTokenCount: 57, generationTokenCount: 10, promptTime: 0.1, generationTime: 0.1
        )
        let lil = "mlx-community/Qwen3.5-4B-MLX-4bit"
        let warm = generationMetrics(for: info, model: lil, totalContextTokens: 2444)
        #expect(warm.promptTokens == 2444)
        #expect(warm.prefilledTokens == 57)
        #expect(warm.generationTokens == 10)
        #expect(warm.modelID == lil)
        let cold = generationMetrics(for: info, model: lil, totalContextTokens: nil)
        #expect(cold.promptTokens == 57)
        #expect(cold.prefilledTokens == 57)
        #expect(cold.tokensPerSecond == info.tokensPerSecond)
    }
}
