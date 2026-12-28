//
//  SharedRead.swift
//  M1K3MLX
//
//  The place a prompt was read up to, kept for one more use (`SharedReading`). `split` finds that place in tokens, because
//  a cut in the text needn't fall on a token; the slot holds the caches as they stood there.
//
//  One place, used once: the turn that takes it writes into it. It is only ever handed to a prompt that starts with
//  exactly the tokens it holds, so a stale one is never answered from, only replaced or dropped.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-28, Confidence 0.85. Prior: none (new file).

import Foundation
import MLXLMCommon

enum SharedRead {
    /// Lil under its own persona, and not switched off: what the cut was measured on.
    static func applies(modelID: String, instructions: String?, enabled: Bool) -> Bool {
        enabled && instructions == nil && modelID == "mlx-community/Qwen3.5-4B-MLX-4bit"
    }

    /// How many tokens the check and the answer share, or nil when there is nothing past the persona to share.
    static func split(check: [Int], answer: [Int], seed: [Int]) -> Int? {
        guard check.starts(with: seed), answer.starts(with: seed) else { return nil }
        let shared = zip(check, answer).prefix { $0 == $1 }.count
        // Both must have something left to read: a generation needs a last token to go on from.
        return shared > seed.count && shared < check.count && shared < answer.count ? shared : nil
    }

    /// The argv kill switch and A/B arm: `M1K3 -sharedLookupRead NO`.
    static func isEnabled(
        arguments: [String: Any] = UserDefaults.standard.volatileDomain(forName: UserDefaults.argumentDomain)
    ) -> Bool {
        guard let raw = arguments["sharedLookupRead"] as? String else { return true }
        return !["no", "0", "false", "off"].contains(raw.lowercased())
    }
}

/// `@unchecked Sendable`: one lock guards the slot, and a snapshot leaves it for good when taken (`PersonaPrefixCache` has
/// the same wall with `KVCache` and `Mutex`).
final class SharedReadSlot: @unchecked Sendable {
    private let lock = NSLock()
    private var held: PersonaPrefixSnapshot?
    private var round = 0

    /// Starts a reading: drops the last one, and gives the number to hand back with this one.
    func begin() -> Int {
        lock.lock()
        defer { lock.unlock() }
        held = nil
        round += 1
        return round
    }

    /// Kept only if nothing has started or been dropped since `begin`: a stop, a brain swap or a deep dive that lands while
    /// the page is being read must not find it back in memory afterwards.
    func keep(_ snapshot: PersonaPrefixSnapshot, from round: Int) {
        lock.lock()
        defer { lock.unlock() }
        guard round == self.round else { return }
        held = snapshot
    }

    /// The kept place, when `full` starts with exactly its tokens and goes on past them. Anything else leaves it there: a
    /// title written between the check and the answer must not cost the answer its reading.
    func take(for full: [Int]) -> PersonaPrefixSnapshot? {
        lock.lock()
        defer { lock.unlock() }
        guard let held, SeededPlainTurn.plan(seed: held.tokenIDs, full: full, seedIsExact: held.exact) != .fresh else {
            return nil
        }
        self.held = nil
        return held
    }

    func invalidate() {
        _ = begin()
    }
}
