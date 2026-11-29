//
//  HistoryWindowTests.swift
//  M1K3ChatTests
//
//  The minimal chat memory: a tightly capped replay of recent turns rendered
//  into the grounding prompt. Caps are the contract — history replay grows
//  prefill, which fights the TTFT work, so the window must stay small.
//
//  Signed: Kev + claude-fable-5, 2026-06-10, Confidence 0.85, Prior: Unknown
//  Review: Kev + claude-opus-5-5, 2026-10-17 — the earlier-user trace (#626): user turns the window evicts
//  leave their own words above the replay, within `earlierUserChars`; zero keeps every caller byte-identical.
//

import Foundation
@testable import M1K3Chat
import Testing

struct HistoryWindowTests {
    @Test("no history renders nothing")
    func emptyIsNil() {
        #expect(HistoryWindow.render([]) == nil)
    }

    @Test("turns render in order with role labels")
    func rendersInOrder() {
        let block = HistoryWindow.render([
            ChatTurn(role: .user, text: "What's the weather in Galway?"),
            ChatTurn(role: .assistant, text: "18°C and cloudy."),
        ])
        let text = block ?? ""
        #expect(text.contains("CONVERSATION SO FAR"))
        let userIndex = text.range(of: "USER: What's the weather in Galway?")
        let assistantIndex = text.range(of: "M1K3: 18°C and cloudy.")
        #expect(userIndex != nil)
        #expect(assistantIndex != nil)
        if let userIndex, let assistantIndex {
            #expect(userIndex.lowerBound < assistantIndex.lowerBound)
        }
    }

    @Test("only the most recent turns survive the turn-count ceiling")
    func capsTurnCount() {
        // More turns than the ceiling, each tiny (so the total-char budget can't
        // bite first) — the turn ceiling is what trims. The `END` delimiter keeps
        // "Q1END" from being a substring of "Q10END".
        let n = HistoryWindow.maxTurns + 5
        let turns = (1 ... n).map { ChatTurn(role: .user, text: "Q\($0)END") }
        let text = HistoryWindow.render(turns) ?? ""
        #expect(!text.contains("Q1END")) // oldest dropped
        #expect(text.contains("Q\(n)END")) // newest kept
        #expect(text.components(separatedBy: "USER:").count - 1 == HistoryWindow.maxTurns)
    }

    @Test("the total-char budget keeps newest turns whole and drops the oldest")
    func totalBudgetFillsNewestFirst() {
        // Each turn ~1000 chars (under the per-turn cap, so untruncated). With a
        // ~8K budget only the newest handful fit, even though the turn ceiling
        // would allow all 16 — the budget is the real governor on prefill.
        let big = String(repeating: "x", count: 1000)
        // Bracketed markers so "[1]" can't be a substring of "[11]"/"[16]".
        let turns = (1 ... 16).map { ChatTurn(role: .user, text: "[\($0)]" + big) }
        let text = HistoryWindow.render(turns) ?? ""
        #expect(text.count <= HistoryWindow.maxTotalChars) // header + separators are counted in-budget
        #expect(text.contains("[16]")) // newest survives whole
        #expect(!text.contains("[1]")) // oldest dropped by the budget
    }

    @Test("the most recent turn is never dropped, even against the budget")
    func mostRecentAlwaysKept() {
        // Per-turn cap < total budget, so one turn always fits — guard the invariant.
        let turns = (1 ... 20).map { _ in ChatTurn(role: .assistant, text: String(repeating: "y", count: 2000)) }
        let text = HistoryWindow.render(turns) ?? ""
        #expect(text.contains("M1K3:")) // at least the newest rendered
        #expect(text.contains("…")) // truncated to the per-turn cap
    }

    @Test("a normal-length answer survives intact (no more 400-char mangling)")
    func normalAnswerSurvivesIntact() {
        // ~600 chars: over the OLD 400 cap, under the new per-turn cap → kept whole.
        // This is the "expand on your third point" fix — M1K3's own answer is no
        // longer chopped before the follow-up sees it.
        // ≈623 chars, no trailing space (the per-turn trim would strip it).
        let answer = Array(repeating: "A clear, useful sentence.", count: 24).joined(separator: " ")
        let text = HistoryWindow.render([
            ChatTurn(role: .user, text: "explain it"),
            ChatTurn(role: .assistant, text: answer),
        ]) ?? ""
        #expect(text.contains(answer)) // whole answer present
        #expect(!text.contains("…")) // not truncated
    }

    @Test("turns longer than the per-turn cap truncate with an ellipsis")
    func truncatesLongTurns() {
        let long = String(repeating: "word ", count: 600) // 3000 chars > per-turn cap
        let text = HistoryWindow.render([ChatTurn(role: .assistant, text: long)]) ?? ""
        #expect(text.count < long.count)
        #expect(text.contains("…"))
    }

    @Test("the default budget reproduces the shipped constants byte-for-byte")
    func defaultBudgetMatchesConstants() {
        #expect(HistoryWindow.Budget.default.totalChars == HistoryWindow.maxTotalChars)
        #expect(HistoryWindow.Budget.default.perTurnChars == HistoryWindow.maxCharsPerTurn)
        #expect(HistoryWindow.Budget.default.maxTurns == HistoryWindow.maxTurns)
        let turns = [
            ChatTurn(role: .user, text: "hi"),
            ChatTurn(role: .assistant, text: "hello"),
        ]
        #expect(HistoryWindow.render(turns) == HistoryWindow.render(turns, budget: .default))
    }

    @Test("an injected budget scales the window — wider keeps more, tighter keeps less")
    func injectedBudgetScales() {
        // 30 turns of ~500 chars each. A wide budget keeps far more total than a tight one.
        let turns = (1 ... 30).map { ChatTurn(role: .user, text: "[\($0)]" + String(repeating: "z", count: 500)) }
        let wide = HistoryWindow.render(turns, budget: .init(totalChars: 12000, perTurnChars: 1500, maxTurns: 40)) ?? ""
        let tight = HistoryWindow.render(turns, budget: .init(totalChars: 2000, perTurnChars: 1500, maxTurns: 40)) ?? ""
        #expect(wide.count > tight.count)
        #expect(wide.count <= 12000) // bounded by the injected total, header counted
        #expect(tight.count <= 2000)
        #expect(wide.contains("[30]")) // both keep the newest
        #expect(tight.contains("[30]"))
    }

    @Test("with per-turn headroom for the header the block never exceeds totalChars (the rotating-KV clamp invariant)")
    func renderHonoursHardBound() {
        // HistoryBudgetPolicy's real budgets keep perTurn (≤1500) far below
        // total (thousands), so header + label + one capped line always fit:
        // even the unconditional newest turn can't push the block over the cap.
        // ZERO slack here — header and separators are counted in-budget.
        let turns = (1 ... 20).map { _ in ChatTurn(role: .assistant, text: String(repeating: "q", count: 4000)) }
        let budget = HistoryWindow.Budget(totalChars: 3000, perTurnChars: 2900, maxTurns: 16)
        let text = HistoryWindow.render(turns, budget: budget) ?? ""
        #expect(text.count <= budget.totalChars)
    }

    @Test("whitespace-only turns are skipped")
    func skipsEmptyTurns() {
        #expect(HistoryWindow.render([ChatTurn(role: .assistant, text: "  \n ")]) == nil)
    }

    // MARK: - The earlier-user trace (#626)

    private static let fact = "My sister Rachel is coming to stay, and she's allergic to cats."
    /// Six exchanges; the user's second turn holds the fact a later follow-up asks for.
    private let chat: [ChatTurn] = (1 ... 6).flatMap { n in
        [
            ChatTurn(role: .user, text: n == 2 ? Self.fact : "Question \(n)?"),
            ChatTurn(role: .assistant, text: "Answer \(n). " + String(repeating: "a", count: 300)),
        ]
    }

    private func budget(earlier: Int) -> HistoryWindow.Budget {
        HistoryWindow.Budget(totalChars: 4000, perTurnChars: 1500, maxTurns: 4, earlierUserChars: earlier)
    }

    /// The trace: everything from the header up to the first kept USER line.
    private func trace(_ text: String) -> String {
        let kept = text.range(of: "\nUSER: ")?.lowerBound ?? text.endIndex
        return String(text[..<kept])
    }

    @Test("with no earlier allowance an evicted turn leaves nothing (today's window, byte for byte)")
    func earlierOffIsToday() {
        let off = HistoryWindow.render(chat, budget: budget(earlier: 0)) ?? ""
        let threeField = HistoryWindow.Budget(totalChars: 4000, perTurnChars: 1500, maxTurns: 4)
        let legacy = HistoryWindow.render(chat, budget: threeField) ?? ""
        #expect(off == legacy)
        #expect(!off.contains("Rachel"))
        #expect(!off.contains(HistoryWindow.earlierLabel))
    }

    @Test("evicted user turns open the replay in their own words, oldest first; evicted answers leave nothing")
    func evictedUserTurnsLeaveATrace() {
        let text = HistoryWindow.render(chat, budget: budget(earlier: 1000)) ?? ""
        let earlier = trace(text)
        #expect(text.hasPrefix("CONVERSATION SO FAR"))
        #expect(earlier.contains(HistoryWindow.earlierLabel + "My sister Rachel is coming to stay"))
        #expect(earlier.contains(HistoryWindow.earlierElision))
        // maxTurns 4 keeps exchanges 5 and 6, so exchanges 1–4 are evicted: their user lines are traced in order…
        let order = ["Question 1?", "Rachel", "Question 4?"].map { earlier.range(of: $0)?.lowerBound }
        #expect(order.allSatisfy { $0 != nil })
        let found = order.compactMap(\.self)
        #expect(found == found.sorted())
        // …none of the evicted answers come with them, and the kept window is today's.
        #expect(!earlier.contains("Answer"))
        let legacy = HistoryWindow.render(chat, budget: budget(earlier: 0)) ?? ""
        #expect(text.hasSuffix(String(legacy.dropFirst(HistoryWindow.header.count))))
    }

    @Test("turns cut by the turn ceiling (not just the char budget) reach the trace")
    func turnCeilingEvictionsAreTraced() {
        let long = (1 ... 10).flatMap { n in
            [ChatTurn(role: .user, text: "Fact \(n)."), ChatTurn(role: .assistant, text: "ok")]
        }
        let ceiling = HistoryWindow.Budget(totalChars: 8000, perTurnChars: 1500, maxTurns: 8, earlierUserChars: 600)
        let earlier = trace(HistoryWindow.render(long, budget: ceiling) ?? "")
        #expect(earlier.contains("Fact 1."))
        #expect(earlier.contains("Fact 6."))
        #expect(!earlier.contains("Fact 7."))
    }

    @Test("the trace spends at most earlierUserChars, overhead included: the chat's first line, then the newest")
    func earlierHonoursItsBudget() {
        // Room for one line: the chat's first message is pinned (2026-11-29, "what did I ask you first?").
        let tight = budget(earlier: 90)
        let text = HistoryWindow.render(chat, budget: tight) ?? ""
        let earlier = trace(text).dropFirst(HistoryWindow.header.count)
        #expect(earlier.count <= tight.earlierUserChars)
        #expect(earlier.contains(HistoryWindow.earlierFirstLabel + "Question 1?"))
        #expect(!earlier.contains("Question 4?"))
        // Room for two: the first line, then the newest evicted one; the middle drops first.
        let two = trace(HistoryWindow.render(chat, budget: budget(earlier: 125)) ?? "")
        #expect(two.contains(HistoryWindow.earlierFirstLabel + "Question 1?"))
        #expect(two.contains(HistoryWindow.earlierLabel + "Question 4?"))
        #expect(!two.contains("Question 3?"))
        let order = ["Question 1?", "Question 4?"].compactMap { two.range(of: $0)?.lowerBound }
        #expect(order == order.sorted())
    }

    @Test("an opener too long for the allowance leaves no trace, and the replay still renders")
    func openerTooLongForTheTrace() {
        let long = [ChatTurn(role: .user, text: String(repeating: "o", count: 200)), ChatTurn(role: .assistant, text: "ok")]
            + chat.suffix(4)
        let text = HistoryWindow.render(long, budget: budget(earlier: 100)) ?? ""
        #expect(text.hasPrefix(HistoryWindow.header))
        #expect(!text.contains(HistoryWindow.earlierElision))
        #expect(text.contains("USER: Question 5?"))
    }

    /// Kev's iPhone soak, 2026-11-29: "What did I ask you first in this chat?" came ten turns in, after the
    /// 16-turn window had dropped the opener, and LFM3 named the first question it could see. The trace now
    /// keeps the chat's first user message, labelled as the first, whatever else it has room for.
    @Test("the chat's first user message is labelled as the first and survives a long chat")
    func firstMessageIsPinned() {
        let long = (1 ... 40).flatMap { n in
            [ChatTurn(role: .user, text: "Ask \(n)."), ChatTurn(role: .assistant, text: "ok")]
        }
        let window = HistoryWindow.Budget(totalChars: 8000, perTurnChars: 1500, maxTurns: 16, earlierUserChars: 600)
        let earlier = trace(HistoryWindow.render(long, budget: window) ?? "")
        #expect(earlier.contains(HistoryWindow.earlierFirstLabel + "Ask 1."))
        #expect(earlier.contains(HistoryWindow.earlierLabel + "Ask 32."))
        #expect(!earlier.contains(HistoryWindow.earlierLabel + "Ask 1."))
    }

    @Test("a long evicted user turn is cut to the trace's per-line cap")
    func earlierLinesAreCapped() {
        let ramble = ChatTurn(role: .user, text: String(repeating: "w", count: 2000))
        let long = [ramble, ChatTurn(role: .assistant, text: "ok")] + chat.suffix(4)
        let text = HistoryWindow.render(long, budget: budget(earlier: 3000)) ?? ""
        // The ramble is the chat's first message, so it is the pinned opener (2026-11-29).
        #expect(text.contains(HistoryWindow.earlierFirstLabel + "www"))
        #expect(!text.contains(String(repeating: "w", count: HistoryWindow.earlierPerLineChars + 1)))
    }

    @Test("nothing evicted, no trace")
    func noEvictionNoTrace() {
        let text = HistoryWindow.render(Array(chat.suffix(4)), budget: budget(earlier: 1000)) ?? ""
        #expect(!text.contains(HistoryWindow.earlierLabel))
        #expect(!text.contains(HistoryWindow.earlierElision))
    }

    @Test("the whole block stays within totalChars + earlierUserChars (the rotating-KV bound, extended)")
    func earlierKeepsTheHardBound() {
        let turns = (1 ... 40).flatMap { _ in
            [
                ChatTurn(role: .user, text: String(repeating: "u", count: 900)),
                ChatTurn(role: .assistant, text: String(repeating: "q", count: 4000)),
            ]
        }
        let bound = HistoryWindow.Budget(totalChars: 3000, perTurnChars: 2900, maxTurns: 16, earlierUserChars: 1000)
        let text = HistoryWindow.render(turns, budget: bound) ?? ""
        #expect(text.contains(HistoryWindow.earlierLabel))
        #expect(text.count <= bound.totalChars + bound.earlierUserChars)
    }

    @Test("reserving room for images keeps the earlier allowance")
    func imagesKeepTheTrace() {
        let budget = budget(earlier: 600).reservingImages(1)
        #expect(budget.earlierUserChars == 600)
        #expect(budget.perTurnChars <= budget.totalChars)
    }

    @Test("only answers evicted: no trace and no lone elision line")
    func onlyAnswersEvictedNoTrace() {
        let turns = [ChatTurn(role: .assistant, text: "An opening line.")] + chat.suffix(4)
        let text = HistoryWindow.render(turns, budget: budget(earlier: 1000)) ?? ""
        #expect(!text.contains(HistoryWindow.earlierElision))
    }

    @Test("an allowance too small for the elision renders today's block")
    func tinyAllowanceIsToday() {
        let tiny = HistoryWindow.render(chat, budget: budget(earlier: 50)) ?? ""
        #expect(tiny == HistoryWindow.render(chat, budget: budget(earlier: 0)))
    }

    @Test("when the newest turn alone overflows totalChars, the trace adds at most earlierUserChars on top")
    func overflowingNewestTurnPlusTrace() {
        let turns = [
            ChatTurn(role: .user, text: Self.fact),
            ChatTurn(role: .assistant, text: "ok"),
            ChatTurn(role: .user, text: String(repeating: "n", count: 900)),
        ]
        let small = HistoryWindow.Budget(totalChars: 200, perTurnChars: 900, maxTurns: 8, earlierUserChars: 300)
        let traced = HistoryWindow.render(turns, budget: small) ?? ""
        let untraced = HistoryWindow.Budget(totalChars: 200, perTurnChars: 900, maxTurns: 8)
        let plain = HistoryWindow.render(turns, budget: untraced) ?? ""
        #expect(traced.contains("Rachel"))
        #expect(traced.count <= plain.count + small.earlierUserChars)
    }

    // MARK: - Block eviction (2026-10-26, design doc §2a)

    private static func tiny(_ n: Int) -> [ChatTurn] {
        (1 ... n).map { ChatTurn(role: $0.isMultiple(of: 2) ? .assistant : .user, text: "T\($0)END") }
    }

    private static func firstKept(_ text: String) -> String? {
        text.components(separatedBy: "\n").dropFirst().first
    }

    @Test("a block of one is today's window, byte for byte")
    func blockOfOneIsIdentity() {
        let turns = Self.tiny(HistoryWindow.maxTurns + 7)
        let block1 = HistoryWindow.Budget(
            totalChars: 8000, perTurnChars: 1500, maxTurns: HistoryWindow.maxTurns, evictionBlockTurns: 1
        )
        #expect(HistoryWindow.render(turns, budget: block1) == HistoryWindow.render(turns))
        #expect(HistoryWindow.Budget.default.evictionBlockTurns == 1)
    }

    @Test("the window's start is a multiple of the block, so consecutive renders share it")
    func startSnapsToTheBlock() {
        // 16 kept of n: today's start is n − 16, moving one turn per turn. With a block of 6 the
        // start rounds UP to the next multiple of 6 (dropping up to five more of the oldest), so
        // n = 17…22 all start at turn 7 and n = 23…28 at turn 13: a prefix the KV cache can keep.
        let budget = HistoryWindow.Budget(totalChars: 8000, perTurnChars: 1500, maxTurns: 16, evictionBlockTurns: 6)
        for n in 17 ... 22 {
            let text = HistoryWindow.render(Self.tiny(n), budget: budget) ?? ""
            #expect(Self.firstKept(text) == "USER: T7END", "n=\(n)")
            #expect(text.contains("T\(n)END"))
            #expect(!text.contains("T6END"))
        }
        for n in 23 ... 28 {
            let text = HistoryWindow.render(Self.tiny(n), budget: budget) ?? ""
            #expect(Self.firstKept(text) == "USER: T13END", "n=\(n)")
        }
        // Never more than the ceiling: the last render of a block keeps exactly maxTurns.
        let full = HistoryWindow.render(Self.tiny(22), budget: budget) ?? ""
        #expect(full.components(separatedBy: "\n").count - 1 == 16)
    }

    @Test("the char budget's cut snaps to the block too")
    func charBudgetCutSnaps() {
        // Each line is "USER: xxxxxxxxxxEND" ≈ 19 chars; ~200 chars of budget keeps about eight.
        let turns = (1 ... 30).map { ChatTurn(role: .user, text: "x\(String(repeating: "x", count: 9))END\($0)") }
        let plain = HistoryWindow.Budget(totalChars: 220, perTurnChars: 100, maxTurns: 40)
        let blocked = HistoryWindow.Budget(totalChars: 220, perTurnChars: 100, maxTurns: 40, evictionBlockTurns: 6)
        let p = HistoryWindow.render(turns, budget: plain) ?? ""
        let b = HistoryWindow.render(turns, budget: blocked) ?? ""
        let pKept = p.components(separatedBy: "\n").count - 1
        let bKept = b.components(separatedBy: "\n").count - 1
        #expect(bKept <= pKept)
        #expect((30 - bKept).isMultiple(of: 6))
        #expect(b.count <= blocked.totalChars) // the snap only ever keeps fewer: the bound holds
        #expect(b.hasSuffix("END30"))
    }

    @Test("the newest turn always survives the snap")
    func newestSurvivesTheSnap() {
        // Seven turns, a two-turn ceiling: today's start is 5; snapped to 6 keeps just T7. A snap
        // that would pass the newest turn clamps to it.
        let budget = HistoryWindow.Budget(totalChars: 8000, perTurnChars: 1500, maxTurns: 2, evictionBlockTurns: 6)
        let text = HistoryWindow.render(Self.tiny(7), budget: budget) ?? ""
        #expect(text.components(separatedBy: "\n").count - 1 == 1)
        #expect(text.contains("T7END"))
        let one = HistoryWindow.render(Self.tiny(1), budget: budget) ?? ""
        #expect(one.contains("T1END"))
        // A block wider than the ceiling clamps to it (and an absurd argv value can't overflow the snap).
        let eight = HistoryWindow.Budget(totalChars: 8000, perTurnChars: 1500, maxTurns: 1, evictionBlockTurns: 8)
        #expect(eight.evictionBlockTurns == 1)
        let huge = HistoryWindow.Budget(totalChars: 1, perTurnChars: 1, maxTurns: 16, evictionBlockTurns: .max)
        #expect(huge.evictionBlockTurns == 16)
    }

    @Test("never more than the sliding window keeps, and always its newest suffix (Big's hard bound rides on this)")
    func neverMoreThanSliding() {
        // Mixed lengths, an odd block and the orphan guard in play: over every prefix length, the blocked
        // render keeps a newest-suffix of what the sliding render keeps — the same lines, fewer of them.
        let turns = (1 ... 40).map { i in
            ChatTurn(
                role: i.isMultiple(of: 2) ? .assistant : .user,
                text: String(repeating: "m", count: i * 53 % 700 + 10) + " END\(i)"
            )
        }
        for block in [5, 6, 7] {
            let blocked = HistoryWindow.Budget(
                totalChars: 3000, perTurnChars: 800, maxTurns: 12, evictionBlockTurns: block
            )
            let plain = HistoryWindow.Budget(totalChars: 3000, perTurnChars: 800, maxTurns: 12)
            for n in 1 ... 40 {
                let some = Array(turns.prefix(n))
                let b = (HistoryWindow.render(some, budget: blocked) ?? "").components(separatedBy: "\n").dropFirst()
                let p = (HistoryWindow.render(some, budget: plain) ?? "").components(separatedBy: "\n").dropFirst()
                #expect(b.count <= p.count, "block \(block) n=\(n)")
                #expect(Array(b) == Array(p.suffix(b.count)), "block \(block) n=\(n): not a newest-suffix")
                // The snap drops at most `block` (block − 1 plus the orphan) and never past half; or it is skipped.
                #expect(b.count >= max(p.count - block, (p.count + 1) / 2), "block \(block) n=\(n): dropped too much")
                let opensOnUser = b.first?.hasPrefix("USER: ") == true
                #expect(opensOnUser || b.count == p.count, "block \(block) n=\(n): orphaned opener")
            }
        }
    }

    @Test("turns the snap drops are evicted turns: their user lines join the earlier-user trace")
    func snappedTurnsAreTraced() {
        let budget = HistoryWindow.Budget(
            totalChars: 8000, perTurnChars: 1500, maxTurns: 16, evictionBlockTurns: 6, earlierUserChars: 400
        )
        let text = HistoryWindow.render(Self.tiny(18), budget: budget) ?? ""
        // Start snapped from 2 to 6: T3 and T5 (user turns) were dropped by the snap, not the ceiling.
        #expect(text.contains("USER (earlier): T5END"))
        #expect(text.contains("USER (earlier): T3END"))
        #expect(text.contains(HistoryWindow.earlierFirstLabel + "T1END"), "the chat's first line is pinned (2026-11-29)")
        #expect(!text.contains("USER: T5END"))
    }

    @Test("an orphaned opener drops with its question: the window never opens on M1K3's answer")
    func orphanedOpenerDrops() {
        // An unanswered user turn (T3 has no reply) flips the parity: multiples of 6 then land on an
        // assistant turn. The snap drops one more, so the oldest kept line is a USER line.
        var turns: [ChatTurn] = []
        for i in 1 ... 20 {
            if i == 3 { turns.append(ChatTurn(role: .user, text: "T3END")); continue }
            turns.append(ChatTurn(role: i.isMultiple(of: 2) ? .user : .assistant, text: "T\(i)END"))
        }
        let budget = HistoryWindow.Budget(totalChars: 8000, perTurnChars: 1500, maxTurns: 16, evictionBlockTurns: 6)
        let text = HistoryWindow.render(turns, budget: budget) ?? ""
        #expect(Self.firstKept(text)?.hasPrefix("USER: ") == true)
        #expect(Self.firstKept(text) == "USER: T8END")
    }

    @Test("a snap that would halve a char-limited window is skipped: today's slide instead")
    func halvingSnapIsSkipped() {
        // ~20-char lines under a budget that keeps about five: a block of 6 could cut five to one.
        let turns = (1 ... 30).map { ChatTurn(role: .user, text: "x\(String(repeating: "x", count: 9))END\($0)") }
        let blocked = HistoryWindow.Budget(totalChars: 160, perTurnChars: 100, maxTurns: 40, evictionBlockTurns: 6)
        let plain = HistoryWindow.Budget(totalChars: 160, perTurnChars: 100, maxTurns: 40)
        var guarded = 0, snapped = 0
        for n in 20 ... 30 {
            let some = Array(turns.prefix(n))
            let b = (HistoryWindow.render(some, budget: blocked) ?? "").components(separatedBy: "\n").count - 1
            let p = (HistoryWindow.render(some, budget: plain) ?? "").components(separatedBy: "\n").count - 1
            // What the unguarded snap would keep (all user turns, so no orphan guard): either the guard
            // fired (kept == plain) or the snap did (kept == the unguarded count), never anything else.
            let unguarded = n - min((n - p + 5) / 6 * 6, n - 1)
            if unguarded < (p + 1) / 2 {
                #expect(b == p, "n=\(n): the guard should have kept today's \(p), got \(b)")
                guarded += 1
            } else {
                #expect(b == unguarded, "n=\(n): the snap should have kept \(unguarded), got \(b)")
                snapped += 1
            }
        }
        #expect(guarded > 0 && snapped > 0) // both branches on the range
    }

    @Test("with the start held, a render is a prefix of the next: what the KV tail reuses")
    func blockedRendersSharePrefixes() {
        // Mixed lengths under a char-limited window. Sliding (block 1) shares a prefix only while the
        // window is not yet full; the block shares one on most messages after that.
        let turns = (1 ... 44).map { i in
            ChatTurn(
                role: i.isMultiple(of: 2) ? .assistant : .user,
                text: String(repeating: "w", count: i * 37 % 400 + 20) + " END\(i)"
            )
        }
        func shared(_ block: Int) -> Int {
            let budget = HistoryWindow.Budget(
                totalChars: 2500, perTurnChars: 1500, maxTurns: 16, evictionBlockTurns: block
            )
            var count = 0
            for n in stride(from: 14, through: 42, by: 2) {
                let a = HistoryWindow.render(Array(turns.prefix(n)), budget: budget) ?? ""
                let b = HistoryWindow.render(Array(turns.prefix(n + 2)), budget: budget) ?? ""
                if b.hasPrefix(a) { count += 1 }
            }
            return count
        }
        let sliding = shared(1)
        let blocked = shared(6)
        #expect(blocked > sliding)
        #expect(blocked >= 7, "\(blocked) of 15 pairs shared a prefix") // about two in three
    }

    @Test("minimumKeptTurns: the ceiling less a block, the ceiling itself at block one")
    func minimumKept() {
        #expect(HistoryWindow.Budget.default.minimumKeptTurns == HistoryWindow.maxTurns)
        let six = HistoryWindow.Budget(totalChars: 8000, perTurnChars: 1500, maxTurns: 16, evictionBlockTurns: 6)
        #expect(six.minimumKeptTurns == 10)
        // Never fewer than the window keeps: the orphan guard and the snap together drop at most block turns.
        for n in 17 ... 40 {
            let kept = (HistoryWindow.render(Self.tiny(n), budget: six) ?? "").components(separatedBy: "\n").count - 1
            #expect(kept >= six.minimumKeptTurns, "n=\(n) kept \(kept)")
        }
        let tiny = HistoryWindow.Budget(totalChars: 8000, perTurnChars: 1500, maxTurns: 2, evictionBlockTurns: 6)
        #expect(tiny.minimumKeptTurns == 1)
    }
}
