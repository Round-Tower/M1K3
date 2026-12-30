//
//  PageOutline.swift
//  M1K3Inference
//
//  A page's text by line, with the one thing the text alone has lost: which lines share a box. A gig listing writes
//  "Demetri Martin / 22 March" as a card, a results page writes "Sunday 27 December" over a list, and as bare lines the two
//  look the same: the date could belong to what is above it or below. `HTMLTextExtractor`'s text, line for line.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-29, Confidence 0.8. The idea and the first version are a challenger's, who found text
//  could not tell the two apart (14 of 25 listings) and boxes could; its text matched the extractor's on 568 of 571 pages.
//  Prior: none (new file).
//

import Foundation

public enum PageOutline {
    public struct Line: Equatable, Sendable {
        public let text: String
        /// How many boxes stay open on the way here from the line before: the fewer, the further apart the two are.
        public let shared: Int

        public init(text: String, shared: Int) {
            self.text = text
            self.shared = shared
        }
    }

    /// Tags with nothing inside, which open no box.
    private static let hollow: Set<String> = [
        "br", "img", "input", "hr", "meta", "link", "source", "wbr", "area", "col", "embed", "param", "track",
    ]
    /// The closers `HTMLTextExtractor` ends a line at.
    private static let lineEnds: Set<String> = [
        "p", "div", "h1", "h2", "h3", "h4", "h5", "h6", "li", "tr", "td", "th", "section", "article", "ul", "ol", "table",
    ]
    /// A line of its own holding a flag and one character from `mark` on carries a number through the tag strip. The flag is picked
    /// afresh for each page, so no page can write one: a page draws its icons from the same private range.
    private static let flags: ClosedRange<UInt32> = 0xE900 ... 0xF8FF
    private static let mark: UInt32 = 0xE100
    private static let deepest = 2000
    /// How far out a closer looks for its opener. A stray one closes nothing.
    private static let reach = 60

    public static func lines(from html: String) -> [Line] {
        var work = HTMLTextExtractor.bounded(html)
        for pair in HTMLTextExtractor.droppedPairs {
            work = HTMLTextExtractor.droppingPairs(in: work, open: pair.open, close: pair.close, word: pair.word)
        }
        let flag = UnicodeScalar(UInt32.random(in: flags)) ?? "\u{E900}"
        let text = HTMLTextExtractor.decodeEntities(TagJoin.strip(marked(work, with: flag), tag: HTMLTextExtractor.tagExpression))
        var lines: [Line] = []
        var shared = Int.max
        for raw in text.components(separatedBy: "\n") {
            let line = HTMLTextExtractor.tidied(raw)
            guard let first = line.unicodeScalars.first else { continue }
            if first == flag, line.unicodeScalars.count == 2, let number = line.unicodeScalars.last?.value,
               number >= mark, number <= mark + UInt32(deepest)
            {
                shared = min(shared, Int(number - mark))
                continue
            }
            lines.append(Line(text: line, shared: shared))
            shared = .max
        }
        return lines
    }

    /// The page with its line breaks in, and before each line how many boxes were still open on the way to it.
    private static func marked(_ page: String, with flag: Unicode.Scalar) -> String {
        let source = page as NSString
        let out = NSMutableString(capacity: source.length)
        let ink = CharacterSet.whitespacesAndNewlines.inverted
        var kept = 0, tagEnd = 0
        var open: [String] = []
        var fewest = 0
        var startsALine = true

        /// The words between two tags.
        func read(to end: Int) {
            guard end > tagEnd else { return }
            let words = NSRange(location: tagEnd, length: end - tagEnd)
            let first = source.rangeOfCharacter(from: ink, range: words).location
            let lead = NSRange(location: tagEnd, length: (first == NSNotFound ? end : first) - tagEnd)
            if source.range(of: "\n", range: lead).location != NSNotFound { startsALine = true }
            guard first != NSNotFound else { return }
            if startsALine, let number = UnicodeScalar(mark + UInt32(min(fewest, deepest))) {
                out.append(source.substring(with: NSRange(location: kept, length: first - kept)))
                out.append("\n\(flag)\(number)\n")
                kept = first
            }
            let last = source.rangeOfCharacter(from: ink, options: .backwards, range: words).location
            startsALine = source.range(of: "\n", range: NSRange(location: last, length: end - last)).location != NSNotFound
            fewest = open.count
        }

        HTMLTextExtractor.tagExpression.enumerateMatches(in: page, range: NSRange(location: 0, length: source.length)) { match, _, _ in
            guard let tag = match?.range else { return }
            read(to: tag.location)
            tagEnd = NSMaxRange(tag)
            let head = source.substring(with: NSRange(location: tag.location + 1, length: min(tag.length - 1, 24))).lowercased()
            let closes = head.hasPrefix("/")
            let name = String(head.dropFirst(closes ? 1 : 0).prefix { $0.isLetter || $0.isNumber || "-:_".contains($0) })
            guard !name.isEmpty else { return }
            if closes {
                if let at = open.suffix(reach).lastIndex(of: name) { open.removeSubrange(at...) }
                fewest = min(fewest, open.count)
            } else if !hollow.contains(name), source.character(at: tagEnd - 2) != UInt16(UInt8(ascii: "/")) {
                open.append(name)
            }
            guard closes ? lineEnds.contains(name) : name == "br" else { return }
            out.append(source.substring(with: NSRange(location: kept, length: tag.location - kept)) + "\n")
            kept = tagEnd
            startsALine = true
        }
        read(to: source.length)
        out.append(source.substring(from: kept))
        return out as String
    }
}
