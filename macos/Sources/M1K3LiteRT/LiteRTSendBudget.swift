//
//  LiteRTSendBudget.swift
//  M1K3LiteRT
//
//  How much of the window a send may use. LiteRT allocates the whole window when a conversation opens and nothing
//  slides out of it: v0.20.1 refuses an over-long prompt before prefill, and an answer that reaches the end fails
//  part way. So M1K3 counts first (ADR 0013, owed list): the answer is capped to the room that is left, and a prompt
//  that leaves no useful room is refused with a typed error.
//
//  Lil's own budget fits the standard window already (8,000 history + 3,000 fixed prompt + a 4,096 answer = 15,096 of
//  16,384), so this is the net under tool results, long pastes and images, not a second budget.
//
//  Signed: Kev + Claude Code, 2026-12-24, Confidence 0.85. Prior: none (new file).
//  Context: the image cost is the 12-17 A/B's own log (251–276 KV tokens past the render, `window/sends.tsv`);
//  `slack` and `smallestAnswer` are my picks, not measured.
//

/// The conversation doesn't fit a LiteRT brain's window with room for an answer.
public struct LiteRTContextTooLong: Error, Equatable, CustomStringConvertible, Sendable {
    /// What the prompt takes, images included.
    public let promptTokens: Int
    public let window: Int

    public init(promptTokens: Int, window: Int) {
        self.promptTokens = promptTokens
        self.window = window
    }

    public var description: String {
        "context too long for LiteRT: \(promptTokens) prompt tokens in a window of \(window)"
    }
}

enum LiteRTSendBudget {
    /// What one image adds past the placeholder the render shows (251–276 measured), rounded up.
    static let tokensPerImage = 280
    /// Kept clear: turn markers and the BOS LiteRT adds, which the render's count can be a few tokens off.
    static let slack = 32
    /// Less room than this is no answer: refuse. (An answer held to more than this can still be cut: the
    /// `litert send` line's `answerCap` says when one was.)
    static let smallestAnswer = 256

    /// The answer cap for a send whose render is `promptTokens` long and carries `images`.
    static func answerTokens(promptTokens: Int, images: Int, cap: Int, window: Int) throws -> Int {
        let prompt = promptTokens + images * tokensPerImage
        let room = window - prompt - slack
        guard room >= min(cap, smallestAnswer) else {
            throw LiteRTContextTooLong(promptTokens: prompt, window: window)
        }
        return min(cap, room)
    }
}
