//
//  WebSearchTool.swift
//  M1K3AgentTools
//
//  DuckDuckGo web search behind the AgentTool seam. Instant Answer API first
//  (clean JSON, but empty for most natural queries), then the lite HTML
//  endpoint as the real workhorse. Chosen empirically 2026-06-09: the classic
//  html.duckduckgo.com GET serves a bot-challenge ("anomaly") page to
//  non-browser clients, while lite.duckduckgo.com returns results with
//  DIRECT hrefs. If lite gets flagged too, the parser sees no result markers
//  and we answer honestly with "No web results".
//
//  Privacy: the query leaves the device (to DuckDuckGo) — the app only
//  injects this tool when the user's web-search setting is on, and the chat
//  UI surfaces every search visibly. Errors are returned as observations,
//  never thrown, so the agent loop can recover and conclude from what it has.
//
//  Signed: Kev + claude-fable-5, 2026-06-09, Confidence 0.85, Prior: Unknown
//  Review: Kev + claude-opus-4-8, 2026-06-30, Confidence 0.9 — deterministic
//  deepen: small models won't chain to fetch_page on their own, so web_search
//  now concurrently reads the top-2 results (tight no-retry timeout via an
//  injected deepReader) and appends the first readable page's text, degrading
//  to snippets when nothing reads. The link list was never the answer.
//  Review: Kev + claude-fable-5.1, 2026-10-09 (#486) — `providerName` is the one name the agent-facing
//  description and the rate-limit observation read; EgressDisclosureTests pins it equal to
//  `EgressFacts.searchProvider`, so swapping the backend fails CI instead of going stale in the clause.
//  Review: Kev + claude-fable-5.1, 2026-10-09 (PR #527 fold) — the rate-limit log line reads `providerName`
//  too; "DDG" was the last literal.
//  Review: Kev + claude-opus-5.5, 2026-10-28 — the deepen read skips the engine's own pages (`isEnginePage`):
//  in the 2026-10-27 web sample an Instant Answer's second result was a duckduckgo.com topic page, and the
//  read spent its second fetch there. Confidence 0.9.
//  Review: Kev + claude-opus-5.5, 2026-10-28 — beside a page read the list keeps three results
//  (`listedBesideAPage`); with ToolDispatch's hosts-for-URLs, the page text reaching the model across the
//  sample's nine answered searches went 6,388 → 11,996 characters. Confidence 0.85.
//  Review: claude-opus-5-5, 2026-11-20 — a lite page that came back neither OK nor throttled (a 403, a 4xx, a 5xx)
//  is logged at notice with its status before it reads as "no results": the only line was a .debug, which never
//  persists, so a blocked search looked like a genuine miss. Logging only. Confidence 0.85.
//  Review: claude-opus-5-5, 2026-11-21 (pre-push review fold) — the query is hashed in every log line (it was public in logs that
//  persist), and a fetch error logs domain and code only: a URLError's description carries the request URL. Confidence 0.85.
//  Review: Kev + claude-opus-5-6, 2026-12-27 — two unreadable pages no longer end the read: the next two are tried, and the page that
//  answered is kept in the list. Confidence 0.85.
//  Review: Kev + claude-opus-5-6, 2026-12-27 — a page under `thinPage` characters no longer ends the search (premierleague.com is a skip link and a
//  script). Confidence 0.85: 200 is a judgement, checked on six football pages (20, 873 and up).

import Foundation
import M1K3Agent
import M1K3Inference
import M1K3LogCore
import os

public struct WebSearchTool: AgentTool {
    private static let log = Logger(subsystem: M1K3Log.subsystem, category: "web-search")
    public let name = "web_search"
    /// The search backend's name, as the user hears it. The egress clause (M1K3Chat) says the
    /// same word; the cross-module pin lives in EgressDisclosureTests (#486).
    public static let providerName = "DuckDuckGo"
    /// P1 same-turn exclusion (context-tools charter): this tool reaches the
    /// network, so it never runs in the same turn as a local-sensitive tool.
    public let exclusionClass: ToolExclusionClass? = .network
    public let description =
        "Search the web via \(Self.providerName) for current or external information "
            + "(news, facts, anything not in stored knowledge). Argument: the search query."
    public let parameters = [
        ToolParameter(name: "query", description: "the web search query"),
    ]

    static let browserUserAgent =
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 "
            + "(KHTML, like Gecko) Version/17.4 Safari/605.1.15"

    private let fetcher: any HTTPFetching
    private let maxResults: Int
    private let deepReader: FetchPageTool?

    public init(
        fetcher: any HTTPFetching = RetryingHTTPFetcher.production,
        maxResults: Int = 5,
        deepReader: FetchPageTool? = nil
    ) {
        self.fetcher = fetcher
        self.maxResults = maxResults
        self.deepReader = deepReader
    }

    public func execute(input: [String: String]) async throws -> ToolResult {
        let query = (input["query"] ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
        guard !query.isEmpty else {
            return ToolResult(output: "Error: empty query.")
        }
        do {
            switch try await search(query: query) {
            case .rateLimited:
                let provider = Self.providerName
                Self.log.notice(
                    "rate-limited: \(provider, privacy: .public) challenge page for \"\(query, privacy: .private(mask: .hash))\""
                )
                return ToolResult(output: "Error: web search is temporarily unavailable "
                    + "(\(Self.providerName) rate-limited \(HostPlatform.thisDevice)). "
                    + "Answer from what you already have.")
            case let .results(results) where results.isEmpty:
                // .notice: "the search found nothing" is a load-bearing breadcrumb
                // (distinguishes empty-result from never-ran) that must persist.
                Self.log.notice("no results for \"\(query, privacy: .private(mask: .hash))\"")
                // Wording is load-bearing: ToolDispatch.emptyResultPrefixes reads it (ADR 0009).
                return ToolResult(output: "No web results for \"\(query)\".")
            case let .results(results):
                Self.log.notice("\(results.count) result(s) for \"\(query, privacy: .private(mask: .hash))\"")
                return ToolResult(output: await deepened(results))
            }
        } catch {
            let reason = ErrorChain.summary(error)
            Self.log.error("fetch failed for \"\(query, privacy: .private(mask: .hash))\": \(reason, privacy: .public)")
            return ToolResult(output: "Error: web search failed — \(error.localizedDescription)")
        }
    }

    /// Deterministic search→read chain: small models won't call fetch_page on
    /// their own (seen live — gemma searches, then concludes with filler), so
    /// when a deep reader is wired we fetch the top result's text and append it
    /// to the SAME observation the model reliably triggers. Tries up to four
    /// results (the top hits are often JS aggregators with no static text) and
    /// degrades to snippets-only when nothing is readable.
    private func deepened(_ results: [WebSearchResult]) async -> String {
        let base = WebSearchFormatter.format(results, limit: maxResults)
        guard let deepReader else { return base }
        // An Instant Answer's related topics link to DuckDuckGo's own topic pages: never the page to read.
        let candidates = Array(results.filter { !Self.isEnginePage($0.url) }.prefix(Self.pagesTried))
        // A page of a few words ends the search only if nothing better turns up.
        var best: PageRead?
        // Two at a time, the next two only when neither of the last two had more than a few words: the usual search
        // costs the same two reads, and a page of script-only sites gets a second chance.
        for start in stride(from: 0, to: candidates.count, by: Self.readTogether) {
            // Stop makes the first two come back empty: that is no reason to go and read two more.
            if Task.isCancelled { break }
            let batch = Array(candidates[start ..< min(start + Self.readTogether, candidates.count)])
            let read = await firstReadable(batch, with: deepReader)
            if best == nil || read?.isThin == false { best = read ?? best }
            if let best, !best.isThin { break }
        }
        if let best {
            // The page that answered is always in the list: the Sources footer reads its address there.
            var listed = Array(results.prefix(min(maxResults, Self.listedBesideAPage)))
            if !listed.contains(where: { $0.url == best.result.url }) { listed[listed.count - 1] = best.result }
            return WebSearchFormatter.format(listed, limit: listed.count)
                + "\n\nPage content from \(best.result.url):\n\(best.content)"
        }
        return base
    }

    private struct PageRead {
        let result: WebSearchResult
        let content: String
        let isThin: Bool
    }

    /// Reads `batch` CONCURRENTLY (so the latency is one fetch, not the sum) and takes the highest-ranked page that
    /// yields more than a few words, else the highest-ranked with any. The deep reader carries a tight, no-retry timeout: a slow or script-only page bails fast.
    private func firstReadable(
        _ batch: [WebSearchResult], with reader: FetchPageTool
    ) async -> PageRead? {
        let reads = await withTaskGroup(of: (Int, (framed: String, bodyCount: Int)?).self) { group in
            for (index, result) in batch.enumerated() {
                group.addTask { (index, await reader.readablePage(at: result.url)) }
            }
            var byIndex: [Int: PageRead] = [:]
            for await (index, page) in group {
                guard let page else { continue }
                byIndex[index] = PageRead(
                    result: batch[index], content: page.framed, isThin: page.bodyCount < Self.thinPage
                )
            }
            return byIndex
        }
        let ranked = batch.indices.compactMap { reads[$0] }
        return ranked.first { !$0.isThin } ?? ranked.first
    }

    /// Pages tried before settling for the snippets. Two was too few (Kev, 2026-12-27): "who's playing in the English
    /// premier league today?" got two script-only sites, no fixtures, and an answer of "none" on a three-game day.
    static let pagesTried = 4
    /// Characters of a page's own text below which it is a skip link or a cookie line, not a page: premierleague.com
    /// read as "Skip to main content" (20) and ended the search there (Kev's Mac, 2026-12-27).
    static let thinPage = 200
    static let readTogether = 2

    /// Beside a page read, the list keeps the top three: the page is usually where the answer is, and five
    /// results ran 1,350–1,770 of the dispatch budget's 2,400 characters (2026-10-27 web sample). The
    /// Sources footer names three at most.
    static let listedBesideAPage = 3

    /// A page on the search engine itself (a topic or category page), not a result from the web.
    static func isEnginePage(_ url: String) -> Bool {
        guard let host = URL(string: url)?.host?.lowercased() else { return false }
        return host == "duckduckgo.com" || host.hasSuffix(".duckduckgo.com")
    }

    private enum SearchOutcome {
        case results([WebSearchResult])
        /// DDG served its bot-challenge page — rate-limited, not "no results".
        case rateLimited
    }

    private func search(query: String) async throws -> SearchOutcome {
        let instantResponse = try await fetch(instantAnswerURL(for: query))
        let instant = DuckDuckGoInstantAnswerParser.parse(instantResponse.data)
        Self.log.debug("""
        instant answer: HTTP \(instantResponse.response.statusCode) → \(instant.count) result(s) \
        for "\(query, privacy: .private(mask: .hash))"
        """)
        if !instant.isEmpty { return .results(instant) }

        let fallback = try await fetch(liteURL(for: query))
        // A throttle status (202/429/503) is a rate-limit even when the body
        // carries no challenge markers — don't depend on the HTML string-match alone.
        if HTTPStatus.classify(fallback.response.statusCode) == .transient {
            return .rateLimited
        }
        let html = BodyDecoder.decode(
            fallback.data, contentType: fallback.response.value(forHTTPHeaderField: "Content-Type")
        )
        let results = DuckDuckGoHTMLParser.parse(html: html)
        let liteStatus = fallback.response.statusCode
        if HTTPStatus.classify(liteStatus) != .ok {
            // Not a search result: without this line a blocked search reads as a genuine miss.
            Self.log.notice("lite fallback: HTTP \(liteStatus, privacy: .public), \(results.count) result(s)")
        }
        Self.log.debug("""
        lite fallback: HTTP \(fallback.response.statusCode), \(html.count) bytes → \
        \(results.count) result(s), challenge=\(DuckDuckGoHTMLParser.isChallengePage(html))
        """)
        if results.isEmpty, DuckDuckGoHTMLParser.isChallengePage(html) {
            return .rateLimited
        }
        return .results(results)
    }

    private func fetch(_ url: URL) async throws -> (data: Data, response: HTTPURLResponse) {
        var request = URLRequest(url: url)
        request.setValue(Self.browserUserAgent, forHTTPHeaderField: "User-Agent")
        request.setValue("text/html,application/json", forHTTPHeaderField: "Accept")
        request.setValue("en-GB,en;q=0.9", forHTTPHeaderField: "Accept-Language")
        return try await fetcher.fetch(request)
    }

    private func instantAnswerURL(for query: String) -> URL {
        var components = URLComponents(string: "https://api.duckduckgo.com/")!
        components.queryItems = [
            URLQueryItem(name: "q", value: query),
            URLQueryItem(name: "format", value: "json"),
            URLQueryItem(name: "no_html", value: "1"),
            URLQueryItem(name: "skip_disambig", value: "1"),
        ]
        return components.url!
    }

    private func liteURL(for query: String) -> URL {
        var components = URLComponents(string: "https://lite.duckduckgo.com/lite/")!
        components.queryItems = [URLQueryItem(name: "q", value: query)]
        return components.url!
    }
}
