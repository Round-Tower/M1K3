//
//  CitedSource.swift
//  M1K3Chat
//
//  The page a spoken answer cited, for "show me that" and the link chip in voice mode (#839).
//  The URLs come from `ChatMessage.citedURLs`: the ones the app's own "Web sources:" /
//  "Wikipedia sources:" block cited, lifted from tool observations and recorded by the responder
//  (AgentRAGResponder.collectedCitedURLs). Block TEXT is never trusted: a turn can run web_search,
//  get no URLs, and have a model (or an injected page) type its own block. A read's answer cites
//  nothing either (its words came from someone else's text).
//
//  The highlight quote is the first double-quoted passage of five words or more in the answer's
//  own prose (a model quoting the page). It may not be on the page; the page then opens without
//  a highlight.
//
//  Signed: Kev + claude-opus-5.5, 2026-11-15, Confidence 0.8 (the quote heuristic is a first cut,
//  tuned only on hand-written cases). Prior: none (new file).
//  Review: Kev + claude-opus-5.5, 2026-11-15 — #839 review: trust `citedURLs`, not block text (forgeable);
//  add `availability` (ready / pending while the sources land / none) and `CitedSourceCache`.
//  Confidence 0.8.
//  Review: Kev + claude-opus-5-6, 2026-12-28 — `prose`: the Mac shows the sources once, as link buttons. Confidence 0.85.
//  Review: Kev + claude-sonnet-5-6, 2026-12-30 — `displayText`: the app's own sources headings are translated
//  where they are drawn. The stored text keeps the English, which voice, the follow-up split and old chats read.
//  Confidence 0.8.

import Foundation

/// The two sources blocks the app appends to an answer (AgentRAGResponder+Provenance).
public enum SourcesKind: String, Sendable {
    case web = "Web"
    case wikipedia = "Wikipedia"

    /// The heading as a person reads it. The stored one is always English.
    public var localisedHeading: String {
        switch self {
        case .web:
            String(localized: "Web sources:", bundle: .module,
                   comment: "Heading over the web addresses under an answer")
        case .wikipedia:
            String(localized: "Wikipedia sources:", bundle: .module,
                   comment: "Heading over the Wikipedia addresses under an answer")
        }
    }
}

public struct CitedSource: Sendable, Equatable {
    public let url: URL
    public let quote: String?

    /// The words a quote needs to count as a passage, not a scare-quote.
    static let minQuoteWords = 5

    /// What "show me that" can do right now.
    public enum Availability: Sendable, Equatable {
        /// The last answer cited this source.
        case ready(CitedSource)
        /// The last answer is still being written and used a tool that cites; its sources land when it finishes.
        case pending
        /// Nothing to put up: the words are an ordinary turn.
        case none
    }

    /// The cited source of the LAST assistant answer, or nil when that answer cited nothing.
    /// An earlier answer's source does not carry over: "show me that" means the one just given.
    public static func lastAnswer(in messages: [ChatMessage]) -> CitedSource? {
        guard let last = messages.last(where: { $0.role == .assistant }) else { return nil }
        return find(in: last)
    }

    public static func availability(in messages: [ChatMessage]) -> Availability {
        guard let last = messages.last(where: { $0.role == .assistant }) else { return .none }
        if case .streaming = last.status {
            let tools = Set(last.toolsUsed ?? [])
            return tools.contains("web_search") || tools.contains("lookup_fact") ? .pending : .none
        }
        return find(in: last).map(Availability.ready) ?? .none
    }

    public static func find(in message: ChatMessage) -> CitedSource? {
        guard let first = urls(in: message).first else { return nil }
        return CitedSource(url: first, quote: quote(in: body(of: message.text)))
    }

    /// Every http(s) URL the app cited for this message, in order.
    public static func urls(in message: ChatMessage) -> [URL] {
        guard message.role == .assistant, !message.isRead else { return [] }
        return (message.citedURLs ?? []).compactMap { raw in
            guard let url = URL(string: raw), let scheme = url.scheme?.lowercased(),
                  scheme == "http" || scheme == "https", url.host != nil
            else { return nil }
            return url
        }
    }

    /// The answer without the app's own sources block, for a view that shows `urls(in:)` as buttons.
    public static func prose(of message: ChatMessage) -> String {
        guard let start = appBlockStart(in: message) else { return message.text }
        let prose = message.text[..<start].trimmingCharacters(in: .whitespacesAndNewlines)
        // An answer that is nothing but its sources shows them, not a blank.
        return prose.isEmpty ? displayText(of: message) : prose
    }

    /// The answer as a view draws it: the app's own headings in the person's language, everything else as stored.
    /// For display only. Copy, share, voice and history read `message.text`.
    public static func displayText(
        of message: ChatMessage, heading: (SourcesKind) -> String = { $0.localisedHeading }
    ) -> String {
        guard let start = appBlockStart(in: message) else { return message.text }
        let block = message.text[start...].replacing(header) { match in
            SourcesKind(rawValue: String(match.output.1)).map(heading) ?? String(match.output.0)
        }
        return String(message.text[..<start]) + String(block)
    }

    /// Where the app's own sources block begins. It counts only when it ends the text and every address in it is
    /// one the app cited; anything else is the answer's own words.
    private static func appBlockStart(in message: ChatMessage) -> String.Index? {
        let cited = Set(urls(in: message).map(\.absoluteString))
        guard !cited.isEmpty else { return nil }
        guard let start = message.text.firstMatch(of: header)?.range.lowerBound else { return nil }
        let isTheApps = message.text[start...].split(whereSeparator: \.isNewline).allSatisfy { line in
            line.hasPrefix("• ") ? cited.contains(String(line.dropFirst(2))) : line.wholeMatch(of: header) != nil
        }
        return isTheApps ? start : nil
    }

    /// Links in the answer that the app didn't cite, less those to a site it did: shown apart from the sources.
    public static func otherLinks(_ links: [URL], in message: ChatMessage) -> [URL] {
        let sites = Set(urls(in: message).map { WebSourceExtractor.site($0.absoluteString) })
        return links.filter { !sites.contains(WebSourceExtractor.site($0.absoluteString)) }
    }

    // MARK: - Quote

    private static var header: Regex<(Substring, Substring)> {
        /(?m)^[ \t]*(Web|Wikipedia) sources:[ \t]*$/
    }

    /// The answer's prose: everything before the sources block.
    private static func body(of text: String) -> String {
        guard let match = text.matches(of: header).last else { return text }
        return String(text[..<match.range.lowerBound])
    }

    private static var quoted: Regex<(Substring, Substring)> {
        /[\u{201C}"]([^\u{201C}\u{201D}"\n]+)[\u{201D}"]/
    }

    private static func quote(in prose: String) -> String? {
        for match in prose.matches(of: quoted) {
            let passage = match.output.1.trimmingCharacters(in: .whitespacesAndNewlines)
            if passage.split(whereSeparator: \.isWhitespace).count >= minQuoteWords { return passage }
        }
        return nil
    }
}

/// Memoises the cited source per FINISHED message id, so a SwiftUI body does not re-parse a message
/// on every pass. A message still streaming is never cached (its sources have not landed).
@MainActor
public final class CitedSourceCache {
    private var found: [UUID: CitedSource?] = [:]

    public init() {}

    public func availability(in messages: [ChatMessage]) -> CitedSource.Availability {
        guard let last = messages.last(where: { $0.role == .assistant }) else { return .none }
        guard case .complete = last.status else { return CitedSource.availability(in: messages) }
        if let hit = found[last.id] { return hit.map(CitedSource.Availability.ready) ?? .none }
        let source = CitedSource.find(in: last)
        found[last.id] = .some(source)
        return source.map(CitedSource.Availability.ready) ?? .none
    }

    /// How many messages are memoised (for tests).
    public var count: Int {
        found.count
    }
}
