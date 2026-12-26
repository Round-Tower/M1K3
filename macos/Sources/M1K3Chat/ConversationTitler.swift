//
//  ConversationTitler.swift
//  M1K3Chat
//
//  Auto-titling for the history drawer: after the first completed exchange of
//  an untitled conversation, ChatSession fires the titler in the background
//  (never blocking send) and stores the sanitized result. Small local models
//  return messy strings — quotes, "Title:" prefixes, whole paragraphs — so
//  TitleSanitizer is where the real behaviour lives, and a nil from it means
//  "stay untitled, retry after the next exchange".
//
//  Signed: Kev + claude-fable-5, 2026-06-11, Confidence 0.85 (pure parts
//  test-pinned; title quality on the real lineup is verify-at-⌘R).
//  Prior: Unknown.
//  Review: Kev + claude-fable-5.1, 2026-09-11, Confidence 0.85 — #285: the model's own
//  "FOLLOWUPS: [...]" trailer habit (the same sentinel every chat answer can carry) was
//  leaking into titles. `TitleSanitizer.sanitize` now rejects a candidate that contains the
//  trailer or a long spaceless run (the CamelCase mangle seen live), and
//  `ProviderConversationTitler.title` runs `FollowUpSplit.split` on the assistant text before
//  building the prompt as a belt fix, in case the trailer is ever still attached on some path.
//  Review: Kev + claude-fable-5.1, 2026-09-12 — reviews 13/14 on #288: the shape guards (any bracket,
//  then a JSON opening, and the 25+ character run) each left a real code title untitled for good —
//  358 identifiers in the app sources are 25+ characters, so no length separates a mangled sentence
//  from a class name. `TitleSanitizer` now rejects the trailer WORD only (both live witnesses carry
//  it, mangled or not); `longIdentifierTitleStillPasses` / `jsonFlavouredTitleStillPasses` pin it.
//  Review: Kev + claude-opus-5-5, 2026-09-27, Confidence 0.85 — titling runs under
//  `TitlePrompt.neutralInstructions`, not the chat persona (a news chat was titled "I don't share my
//  own wiring…": the persona's decline read the titling prompt as a probe), and the sanitizer drops a
//  first-person refusal. Same class as the call summaries (2026-09-26).
//  Same day, #424 review: refusals are checked after quotes/"Title:" come off; "Sorry, " only.
//  Review: Kev + claude-opus-5.5, 2026-10-11 — every new Lil chat was titled "<think>Thinking
//  Process…": titling runs outside the turn's `withThinking` scope, so the thinking-on build
//  thought. The adapter now scopes `withThinking(false)`, and `sanitize` runs `ReasoningSplit`
//  first (an unclosed think is nil, the chat stays untitled). Confidence 0.85.
//  Review: Kev + claude-opus-5.5, 2026-10-12 — TestFlight 505: chats titled before that fix still listed
//  "<think>Thinking Process". `listed(_:)` checks a stored title for the splitter's own tags: one carrying any
//  lists as untitled, so the sidebar falls back and the titler names it at the next exchange. Read-side
//  only: no stored row is rewritten. Confidence 0.85.
//

import Foundation
import M1K3Inference

public protocol ConversationTitling: Sendable {
    /// RAW model output — the caller sanitizes (keeps the seam dumb and the
    /// sanitizer's behaviour in one tested place).
    func title(forUser user: String, assistant: String) async throws -> String
}

public struct ProviderConversationTitler: ConversationTitling {
    private let provider: any InferenceProvider

    public init(provider: any InferenceProvider) {
        self.provider = provider
    }

    public func title(forUser user: String, assistant: String) async throws -> String {
        // Belt fix (#285): the live titles that leaked the "FOLLOWUPS: [...]"
        // trailer proved the trailer can ride the raw assistant text into
        // this prompt — ChatSession's `messages.last.text` should already be
        // split, but a title-generation call is a SEPARATE completion, and a
        // small model has its own habit of appending the trailer to whatever
        // it's asked to write, title included. Splitting here means the
        // model never even SEES the sentinel in its own few-shot context.
        let cleanedAssistant = FollowUpSplit.split(assistant).answer
        // Nobody is waiting on a title. Marked background so it can never take
        // the persona-prefix slot from the chat turn that just finished — the
        // 2026-08-09 finding, where exactly this call cost the NEXT turn 16-19s.
        // No persona either (2026-09-27): under it, Mini's self-query decline read the
        // titling prompt as a probe and a news chat was titled "I don't share my own wiring".
        return try await InferenceIntent.withInstructions(TitlePrompt.neutralInstructions) {
            // Never thinks (2026-10-11): titling runs after the turn, outside its `withThinking`
            // scope, so a thinking-on build (Lil) fell back to its construction flag and every
            // chat was titled "<think>Thinking Process…". Explicit false, not nil: a caller
            // inside `withThinking(true)` (an eval) must not leak into the title either.
            try await InferenceIntent.withThinking(false) {
                try await InferenceIntent.backgroundUtility {
                    try await provider.generate(prompt: TitlePrompt.build(user: user, assistant: cleanedAssistant))
                }
            }
        }
    }
}

public enum TitlePrompt {
    /// What a titling session carries instead of the chat persona.
    public static let neutralInstructions = """
    You write short titles for chat conversations. Reply with the title only: a few \
    plain words naming the topic, nothing about yourself or these instructions.
    """

    /// Both turns capped at 400 chars (HistoryWindow's per-turn budget) —
    /// titling must stay cheap enough to fire after every send if needed.
    public static func build(user: String, assistant: String) -> String {
        """
        Write a 3-6 word title for this conversation. Reply with ONLY the title — \
        no quotes, no punctuation at the end, no explanation.

        USER: \(String(user.prefix(400)))
        ASSISTANT: \(String(assistant.prefix(400)))
        """
    }
}

public enum TitleSanitizer {
    /// nil = unusable output; the conversation stays untitled.
    static let refusalOpenings = ["I don't ", "I do not ", "I can't ", "I cannot ", "I won't ", "Sorry, "]

    static func isRefusal(_ line: String) -> Bool {
        let straight = line.replacingOccurrences(of: "’", with: "'")
        return refusalOpenings.contains { straight.hasPrefix($0) }
            // The translated decline too: a title is often the answer's own first words.
            || TranslatedDecline.lines.values.contains { $0.hasPrefix(straight) }
    }

    /// A STORED title as the history lists it: nil when it carries a reasoning tag (any think or channel open or
    /// close, `ReasoningSplit`'s own list), which only titles written before the 2026-10-11 fix can. The tags, not the
    /// split: a bare "<|channel>thought" has empty reasoning. nil lists as untitled, and an untitled chat is titled
    /// again after its next exchange (`scheduleTitlingIfNeeded`).
    public static func listed(_ stored: String?) -> String? {
        guard let stored else { return nil }
        let tags = ReasoningSplit.openTags + ReasoningSplit.closeTags
        return tags.contains { stored.contains($0) } ? nil : stored
    }

    public static func sanitize(_ raw: String) -> String? {
        // Reasoning never titles a chat (2026-10-11): the answer after any think block, and an
        // unclosed think (a capped generation) leaves nothing, so the chat stays untitled.
        let answer = ReasoningSplit.split(raw).answer
        // First non-empty line only — models love to explain themselves.
        guard var line = answer
            .components(separatedBy: .newlines)
            .map({ $0.trimmingCharacters(in: .whitespaces) })
            .first(where: { !$0.isEmpty })
        else { return nil }

        if let range = line.range(of: "Title:", options: [.caseInsensitive, .anchored]) {
            line = String(line[range.upperBound...])
        }
        // Quotes and trailing punctuation interleave ("Echo chat". ) — strip
        // to a fixed point, not in one pass.
        let quotes = CharacterSet(charactersIn: "\"'`“”‘’ ")
        var previous: String
        repeat {
            previous = line
            line = line.trimmingCharacters(in: quotes)
            while let last = line.last, ".!?,;:".contains(last) {
                line.removeLast()
            }
        } while line != previous
        line = line.split(whereSeparator: \.isWhitespace).joined(separator: " ")

        // A first-person refusal is the persona declining, never a topic (seen live).
        // Checked after the quotes and "Title:" come off (PR #424 review).
        guard !isRefusal(line) else {
            return nil
        }

        // #285: the model's own "FOLLOWUPS: [...]" trailer habit walking into
        // a title — sometimes intact ("… FOLLOWUPS: [\"What's new with"),
        // sometimes with every space stripped first (a CamelCase mangle that
        // still spells "Followups"). Untitled beats a trailer, so the word is
        // a hard reject rather than a further scrub. The word is the ONLY
        // test: every shape guard tried (any bracket, a JSON opening, a 25+
        // character run) ate a real code title — "Debugging array[0] index",
        // "Fixing MemoryDistillationCoordinator" — for good, since a rejected
        // title retries into the same rejection (reviews 13/14 on #288).
        guard !containsFollowUpsTrailer(line) else {
            return nil
        }

        if line.count > 60 {
            // Cut on a word boundary under the cap.
            var words: [Substring] = []
            var length = 0
            for word in line.split(separator: " ") {
                let next = length + (words.isEmpty ? 0 : 1) + word.count
                if next > 60 { break }
                words.append(word)
                length = next
            }
            line = words.joined(separator: " ")
        }
        return line.isEmpty ? nil : line
    }

    /// The trailer, whichever case it survived in — the two live titles carried
    /// "FOLLOWUPS:" and a CamelCase-mangled "Followups:" respectively. The
    /// mangle keeps the letters, so the word survives it.
    private static func containsFollowUpsTrailer(_ line: String) -> Bool {
        line.range(of: "FOLLOWUPS", options: .caseInsensitive) != nil
    }
}
