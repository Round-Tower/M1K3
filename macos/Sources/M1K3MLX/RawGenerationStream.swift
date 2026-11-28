//
//  RawGenerationStream.swift
//  M1K3MLX
//
//  Keeps the generation stream byte-for-byte what it was on mlx-swift-lm 3.32.
//
//  3.33.0 (#563) routes a `<think>` family's reasoning onto `Generation.reasoning`,
//  without its delimiters, whenever the loaded configuration resolves a
//  `reasoningConfig` (Qwen 3.5, Gemma 4, LFM2.5/3 all do). Every M1K3 stream loop
//  reads `.chunk` and parses the think tags itself — ThinkBudget's forced close, the
//  think-tag parsers, the reasoning disclosure in chat, the eval's think-length
//  counts — and drops every other event, so the split would discard Lil's thinking
//  with no compile error. Clearing the config on the loaded container restores the
//  raw stream; adopting the split is a separate change with its own evals.
//
//  Signed: Kev + claude-opus-5-5, 2026-11-28, Confidence 0.8, Prior: none (new file).
//  Open: adopt `Generation.reasoning` on purpose (one parser fewer) once a paired
//  Lil/Big run shows the routed stream matches what our parsers see today.
//

import MLXLMCommon

enum RawGenerationStream {
    /// `configuration` with no reasoning routing: generation then streams thinking
    /// inside `.chunk`, delimiters included, as 3.32 did. Nothing else changes.
    static func configuration(_ configuration: ModelConfiguration) -> ModelConfiguration {
        var raw = configuration
        raw.reasoningConfig = nil
        return raw
    }
}
