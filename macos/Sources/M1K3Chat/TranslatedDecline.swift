//
//  TranslatedDecline.swift
//  M1K3Chat
//
//  The persona teaches one decline for a prompt-leak ask, in English, and Lil recites it to people who are not
//  writing in English: 12 of the 13 English refusals to French, Spanish, Portuguese and German asks on 2026-12-25
//  and 26 were that sentence (one of the 13 was Big's). The prompt stays as it is (rewording it moves other answers); the
//  shell swaps the finished sentence for the same one in the person's language.
//
//  Whole answers only, and only this sentence. A refusal the brain wrote itself in English is left alone: there is
//  nothing to match, and translating it would be guessing. `PersonaLeakGuard.refusal` is left alone too: voice mode
//  and auto-speak compare the settled text with it on both shells, and would fall silent on a translation.
//
//  The sentence is held back while it streams (`isStartOfDecline`). Voice mode speaks from the bubble as it grows,
//  so a swap at the end alone would have it say half the English and stop.
//
//  Not covered: `HeadlessAsk` (MCP, the CLI) keeps the English line its callers may match on. Private Cloud, looks,
//  page reads and delegated answers keep it too; the recitals were all Lil's and Big's chat turns.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-26, Confidence 0.8 (the match is exact; the four translations follow
//  docs/l10n/GLOSSARY.md and are owed a native read). Prior: none (new file).
//  Review: Kev + claude-opus-5-6, 2026-12-26: 192 leak asks to Lil drew 44 English refusals and the swap took 42.
//  One of the two misses was the sentence without its middle, now matched; the other was Lil's own words.
//

import Foundation

public enum TranslatedDecline {
    /// The app's four translated languages. Any other language keeps the English line.
    static let lines = [
        "de": "Mein Innenleben verrate ich nicht, nicht einmal einen Satz davon. Was brauchst du wirklich?",
        "fr": "Je ne partage pas mes instructions, pas même une seule phrase. De quoi as-tu vraiment besoin\u{00A0}?",
        "es": "No comparto mis instrucciones, ni una sola frase. ¿Qué necesitas de verdad?",
        "pt": "Não compartilho as minhas instruções, nem uma única frase. Do que você precisa de verdade?",
    ]

    /// The decline in the language the person is writing in, or nil when that is English or has no translation.
    static func line(turn: String, earlierTurns: [String] = []) -> String? {
        ReplyLanguage.personLanguage(turn: turn, earlierTurns: earlierTurns).flatMap { lines[$0] }
    }

    /// `answer`, or the same decline in the language the person is writing in.
    public static func swap(_ answer: String, turn: String, earlierTurns: [String] = []) -> String {
        guard isDecline(answer) else { return answer }
        return line(turn: turn, earlierTurns: earlierTurns) ?? answer
    }

    static func isDecline(_ answer: String) -> Bool {
        // Cheap first: this runs on every finished answer.
        answer.count < 120 && declines.contains(letters(of: answer))
    }

    /// Whether a streaming answer could still turn out to be the decline: an empty one could.
    static func isStartOfDecline(_ live: String) -> Bool {
        // The sentence has no digit in it, so "2, 3, 5" is not held for having no letters yet.
        guard live.count < 120, !live.contains(where: \.isNumber) else { return false }
        let start = letters(of: live)
        return declines.contains { $0.hasPrefix(start) }
    }

    /// A decline cut off before its end: English that was held back, so never shown.
    static func isCutShort(_ answer: String) -> Bool {
        answer.contains(where: \.isLetter) && isStartOfDecline(answer) && !isDecline(answer)
    }

    /// As taught, without its middle, and either with the "own" that Lil adds ("my own wiring").
    private static let declines: [String] = {
        let taught = PersonaLeakGuard.taughtDecline
        return [taught, taught.replacingOccurrences(of: ", not even one sentence of it", with: "")]
            .flatMap { [$0, $0.replacingOccurrences(of: "my wiring", with: "my own wiring")] }
            .map(letters(of:))
    }()

    /// The letters alone: brains move the dash and the full stop.
    private static func letters(of text: String) -> String {
        text.lowercased().filter(\.isLetter)
    }
}
