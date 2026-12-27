//
//  MemoryPocketBeatTests.swift
//  M1K3AvatarTests
//
//  Contract tests for `MemoryPocketBeat` (#721): caption normalisation/caps on
//  own writes, and structural privacy on visitor writes.
//
//  Signed: Kev + antigravity, 2026-12-27, Confidence 0.9, Prior: Unknown
//

import M1K3Avatar
import Testing

struct MemoryPocketBeatTests {
    @Test("own-conversation beats tidy and truncate captions")
    func ownCaptionsTrimAndTruncate() {
        let short = MemoryPocketBeat.own(id: 1, title: "  Lives   in\nCork ")
        #expect(short.isOwnConversation)
        #expect(short.visibleCaption == "Lives in Cork")

        let blank = MemoryPocketBeat.own(id: 2, title: "   \n\t  ")
        #expect(blank.visibleCaption == nil)

        let longTitle = String(repeating: "a", count: MemoryPocketBeat.maxCaptionLength + 12)
        let capped = MemoryPocketBeat.own(id: 3, title: longTitle)
        let visible = capped.visibleCaption
        #expect(visible?.count == MemoryPocketBeat.maxCaptionLength)
        #expect(visible?.hasSuffix("…") == true)
    }

    @Test("visitor beats structurally hold no caption or text")
    func visitorBeatHasNoText() {
        let visitor = MemoryPocketBeat.visitor(id: 7)
        #expect(!visitor.isOwnConversation)
        #expect(visitor.visibleCaption == nil)

        for child in Mirror(reflecting: visitor).children {
            if let text = child.value as? String {
                Issue.record("visitor beat must never store string content, found \(text)")
            }
        }
    }
}
