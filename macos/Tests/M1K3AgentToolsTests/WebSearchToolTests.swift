//
//  WebSearchToolTests.swift
//  M1K3AgentToolsTests
//
//  Orchestration pinned with a scripted fetcher: IA hit ⇒ one request; IA
//  empty ⇒ lite fallback with browser headers; network failure ⇒ an "Error:"
//  observation (never a throw — the agent loop must recover); both empty ⇒
//  an honest "no results".
//
//  Signed: Kev + claude-fable-5, 2026-06-09, Confidence 0.85, Prior: Unknown
//  Review: Kev + claude-opus-5.5, 2026-10-28 — the deepen read skips the engine's own pages, and beside a page read the
//  list keeps three results (the 2026-10-27 web sample). Confidence 0.85.
//  Review: Kev + claude-opus-5-6, 2026-12-27 — reads past two unreadable pages. Confidence 0.9.
//  Review: Kev + claude-opus-5-6, 2026-12-27 — `thinPageIsNotAnAnswer`, `stopEndsTheReading`. Confidence 0.9.

import Foundation
@testable import M1K3AgentTools
import M1K3Preview
import Synchronization
import Testing

/// Hermetic: the deepen's fetch_page never does a live lookup here (#210).
private struct PublicDNS: HostResolving {
    func addresses(for _: String) async -> [String]? {
        ["93.184.216.34"]
    }
}

private let publicDNS = PublicDNS()

/// Scripted HTTPFetching fake: responds per-host, records every request.
private final class FakeHTTPFetcher: HTTPFetching, Sendable {
    private let requestLog = Mutex<[URLRequest]>([])
    private let respond: @Sendable (URLRequest) throws -> Data

    init(respond: @escaping @Sendable (URLRequest) throws -> Data) {
        self.respond = respond
    }

    var requests: [URLRequest] {
        requestLog.withLock { $0 }
    }

    func fetch(_ request: URLRequest) async throws -> (data: Data, response: HTTPURLResponse) {
        requestLog.withLock { $0.append(request) }
        let data = try respond(request)
        let response = HTTPURLResponse(
            url: request.url!, statusCode: 200, httpVersion: nil, headerFields: nil
        )!
        return (data, response)
    }
}

private let populatedIA = """
{"Answer":"","AbstractText":"Swift is a language.","AbstractURL":"https://en.wikipedia.org/wiki/Swift",
 "Heading":"Swift","RelatedTopics":[]}
"""

private let emptyIA = """
{"Answer":"","AbstractText":"","AbstractURL":"","Heading":"","RelatedTopics":[]}
"""

private let liteHTML = """
<html><body><table><tr><td>
<a rel="nofollow" href="https://example.com/one" class='result-link'>Result One</a>
</td></tr><tr><td class='result-snippet'>First snippet.</td></tr></table></body></html>
"""

struct WebSearchToolTests {
    @Test("instant answer hit makes exactly one request")
    func instantAnswerHit() async throws {
        let fetcher = FakeHTTPFetcher { _ in Data(populatedIA.utf8) }
        let tool = WebSearchTool(fetcher: fetcher)
        let result = try await tool.execute(input: ["query": "swift language"])
        #expect(result.output.contains("Swift — https://en.wikipedia.org/wiki/Swift"))
        #expect(fetcher.requests.count == 1)
        #expect(fetcher.requests.first?.url?.host == "api.duckduckgo.com")
    }

    @Test("empty instant answer falls back to the lite endpoint with browser headers")
    func fallsBackToLite() async throws {
        let fetcher = FakeHTTPFetcher { request in
            request.url?.host == "api.duckduckgo.com" ? Data(emptyIA.utf8) : Data(liteHTML.utf8)
        }
        let tool = WebSearchTool(fetcher: fetcher)
        let result = try await tool.execute(input: ["query": "anything else"])
        #expect(result.output.contains("Result One — https://example.com/one"))
        #expect(result.output.contains("First snippet."))
        #expect(fetcher.requests.count == 2)
        let fallback = try #require(fetcher.requests.last)
        #expect(fallback.url?.host == "lite.duckduckgo.com")
        #expect(fallback.value(forHTTPHeaderField: "User-Agent")?.contains("Safari") == true)
        #expect(fallback.url?.query?.contains("q=anything%20else") == true)
    }

    @Test("network failure becomes a recoverable Error observation, not a throw")
    func networkFailure() async throws {
        struct Boom: Error {}
        let fetcher = FakeHTTPFetcher { _ in throw Boom() }
        let tool = WebSearchTool(fetcher: fetcher)
        let result = try await tool.execute(input: ["query": "anything"])
        #expect(result.output.hasPrefix("Error: web search failed"))
    }

    @Test("a rate-limit challenge page is reported as unavailable, not 'no results'")
    func challengePageReported() async throws {
        let challengeHTML = """
        <html><form id="challenge-form" action="//duckduckgo.com/anomaly.js?q=x"></form></html>
        """
        let fetcher = FakeHTTPFetcher { request in
            request.url?.host == "api.duckduckgo.com" ? Data(emptyIA.utf8) : Data(challengeHTML.utf8)
        }
        let tool = WebSearchTool(fetcher: fetcher)
        let result = try await tool.execute(input: ["query": "anything"])
        #expect(result.output.hasPrefix("Error: web search is temporarily unavailable"))
    }

    @Test("no results anywhere is reported honestly")
    func noResults() async throws {
        let fetcher = FakeHTTPFetcher { request in
            request.url?.host == "api.duckduckgo.com" ? Data(emptyIA.utf8) : Data("<html></html>".utf8)
        }
        let tool = WebSearchTool(fetcher: fetcher)
        let result = try await tool.execute(input: ["query": "obscurest"])
        #expect(result.output == "No web results for \"obscurest\".")
    }

    @Test("empty query is rejected without any request")
    func emptyQuery() async throws {
        let fetcher = FakeHTTPFetcher { _ in Data() }
        let tool = WebSearchTool(fetcher: fetcher)
        let result = try await tool.execute(input: ["query": "   "])
        #expect(result.output == "Error: empty query.")
        #expect(fetcher.requests.isEmpty)
    }

    @Test("declares the agent-facing contract")
    func declaresContract() {
        let tool = WebSearchTool()
        #expect(tool.name == "web_search")
        #expect(tool.description.contains("DuckDuckGo"))
        #expect(tool.parameters.first?.name == "query")
    }

    // MARK: - Deterministic deepen (auto-fetch the top result)

    @Test("deep mode auto-fetches the top result and appends its page content")
    func deepFetchAppendsTopResultContent() async throws {
        // The small model won't chain web_search → fetch_page on its own, so the
        // tool fetches the top result deterministically and feeds the real text
        // back in the SAME observation it reliably triggers.
        let pageHTML = "<html><body><p>Apple Inc closed at 281 dollars on the Nasdaq today.</p></body></html>"
        let fetcher = FakeHTTPFetcher { request in
            switch request.url?.host {
            case "api.duckduckgo.com": return Data(emptyIA.utf8)
            case "lite.duckduckgo.com": return Data(liteHTML.utf8)
            default: return Data(pageHTML.utf8) // the fetched top-result page
            }
        }
        let tool = WebSearchTool(fetcher: fetcher, deepReader: FetchPageTool(fetcher: fetcher, resolver: publicDNS))
        let result = try await tool.execute(input: ["query": "apple stock"])
        // Search results still present...
        #expect(result.output.contains("Result One — https://example.com/one"))
        // ...AND the actual page content the model needs to answer.
        #expect(result.output.contains("Apple Inc closed at 281 dollars"))
        #expect(result.output.contains("https://example.com/one"))
    }

    @Test("deep mode degrades to snippets when the top page has no readable text (JS shell)")
    func deepFetchDegradesWhenTopPageEmpty() async throws {
        // Yahoo/Investing-style JS shell: 200 OK but no extractable text. The tool
        // must NOT append an empty content block — it falls back to the snippets.
        let jsShell = "<html><body><script>renderQuote()</script></body></html>"
        let fetcher = FakeHTTPFetcher { request in
            switch request.url?.host {
            case "api.duckduckgo.com": return Data(emptyIA.utf8)
            case "lite.duckduckgo.com": return Data(liteHTML.utf8)
            default: return Data(jsShell.utf8)
            }
        }
        let tool = WebSearchTool(fetcher: fetcher, deepReader: FetchPageTool(fetcher: fetcher, resolver: publicDNS))
        let result = try await tool.execute(input: ["query": "apple price"])
        #expect(result.output.contains("Result One")) // snippets survive
        #expect(!result.output.contains("Page content from")) // no empty content block
    }

    @Test("deep mode falls through to the second result when the top page is unreadable")
    func deepFetchFallsToSecondResult() async throws {
        // Top result is a JS shell; the second is a readable article. Reliability
        // means trying the next result rather than giving up after the top.
        let twoResults = """
        <html><body><table>
        <tr><td><a rel="nofollow" href="https://js.example/one" class='result-link'>JS One</a></td></tr>
        <tr><td class='result-snippet'>Shell.</td></tr>
        <tr><td><a rel="nofollow" href="https://news.example/two" class='result-link'>News Two</a></td></tr>
        <tr><td class='result-snippet'>Readable.</td></tr>
        </table></body></html>
        """
        let fetcher = FakeHTTPFetcher { request in
            switch request.url?.host {
            case "api.duckduckgo.com": return Data(emptyIA.utf8)
            case "lite.duckduckgo.com": return Data(twoResults.utf8)
            case "js.example": return Data("<html><body><script>x()</script></body></html>".utf8)
            default: return Data("<html><body><p>The summit concluded with a signed accord.</p></body></html>".utf8)
            }
        }
        let tool = WebSearchTool(fetcher: fetcher, deepReader: FetchPageTool(fetcher: fetcher, resolver: publicDNS))
        let result = try await tool.execute(input: ["query": "summit outcome"])
        #expect(result.output.contains("The summit concluded with a signed accord."))
        #expect(result.output.contains("https://news.example/two"))
    }

    /// Kev, 2026-12-27: "who's playing in the premier league today?" The top two sites were script-only, so the brain
    /// got titles and no fixtures and answered "none". BBC Sport, further down, listed all three games as plain text.
    @Test("two unreadable pages: the next two are read, and the page that answered is in the list")
    func deepFetchReadsPastTwoUnreadablePages() async throws {
        let five = "<html><body><table>" + (1 ... 5).map { index in
            "<tr><td><a rel=\"nofollow\" href=\"https://site\(index).example/a\" class='result-link'>"
                + "Hit \(index)</a></td></tr>"
                + "<tr><td class='result-snippet'>Snippet \(index).</td></tr>"
        }.joined() + "</table></body></html>"
        func run(readable: String) async throws -> (output: String, pages: Set<String>) {
            let fetcher = FakeHTTPFetcher { request in
                switch request.url?.host {
                case "api.duckduckgo.com": Data(emptyIA.utf8)
                case "lite.duckduckgo.com": Data(five.utf8)
                case readable: Data("<html><body><p>United versus Forest, 16:30.</p>\(String(repeating: "<p>Another row.</p>", count: 20))</body></html>".utf8)
                default: Data("<html><body><script>x()</script></body></html>".utf8)
                }
            }
            let tool = WebSearchTool(fetcher: fetcher, deepReader: FetchPageTool(fetcher: fetcher, resolver: publicDNS))
            let output = try await tool.execute(input: ["query": "fixtures"]).output
            return (output, Set(fetcher.requests.compactMap(\.url?.host).filter { $0.hasPrefix("site") }))
        }
        let fourth = try await run(readable: "site4.example")
        #expect(fourth.output.contains("United versus Forest, 16:30."))
        #expect(fourth.output.contains("Hit 4 — https://site4.example/a"), "the footer must be able to name it")
        #expect(!fourth.output.contains("Hit 3"), "still three listed")
        // A readable top page costs no more reads than before, and the fifth is never tried.
        #expect(try await run(readable: "site1.example").pages == ["site1.example", "site2.example"])
        #expect(try await run(readable: "site5.example").pages.contains("site5.example") == false)
    }

    /// Kev's Mac, 2026-12-27: premierleague.com read as "Skip to main content" and nothing else, which counted as a page
    /// read, so the search stopped there. The next site down had every score.
    @Test("a page that is only a skip link doesn't end the search; with nothing better, what little there is still counts")
    func thinPageIsNotAnAnswer() async throws {
        let four = "<html><body><table>" + (1 ... 4).map { index in
            "<tr><td><a rel=\"nofollow\" href=\"https://site\(index).example/a\" class='result-link'>Hit \(index)</a></td></tr>"
        }.joined() + "</table></body></html>"
        let scores = "<p>Manchester United 2, Nottingham Forest 0. Full time.</p>" + String(repeating: "<p>Another fixture row.</p>", count: 20)
        func run(full: String?) async throws -> String {
            let fetcher = FakeHTTPFetcher { request in
                switch request.url?.host {
                case "api.duckduckgo.com": Data(emptyIA.utf8)
                case "lite.duckduckgo.com": Data(four.utf8)
                case full: Data("<html><body>\(scores)</body></html>".utf8)
                case "site1.example": Data("<html><body><a href='#m'>Skip to main content</a></body></html>".utf8)
                default: Data("<html><body><script>x()</script></body></html>".utf8)
                }
            }
            let tool = WebSearchTool(fetcher: fetcher, deepReader: FetchPageTool(fetcher: fetcher, resolver: publicDNS))
            return try await tool.execute(input: ["query": "fixtures"]).output
        }
        for site in ["site2.example", "site3.example"] {
            let output = try await run(full: site)
            #expect(output.contains("Page content from https://\(site)/a:") && output.contains("Manchester United 2"), "\(site)")
        }
        #expect(try await run(full: nil).contains("Page content from https://site1.example/a:"))
    }

    /// A stopped read comes back empty, which looks just like an unreadable page. Without the check, Stop sent M1K3 on
    /// to two more sites.
    @Test("a stopped search reads no further pages")
    func stopEndsTheReading() async {
        let two = "<html><body><table>" + (1 ... 2).map { index in
            "<tr><td><a rel=\"nofollow\" href=\"https://site\(index).example/a\" class='result-link'>Hit \(index)</a></td></tr>"
        }.joined() + "</table></body></html>"
        let fetcher = FakeHTTPFetcher { request in
            switch request.url?.host {
            case "api.duckduckgo.com": Data(emptyIA.utf8)
            case "lite.duckduckgo.com": Data(two.utf8)
            default: Data("<html><body><p>Readable.</p></body></html>".utf8)
            }
        }
        let tool = WebSearchTool(fetcher: fetcher, deepReader: FetchPageTool(fetcher: fetcher, resolver: publicDNS))
        await Task {
            withUnsafeCurrentTask { $0?.cancel() }
            _ = try? await tool.execute(input: ["query": "fixtures"])
        }.value
        #expect(!fetcher.requests.contains { $0.url?.host?.hasPrefix("site") == true })
    }

    /// 2026-10-27 web sample: an Instant Answer's related topics link to DuckDuckGo's own topic pages, and
    /// the deepen read spent its second fetch on one. It reads the first two pages that aren't the engine's.
    @Test("deep mode never reads the search engine's own topic pages")
    func deepFetchSkipsEnginePages() async throws {
        let instant = """
        {"Answer":"","AbstractText":"The PM heads the government.","AbstractURL":"https://en.wikipedia.org/wiki/PM",
         "Heading":"PM",
         "RelatedTopics":[{"Text":"Rankings - surveys of PMs","FirstURL":"https://duckduckgo.com/Rankings"}]}
        """
        let fetcher = FakeHTTPFetcher { request in
            request.url?.host == "api.duckduckgo.com"
                ? Data(instant.utf8)
                : Data("<html><body><p>Mark Carney is the prime minister.</p></body></html>".utf8)
        }
        let tool = WebSearchTool(fetcher: fetcher, deepReader: FetchPageTool(fetcher: fetcher, resolver: publicDNS))
        let result = try await tool.execute(input: ["query": "who is the prime minister of canada"])
        #expect(result.output.contains("Mark Carney is the prime minister."))
        #expect(fetcher.requests.compactMap(\.url?.host) == ["api.duckduckgo.com", "en.wikipedia.org"])
    }

    /// 2026-10-27 web sample: the list ran 1,350–1,770 characters and cut the page read after it. With a page,
    /// the top three stay (the Sources footer names three at most); without one, the snippets are all there is.
    @Test("beside a page read the list keeps the top three; without one, all five")
    func listShortensBesideAPage() async throws {
        let five = "<html><body><table>" + (1 ... 5).map { index in
            "<tr><td><a rel=\"nofollow\" href=\"https://site\(index).example/a\" class='result-link'>"
                + "Hit \(index)</a></td></tr>"
                + "<tr><td class='result-snippet'>Snippet \(index).</td></tr>"
        }.joined() + "</table></body></html>"
        func run(page: String) async throws -> String {
            let fetcher = FakeHTTPFetcher { request in
                switch request.url?.host {
                case "api.duckduckgo.com": return Data(emptyIA.utf8)
                case "lite.duckduckgo.com": return Data(five.utf8)
                default: return Data(page.utf8)
                }
            }
            let tool = WebSearchTool(fetcher: fetcher, deepReader: FetchPageTool(fetcher: fetcher, resolver: publicDNS))
            return try await tool.execute(input: ["query": "anything"]).output
        }
        let read = try await run(page: "<html><body><p>The answer is on this page.</p></body></html>")
        #expect(read.contains("3. Hit 3"))
        #expect(!read.contains("4. Hit 4"))
        #expect(read.contains("The answer is on this page."))
        let unread = try await run(page: "<html><body><script>x()</script></body></html>")
        #expect(unread.contains("5. Hit 5"))
    }

    @Test("without a deep reader, behaviour is unchanged (snippets only)")
    func noDeepReaderUnchanged() async throws {
        let fetcher = FakeHTTPFetcher { request in
            request.url?.host == "api.duckduckgo.com" ? Data(emptyIA.utf8) : Data(liteHTML.utf8)
        }
        let tool = WebSearchTool(fetcher: fetcher) // no deepReader
        let result = try await tool.execute(input: ["query": "anything"])
        #expect(result.output.contains("Result One"))
        #expect(!result.output.contains("Page content from"))
        #expect(fetcher.requests.count == 2) // IA + lite, no extra page fetch
    }
}
