//
//  PlainSum.swift
//  M1K3Chat
//
//  A message that is only a sum, worked out exactly. M1K3 has no calculator: asked "what's 15% of 80?", Mini
//  looked it up and said "6, according to the U.S. Route 80 reference", twice out of twice
//  (docs/evals/2026-12-29-first-answers.md). A sum has one right answer, so no brain is asked.
//
//  The whole message must be the sum, and it has to look asked. "9 - 5" can be somebody's hours, "3 - 2" a score,
//  "29 / 12 / 2026" a date and "4x4" a car, so those need a cue: "what's", "calculate", a "=" or a "?". A slash or
//  a hyphen counts only with a space on each side, an en dash never (a range), and a leading zero never (a phone
//  number). "1,200" is twelve hundred; "3,5" and "1.200" are left alone, because half of Europe reads them the
//  other way. Decimal arithmetic, so 0.1 + 0.2 is 0.3.
//
//  The answer is in words ("6 times 7 is 42"): the neural voice drops ×, ÷ and = when it reads.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-29, Confidence 0.85 (pinned by PlainSumTests). Prior: none (new file).

import Foundation

public enum PlainSum {
    public static func answer(_ message: String) -> String? {
        guard message.utf8.count <= 120 else { return nil } // a pasted document is not a sum
        var text = message.lowercased().trimmingCharacters(in: .whitespacesAndNewlines)
        var asked = false
        while let last = text.last, "?=. ".contains(last) {
            asked = asked || "?=".contains(last)
            text.removeLast()
        }
        for lead in ["what's ", "what’s ", "whats ", "what is ", "how much is ", "calculate ", "work out "] where text.hasPrefix(lead) {
            text = String(text.dropFirst(lead.count)).trimmingCharacters(in: .whitespaces)
            asked = true
            break
        }
        return percentage(text) ?? chain(text, asked: asked)
    }

    // MARK: - "15% of 80"

    private static func percentage(_ text: String) -> String? {
        guard let match = text.wholeMatch(of: #/([0-9.,]+)\s*(?:%|percent|per cent)\s+of\s+([$€£]?)\s*([0-9.,]+)/#),
              let percent = number(match.1), let whole = number(match.3) else { return nil }
        let currency = String(match.2)
        guard let shown = show(percent * whole / 100, places: currency.isEmpty ? 4 : 2, currency: currency) else { return nil }
        return "\(plain(percent))% of \(currency)\(plain(whole, money: !currency.isEmpty)) is \(shown.exact ? "" : "about ")**\(shown.text)**."
    }

    // MARK: - "2 + 3 * 4"

    private enum Sign: String {
        case times, plus, minus
        case over = "divided by"
    }

    private static func chain(_ text: String, asked: Bool) -> String? {
        var text = text
        var asked = asked
        for (words, sign) in [(" plus ", " + "), (" minus ", " - "), (" times ", " * "), (" multiplied by ", " * "), (" divided by ", " ÷ ")]
            where text.contains(words)
        {
            text = text.replacingOccurrences(of: words, with: sign)
            asked = true
        }
        guard text.wholeMatch(of: #/[0-9.,]+(?:(?:\s*[x×*+]\s*|\s+[-−/÷]\s+)[0-9.,]+)+/#) != nil else { return nil }
        // Bare, only a plus, a star, a ÷ or a spaced x is plainly a sum.
        guard !text.hasPrefix("0x") else { return nil } // a hexadecimal number
        guard asked || text.contains(where: { "+*×÷".contains($0) }) || text.contains(" x ") else { return nil }
        let signs = text.compactMap(sign)
        let numbers = text.split { sign($0) != nil || $0.isWhitespace }.map { number($0) }
        guard numbers.count == signs.count + 1, !numbers.contains(where: { $0 == nil }) else { return nil }
        let values = numbers.compactMap(\.self)

        // Times and divided by first, left to right, then plus and minus.
        var terms = [values[0]]
        for (sign, value) in zip(signs, values.dropFirst()) {
            switch sign {
            case .times: terms[terms.count - 1] *= value
            case .over:
                guard value != 0 else { return nil }
                terms[terms.count - 1] /= value
            case .minus: terms.append(-value)
            case .plus: terms.append(value)
            }
        }
        guard let shown = show(terms.reduce(0, +), places: 4) else { return nil }
        let sum = zip(signs, values.dropFirst()).reduce(plain(values[0])) { "\($0) \($1.0.rawValue) \(plain($1.1))" }
        return "\(sum) is \(shown.exact ? "" : "about ")**\(shown.text)**."
    }

    private static func sign(_ character: Character) -> Sign? {
        switch character {
        case "x", "×", "*": .times
        case "/", "÷": .over
        case "+": .plus
        case "-", "−": .minus
        default: nil
        }
    }

    // MARK: - Numbers

    /// "1,200", "0.5", "80". Nil for "3,5", "1.200", "086", "1.2.3" and anything long enough to lose digits.
    private static func number(_ text: some StringProtocol) -> Decimal? {
        let text = String(text)
        guard text.count <= 16,
              text.wholeMatch(of: #/(?:0|[1-9][0-9]*|[1-9][0-9]{0,2}(?:,[0-9]{3})+)(?:\.[0-9]+)?/#) != nil,
              text.wholeMatch(of: #/[1-9][0-9]{0,2}\.[0-9]{3}/#) == nil else { return nil }
        return Decimal(string: text.replacingOccurrences(of: ",", with: ""), locale: Locale(identifier: "en_US_POSIX"))
    }

    /// Nil when the answer is too big, or so small that it would show as nothing.
    private static func show(_ value: Decimal, places: Int, currency: String = "") -> (text: String, exact: Bool)? {
        guard value.isFinite, abs(value) < 1_000_000_000_000_000 else { return nil }
        var original = value
        var rounded = Decimal()
        NSDecimalRound(&rounded, &original, places, .plain)
        guard rounded != 0 || value == 0 else { return nil }
        // 1 ÷ 3 × 3 comes back a hair under 1.
        let exact = abs(rounded - value) < Decimal(sign: .plus, exponent: -20, significand: 1)
        return ((rounded < 0 ? "−" : "") + currency + plain(abs(rounded), money: !currency.isEmpty), exact)
    }

    /// Grouped with commas from 10,000, so a year stays a year. Money that isn't whole keeps both decimals.
    private static func plain(_ value: Decimal, money: Bool = false) -> String {
        var original = value
        var whole = Decimal()
        NSDecimalRound(&whole, &original, 0, .plain)
        let decimals = money && whole != value ? 2 ... 2 : 0 ... 10
        return value.formatted(
            .number.grouping(value >= 10000 ? .automatic : .never).precision(.fractionLength(decimals)).locale(Locale(identifier: "en_US"))
        )
    }
}
