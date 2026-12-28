//
//  LilPickTests.swift
//  M1K3ChatTests
//
//  Lil's line read as a pick, who wins the race with Apple's picker, and the cascade with both. What Lil says is measured
//  by launch.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-28, Confidence 0.9. Prior: none (new file).

import Foundation
import M1K3Agent
@testable import M1K3Chat
import M1K3Inference
import Synchronization
import Testing

private struct Tool: AgentTool {
    let name: String
    let description = ""
    let parameters: [ToolParameter] = []
    func execute(input _: [String: String]) async throws -> ToolResult {
        ToolResult(output: "")
    }
}

/// Lil, saying `line` when asked. `waits`: only once stopped.
private final class Liner: OneLineAnswering, @unchecked Sendable {
    let name = "liner"
    let isAvailable = true
    let line: String?
    let waits: Bool
    let asked = Mutex<[(instructions: String, message: String)]>([])
    /// A line for each time it is asked, and one for each time it is stopped while waiting.
    let started = AsyncStream.makeStream(of: Void.self)
    let stopped = AsyncStream.makeStream(of: Void.self)

    init(_ line: String?, waits: Bool = false) {
        self.line = line
        self.waits = waits
    }

    func oneLine(instructions: String, message: String) async -> String? {
        asked.withLock { $0.append((instructions, message)) }
        started.continuation.yield()
        if waits {
            try? await Task.sleep(for: .seconds(3600))
            if Task.isCancelled { stopped.continuation.yield() }
        }
        return line
    }

    func generate(prompt _: String) async throws -> String {
        ""
    }

    func generateStreaming(prompt _: String) -> AsyncStream<String> {
        AsyncStream { $0.finish() }
    }
}

/// Apple's picker, naming `tool`. `waits`: only once stopped.
private struct Picker: ToolPicking {
    let tool: String
    var waits = false
    var fails = false

    func pickTool(message _: String, instructions _: String) async throws -> (tool: String, query: String) {
        if waits { try await Task.sleep(for: .seconds(3600)) }
        if fails { throw InferenceError.providerUnavailable("Apple Intelligence is unavailable (modelNotReady)") }
        return (tool, "apple's words")
    }
}

struct LilPickTests {
    private static let menu = ToolDispatch.menu(
        palette: ["web_search", "fetch_page", "lookup_fact", "datetime", "calendar_peek", "search_knowledge"].map { Tool(name: $0) }
    )

    @Test("a line naming the web and what to ask it is a pick", arguments: [
        ("web_search: weather Cork tomorrow", ToolPick(tool: "web_search", query: "weather Cork tomorrow")),
        ("\"web_search: weather Cork tomorrow\"", ToolPick(tool: "web_search", query: "weather Cork tomorrow")),
        (" lookup_fact : founding year of Cork\nmore", ToolPick(tool: "lookup_fact", query: "founding year of Cork")),
        ("fetch_page: https://example.com/post", ToolPick(tool: "fetch_page", query: "https://example.com/post")),
        ("web_search: Dune: Part Three release date", ToolPick(tool: "web_search", query: "Dune: Part Three release date")),
    ])
    func picks(line: String, expected: ToolPick) {
        #expect(LilPick.webPick(line, menu: Self.menu) == expected)
    }

    @Test("anything else is Apple's to place", arguments: [
        nil, "", "none", "both", "action", "datetime", "calendar_peek", "search_knowledge: boiler", "web_search", "web_search:", "web_search: \"\"",
        "datetime: today, web_search: next train", "web_search: weather, calendar_peek", "fetch_page: the page above", "Sure! web_search: x",
        "current_location: here",
    ])
    func notPicks(line: String?) {
        #expect(LilPick.webPick(line, menu: Self.menu) == nil)
    }

    @Test("a web tool this turn doesn't offer can't be picked")
    func offTheMenu() {
        let home = ToolDispatch.menu(palette: [Tool(name: "datetime")])
        #expect(LilPick.webPick("web_search: news", menu: home) == nil)
    }

    /// Measured wording (the file's header): the bench joined the same pieces the same way.
    @Test("Lil reads the picker's own rules first and the menu last; a follow-up's rule only on a follow-up")
    func instructions() {
        let first = LilPick.instructions(menu: Self.menu, followUp: false)
        #expect(first.hasPrefix(ToolDispatch.pickerInstructions + "\n\nWhat you remember is out of date."))
        #expect(first.hasSuffix("\"none\".\n\n" + Self.menu))
        #expect(first.contains("reply with one word: both.\n\nReply with one line"))
        let second = LilPick.instructions(menu: Self.menu, followUp: true)
        #expect(second.contains("both.\n\n\(ToolDispatch.saidBeforeInstructions)\n\nReply with one line"))
    }

    @Test("Lil hears the message as Apple does, and pasted text isn't put to it")
    func message() async {
        let lil = Liner("web_search: weather Letterkenny")
        let pick = await LilPick.pick(with: lil, question: "And Letterkenny?", menu: Self.menu, before: "Weather in Cork?")
        #expect(pick?.query == "weather Letterkenny")
        #expect(lil.asked.withLock { $0.first?.message } == "Said before: Weather in Cork?\nNew message: And Letterkenny?")
        let long = String(repeating: "a", count: LilPick.longestMessage + 1)
        #expect(await LilPick.pick(with: lil, question: long, menu: Self.menu, before: nil) == nil)
        #expect(lil.asked.withLock { $0.count } == 1)
    }

    private func cascade(_ lil: Liner?, _ apple: Picker) async -> (pick: ToolPick?, stages: [PickStage]) {
        let recorder = PickStageRecorder()
        let pick = await ToolRouterWiring.$pickRecorder.withValue(recorder) {
            await ToolRouterWiring.cascade(question: "q", menu: Self.menu, classify: nil, lil: lil, fallback: apple)
        }
        return (pick, recorder.stages)
    }

    @Test("Lil names the web: that's the pick, and Apple's isn't waited for")
    func lilFirst() async {
        let result = await cascade(Liner("web_search: Liverpool next match"), Picker(tool: "none", waits: true))
        #expect(result.pick == ToolPick(tool: "web_search", query: "Liverpool next match") && result.stages == [.lil])
    }

    @Test("Lil says none, the clock, or nothing: Apple's pick stands", arguments: ["none", "datetime", nil])
    func appleStands(line: String?) async {
        let result = await cascade(Liner(line), Picker(tool: "calendar_peek"))
        #expect(result.pick?.tool == "calendar_peek" && result.stages == [.picker])
    }

    @Test("Lil is still loading: Apple's pick is taken, and Lil is told to stop")
    func appleFirst() async {
        let lil = Liner("web_search: late", waits: true)
        let race = await LilPick.race(
            lil: { await LilPick.pick(with: lil, question: "q", menu: Self.menu, before: nil) },
            // Apple answers once Lil has been asked.
            other: { () async -> String in
                for await _ in lil.started.stream {
                    break
                }
                return "apple"
            }
        )
        #expect(race.other == "apple" && race.lil == nil)
        // Ends only when Lil was stopped.
        for await _ in lil.stopped.stream {
            break
        }
    }

    @Test("stopped by the person while both are thinking: no pick, and the wait ends")
    func stopped() async {
        let lil = Liner("web_search: x", waits: true)
        let turn = Task { await cascade(lil, Picker(tool: "none", waits: true)) }
        for await _ in lil.started.stream {
            break
        }
        turn.cancel()
        #expect(await turn.value.pick == nil)
        for await _ in lil.stopped.stream {
            break
        }
    }

    @Test("Apple's model is off: Lil's web pick is used, and with none the turn goes where it always did")
    func appleFails() async {
        let picked = await cascade(Liner("web_search: Liverpool next match"), Picker(tool: "", fails: true))
        #expect(picked.pick?.query == "Liverpool next match" && picked.stages == [.lil])
        let neither = await cascade(Liner("none"), Picker(tool: "", fails: true))
        #expect(neither.pick == nil && neither.stages == [.pickerFailed])
    }

    @Test("with no Lil the cascade is what it was")
    func without() async {
        let result = await cascade(nil, Picker(tool: "web_search"))
        #expect(result.pick?.query == "apple's words" && result.stages == [.picker])
    }
}
