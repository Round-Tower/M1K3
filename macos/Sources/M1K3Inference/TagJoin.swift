//
//  TagJoin.swift
//  M1K3Inference
//
//  What a run of tags leaves behind when it is taken out: nothing, or a space. A page draws a name and a score as two boxes
//  side by side, and with the tags gone they were one word: "MUMunster 24LELeinster 7", so Lil read the wrong score
//  (wetalkrugby.com, 2026-12-28). One tag deep was handled before; most sites nest deeper.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-29, Confidence 0.85. The first rules were read off 460 saved replies. On 84 unseen pages (a
//  challenger's, in ten languages) 11 of 518 different joins were wrong, all on one Japanese page; what it still glued there
//  gave the rules for figures, prices and blocks. Before an edit to `splits`, compare both sets' text before and after.
//  Prior: the one-deep rule in HTMLTextExtractor (Kev + claude-opus-5-6, 2026-12-27), which this replaces.
//

import Foundation

enum TagJoin {
    /// Tags that dress part of a word (`<b>F</b><b>ULL</b>`), and so say nothing about where it ends.
    private static let dressing: Set<String> = ["b", "strong", "i", "em", "u", "s", "font", "mark"]
    private static let raised: Set<String> = ["sup", "sub"]
    /// Tags that start a new block, whatever they are inside.
    private static let blocks: Set<String> = [
        "p", "div", "li", "ul", "ol", "dl", "dt", "dd", "table", "tr", "td", "th", "caption", "section", "article", "main", "aside",
        "figure", "figcaption", "summary", "details", "blockquote", "pre", "form", "option", "h1", "h2", "h3", "h4", "h5", "h6", "hr",
    ]
    /// Tags with nothing inside: something was drawn between the two words.
    private static let drawn: Set<String> = ["img", "svg", "input", "picture", "video", "iframe"]

    /// Every tag taken out, in one pass over the text; a run of them between two words leaves a space.
    static func strip(_ html: String, tag: NSRegularExpression) -> String {
        let source = NSString(string: html)
        let output = NSMutableString(capacity: source.length)
        var kept = 0, run: [Substring] = [], runStart = 0
        func close(at end: Int) {
            guard !run.isEmpty else { return }
            output.append(source.substring(with: NSRange(location: kept, length: runStart - kept)))
            if splits(run, before: Side(source, endingAt: runStart), after: Side(source, startingAt: end)) { output.append(" ") }
            run = []
            kept = end
        }
        var end = 0
        tag.enumerateMatches(in: html, range: NSRange(location: 0, length: source.length)) { match, _, _ in
            guard let range = match?.range else { return }
            if range.location != end { close(at: end) }
            if run.isEmpty { runStart = range.location }
            run.append(name(source, range))
            end = NSMaxRange(range)
        }
        close(at: end)
        output.append(source.substring(from: kept))
        return output as String
    }

    /// "span", "/span".
    private static func name(_ source: NSString, _ tag: NSRange) -> Substring {
        let head = source.substring(with: NSRange(location: tag.location + 1, length: min(tag.length - 1, 14))).lowercased()
        let slash = head.hasPrefix("/") ? "/" : ""
        return Substring(slash + head.dropFirst(slash.count).prefix { $0.isLetter || $0.isNumber })
    }

    /// The characters either side of a run.
    private struct Side {
        let near: Character?
        let far: Character?

        init(_ source: NSString, endingAt end: Int) {
            let text = source.substring(with: source.rangeOfComposedCharacterSequences(
                for: NSRange(location: max(0, end - 4), length: min(4, end))
            ))
            near = text.last
            far = text.dropLast().last
        }

        init(_ source: NSString, startingAt start: Int) {
            guard start < source.length else { near = nil; far = nil; return }
            let text = source.substring(with: source.rangeOfComposedCharacterSequences(
                for: NSRange(location: start, length: min(4, source.length - start))
            ))
            near = text.first
            far = text.dropFirst().first
        }
    }

    private static func splits(_ run: [Substring], before: Side, after: Side) -> Bool {
        guard let left = before.near, let right = after.near, !left.isWhitespace, !right.isWhitespace else { return false }
        // `<wbr>` is a page saying "one word, and it may wrap here".
        let names = run.map { $0.drop { $0 == "/" } }
        guard !names.contains("wbr") else { return false }
        if names.contains(where: { blocks.contains(String($0)) }) { return true }
        // Raised and lowered text belongs to its word: "29th", "H2O", a footnote's mark.
        let run = run.filter { !raised.contains(String($0.drop { $0 == "/" })) }
        let boxed = run.contains { !dressing.contains(String($0.drop { $0 == "/" })) }
        if boxed, names.count == run.count, startsAFigure(before, after) { return true }
        if boxed, left == ")", right.isUppercase, sidesBySide(run) { return true }
        // Past here "€" and "." hold what is either side of them together: a price is drawn in pieces.
        guard right.isLetter || right.isNumber else { return false }
        guard left.isLetter || left.isNumber || (right.isLetter && "°%′".contains(left)) else { return false }
        guard boxed else {
            // Bold beside bold: two numbers are two scores ("4", "2"), though "20" and "26" could be a year. Letters may be one word.
            return left.isNumber && right.isNumber && sidesBySide(run)
        }
        if run.contains(where: { drawn.contains(String($0)) }) { return true }
        if sidesBySide(run) {
            // A big first letter alone in its box: "T" and "he", but not "Group A" and "won".
            let alone = before.far.map { ">“\"«‘".contains($0) } ?? true
            return !(alone && left.isUppercase && right.isLowercase)
        }
        // One box inside another ("Leopardstown<span>Ballymaloe"): a new word only where the letters say so.
        return right.isUppercase && (left.isLowercase || left.isNumber)
    }

    /// A number after its label ("fat" "52 g"), or a price or a signed number after anything ("From" "€9.90").
    private static func startsAFigure(_ before: Side, _ after: Side) -> Bool {
        guard let left = before.near, let right = after.near else { return false }
        if right.isNumber { return left.isLowercase && (before.far?.isLowercase ?? false) }
        // Not "-": it is the middle of "14-7".
        return "$€£¥+".contains(right) && (after.far?.isNumber ?? false)
            && (left.isLetter || left.isNumber || "%)€£$".contains(left))
    }

    /// One thing ends and another starts.
    private static func sidesBySide(_ run: [Substring]) -> Bool {
        guard let closer = run.firstIndex(where: { $0.hasPrefix("/") }) else { return false }
        return run[closer...].contains { !$0.hasPrefix("/") }
    }
}
