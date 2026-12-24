//
//  LiteRTSendBudgetTests.swift
//  M1K3LiteRTTests
//
//  The check before every LiteRT send (ADR 0013, owed list): what the prompt takes of the window, what is left for
//  the answer, and when to refuse. LiteRT allocates its window up front and nothing slides, so past it a send fails.
//
//  Signed: Kev + Claude Code, 2026-12-24, Confidence 0.9 (pure). Prior: none (new file).
//

@testable import M1K3LiteRT
import Testing

struct LiteRTSendBudgetTests {
    @Test("an ordinary prompt keeps the whole answer cap")
    func ordinaryPromptKeepsTheCap() throws {
        #expect(try LiteRTSendBudget.answerTokens(promptTokens: 4359, images: 0, cap: 4096, window: 16384) == 4096)
    }

    @Test("a prompt that crowds the window gets the room that is left, never more")
    func crowdedPromptIsCappedToTheRoom() throws {
        let answer = try LiteRTSendBudget.answerTokens(promptTokens: 14000, images: 0, cap: 4096, window: 16384)
        #expect(answer == 16384 - 14000 - LiteRTSendBudget.slack)
        #expect(14000 + answer < 16384)
    }

    @Test("each image is counted: the render shows one placeholder, the window holds up to 276 more")
    func imagesAreCounted() throws {
        let without = try LiteRTSendBudget.answerTokens(promptTokens: 14000, images: 0, cap: 4096, window: 16384)
        let with = try LiteRTSendBudget.answerTokens(promptTokens: 14000, images: 3, cap: 4096, window: 16384)
        #expect(without - with == 3 * LiteRTSendBudget.tokensPerImage)
        #expect(LiteRTSendBudget.tokensPerImage >= 276)
    }

    @Test("a prompt with no room for a useful answer is refused by name, with the numbers")
    func overLongPromptIsRefused() {
        #expect(throws: LiteRTContextTooLong(promptTokens: 16200, window: 16384)) {
            try LiteRTSendBudget.answerTokens(promptTokens: 16200, images: 0, cap: 4096, window: 16384)
        }
        #expect(throws: LiteRTContextTooLong.self) {
            try LiteRTSendBudget.answerTokens(promptTokens: 40000, images: 0, cap: 4096, window: 16384)
        }
    }

    @Test("a small cap is not a reason to refuse: only the room is")
    func aSmallCapStillFits() throws {
        #expect(try LiteRTSendBudget.answerTokens(promptTokens: 16200, images: 0, cap: 32, window: 16384) == 32)
    }
}
