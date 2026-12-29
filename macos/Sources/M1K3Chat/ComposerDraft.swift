//
//  ComposerDraft.swift
//  M1K3Chat
//
//  The words in the message box, held outside the window that shows them.
//
//  As `@State` on the chat window, every key press described the whole window again, and AppKit rebuilt the toolbar and
//  its menus each time: 76% of a main thread that was 77% busy while Kev typed (2026-12-28). The window holds this and
//  reads nothing from it. The box reads `text`; the send button and the backdrop read `hasWords` and `isEmpty`, which
//  change on the first letter and the last, not on the ones between.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-28, Confidence 0.9. Prior: none (new file).
//

import Foundation
import Observation

@MainActor
@Observable
public final class ComposerDraft {
    /// Read this in the box itself, or in an action. In any other body it brings every key press with it.
    public var text = "" {
        didSet {
            // Written only on a flip: a write of the same value is not promised to stay quiet on every toolchain.
            if isEmpty != text.isEmpty { isEmpty = text.isEmpty }
            let words = !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            if hasWords != words { hasWords = words }
        }
    }

    public private(set) var isEmpty = true
    /// More than spaces: there is something to send.
    public private(set) var hasWords = false

    public init() {}

    /// The words, for sending; the box is left empty.
    public func take() -> String {
        defer { text = "" }
        return text
    }

    /// A send that could not start hands its words back, unless something new was typed.
    public func giveBack(_ words: String) {
        if isEmpty { text = words }
    }

    /// Dictated words, after whatever is already there.
    public func append(_ words: String) {
        text = isEmpty ? words : "\(text) \(words)"
    }
}
