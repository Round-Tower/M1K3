//
//  AvatarControllerTests.swift
//  M1K3AvatarTests
//
//  Signed: Kev + claude-opus-5-5, 2026-10-01, Confidence 0.85, Prior: none (new file)
//  Review: Kev + antigravity, 2026-12-27 — #721 adds unit tests for pocketing beats, monotonic IDs,
//  structural privacy of visitor beats, and overlapping/bulk visit lifecycle. Confidence 0.85.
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

    @Test("own memory beats carry captions while visitor beats stay text-free and auto-expire")
    func memoryPocketBeatsAndAutoExpiry() async throws {
        let avatar = AvatarController()
        var sounds = 0
        avatar.onPocket = { sounds += 1 }

        avatar.noteOwnMemoryPocketed(title: "Lives in Cork", duration: 0.04)
        let firstID = avatar.pocketBeat?.id
        #expect(avatar.pocketBeat?.visibleCaption == "Lives in Cork")
        #expect(sounds == 1)

        avatar.noteVisitorMemoryPocketed(duration: 0.15)
        let visitorID = avatar.pocketBeat?.id
        #expect(visitorID != firstID)
        #expect(avatar.pocketBeat?.isOwnConversation == false)
        #expect(avatar.pocketBeat?.visibleCaption == nil)
        #expect(sounds == 2)

        // After the superseded first beat's deadline, the newer visitor beat survives.
        try await Task.sleep(for: .milliseconds(70))
        #expect(avatar.pocketBeat?.id == visitorID)

        // After the visitor beat's deadline, it clears automatically.
        try await Task.sleep(for: .milliseconds(130))
        #expect(avatar.pocketBeat == nil)
    }

    @Test("overlapping beginVisit / endVisit keeps presence alive until the final visit ends")
    func visitorVisitLifecycle() {
        let avatar = AvatarController()
        #expect(!avatar.hasActiveVisitor)

        let first = avatar.beginVisit(seed: 11, clientLabel: "Claude Code")
        let second = avatar.beginVisit(seed: 22, clientLabel: "Paired Phone")
        #expect(avatar.hasActiveVisitor)
        #expect(avatar.visitorPresence.activeCount == 2)
        #expect(avatar.visitorPresence.seed == 22)
        #expect(avatar.visitorPresence.clientLabel == "Paired Phone")

        avatar.endVisit(second)
        #expect(avatar.hasActiveVisitor)
        #expect(avatar.visitorPresence.activeCount == 1)
        #expect(avatar.visitorPresence.seed == 11)
        #expect(avatar.visitorPresence.clientLabel == "Claude Code")

        avatar.endVisit(first)
        #expect(!avatar.hasActiveVisitor)
        #expect(avatar.visitorPresence.activeCount == 0)
        #expect(avatar.visitorPresence.clientLabel == nil)

        // Overlapping labeled + anonymous visits keep seed and clientLabel paired cleanly;
        // endVisit(0) is a reserved sentinel no-op.
        let labeled = avatar.beginVisit(seed: 101, clientLabel: "Claude Code")
        let anonymous = avatar.beginVisit(seed: 202, clientLabel: nil)
        #expect(avatar.visitorPresence.seed == 101)
        #expect(avatar.visitorPresence.clientLabel == "Claude Code")
        avatar.endVisit(0)
        #expect(avatar.visitorPresence.activeCount == 2)
        avatar.endVisit(labeled)
        avatar.endVisit(anonymous)
        #expect(!avatar.hasActiveVisitor)

        _ = avatar.beginVisit(seed: 33, clientLabel: "Another")
        avatar.endAllVisits()
        #expect(!avatar.hasActiveVisitor)
    }

    @Test("noteMemoryPocketed fails closed on visitor/unknown provenances")
    func noteMemoryPocketedProvenance() {
        let avatar = AvatarController()
        avatar.noteMemoryPocketed(provenance: "intent:remember", title: "Prefers dark mode")
        #expect(avatar.pocketBeat?.visibleCaption == "Prefers dark mode")

        avatar.noteMemoryPocketed(provenance: "mcp:remember", title: "Hidden MCP secret")
        #expect(avatar.pocketBeat?.isOwnConversation == false)
        #expect(avatar.pocketBeat?.visibleCaption == nil)

        avatar.noteMemoryPocketed(provenance: "future:unknown", title: "Hidden unknown secret")
        #expect(avatar.pocketBeat?.isOwnConversation == false)
        #expect(avatar.pocketBeat?.visibleCaption == nil)
    }
}
