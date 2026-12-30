//
//  SearchMissTests.swift
//  M1K3ChatTests
//
//  The agent turn's half of "searched, found nothing": which traces count, and that the transcript keeps it.
//  The dispatched turn's half is `SearchMissTurnTests` (DispatchTurnTests.swift).
//
//  Signed: Kev + claude-opus-5-6, 2026-12-30, Confidence 0.85. Prior: none (new file).

import Foundation
import M1K3Agent
@testable import M1K3Chat
import M1K3Knowledge
import Testing

struct SearchMissTests {
    private func result(_ steps: [(String, String)]) -> AgentResult {
        AgentResult(
            conclusion: "", toolsUsed: steps.map { String($0.0.prefix { $0 != "(" }) }, iterations: steps.count,
            reasoningTrace: steps.enumerated().map {
                ReasoningStep(iteration: $0.offset + 1, thought: "", action: $0.element.0, observation: $0.element.1)
            }
        )
    }

    @Test("a search that only errored or came back empty counts")
    func missed() {
        #expect(AgentRAGResponder.searchCameBackEmpty(result([("web_search(x)", "Error: offline")])))
        #expect(AgentRAGResponder.searchCameBackEmpty(result([("web_search(x)", "No web results for \"x\".")])))
        #expect(AgentRAGResponder.searchCameBackEmpty(result([
            ("web_search(x)", "Error: offline"), ("web_search(x)", "You already ran web_search(x) — do not repeat it."),
        ])))
    }

    @Test("a search that answered, a page that was read after it, and a turn that never searched, don't")
    func notMissed() {
        #expect(!AgentRAGResponder.searchCameBackEmpty(result([("web_search(x)", "1. A — https://a.example\n   b")])))
        #expect(!AgentRAGResponder.searchCameBackEmpty(result([
            ("web_search(x)", "Error: offline"), ("fetch_page(https://a.example)", "The page says 2027."),
        ])))
        #expect(!AgentRAGResponder.searchCameBackEmpty(result([("lookup_fact(x)", "Error: offline")])))
        #expect(!AgentRAGResponder.searchCameBackEmpty(result([])))
    }

    @Test("a search that failed is a miss even when another tool found something, and the clock is no finding")
    func missBesideOthers() {
        let rescued = result([("web_search(x)", "Error: offline"), ("fetch_page(https://a.example)", "The page says 2027.")])
        #expect(AgentRAGResponder.searchMissed(rescued))
        let clock = result([("datetime(now)", "30 December 2026"), ("web_search(x)", "Error: offline")])
        #expect(AgentRAGResponder.searchCameBackEmpty(clock))
        #expect(!AgentRAGResponder.searchMissed(result([("web_search(x)", "1. A — https://a.example")])))
    }

    @Test("the trace line says the search brought nothing back")
    func label() {
        #expect(ActivityLabeler.traceLabel(for: ["web_search"], searchMissed: true) == "Web search brought nothing back")
        #expect(ActivityLabeler.traceLabel(for: ["web_search", "datetime"], searchMissed: true)
            == "Web search brought nothing back · used date & time")
        #expect(ActivityLabeler.traceLabel(for: ["web_search"]) == "Used web search")
    }

    @MainActor
    @Test("the chat keeps the outcome through a save, and an ordinary answer has none")
    func kept() async throws {
        for missed in [true, false] {
            let session = ChatSession(responder: MissResponder(missed: missed))
            await session.send("when is the next eclipse?")
            let answer = try #require(session.messages.last { $0.role == .assistant })
            #expect(answer.webSearchMissed == (missed ? true : nil))
            let reloaded = try JSONDecoder().decode(ChatMessage.self, from: JSONEncoder().encode(answer))
            #expect(reloaded.webSearchMissed == answer.webSearchMissed)
        }
    }
}

private struct MissResponder: RAGResponding {
    let missed: Bool

    func answerStreaming(_: String) async throws -> (sources: [ChunkHit], stream: AsyncStream<String>) {
        ([], AsyncStream { $0.yield("I couldn't find it."); $0.finish() })
    }

    func collectedSearchMiss() -> Bool {
        missed
    }
}
