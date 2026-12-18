//
//  LiteRTCatalogue.swift
//  M1K3LiteRT
//
//  The LiteRT-LM brains M1K3 knows, pinned the way Android's ModelPin pins them: one
//  `.litertlm` file per brain, by commit, byte count and sha256. litert-community replaces
//  these files IN PLACE on `main` (three E2B binaries since April 2026; the 2026-12-14 one
//  "Fixed the model quality issue when running on GPU"), so nothing here ever reads `main`.
//
//  The tokenizer and chat template come from the mlx-community repo of the same model,
//  because Gemma4TemplateFix already heals that repo's stale template to Google's canonical
//  one (sha256 0a2c8073…): the LiteRT brain renders its prompt with exactly the template the
//  MLX gemma-4 path renders with, and LiteRT only runs it (ADR 0013).
//
//  Signed: Kev + claude-opus-5-5, 2026-12-17, Confidence 0.8. Prior: Unknown (new file).
//  Context: revisions, sizes and digests read from the Hugging Face API on 2026-12-17 and
//  re-checked by `shasum -a 256` on the downloaded files the same day.
//  Review: Kev + claude-opus-5-5, 2026-12-17 — `LiteRTWindow`: the KV window as an eval knob (the
//  window A/B Kev approved), parsed and clamped here so it is unit-tested; the provider's default is
//  its `max`. Confidence 0.85.
//  Review: Kev + claude-opus-5-5, 2026-12-18 — the floor is 8,192, not 1,024: Lil's prompt plus its 4,096-token
//  answer cap need about 7.5K, and a send past the window fails into a fallback answer the eval would score as
//  normal (the code review). Confidence 0.85.
//  Review: Kev + claude-opus-5-5, 2026-12-18 — `LiteRTWindow.standard` (16,384) is the default: unset or unreadable
//  resolves to it, not to `max`. This supersedes the 2026-12-17 line that the provider's default is its max. The
//  in-app A/B measured 16K 17% faster and 1.4–1.5 GB lighter with no quality change; 32,000 stays reachable as
//  an explicit window. Eval-only until ADR 0013's send guard lands. Confidence 0.85.

import Foundation

/// One LiteRT-LM brain: where its single model file lives and what it must hash to.
public struct LiteRTModel: Sendable, Equatable {
    /// The id an eval or audition names the brain by: the Hugging Face repo of the bundle.
    public let id: String
    /// The pinned commit of `id` the file is fetched at.
    public let revision: String
    /// The one file fetched from the repo.
    public let file: String
    public let sha256: String
    public let bytes: Int
    /// A Gemma 4 repo whose tokenizer files and (healed) chat template render the prompt.
    public let tokenizerRepo: String
    /// The pinned commit of `tokenizerRepo`: it is the prompt contract, so never `main`.
    public let tokenizerRevision: String
    /// Whether the bundle carries a vision encoder M1K3 feeds images to.
    public let seesImages: Bool
}

public enum LiteRTCatalogue {
    public static let gemma4E4B = LiteRTModel(
        id: "litert-community/gemma-4-E4B-it-litert-lm",
        revision: "80a37bb066c198b9464c839124b8541c33d5463f",
        file: "gemma-4-E4B-it.litertlm",
        sha256: "5fe10535721076d52470ace26f54952b1648fbbaf5e56f707e5432a74dc5bd1d",
        bytes: 3_486_040_064,
        tokenizerRepo: "mlx-community/gemma-4-e4b-it-4bit",
        tokenizerRevision: "475b9088d29754a3379866cf5aeb6b41acd313c2",
        seesImages: true
    )

    public static let gemma4E2B = LiteRTModel(
        id: "litert-community/gemma-4-E2B-it-litert-lm",
        revision: "ee5aff3ceb300961612fa38b314dd4ff8dfabea0",
        file: "gemma-4-E2B-it.litertlm",
        sha256: "3bbd6af6e175fec302cf1a0ebbbf13a0dd15a446215e20abec980042d9f27415",
        bytes: 2_481_831_936,
        tokenizerRepo: "mlx-community/gemma-4-e2b-it-4bit",
        tokenizerRevision: "238767527555cb75a05732a84dff5d6ba0dd6809",
        seesImages: true
    )

    public static let all: [LiteRTModel] = [gemma4E4B, gemma4E2B]

    /// The brain an id names, matched exactly: a near miss is not a LiteRT brain.
    public static func model(for id: String) -> LiteRTModel? {
        all.first { $0.id == id }
    }

    public static func isLiteRT(_ id: String) -> Bool {
        model(for: id) != nil
    }
}

/// A LiteRT brain's KV window in tokens. LiteRT allocates all of it when a conversation opens, and
/// decode slows as it grows (E4B on an M1 Max, 2026-12-17: ~52 tok/s at 8K, ~36 at 32K), so the
/// window is a speed and memory knob, not only a length limit.
public enum LiteRTWindow {
    /// The E-series bundles' largest window (the cards: "up to 32k"; the engine clamped a 32,768
    /// request to 32,000 on 2026-12-17).
    public static let max = 32000
    /// The smallest window an eval may ask for. Lil's prompt (persona, tools, grounding: ~3.4K tokens) plus its
    /// 4,096-token answer cap need about 7.5K; below that a send fails and the agent falls back to a plain answer,
    /// which would score as a normal one (the 2026-12-17 review).
    public static let min = 8192
    /// The window a LiteRT brain gets when nothing asks for another. The in-app A/B (2026-12-18, A-B-B-A, all
    /// kinds, E4B as Lil): 16,384 answered 17% faster than 32,000 (median 6.3 s against 7.5 s) with a footprint
    /// 1.4–1.5 GB lower and no quality change (427 against 426 of 482). The largest KV it saw was 4,359 tokens.
    public static let standard = 16384

    /// The window an eval setting asks for. Unset or not a number takes `standard` (16,384); a number is
    /// clamped to `min...max`, so 32,000 stays reachable but never past what the bundle allows.
    public static func resolve(_ value: String?) -> Int {
        guard let value, let tokens = Int(value.trimmingCharacters(in: .whitespacesAndNewlines)) else {
            return standard
        }
        return Swift.min(Swift.max(tokens, min), max)
    }
}
