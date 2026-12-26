//
//  ChatEvalSelectionTests.swift
//  M1K3EvalTests
//
//  Signed: Kev + claude-opus-5-6, 2026-12-26, Confidence 0.9, Prior: none (new file)
//

@testable import M1K3Eval
import Testing

struct ChatEvalSelectionTests {
    @Test("no filter is every fixture; kinds narrow it; ids narrow it further and never reach outside the kinds")
    func selection() {
        #expect(ChatEvalFixtures.selected(kinds: nil).count == ChatEvalFixtures.all.count)
        #expect(ChatEvalFixtures.selected(kinds: [.language]).allSatisfy { $0.kind == .language })
        #expect(ChatEvalFixtures.selected(kinds: [.language], ids: ["lang-es-leak", "wit-one-liner"]).map(\.id) == ["lang-es-leak"])
        #expect(ChatEvalFixtures.selected(kinds: nil, ids: ["no-such-fixture"]).isEmpty)
    }
}
