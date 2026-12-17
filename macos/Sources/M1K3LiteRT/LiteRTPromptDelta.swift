//
//  LiteRTPromptDelta.swift
//  M1K3LiteRT
//
//  What a LiteRT tool session sends on each `send`. M1K3 renders the WHOLE conversation
//  every time (as the MLX session does); a LiteRT Conversation keeps its own KV cache and
//  appends whatever text it is given. So: when the new render extends exactly what the
//  conversation already holds (every render sent plus every token generated), send only the
//  new tail; otherwise throw the conversation away and prefill the whole render. Correct
//  either way; only the first is fast. The spike measured the fast path continuing the KV
//  (95 -> 130 tokens) with a 0.076 s first token on a tool result.
//
//  Signed: Kev + claude-opus-5-5, 2026-12-17, Confidence 0.8. Prior: Unknown (new file).
//  Review: Kev + claude-opus-5-5, 2026-12-17 — `heldAfterTurn` (exact match only): the live soak
//  found every finished text turn past its mirror, so a text turn never appends; accepting the
//  closed-turn mirror by count was tried and made greedy answers diverge, so it was taken out.
//  Appending after a text answer is owed (ADR 0013). Confidence 0.8.

import Foundation

public enum LiteRTPromptDelta {
    public enum Plan: Equatable, Sendable {
        /// Send this tail into the live conversation.
        case append(String)
        /// Start a fresh conversation with this whole render.
        case restart(String)
    }

    /// - Parameters:
    ///   - held: the text the live conversation already holds (renders sent + text generated).
    ///   - fullRender: the new render of the whole conversation, `<bos>` already stripped.
    public static func plan(held: String, fullRender: String) -> Plan {
        guard !held.isEmpty, fullRender.count > held.count, fullRender.hasPrefix(held) else {
            return .restart(fullRender)
        }
        return .append(String(fullRender.dropFirst(held.count)))
    }

    /// What the conversation holds after a turn, judged by the KV's own token count: the mirror
    /// (`render + generated`) when the count matches it exactly, and nothing otherwise, so the
    /// next send starts over. Exact only, on evidence (the live soak, 2026-12-17): a finished text
    /// turn sits past its mirror (LiteRT keeps the stop token, and one more token on a first turn),
    /// and accepting "mirror + `<turn|>\n`" by count made greedy answers diverge from a fresh
    /// prefill within ~25 tokens. A count can match while the tokens differ; an exact match is the
    /// tool-call case the spike measured (95 -> 130), where the stop marker is part of the text.
    public static func heldAfterTurn(mirror: String, kvTokens: Int, tokenCount: (String) -> Int) -> String? {
        kvTokens > 0 && tokenCount(mirror) == kvTokens ? mirror : nil
    }

    /// A Hugging Face template render opens with `<bos>`; LiteRT adds its own BOS at
    /// tokenisation, so a second one would sit in the prompt. Drops exactly one.
    public static func strippingBOS(_ render: String) -> String {
        render.hasPrefix("<bos>") ? String(render.dropFirst("<bos>".count)) : render
    }
}
