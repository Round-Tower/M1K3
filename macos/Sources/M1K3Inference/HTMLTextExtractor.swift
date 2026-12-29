//
//  HTMLTextExtractor.swift
//  M1K3Inference
//
//  Pure HTML → readable text. Moved here unchanged from M1K3AgentTools/FetchPageTool.swift
//  (its history and reviews live in that file's header: the quote-aware tag, the possessive
//  one-pass strip, the byte cap) so the read route (`ReadSanitizer`: a file or a paste handed to
//  M1K3 to read) can clean markup without linking the agent tools.
//
//  Signed: Kev + claude-opus-5.5, 2026-11-14 (the move only), Confidence 0.9: the code and its
//  tests moved verbatim; only the access level of four members changed.
//  Prior: FetchPageTool.swift (Kev + claude-fable-5, 2026-06-10, and its reviews through 2026-10-28)
//  Review: Kev + claude-opus-5-6, 2026-12-27 — `<select>` is dropped whole: a menu of choices ran 5,400 characters ahead of ESPN's fixtures. Confidence 0.9.
//  Review: Kev + claude-opus-5-6, 2026-12-27 — labels side by side get a space between them. Confidence 0.85.
//  Review: Kev + claude-opus-5-6, 2026-12-29 — however deep they are nested (`TagJoin`, which takes the tags out now). "24LELeinster 7"
//  read as the wrong score. Confidence 0.85: how it scored is in that file.

import Foundation

/// Pure HTML → readable text: drop head/script/style/comments, turn block
/// boundaries into line breaks, strip tags, decode entities, tidy whitespace.
public enum HTMLTextExtractor {
    /// One tag: `<` then a letter, `/`, `!` or `?` (so "3 < 4" is text), up to the first `>` outside a
    /// quoted value. Wikipedia's data-mw JSON sits in single quotes and leaves `>` unescaped; `<[^>]+>`
    /// ended the tag there and the JSON read as the page (2026-10-27). A value is quoted only after `=`,
    /// tried first, so a stray apostrophe (`alt=Kev's`) is one character, and a quoted value stops at `<`,
    /// so a quote left open ends at the next tag rather than swallowing the page. The loop is possessive
    /// over runs: it never backtracks, so an unclosed tag at the end of a page costs one pass, not every
    /// way to split its quotes (the pre-push review's 40 attributes would have taken days), and a long
    /// unquoted value is one step, not one stack frame a character. Nothing in a tag may be `<`, so a
    /// tag that never closes ends at the next one: a megabyte of `<a ` with no `>` is one pass, not a
    /// rescan to the end from every `<` (#740's second review).
    static let tag = #"<[A-Za-z/!?](?:=\s*"[^"<]*"|=\s*'[^'<]*'|[^>"'=<]+|["'=])*+>"#

    /// `tag`, compiled once: a page has tens of thousands.
    // swiftlint:disable:next force_try
    static let tagExpression = try! NSRegularExpression(pattern: tag)

    /// The most HTML any page read looks at, in UTF-8 bytes. The text a model sees is the page's top (a
    /// few thousand characters), so a megabyte reaches it on any real page. Bytes, not Characters: one
    /// grapheme cluster can carry any number of combining marks, and the regex passes count UTF-16 units,
    /// which never outnumber the bytes. Applied inside `text(from:)` and `PageBrief`'s title and meta
    /// reads, so every road in (fetch_page, the search deepen, open_link, MCP's open_link) is capped.
    public static let maxHTMLBytes = 1_000_000

    public static func bounded(_ html: String) -> String {
        guard html.utf8.count > maxHTMLBytes else { return html }
        // Lossy on purpose: the cut can split a character, which decodes to U+FFFD at the very end.
        // swiftlint:disable:next optional_data_string_conversion
        return String(decoding: html.utf8.prefix(maxHTMLBytes), as: UTF8.self)
    }

    /// Elements dropped whole: an opener and its closer, both matched without regard to case. A `word`
    /// opener must end at a word boundary, so `<head` never takes `<header>` (or `<script` a `<scripts>`).
    struct DroppedPair {
        let open: String
        let close: String
        var word = true
    }

    static let droppedPairs: [DroppedPair] = [
        DroppedPair(open: "<script", close: "</script>"),
        DroppedPair(open: "<style", close: "</style>"),
        DroppedPair(open: "<head", close: "</head>"),
        // Page chrome eats the output cap before content starts (seen live).
        DroppedPair(open: "<nav", close: "</nav>"),
        DroppedPair(open: "<header", close: "</header>"),
        DroppedPair(open: "<footer", close: "</footer>"),
        // A drop-down's choices are not the page: ESPN's 223 leagues ran 5,400 characters on one line, ahead of the day's
        // games, and the read is cut long before that (2026-12-27).
        DroppedPair(open: "<select", close: "</select>"),
        DroppedPair(open: "<!--", close: "-->", word: false),
    ]

    public static func text(from html: String) -> String {
        var work = bounded(html)
        for pair in droppedPairs {
            work = droppingPairs(in: work, open: pair.open, close: pair.close, word: pair.word)
        }
        // Block boundaries → newlines; td/th too, so adjacent cells don't run together.
        work = work.replacingOccurrences(
            of: "(?i)</(p|div|h[1-6]|li|tr|td|th|section|article|ul|ol|table)>|<br[^<>]*>",
            with: "\n",
            options: .regularExpression
        )
        // Two boxes side by side are two words (`TagJoin`): "24" and "Leinster" came out as "24LELeinster".
        work = TagJoin.strip(work, tag: tagExpression)
        work = decodeEntities(work)
        let lines = work
            .components(separatedBy: "\n")
            .map(tidied)
            .filter { !$0.isEmpty }
        return lines.joined(separator: "\n")
    }

    /// One line with its runs of spaces closed up.
    static func tidied(_ line: String) -> String {
        line.replacingOccurrences(of: "[ \\t]+", with: " ", options: .regularExpression).trimmingCharacters(in: .whitespaces)
    }

    /// Each opener through its closer becomes one space, in one pass. The lazy regex this replaces
    /// (`<script\\b.*?</script>`) rescanned to the end from every opener when the closer never came. Here
    /// an opener with no closer ends the pass: no later opener could close either, so the rest stays
    /// for the tag strip, exactly as the regex left it.
    static func droppingPairs(in text: String, open: String, close: String, word: Bool) -> String {
        let source = NSString(string: text)
        let output = NSMutableString()
        var cursor = 0
        var searchFrom = 0
        while searchFrom < source.length {
            let opener = source.range(
                of: open, options: .caseInsensitive,
                range: NSRange(location: searchFrom, length: source.length - searchFrom)
            )
            guard opener.location != NSNotFound else { break }
            let afterOpen = NSMaxRange(opener)
            // "-" too: a custom element (`<select-menu>`) is not the element it starts like.
            if word, afterOpen < source.length,
               isWordUnit(source.character(at: afterOpen)) || source.character(at: afterOpen) == UInt16(UInt8(ascii: "-"))
            {
                searchFrom = afterOpen
                continue
            }
            let closer = source.range(
                of: close, options: .caseInsensitive,
                range: NSRange(location: afterOpen, length: source.length - afterOpen)
            )
            guard closer.location != NSNotFound else { break }
            output.append(source.substring(with: NSRange(location: cursor, length: opener.location - cursor)))
            output.append(" ")
            cursor = NSMaxRange(closer)
            searchFrom = cursor
        }
        output.append(source.substring(from: cursor))
        return output as String
    }

    /// `\\b`'s word side for one UTF-16 unit: a letter, digit or underscore.
    private static func isWordUnit(_ unit: unichar) -> Bool {
        guard let scalar = Unicode.Scalar(unit) else { return false }
        return scalar == "_" || CharacterSet.alphanumerics.contains(scalar)
    }

    /// Every character reference as its character, in one pass, so a literal "&amp;mdash;" is never decoded twice.
    /// One nobody knows stays as it was written.
    public static func decodeEntities(_ text: String) -> String {
        guard text.contains("&") else { return text }
        return text.replacing(/&(#?[A-Za-z0-9]{1,10});/) { match in character(match.1) ?? String(match.0) }
    }

    /// What one reference stands for, given what is between its "&" and ";".
    static func character(_ reference: Substring) -> String? {
        if reference.hasPrefix("#") {
            let digits = reference.dropFirst()
            let code = digits.first?.lowercased() == "x" ? UInt32(digits.dropFirst(), radix: 16) : UInt32(digits)
            return code.flatMap(Unicode.Scalar.init).map { String(Character($0)) }
        }
        if let known = named[String(reference)] { return known }
        // "eacute": a letter and the mark over it.
        guard let letter = reference.first, let mark = accents[String(reference.dropFirst())] else { return nil }
        return (String(letter) + mark).precomposedStringWithCanonicalMapping
    }

    private static let named = [
        "nbsp": " ", "quot": "\"", "lt": "<", "gt": ">", "apos": "'", "amp": "&",
        "mdash": "—", "ndash": "–", "hellip": "…", "deg": "°", "middot": "·", "bull": "•",
        "trade": "™", "copy": "©", "reg": "®", "euro": "€", "pound": "£", "times": "×",
        "rsquo": "'", "lsquo": "'", "rdquo": "\"", "ldquo": "\"",
        "szlig": "ß", "oslash": "ø", "Oslash": "Ø", "aelig": "æ", "AElig": "Æ",
    ]

    /// The combining mark each named accent puts over its letter.
    private static let accents = [
        "acute": "\u{301}", "grave": "\u{300}", "circ": "\u{302}", "uml": "\u{308}", "tilde": "\u{303}", "cedil": "\u{327}",
        "ring": "\u{30A}", "caron": "\u{30C}",
    ]
}
