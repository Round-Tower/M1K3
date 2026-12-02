//
//  AvatarControllerTests.swift
//  M1K3AvatarTests
//
//  Signed: Kev + claude-opus-5-5, 2026-10-01, Confidence 0.85, Prior: none (new file)
//

import M1K3Avatar
import Testing

/// An emotion set on purpose (the MCP `speak` emotion) must outlive the
/// activity changes inside the turn; derived emotions must not.
@MainActor
struct AvatarControllerTests {
    @Test("an explicit emotion survives setActivity within the turn")
    func explicitEmotionSurvives() {
        let avatar = AvatarController()
        avatar.setEmotion(.love)
        avatar.setActivity(.speaking)
        #expect(avatar.state == AvatarState(emotion: .love, activity: .speaking))
        avatar.setActivity(.generating)
        #expect(avatar.state.emotion == .love)
    }

    @Test("without an explicit emotion, activity derives one as before")
    func derivedEmotionStillFollowsActivity() {
        let avatar = AvatarController()
        avatar.setActivity(.generating)
        #expect(avatar.state.emotion == .excited)
        avatar.setActivity(.speaking)
        #expect(avatar.state.emotion == .happy)
    }

    @Test("resetToIdle clears the explicit emotion")
    func resetClears() {
        let avatar = AvatarController()
        avatar.setEmotion(.sad)
        avatar.resetToIdle()
        #expect(avatar.state == .idle)
        avatar.setActivity(.speaking)
        #expect(avatar.state.emotion == .happy)
    }

    @Test("the error activity always shows its own distress and drops any explicit emotion")
    func errorWins() {
        let avatar = AvatarController()
        avatar.setEmotion(.happy)
        avatar.setActivity(.error)
        #expect(avatar.state == .error)
        avatar.setActivity(.thinking)
        #expect(avatar.state.emotion == .thinking) // the stale happy didn't come back
    }

    /// A beat that has had its moment (the brain-arrival jump) lets go without stopping what M1K3 is doing: a turn
    /// that started inside the beat's hold keeps its activity and gets its own derived emotion back.
    @Test("clearEmotion drops the explicit emotion and keeps the activity")
    func clearEmotionKeepsActivity() {
        let avatar = AvatarController()
        avatar.setEmotion(.excited)
        avatar.setActivity(.thinking)
        #expect(avatar.state.emotion == .excited)
        avatar.clearEmotion()
        #expect(avatar.state == AvatarState.fromActivity(.thinking))
        avatar.resetToIdle()
        avatar.setEmotion(.excited)
        avatar.clearEmotion()
        #expect(avatar.state == .idle)
    }
}
