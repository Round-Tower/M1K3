//
//  PlainSumTests.swift
//  M1K3ChatTests
//
//  A message that is only a sum gets the exact answer; anything else goes to the brain.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-29, Confidence 0.9 (pure). Prior: none (new file).

@testable import M1K3Chat
import Testing

struct PlainSumTests {
    @Test("a sum is worked out exactly", arguments: [
        ("what's 15% of 80?", "15% of 80 is **12**."),
        ("What is 15 percent of 80", "15% of 80 is **12**."),
        ("7.5% of 1,200", "7.5% of 1200 is **90**."),
        ("20% of $45", "20% of $45 is **$9**."),
        ("10% of $45", "10% of $45 is **$4.50**."),
        ("what's 12.5% of €9.90?", "12.5% of €9.90 is about **€1.24**."),
        ("12 x 7", "12 times 7 is **84**."),
        ("what's 12x7?", "12 times 7 is **84**."),
        ("what is 23 + 58?", "23 plus 58 is **81**."),
        ("calculate 144 / 12", "144 divided by 12 is **12**."),
        ("10 / 3 =", "10 divided by 3 is about **3.3333**."),
        ("2 + 3 * 4", "2 plus 3 times 4 is **14**."),
        ("100 - 30 - 20 =", "100 minus 30 minus 20 is **50**."),
        ("0.1 + 0.2", "0.1 plus 0.2 is **0.3**."),
        ("what's 6 times 7", "6 times 7 is **42**."),
        ("99 divided by 9", "99 divided by 9 is **11**."),
        ("what's 5 - 8?", "5 minus 8 is **−3**."),
        ("1000000 * 3", "1,000,000 times 3 is **3,000,000**."),
        ("what's 1 / 3 * 3?", "1 divided by 3 times 3 is **1**."),
        ("2025 + 1", "2025 plus 1 is **2026**."),
    ])
    func sums(_ message: String, _ answer: String) {
        #expect(PlainSum.answer(message) == answer)
    }

    @Test("anything that is not only a sum is left alone", arguments: [
        "24/7", "9/11", "what's 9/11?", "2026-12-29", "12-07", "555-1234", "80", "15%", "what's 80?", "1/2",
        "15% of my salary", "what's 15% of 80 and why?", "is 15% of 80 more than 10?", "10 / 0", "3,5 + 1", "1,20 + 1",
        "12 x", "x + 2 = 5", "a 15% tip on 80", "", "?", "+", "what is love", "5 apples + 3 apples", "192.168.0.1", "1.2.3 + 4",
        // Bare, these are somebody's hours, a score, a range, years, a date, a phone number, a car, a screen.
        "9 - 5", "3 - 2", "10 - 20", "2019 – 2023", "what's 2019 – 2023?", "29 / 12 / 2026", "086 - 123 - 4567", "4x4", "2x4",
        "1920x1080", "0x10", "what's 0x10?", "what's 086 - 123?",
        // Half of Europe's thousands, and answers too small to show.
        "1.200 + 300", "0.001 * 0.01", "1% of $0.10",
        "99999999999999999999999999 * 99999999999999999999999999",
    ])
    func notSums(_ message: String) {
        #expect(PlainSum.answer(message) == nil)
    }

    @Test("a pasted page of numbers is not worked through")
    func longTextIsLeftAlone() {
        #expect(PlainSum.answer(Array(repeating: "12", count: 400).joined(separator: " + ")) == nil)
    }
}
