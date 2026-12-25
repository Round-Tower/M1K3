//
//  HeartbeatPrompt.swift
//  M1K3Heartbeat
//
//  Builds the narrative-render prompt for the resident MLX brain. The render
//  runs as a bare generate — no persona seed, no tools, no retrieval — so
//  the prompt carries the register itself. That's deliberate and safe here:
//  the #98 identity-leak class was a per-turn line FIGHTING a seeded
//  persona; a bare generate has no persona to fight. The digest is the only
//  source of truth; the add-nothing rule plus NarrativeGuard bound the rest.
//  House noun: the machine, never the Mac (platform-honesty ruling).
//
//  Signed: Kev + claude-fable-5, 2026-08-06, Confidence 0.85 (string
//  contract pinned by tests; prompt EFFECTIVENESS on Big/Lil is a named
//  verify-owed on-device run — gemma is prompt-fragile, A/B before trusting).
//  Prior: none (new file).
//  Review: Kev + claude-fable-5, 2026-08-30, Confidence 0.85 — the register
//  rules from six live days (HEARTBEAT_DESIGN addendum, fixes 2/4/7): lead
//  with the news, the brain is a tool never a companion, report what
//  happened without claiming work or editorialising numbers; plus the
//  anti-repetition openers section fed from the last pulses ACROSS the
//  midnight boundary (fix 5 — the day-scoped arc had nothing to continue,
//  every day). String contract pinned; effectiveness stays the named A/B.
//
//  Review: Kev + claude-fable-5.1, 2026-09-07, Confidence 0.85 — Todos v1: `mayProposeTodo` appends the one-
//  TODO-line rule only when the app allows it; default false keeps every pinned prompt unchanged.
//  Review: Kev + claude-fable-5.1, 2026-09-18 — `mayAuthorChips` (default OFF, every pinned prompt byte-identical): asks for up to two
//  `ASK:` lines ABOVE the TODO line. A prompt change — the wording is a first draft to MEASURE on real renders, not a finding.
//  Confidence 0.6 on the wording, 0.9 on the plumbing.
//  Review: Kev + claude-fable-5.1, 2026-09-18 (4) — PR #382 second-pass fold: "under N characters" → "at most N" — the guard admits exactly N. Wording only; still a draft
//  to measure. Confidence 0.6 on the wording.
//  Review: Kev + claude-opus-5.6, 2026-12-25 — `manner`: the note follows How M1K3 talks; the default wording is unchanged. Confidence 0.85.

import Foundation

public enum HeartbeatPrompt {
    /// The full prompt for one narrative render.
    ///
    /// `earlierToday` threads the day's arc (narratives, oldest first).
    /// `recentPulses` is anti-repetition material — the last few pulses
    /// regardless of day, quoted by OPENER only, with a plain don't-open-
    /// like-these rule. On a quiet day the arc is empty by construction
    /// (the store's day window resets at midnight), so the openers are the
    /// only thing standing between three days and one sentence.
    /// `mayProposeTodo`: the resident's one write. When the app has room
    /// under ProposalCeiling (and the user's toggle is on) the model may end
    /// the note with a single `TODO: <title>` line, which TodoProposalLine
    /// strips before the guard and the app files as a PENDING todo. Off by
    /// default so every pinned prompt is unchanged.
    /// `mayAuthorChips`: the second write (2026-09-18). The model may add up to
    /// two `ASK: <question>` lines — the "ask me" chips the next blank canvas
    /// shows, lifted by PulseAskLine and guarded before they are stored. Asked
    /// for ABOVE the TODO line, because TodoProposalLine reads only the last.
    /// ★ A PROMPT CHANGE, so off by default and behind a flag until it has been
    /// measured on real renders: every sentence this prompt has ever gained got
    /// performed (the #349 date line, the small-talk RULE). The wording below is
    /// a first draft to measure, not a finding.
    public static func render(
        digest: String,
        earlierToday: [String],
        recentPulses: [String] = [],
        mayProposeTodo: Bool = false,
        mayAuthorChips: Bool = false,
        manner: String = "Warm, dry, brief"
    ) -> String {
        var sections: [String] = []
        sections.append(
            """
            You are M1K3, a private machine-resident companion, writing a short \
            heartbeat note about what's been happening on this machine. \(manner) \
            — two to four sentences of plain prose, first person.

            Retell ONLY the facts in the digest below. Do not add facts, numbers, \
            events, or guesses. Lead with the news; mention the ambient machine \
            state only if it changed or there is no news. The brain named in the \
            digest is what you think with — never a companion. Report what \
            happened; never claim you did work, and never dress a number up as \
            an observation. Do not use markdown, lists, or headings.
            """
        )
        if !earlierToday.isEmpty {
            let arc = earlierToday.map { "- \($0)" }.joined(separator: "\n")
            sections.append(
                """
                Earlier today you wrote (oldest first) — continue the day's thread, \
                don't repeat it:
                \(arc)
                """
            )
        }
        if !recentPulses.isEmpty {
            let openers = recentPulses.map { "- \"\(opener(of: $0))\"" }.joined(separator: "\n")
            sections.append(
                """
                Your recent notes opened with these lines. Do not open like them — \
                find a different first sentence:
                \(openers)
                """
            )
        }
        if mayAuthorChips {
            sections.append(
                """
                After the note you may add up to two lines of the form `ASK: <question>` \
                — a short question the user might like to ask YOU next, about something \
                in the digest, in their voice, at most \(PulseAskLine.maxLength) characters, \
                ending in a question mark, using no number the digest does not show. These \
                lines are not part of the note. If nothing in the digest invites a \
                question, write none. A TODO line, if any, stays last.
                """
            )
        }
        if mayProposeTodo {
            sections.append(
                """
                If, and only if, the digest shows something the user still needs to \
                do, end the note with one final line of the form `TODO: <short title>` \
                — the user's own task, not yours, in five words or fewer. Otherwise \
                write no such line.
                """
            )
        }
        sections.append(
            """
            Digest:
            \(digest)

            Heartbeat note:
            """
        )
        return sections.joined(separator: "\n\n")
    }

    /// The opening excerpt of a pulse: up to the first clause boundary, capped
    /// at eight words. The openers section quotes only this — the tail of an
    /// old pulse is repetition fuel, not guidance.
    static func opener(of pulse: String, maxWords: Int = 8) -> String {
        let trimmed = pulse.trimmingCharacters(in: .whitespacesAndNewlines)
        let clause = trimmed.prefix { !".;!?\n…".contains($0) }
        let words = clause.split(separator: " ", omittingEmptySubsequences: true)
        return words.prefix(maxWords).joined(separator: " ")
    }
}
