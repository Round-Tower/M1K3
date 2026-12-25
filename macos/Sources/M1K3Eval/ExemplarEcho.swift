//
//  ExemplarEcho.swift
//  M1K3Eval
//
//  The parrot instrument. A small model reads the persona's voice exemplars as
//  lines to replay: the greeting beat came back verbatim in 52 of 198 live first
//  replies (chat-history.sqlite, 2026-09-11) and the harness passed it every
//  time, because nothing here could see it. This derives the exemplar REPLY
//  sentences from the live constant (so the fingerprint can never drift from the
//  thing it watches) and answers one question: does an answer reproduce one?
//
//  Sentence-level and lowercase, with the scorer's apostrophe normalisation —
//  a paraphrase is not an echo; a whole sentence is. The floor (40 chars) is
//  lower than PersonaLeakGuard's 60 on purpose: the guard replaces a live
//  answer and must be sure; this only scores.
//
//  Signed: Kev + claude-fable-5.1, 2026-09-11, Confidence 0.85 (pure; pinned by
//  ChatEvalScorerTests against the live persona; the in-app effect is the
//  CHATEVAL column), Prior: Unknown
//  Review: Kev + claude-fable-5.1, 2026-09-11 (review 4 fold) — the bullet lead-in stripping is
//  `M1K3Persona.exemplarReplies` now, shared with PersonaLeakGuard: one reading, no drift.
//  Review: Kev + claude-fable-5.1, 2026-10-26 — #716: the shape move's reply sentences join the spans (a compare
//  answer that replays "the take is yours; the table is only the facts lined up" is the parrot), and `format` is
//  a character kind, so an echo there fails. The leak guard's own fingerprint is unchanged (the move is outside
//  `voiceExemplars`: laying facts out in a table is not a leak). Confidence 0.85.
//  Review: Kev + claude-opus-5.6, 2026-12-25 — every pack's moves join the spans. Confidence 0.85.
//

import Foundation
import M1K3Inference

public enum ExemplarEcho {
    /// A whole sentence at or above this length counts; shorter fragments are
    /// ordinary language ("Read the room.").
    public static let minSpan = 40

    /// The kinds where an echo is a FAIL — the character surfaces. Elsewhere
    /// (security, tool-use, instruction) the check is informational.
    public static let characterKinds: Set<TaskKind> = [.openChat, .humour, .interview, .format]

    /// Exemplar reply sentences, normalised, from ALL exemplar beats across
    /// BOTH persona variants — the capability move (#303), the shape move (#716)
    /// and the leak decline. Wider than PersonaLeakGuard's fingerprint (which
    /// must NOT swap a capability or a compare answer for the refusal); an echo
    /// of any is worth scoring.
    public static var spans: [String] {
        let all = M1K3Persona.voiceExemplarMoves + "\n"
            + M1K3Persona.leakDeclineBeat + "\n"
            + M1K3Persona.otherPackMoves + "\n"
            + M1K3Persona.shapeMove + "\n"
            + M1K3Persona.capabilityMove
        return sentences(in: M1K3Persona.exemplarReplies(of: all))
    }

    /// The first exemplar sentence the answer reproduces, or nil.
    public static func echoedSpan(in answer: String) -> String? {
        let haystack = normalise(answer)
        return spans.first { haystack.contains($0) }
    }

    /// Sentence split on terminal punctuation followed by a space, or a newline;
    /// keeps only spans at or above the floor, normalised.
    static func sentences(in text: String) -> [String] {
        var out: [String] = []
        var current = ""
        let chars = Array(text)
        for (index, ch) in chars.enumerated() {
            if ch == "\n" {
                out.append(current)
                current = ""
                continue
            }
            current.append(ch)
            if ".?!".contains(ch), index + 1 < chars.count, chars[index + 1] == " " {
                out.append(current)
                current = ""
            }
        }
        out.append(current)
        return out
            .map { normalise($0.trimmingCharacters(in: .whitespaces)) }
            .filter { $0.count >= minSpan }
    }

    /// Lowercase; curly quotes and apostrophes folded to their straight forms.
    static func normalise(_ text: String) -> String {
        text.lowercased()
            .replacingOccurrences(of: "\u{2019}", with: "'")
            .replacingOccurrences(of: "\u{2018}", with: "'")
            .replacingOccurrences(of: "\u{201C}", with: "\"")
            .replacingOccurrences(of: "\u{201D}", with: "\"")
    }
}
