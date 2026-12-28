//
//  AgentRAGResponder+Provenance.swift
//  M1K3Chat
//
//  Deterministic source provenance for agent answers — the "Web sources:" and
//  "Wikipedia sources:" blocks. URLs are lifted from the tool observations in
//  the reasoning trace, never the model, so a grounded answer carries a real
//  citation that can't be hallucinated. Extracted from AgentRAGResponder to
//  keep that type under the type-body length ceiling.
//
//  Signed: Kev + claude-opus-4-8, 2026-06-14, Confidence 0.9, Prior: Unknown
//  (webSourcesBlock + WebSourceExtractor originate in the web-tool work;
//  factSources added 2026-06-14.)
//  Review: Kev + claude-opus-5-6, 2026-12-28 — one link per site, the page that was read first (one site filled all three, Kev's
//  football chats), and an address in a page's, title's or snippet's own words is no longer a source. Confidence 0.9.

import Foundation
import M1K3Agent

extension AgentRAGResponder {
    /// Deterministic provenance for web answers — extracted from the trace,
    /// not the model, so it can't be hallucinated.
    static func webSourcesBlock(for result: AgentResult) -> String {
        guard result.toolsUsed.contains("web_search") else { return "" }
        // A site the fact lookup already cites is not listed again.
        let cited = Set(FactSourceExtractor.urls(from: result.reasoningTrace).map(WebSourceExtractor.site))
        let urls = WebSourceExtractor.sources(from: result.reasoningTrace).filter { !cited.contains(WebSourceExtractor.site($0)) }
        guard !urls.isEmpty else { return "" }
        let lines = urls.prefix(3).map { "• \($0)" }.joined(separator: "\n")
        return "\n\nWeb sources:\n\(lines)"
    }

    /// Deterministic provenance for lookup_fact answers — the Wikipedia URL is
    /// lifted from the tool observation's `Source:` line, never the model, so a
    /// Wikipedia-grounded answer carries a real citation. Failed lookups have no
    /// Source line and so contribute nothing (no phantom citation).
    static func factSourcesBlock(for result: AgentResult) -> String {
        guard result.toolsUsed.contains("lookup_fact") else { return "" }
        let urls = FactSourceExtractor.urls(from: result.reasoningTrace)
        guard !urls.isEmpty else { return "" }
        let lines = urls.prefix(3).map { "• \($0)" }.joined(separator: "\n")
        return "\n\nWikipedia sources:\n\(lines)"
    }
}

/// Pulls the result URLs out of web_search observations ("Title — https://…").
enum WebSourceExtractor {
    /// WebSearchTool's line between its result list and the page it read.
    private static let pageMark = "\n\nPage content from "

    /// The addresses to show: the page that was read, then the other results, one per site.
    static func sources(from trace: [ReasoningStep]) -> [String] {
        let listed = urls(from: trace)
        let read = trace.compactMap(pageRead).filter(listed.contains)
        var sites = Set<String>()
        return (read + listed).filter { sites.insert(site($0)).inserted }
    }

    /// The page the search went on to read, from the first mark only: a later one is the page's own words.
    private static func pageRead(in step: ReasoningStep) -> String? {
        guard step.action?.hasPrefix("web_search(") == true, let observation = step.observation,
              let mark = observation.range(of: pageMark)
        else { return nil }
        return String(observation[mark.upperBound...].prefix { !$0.isWhitespace }).trimmedOfTrailingPunctuation()
    }

    static func site(_ address: String) -> String {
        guard let host = URL(string: address)?.host()?.lowercased() else { return address }
        return host.hasPrefix("www.") ? String(host.dropFirst(4)) : host
    }

    static func urls(from trace: [ReasoningStep]) -> [String] {
        var seen = Set<String>()
        var ordered: [String] = []
        for step in trace where step.action?.hasPrefix("web_search(") == true {
            guard let observation = step.observation else { continue }
            // Only the numbered lines of the result list, and the address that ends each: a page, a title or a snippet can
            // write "— https://…" too.
            let list = observation.range(of: pageMark).map { observation[..<$0.lowerBound] } ?? observation[...]
            for match in list.matches(of: /(?m)^\d+\. .*— (https?:\/\/\S+)$/) {
                // \S+ greedily eats sentence punctuation after the URL
                // ("… — https://example.com/page." captures the dot) — trim
                // trailing punctuation that is never meaningful at a URL end.
                let url = String(match.1).trimmedOfTrailingPunctuation()
                if seen.insert(url).inserted {
                    ordered.append(url)
                }
            }
        }
        return ordered
    }
}

/// Pulls the canonical URL out of lookup_fact observations — the trailing
/// "Source: https://…" line that WikipediaFormatter appends. Only scans
/// lookup_fact steps, so a web_search observation can't leak in here.
enum FactSourceExtractor {
    static func urls(from trace: [ReasoningStep]) -> [String] {
        var seen = Set<String>()
        var ordered: [String] = []
        for step in trace where step.action?.hasPrefix("lookup_fact(") == true {
            guard let observation = step.observation else { continue }
            for match in observation.matches(of: /Source: (https?:\/\/\S+)/) {
                let url = String(match.1).trimmedOfTrailingPunctuation()
                if seen.insert(url).inserted {
                    ordered.append(url)
                }
            }
        }
        return ordered
    }
}

private extension String {
    /// Known trade-off: a URL legitimately ENDING in a balanced `)`/`]`
    /// (Wikipedia "…_(disambiguation)") gets over-trimmed. Acceptable —
    /// sentence punctuation dominates DDG observations, and these are
    /// display/citation URLs, never fetch targets.
    func trimmedOfTrailingPunctuation() -> String {
        var trimmed = Substring(self)
        while let last = trimmed.last, ".,;:)]»'\"".contains(last) {
            trimmed = trimmed.dropLast()
        }
        return String(trimmed)
    }
}
