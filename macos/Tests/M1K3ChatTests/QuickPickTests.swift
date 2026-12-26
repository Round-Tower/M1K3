//
//  QuickPickTests.swift
//  M1K3ChatTests
//
//  The quick pick: a softmax over the vector the turn was already embedded to. Its reading on a synthetic head, every
//  way it stays quiet (another embedder's vector, a wrong shape, under a floor, a label with no safe tool, the user's
//  own words asking for the web, now, or a write), and the shipped weights' shape. The blind score is the trainer's.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-25, Confidence 0.85. Prior: none (new file).

import Foundation
@testable import M1K3Chat
import M1K3Inference
import Testing

struct QuickPickTests {
    /// One axis per label; a scale of 10 puts a clean axis near 1 and a split pair near 0.5.
    private static let labels = ["none", "datetime", "knowledge", "activity", "location", "web", "script", "unsure"]
    private let head = QuickPick.Head(
        fingerprint: "test/space", labels: labels,
        weights: labels.indices.map { row in labels.indices.map { $0 == row ? 10 : 0 } },
        biases: labels.map { _ in 0 }, noneFloor: 0.8, toolFloor: 0.9
    )

    private func axis(_ label: String, plus other: String? = nil) -> [Float] {
        Self.labels.map { $0 == label || $0 == other ? 1 : 0 }
    }

    private func pick(_ question: String, _ vector: [Float], space: String = "test/space") -> ToolPick? {
        QuickPick.pick(for: question, vector: vector, fingerprint: space, head: head)
    }

    @Test("a clear reading names its tool, and none is a pick of its own")
    func speaks() {
        #expect(pick("Wie spät ist es?", axis("datetime")) == ToolPick(tool: "datetime", query: ""))
        #expect(pick("what does my lease say about pets", axis("knowledge")) == ToolPick(tool: "search_knowledge", query: ""))
        #expect(pick("tell me a joke", axis("none")) == ToolPick(tool: ToolPick.noTool, query: ""))
        // The vector's length is not the reading's business.
        #expect(pick("tell me a joke", axis("none").map { $0 * 7 })?.tool == ToolPick.noTool)
    }

    @Test("web, script and unsure never speak: a wrong web read leaves the device, a wrong write acts",
          arguments: ["web", "script", "unsure"])
    func quietLabels(label: String) {
        #expect(pick("anything at all", axis(label)) == nil)
    }

    @Test("a split reading is under the floor and stays quiet")
    func underTheFloor() {
        #expect(pick("tell me a joke", axis("none", plus: "web")) == nil)
        #expect(pick("Wie spät ist es?", axis("datetime", plus: "none")) == nil)
    }

    @Test("a vector from another embedder, a wrong shape, a zero or a non-finite one stays quiet")
    func failsClosed() {
        #expect(pick("tell me a joke", axis("none"), space: "hashing") == nil)
        #expect(pick("tell me a joke", [1, 0]) == nil)
        #expect(pick("tell me a joke", Self.labels.map { _ in 0 }) == nil)
        #expect(pick("tell me a joke", [.nan, 0, 0, 0, 0, 0, 0, 0]) == nil)
    }

    @Test("the user's own words win: a web ask or a now-word never reads as no tool", arguments: [
        "search the web for a good joke", "what's the weather like", "tell me the latest", "read wikipedia.org to me",
    ])
    func webWordsAreNeverNone(question: String) {
        #expect(pick(question, axis("none")) == nil)
    }

    @Test("a two-part ask with a web half never runs the local half alone")
    func webHalfKeepsTheOtherPicker() {
        #expect(pick("check my notes and search the web for the part", axis("knowledge")) == nil)
        #expect(pick("the time and the weather", axis("datetime")) == nil)
        #expect(pick("what time is it, and will it rain", axis("datetime")) == nil)
    }

    @Test("two device asks in one turn go to the pickers that can chain them")
    func twoDeviceAsksAreAChain() {
        #expect(pick("what's the time and my battery", axis("datetime")) == nil)
        #expect(pick("what's the time", axis("datetime"))?.tool == "datetime")
    }

    @Test("\"today\" beside a local ask is not a web word")
    func todayStaysLocal() {
        #expect(pick("what date is it today", axis("datetime"))?.tool == "datetime")
    }

    @Test("a look-back keeps its day, and one that counts days goes to the picker that can write the window")
    func lookBackWindow() {
        #expect(pick("what did we talk about yesterday?", axis("activity")) == ToolPick(tool: "recent_activity", query: "yesterday"))
        #expect(pick("what have we been chatting about", axis("activity")) == ToolPick(tool: "recent_activity", query: ""))
        #expect(pick("what did we do in the last 3 days", axis("activity")) == nil)
    }

    @Test("a write is never answered with a read", arguments: [
        "remember that my lease ends in May", "add this to my notes", "forget what I told you",
    ])
    func writesStayQuiet(question: String) {
        #expect(pick(question, axis("knowledge")) == nil)
    }

    @Test("a bare where, asked about something else in the chat, is not where this Mac is", arguments: [
        "Where?", "Where is it?", "And where was that?", "wheres that", "Where was this filmed?",
        "Where in the US was he born?", "Where can I buy it?", "Where's my package?",
    ])
    func bareWhereStaysQuiet(question: String) {
        #expect(pick(question, axis("location")) == nil)
    }

    @Test("a where about the user's own papers is still a notes read")
    func whereInMyNotes() {
        #expect(pick("Where's the lease?", axis("knowledge"))?.tool == "search_knowledge")
    }

    @Test("where the user is keeps its tool", arguments: [
        "where am I", "where the heck are we right now", "can you tell me where I am", "Where's the MacBook right now?",
        "where is this machine", "¿Dónde estoy?", "what city is my laptop in",
    ])
    func whereAmIIsTheLocation(question: String) {
        #expect(pick(question, axis("location"))?.tool == "current_location")
    }

    @Test("every tool a label names is one the app may run by itself")
    func toolsAreDispatchable() {
        for (label, tool) in QuickPick.tools {
            #expect(ToolDispatch.dispatchable.contains(tool), "\(label)")
            #expect(!ToolDispatch.webSourced.contains(tool), "\(label)")
        }
    }

    private struct Check: Decodable {
        let prompt: String
        let label: String
        let vector: [Float]
    }

    @Test("the shipped rows sit under the right labels: real vectors, one per label, name their own tool")
    func shippedLabelsAreInOrder() throws {
        let data = URL(filePath: #filePath).deletingLastPathComponent().appending(path: "../../tools/router/data")
        let checks = try JSONDecoder().decode(
            [Check].self, from: Data(contentsOf: data.appending(path: "pick_head_check.json"))
        )
        #expect(Set(checks.map(\.label)) == Set(QuickPick.tools.keys).union(["none"]))
        for check in checks {
            let reading = try #require(QuickPick.read(check.vector, head: .shipping))
            #expect(reading.label == check.label, "\(check.prompt)")
        }
    }

    @Test("the shipped head: finite, square, every label known, floors a softmax can reach")
    func shippingShape() {
        let shipping = QuickPick.Head.shipping
        #expect(shipping.fingerprint == "mlx/mlx-community/embeddinggemma-2-8bit/d512/mlx-swift-0.33/prompt-v1")
        #expect(shipping.weights.count == shipping.labels.count && shipping.biases.count == shipping.labels.count)
        #expect(shipping.weights.allSatisfy { $0.count == 512 && $0.allSatisfy(\.isFinite) })
        let known = Set(QuickPick.tools.keys).union(["none", "web", "script", "unsure"])
        #expect(Set(shipping.labels) == known)
        #expect((0.5 ... 1).contains(shipping.noneFloor) && (0.5 ... 1).contains(shipping.toolFloor))
    }
}
