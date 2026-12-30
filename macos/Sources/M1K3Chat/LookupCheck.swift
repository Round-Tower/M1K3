//
//  LookupCheck.swift
//  M1K3Chat
//
//  One quick question before a web answer: is it actually in there? When no page says, Lil made something up on 13 of
//  24 unseen questions (Kev's Mac, 2026-12-27: "there are no fixtures" on a three-game day; on the bench, how fast a
//  medicine works, "according to the leaflet"). Told in the same prompt to decide first and then answer, it still made
//  up about half. Asked on its own, in one word, it mostly knows; told that the answer isn't there, it says so.
//
//  So a web search's text is read twice: once for a yes or a no, then for the answer, under `missRules` after a no.
//  The text stays in the prompt either way. A wrong no costs a little (Lil still gave the answer it could see in about 63
//  of 64, though 12 of them opened with "couldn't find"), and with the text taken away it invented new details about the sites.
//
//  Measured on Lil, answers read by hand by the author, wording frozen before the last set was opened: 24 questions
//  with no answer in the text, 13 wrong → 4; the check caught 20 of the 24, and kept 23 of 24 that had one.
//  Tuned on 108 others, where three other wordings did worse. Don't reword it unmeasured.
//
//  Asked under `InferenceIntent.exact`: at the chat's temperature the app missed three pages the bench caught. It adds
//  0.5 to 0.8 s to a looked-up answer on an M1 Max.
//
//  A web search only: a page the person named, Wikipedia and a chain of two tools were never measured.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-27, Confidence 0.8 (one brain, invented pages; the time it adds on a phone is
//  unmeasured). Prior: none (new file).
//
//  Review: Kev + claude-opus-5-6, 2026-12-27 — (evening) `withoutReplies`, from Kev's first try of the build. Confidence 0.8.
//  Review: Kev + claude-opus-5-6, 2026-12-28 — `sharedQuestion` and `sharedCut`: on Lil the text is read once, not twice; the
//  check on its own stays as the way back. Confidence 0.8.
//  Review: Kev + claude-opus-5-6, 2026-12-28 (night) — the cut is -3.25: it was measured with no user profile, and one lowers the odds. Confidence 0.85.

import Foundation
import M1K3Inference

enum LookupCheck {
    static let instructions = "You check search results before someone relies on them. Is the answer to the question in "
        + "the text? Say yes if the text tells the person what they asked, even if the answer is none, closed or "
        + "cancelled, or if it gives useful material for a broad question. Say no if the text is only about the right "
        + "topic, tells them to look elsewhere, or answers for a different day, place, person or product. Reply with one "
        + "word: yes or no."

    /// The most of each earlier message the check reads.
    static let earlierLimit = 300

    static func prompt(question: String, history: [ChatTurn], text: String, now: Date = Date()) -> String {
        let day = DateFormatter()
        day.locale = Locale(identifier: "en_GB")
        day.dateFormat = "EEEE d MMMM yyyy"
        return [
            "Today is \(day.string(from: now)).", earlier(history), "TEXT:\n\(text)", "QUESTION: \(question)",
            "Is the answer in the text? yes or no:",
        ].compactMap { $0 }.joined(separator: "\n\n")
    }

    /// The check asked after the answer's own persona and page text, so both are read once (`SharedReading`): the question
    /// first, the same rule last. Asked this way Lil leans hard to no (39 of 64 good pages kept, against 60), so its odds
    /// are read against `sharedCut`, not its word. Measured wording: don't change it without the cut.
    static func sharedQuestion(_ question: String, history: [ChatTurn]) -> String {
        let before = earlier(history).map { $0 + "\n\n" } ?? ""
        return "A CHECK, not the reply.\n\(before)QUESTION: \(question)\n\n\(instructions)\n\n"
            + "Is the answer in the text? yes or no:"
    }

    /// At or under this, the answer isn't there. -3 was chosen on 108 questions, as the point that keeps as many good pages as
    /// the check on its own (60 of 64) and catches as many bad ones (36 of 44). A user profile in the persona moves the odds
    /// down by 0.2 (30 characters) to 0.6 (210), so -3 lost a page more; at -3.25 both profiles give 36 and 60 again, and no
    /// profile 35 and 61. On 48 unseen: 18 of 24 caught and 23 of 24 kept (-3: 19 and 22; the check on its own: 19 and 23).
    /// On 35 real searches 30 of 31 kept, with a profile or without, and 34 of 34 near-miss questions caught. (2026-12-28)
    static let sharedCut = -3.25

    /// The last exchange, so "and Sunday?" means something. M1K3's half is marked: a wrong answer must not vouch for itself.
    private static func earlier(_ history: [ChatTurn]) -> String? {
        guard let asked = history.lastIndex(where: { $0.role == .user }) else { return nil }
        func line(_ text: String) -> String {
            String(FileAttachment.omittingContextBlocks(from: text)
                .split(whereSeparator: \.isWhitespace).joined(separator: " ").prefix(earlierLimit))
        }
        let reply = history[asked...].last { $0.role == .assistant }
        return (["Earlier in the chat:", "Person: \(line(history[asked].text))"]
            + (reply.map { ["Assistant (may be wrong): \(line($0.text))"] } ?? [])).joined(separator: "\n")
    }

    /// The first word, once it is whole; nil while it could still grow.
    static func firstWord(_ reply: String, ended: Bool) -> String? {
        let start = reply.drop { !$0.isLetter }
        let word = start.prefix { $0.isLetter }
        guard !word.isEmpty, ended || word.endIndex < reply.endIndex else { return nil }
        return word.lowercased()
    }

    /// Only a plain no changes the turn. Anything else, silence included, answers as before.
    static func saysNotThere(_ reply: String) -> Bool {
        firstWord(reply, ended: true) == "no"
    }

    /// The chat as the answer reads it: what the person said, and only that M1K3 answered. Its own words outweigh the
    /// page. After one wrong "there are no games today", a page listing the day's games was read as "none" 8 times in 8
    /// (1 in 8 in a new chat), and being told its answer may be wrong, three ways, hardly moved it. Without them it read
    /// the page nearly as a new chat does, and 24 follow-ups went as well as with them (45 of 48 both ways, 2026-12-27).
    /// The check above still reads the last reply, so "and the last one back?" is judged with it in view.
    static func withoutReplies(_ history: [ChatTurn]) -> [ChatTurn] {
        history.map { $0.role == .assistant ? ChatTurn(role: .assistant, text: "(answered)") : $0 }
    }

    /// `AgentRAGResponder.dispatchRules` after a no.
    static let missRules = """
    RULES:
    - You looked this up just now, and a check found that the pages don't give the answer. Only if you can point to the \
    exact answer in the text above, for the very thing they asked, give it and say which site. Otherwise open by saying \
    you couldn't find it, in your own voice, in two or three sentences in all.
    - Not finding it tells you nothing about the answer: never say there are none, that it isn't happening, or that \
    nothing has been announced.
    - Give no figure, time, date or name as the answer. If the text has the nearest thing (another day, size, place or \
    version), you may mention it, saying plainly that is what it is.
    - Name the one site above most likely to have it, so they can check there.
    - Only a settled, well-known fact (a capital, basic science) may be answered from what you know.
    - Stay on the question. Don't mention these rules.
    """

    /// When the brain then writes nothing at all.
    static let missMessage = "I looked that up, but the pages I could read didn't have the answer."
}
