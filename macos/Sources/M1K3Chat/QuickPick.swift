//
//  QuickPick.swift
//  M1K3Chat
//
//  Which tool a tools-verdict turn wants, read off the vector the turn was already embedded to for retrieval, so it
//  costs one small matrix and no model call. Apple's constrained pick is the wait it saves: a median 3.0 s of a 3.6 s
//  first word on 266 of 482 turns (docs/evals/2026-12-25-lil-auditions), 78 of them to hear "none".
//
//  It sits in front of ToolGroupRouter and Apple's picker and only speaks when sure. Unlike the group head it reads
//  EmbeddingGemma's multilingual vector, not Apple's English one, names the tool itself (no English cue words), and may
//  say `none`. Quiet means the turn goes on exactly as before, so silence costs time and a wrong pick costs an answer:
//    · `web` never speaks. A wrong web pick sends the user's words off the device (#510).
//    · `script` (anything that acts or writes) and `unsure` (two asks in one, a follow-up that needs the chat) never speak.
//    · The user's own words win, in English: a web or now word keeps it from saying `none`, a write word keeps it from
//      a read, and two device words leave the turn to the pickers that can chain. The cue lists are English, so in any
//      other language only the head's own `web`, `script` and `unsure` labels stand guard.
//    · The weights belong to one vector space. Any other embedder's fingerprint is silence.
//
//  Trained by tools/router/train_pick_head.py and scored on blind rounds other models wrote.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-25, Confidence 0.8 (pure and pinned; the training data is synthetic).
//  Prior: none (new file).
//  Review: Kev + claude-opus-5-6, 2026-12-26 — retrained on 6,808 prompts, now with the second message of a chat (it
//  still reads that message alone), puzzles that name times, privacy, prices and transport; the web rule is tighter.
//  Head alone, on 4,480 blind prompts: 1,265 spoken and 24 wrong, was 1,188 and 26; web questions taken 6 of 1,140,
//  was 15. The floors were set on five of those six rounds; the sixth reads 286 spoken, 8 wrong. `bareWhere` added.
//  Confidence 0.85 (synthetic prompts still; second messages have no chateval).

import Foundation

public enum QuickPick {
    /// `weights[i]` and `biases[i]` score `labels[i]`, for vectors of the space `fingerprint` names.
    public struct Head: Sendable {
        public let fingerprint: String
        public let labels: [String]
        public let weights: [[Float]]
        public let biases: [Float]
        public let noneFloor: Float
        public let toolFloor: Float

        public init(
            fingerprint: String, labels: [String], weights: [[Float]], biases: [Float], noneFloor: Float, toolFloor: Float
        ) {
            self.fingerprint = fingerprint
            self.labels = labels
            self.weights = weights
            self.biases = biases
            self.noneFloor = noneFloor
            self.toolFloor = toolFloor
        }

        public static let shipping = Head(
            fingerprint: QuickPickWeights.fingerprint,
            labels: QuickPickWeights.labels,
            weights: QuickPickWeights.weights,
            biases: QuickPickWeights.biases,
            noneFloor: QuickPickWeights.noneFloor,
            toolFloor: QuickPickWeights.toolFloor
        )
    }

    /// The labels that may speak, and the read-only, on-device tool each runs. `none` speaks too.
    static let tools = [
        "datetime": "datetime",
        "battery": "battery_status",
        "system": "system_status",
        "calendar": "calendar_peek",
        "location": "current_location",
        "knowledge": "search_knowledge",
        "activity": "recent_activity",
    ]

    /// The top label and its softmax probability; nil when the vector can't be scored.
    static func read(_ vector: [Float], head: Head) -> (label: String, probability: Float)? {
        guard !head.labels.isEmpty,
              head.weights.count == head.labels.count, head.biases.count == head.labels.count,
              head.weights.allSatisfy({ $0.count == vector.count })
        else { return nil }
        let norm = vector.reduce(0) { $0 + $1 * $1 }.squareRoot()
        guard norm > 0, norm.isFinite else { return nil }
        let logits = zip(head.weights, head.biases).map { row, bias in
            zip(vector, row).reduce(bias) { $0 + $1.0 / norm * $1.1 }
        }
        guard let top = logits.max(), top.isFinite, let index = logits.firstIndex(of: top) else { return nil }
        let probability = 1 / logits.reduce(0) { $0 + exp($1 - top) }
        guard probability.isFinite else { return nil }
        return (head.labels[index], probability)
    }

    /// The pick for this turn, or nil: the group head, Apple's picker or the agent decides, as before.
    public static func pick(
        for question: String, vector: [Float], fingerprint: String, head: Head = .shipping
    ) -> ToolPick? {
        guard fingerprint == head.fingerprint, let reading = read(vector, head: head) else { return nil }
        if reading.label == "none" {
            guard reading.probability >= head.noneFloor, !ToolDispatch.asksForTheWeb(question) else { return nil }
            return ToolPick(tool: ToolPick.noTool, query: "")
        }
        guard let tool = tools[reading.label], reading.probability >= head.toolFloor,
              !ToolGroupRouter.memoryWrite(question), !ToolGroupRouter.schedulesSomething(question),
              !namesTheWeb(question), ToolGroupRouter.deviceTools(question).count < 2
        else { return nil }
        if tool == "current_location", bareWhere(question) { return nil }
        guard tool == "recent_activity" else { return ToolPick(tool: tool, query: "") }
        // The look-back's window rides in the query, and only these words change it from the last week
        // (ActivityWindow.parse). A count ("the last 3 days") is left to the picker that can write one.
        guard !question.contains(where: \.isNumber) else { return nil }
        let day = ["yesterday", "today"].first { ToolGroupRouter.mentions(question, any: [$0]) }
        return ToolPick(tool: tool, query: day ?? "")
    }

    /// "Where?" after "when was Jane Austen born?": the head reads one message, not the chat, and heard "where am I"
    /// (blind round 4). Retrained it reads that at 0.92 under a 0.94 floor, so this is the margin. An English where
    /// that asks about neither the user nor this Mac is about something else.
    static func bareWhere(_ question: String) -> Bool {
        ToolGroupRouter.mentions(question, any: ["where", "wheres"]) && !ToolGroupRouter.mentions(question, any: [
            "am i", "i am", "im", "i m", "are we", "we are", "find me", "my location", "here",
            "mac", "macbook", "imac", "computer", "machine", "laptop", "pc", "device",
        ])
    }

    /// A second ask for the web beside a local one ("my notes and search the web", "the time and the weather"): the
    /// other picker can chain them. Bare time words are left out: "what's on today" is the calendar's.
    static func namesTheWeb(_ question: String) -> Bool {
        ToolDispatch.namesWebAddress(question, suffixes: ToolDispatch.guardSuffixes)
            || ToolGroupRouter.mentions(question, any: ToolDispatch.webAskCues + [
                "weather", "forecast", "rain", "price", "prices", "score", "scores", "news", "traffic",
            ])
    }
}
