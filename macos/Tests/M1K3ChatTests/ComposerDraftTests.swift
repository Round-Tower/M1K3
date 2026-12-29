//
//  ComposerDraftTests.swift
//  M1K3ChatTests
//
//  What a key press is allowed to wake: the box that shows the words, and nothing that only asks whether there are any.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-28, Confidence 0.9. Prior: none (new file).
//

import Foundation
@testable import M1K3Chat
import Observation
import Testing

@MainActor
struct ComposerDraftTests {
    /// How many of `edits` woke someone who had read `reading`, re-reading after each wake as a view body does.
    private func wakes(_ draft: ComposerDraft, _ reading: @escaping @MainActor (ComposerDraft) -> Void, edits: [String]) -> Int {
        final class Flag: @unchecked Sendable { var up = false }
        var count = 0
        for edit in edits {
            let flag = Flag()
            withObservationTracking { reading(draft) } onChange: { flag.up = true }
            draft.text = edit
            if flag.up { count += 1 }
        }
        return count
    }

    @Test("a key press wakes the box, not the send button or the backdrop: they hear the first letter and the last")
    func onlyTheBoxHearsEveryKey() {
        let line = ["h", "he", "hel", "hell", "hello", "hell", ""]
        #expect(wakes(ComposerDraft(), { _ = $0.text }, edits: line) == 7)
        #expect(wakes(ComposerDraft(), { _ = $0.isEmpty }, edits: line) == 2)
        #expect(wakes(ComposerDraft(), { _ = $0.hasWords }, edits: line) == 2)
    }

    @Test("spaces and new lines are something typed, but nothing to send",
          arguments: [("", true, false), (" ", false, false), ("\n \n", false, false), (" hi ", false, true)])
    func spacesAreNotWords(_ text: String, _ isEmpty: Bool, _ hasWords: Bool) {
        let draft = ComposerDraft()
        draft.text = text
        #expect(draft.isEmpty == isEmpty)
        #expect(draft.hasWords == hasWords)
    }

    @Test("taking the words hands them over and leaves the box empty")
    func takeEmptiesTheBox() {
        let draft = ComposerDraft()
        draft.text = "hello"
        #expect(draft.take() == "hello")
        #expect(draft.text.isEmpty && draft.isEmpty && !draft.hasWords)
    }

    @Test("words handed back never land on top of new ones")
    func giveBackOnlyIntoAnEmptyBox() {
        let draft = ComposerDraft()
        draft.giveBack("first")
        #expect(draft.text == "first")
        draft.text = "typed since"
        draft.giveBack("first")
        #expect(draft.text == "typed since")
    }

    @Test("dictated words join what is already typed")
    func dictationJoins() {
        let draft = ComposerDraft()
        draft.append("bring a coat")
        #expect(draft.text == "bring a coat")
        draft.append("and a hat")
        #expect(draft.text == "bring a coat and a hat")
    }
}
