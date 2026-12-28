//
//  LilPick.swift
//  M1K3Chat
//
//  Lil says for itself when a message needs the web, and what to search for, so a web answer needn't wait for Apple's
//  picker. Both are asked at once. If Lil names a web tool, that is the pick; anything else, and Apple's stands.
//
//  Why not Lil's word on everything: over 386 marked questions it was right as often as Apple or more (222 v 189 of 236,
//  109 v 100 of 150 in ten languages), but it says "none" to web questions it thinks it knows, and Apple hardly ever does.
//  When it does name the web it is right: taking only those was never worse than Apple's pick on any of the 386, and covers
//  46 of the 55 web questions. On 45 second messages it reached the web on 9 of 11 and ran it needlessly on 1 of 28. For the
//  clock or the user's chats it dropped the other half of a two-part message ("what's the date, and who's on tonight?"),
//  never for the web. The searches it wrote read as well as Apple's on 36 real questions. (Kev's Mac, 2026-12-28)
//
//  Through the app's code a pick takes 0.39 s (36 real questions; 1.4 s for the first, which reads the instructions), against
//  about 2.2 s for Apple's in the app.
//
//  The wording was tuned on the 236. Don't change it unmeasured: the scripts' method is in the PR.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-28, Confidence 0.8 (picks, not answers, were measured). Prior: none (new file).

import Foundation
import M1K3Agent
import M1K3Inference

private enum Arrival<Other: Sendable> {
    case lil(ToolPick?), other(Other)
}

enum LilPick {
    /// Longer than this is pasted text: slow to read, and never measured.
    static let longestMessage = 500

    /// The picker's own rules, what Lil needs told besides, and the menu.
    static func instructions(menu: String, followUp: Bool) -> String {
        [
            ToolDispatch.pickerInstructions,
            "What you remember is out of date. Anything that can have changed needs web_search, even when you think you know "
                + "it: who holds a job or a title now, who won, who is playing, the newest version or model of something, a "
                + "price, a score, opening hours, the weather.",
            "What the user and you said, decided or agreed in earlier chats is recent_activity. What is written in their "
                + "documents, notes or recordings, like a contract or a spec, is search_knowledge.",
            "If the message plainly asks for two separate things that each need a different tool (the weather and my "
                + "calendar), reply with one word: both.",
            followUp ? ToolDispatch.saidBeforeInstructions : nil,
            "Reply with one line and nothing else: the tool's name, then for a search or lookup a colon and the query. "
                + "Examples of the shape: \"calendar_peek\", \"web_search: weather Galway tomorrow\", \"none\".",
            menu,
        ].compactMap(\.self).joined(separator: "\n\n")
    }

    /// The pick in a line that names one web tool on the menu and what to ask it, or nil.
    static func webPick(_ line: String?, menu: String) -> ToolPick? {
        guard let first = line?.split(whereSeparator: \.isNewline).first, let colon = first.firstIndex(of: ":") else { return nil }
        let edges = CharacterSet.whitespaces.union(CharacterSet(charactersIn: "\"`*"))
        let tool = first[..<colon].trimmingCharacters(in: edges)
        let query = first[first.index(after: colon)...].trimmingCharacters(in: edges)
        let onMenu = menu.split(separator: "\n").compactMap { $0.split(separator: ":").first.map(String.init) }
        guard ToolDispatch.webSourced.contains(tool), onMenu.contains(tool), !query.isEmpty,
              // Two tools in one line are two picks: Apple's schema has room for both.
              !ToolDispatch.menuLines.keys.contains(where: query.contains),
              tool != "fetch_page" || query.contains(".")
        else { return nil }
        return ToolPick(tool: tool, query: query)
    }

    /// Lil's web pick for a message, or nil.
    static func pick(with brain: any OneLineAnswering, question: String, menu: String, before: String?) async -> ToolPick? {
        guard question.count <= longestMessage else { return nil }
        let line = await brain.oneLine(
            instructions: instructions(menu: menu, followUp: before != nil),
            message: ToolDispatch.pickerMessage(question, before: before)
        )
        return webPick(line, menu: menu)
    }

    /// Whichever is of use first: `lil`'s pick when it makes one, else `other`'s answer. Both start now, so a message only
    /// `other` can place waits no longer than before. The one not needed is stopped, and not waited for.
    /// An `other` that failed (`useful`) isn't an answer: Apple's model fails at once where it is off, and Lil's pick is
    /// then the only one there is.
    static func race<Other: Sendable>(
        lil: @escaping @Sendable () async -> ToolPick?, other: @escaping @Sendable () async -> Other,
        useful: @Sendable (Other) -> Bool = { _ in true }
    ) async -> (lil: ToolPick?, other: Other?) {
        let (arrivals, arrive) = AsyncStream.makeStream(of: Arrival<Other>.self)
        let first = Task { arrive.yield(.lil(await lil())) }
        let second = Task { arrive.yield(.other(await other())) }
        return await withTaskCancellationHandler {
            var failed: Other?
            var lilIsDone = false
            for await arrival in arrivals {
                switch arrival {
                case .lil(nil):
                    lilIsDone = true
                    if let failed { return (nil, failed) }
                case let .lil(pick):
                    second.cancel()
                    return (pick, nil)
                case let .other(answer) where !useful(answer) && !lilIsDone:
                    failed = answer
                case let .other(answer):
                    first.cancel()
                    return (nil, answer)
                }
            }
            return (nil, nil)
        } onCancel: {
            first.cancel()
            second.cancel()
            arrive.finish()
        }
    }
}
