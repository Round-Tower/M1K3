//
//  VoiceMCPToolsTests.swift
//  M1K3MCPKitTests
//
//  The voice tool definitions against fake handlers — argument validation,
//  emotion passthrough, timeout clamping, and error surfacing pinned here.
//  The real handlers live in the app (they drive speech/avatar/STT on the
//  MainActor); these tests own the contract between the two.
//

import Foundation
@testable import M1K3MCPKit
import MCP
import Synchronization
import Testing

private final class HandlerLog: @unchecked Sendable {
    private let lock = NSLock()
    private var entries: [String] = []

    func add(_ entry: String) {
        lock.lock()
        entries.append(entry)
        lock.unlock()
    }

    var all: [String] {
        lock.lock()
        defer { lock.unlock() }
        return entries
    }
}

private func makeHandlers(
    log: HandlerLog,
    speakThrows: Bool = false,
    listenResult: String = "hello from the mic",
    queued: Int = 0
) -> VoiceToolHandlers {
    VoiceToolHandlers(
        speak: { text, emotion, wait in
            if speakThrows { throw MCPVoiceError("M1K3 is in a voice conversation") }
            log.add("speak:\(text):\(emotion ?? "nil"):\(wait)")
        },
        stopSpeaking: { log.add("stop") },
        status: {
            VoiceStatus(
                providerName: "kokoro",
                tier: "M1K3 Voice",
                brain: "Big",
                isSpeaking: false,
                inConversation: true,
                micInUse: false,
                answering: true,
                currentText: "she said \"grand\" — a real quote, to prove escaping",
                queued: queued
            )
        },
        listen: { timeout in
            log.add("listen:\(timeout)")
            return listenResult
        }
    )
}

private func text(_ result: CallTool.Result) -> String? {
    if case let .text(text, _, _) = result.content.first { return text }
    return nil
}

struct VoiceMCPToolsTests {
    /// The registry logs `localizedDescription`; without LocalizedError it read "MCPVoiceError error 1"
    /// (the 2026-10-16 live log), losing why a speak was refused.
    @Test("a tool error's localized description is its message")
    func errorDescribesItself() {
        let error: Error = MCPVoiceError("M1K3 is in a voice conversation")
        #expect(error.localizedDescription == "M1K3 is in a voice conversation")
    }

    @Test("the voice surface is speak, stop_speaking, get_status, listen")
    func surface() {
        let registry = MCPToolRegistry(makeVoiceToolDefinitions(handlers: makeHandlers(log: HandlerLog())))
        #expect(registry.tools.map(\.name) == ["speak", "stop_speaking", "get_status", "listen"])
    }

    @Test("the speak tool description tells a caller that a call made while M1K3 is speaking queues (#283)")
    func speakDescriptionMentionsQueueing() {
        let registry = MCPToolRegistry(makeVoiceToolDefinitions(handlers: makeHandlers(log: HandlerLog())))
        let speak = registry.tools.first { $0.name == "speak" }
        #expect(speak?.description?.localizedCaseInsensitiveContains("queue") == true)
    }

    @Test("speak passes text and emotion through, defaulting wait to false")
    func speakPassthrough() async {
        let log = HandlerLog()
        let registry = MCPToolRegistry(makeVoiceToolDefinitions(handlers: makeHandlers(log: log)))
        let result = await registry.call(
            name: "speak",
            arguments: ["text": .string("hello"), "emotion": .string("happy")]
        )
        #expect(result.isError != true)
        #expect(text(result) == "Speaking.")
        #expect(log.all == ["speak:hello:happy:false"])
    }

    @Test("speak without emotion passes nil")
    func speakNoEmotion() async {
        let log = HandlerLog()
        let registry = MCPToolRegistry(makeVoiceToolDefinitions(handlers: makeHandlers(log: log)))
        _ = await registry.call(name: "speak", arguments: ["text": .string("hi")])
        #expect(log.all == ["speak:hi:nil:false"])
    }

    @Test("speak with wait true passes through and reports Spoken")
    func speakWaits() async {
        let log = HandlerLog()
        // The default 25 s cap is not under test here: the fake returns at once, so the cap only has to
        // outlast a starved CI pool (#556 measured 28 s for this instant call and got the cap's note).
        let registry = MCPToolRegistry(
            makeVoiceToolDefinitions(handlers: makeHandlers(log: log), speakWaitCapSeconds: 300)
        )
        let result = await registry.call(
            name: "speak",
            arguments: ["text": .string("hello"), "wait": .bool(true)]
        )
        #expect(text(result) == "Spoken.")
        #expect(log.all == ["speak:hello:nil:true"])
    }

    @Test("a speak wait:true that outlives the cap returns a still-speaking note instead of blocking")
    func speakWaitOutlivesCap() async {
        // An utterance longer than the wait cap: the tool must hand back an
        // honest "still speaking" note promptly (non-error) — playback keeps
        // going, the caller polls get_status. Before this, a long line blew the
        // MCP client's request timeout while the speech played fine.
        let finished = Mutex(false)
        let handlers = VoiceToolHandlers(
            speak: { _, _, _ in
                try? await Task.sleep(for: .seconds(600))
                finished.withLock { $0 = true }
            },
            stopSpeaking: {},
            status: { VoiceStatus(providerName: "kokoro", tier: "M1K3 Voice", isSpeaking: true) },
            listen: { _ in "" }
        )
        let registry = MCPToolRegistry(
            makeVoiceToolDefinitions(handlers: handlers, speakWaitCapSeconds: 0.2)
        )
        let result = await registry.call(
            name: "speak", arguments: ["text": .string("a very long read"), "wait": .bool(true)]
        )
        // Which side acted, not how long it took (#556: a 30 s clock bound still flaked on a starved
        // runner): the note says the cap won, and the utterance hadn't finished when the call returned.
        #expect(finished.withLock { $0 } == false)
        #expect(result.isError != true)
        #expect(text(result)?.contains("get_status") == true)
    }

    @Test("a speak error inside the wait window still surfaces as isError")
    func speakWaitSurfacesEarlyError() async {
        let registry = MCPToolRegistry(
            makeVoiceToolDefinitions(
                handlers: makeHandlers(log: HandlerLog(), speakThrows: true),
                speakWaitCapSeconds: 60 // scheduler tolerance, not the thing under test
            )
        )
        let result = await registry.call(
            name: "speak", arguments: ["text": .string("hello"), "wait": .bool(true)]
        )
        #expect(result.isError == true)
        #expect(text(result)?.contains("voice conversation") == true)
    }

    @Test("speak with missing or empty text is an isError without invoking the handler")
    func speakMissingText() async {
        let log = HandlerLog()
        let registry = MCPToolRegistry(makeVoiceToolDefinitions(handlers: makeHandlers(log: log)))
        let missing = await registry.call(name: "speak", arguments: nil)
        let empty = await registry.call(name: "speak", arguments: ["text": .string("  ")])
        #expect(missing.isError == true)
        #expect(empty.isError == true)
        #expect(log.all.isEmpty)
    }

    @Test("a busy speak handler surfaces its message as isError")
    func speakBusy() async {
        let registry = MCPToolRegistry(
            makeVoiceToolDefinitions(handlers: makeHandlers(log: HandlerLog(), speakThrows: true))
        )
        let result = await registry.call(name: "speak", arguments: ["text": .string("hello")])
        #expect(result.isError == true)
        #expect(text(result)?.contains("voice conversation") == true)
    }

    @Test("get_status renders compact JSON including the busy/brain fields")
    func status() async throws {
        let registry = MCPToolRegistry(makeVoiceToolDefinitions(handlers: makeHandlers(log: HandlerLog())))
        let result = await registry.call(name: "get_status", arguments: nil)
        let payload = try #require(text(result)?.data(using: .utf8))
        let decoded = try #require(try JSONSerialization.jsonObject(with: payload) as? [String: Any])
        #expect(decoded["provider"] as? String == "kokoro")
        #expect(decoded["tier"] as? String == "M1K3 Voice")
        #expect(decoded["brain"] as? String == "Big")
        #expect(decoded["speaking"] as? Bool == false)
        #expect(decoded["in_conversation"] as? Bool == true)
        #expect(decoded["mic_in_use"] as? Bool == false)
        #expect(decoded["answering"] as? Bool == true)
        #expect(decoded["current_text"] as? String == "she said \"grand\" — a real quote, to prove escaping")
        #expect(decoded["queued"] as? Int == 0)
    }

    @Test("get_status reports how many visitor speak calls are queued behind the one in flight (#283)")
    func statusReportsQueued() async throws {
        let registry = MCPToolRegistry(
            makeVoiceToolDefinitions(handlers: makeHandlers(log: HandlerLog(), queued: 2))
        )
        let result = await registry.call(name: "get_status", arguments: nil)
        let payload = try #require(text(result)?.data(using: .utf8))
        let decoded = try #require(try JSONSerialization.jsonObject(with: payload) as? [String: Any])
        #expect(decoded["queued"] as? Int == 2)
    }

    @Test("get_status renders current_text as null when nothing's being said")
    func statusNoCurrentText() async throws {
        let handlers = VoiceToolHandlers(
            speak: { _, _, _ in }, stopSpeaking: {},
            status: { VoiceStatus(providerName: "kokoro", tier: "M1K3 Voice", isSpeaking: false) },
            listen: { _ in "" }
        )
        let registry = MCPToolRegistry(makeVoiceToolDefinitions(handlers: handlers))
        let result = await registry.call(name: "get_status", arguments: nil)
        let payload = try #require(text(result)?.data(using: .utf8))
        let decoded = try #require(try JSONSerialization.jsonObject(with: payload) as? [String: Any])
        #expect(decoded["current_text"] is NSNull)
    }

    @Test("listen defaults the timeout and returns the transcript")
    func listenDefault() async {
        let log = HandlerLog()
        let registry = MCPToolRegistry(makeVoiceToolDefinitions(handlers: makeHandlers(log: log)))
        let result = await registry.call(name: "listen", arguments: nil)
        #expect(text(result) == "hello from the mic")
        #expect(log.all == ["listen:30.0"])
    }

    @Test("a listen that heard nothing says so, instead of an empty result an agent can't read")
    func listenHeardNothing() async {
        let log = HandlerLog()
        let registry = MCPToolRegistry(makeVoiceToolDefinitions(handlers: makeHandlers(log: log, listenResult: "")))
        let result = await registry.call(name: "listen", arguments: nil)
        #expect(text(result) == heardNothingLine)
        #expect(heardNothingLine.hasPrefix("Heard nothing"))
        #expect(result.isError != true) // silence is an answer, not a failure
    }

    @Test("listen clamps the timeout to 5…120 seconds")
    func listenClamped() async {
        let log = HandlerLog()
        let registry = MCPToolRegistry(makeVoiceToolDefinitions(handlers: makeHandlers(log: log)))
        _ = await registry.call(name: "listen", arguments: ["timeout_s": .int(2)])
        _ = await registry.call(name: "listen", arguments: ["timeout_s": .double(900)])
        #expect(log.all == ["listen:5.0", "listen:120.0"])
    }

    @Test("stop_speaking always succeeds")
    func stop() async {
        let log = HandlerLog()
        let registry = MCPToolRegistry(makeVoiceToolDefinitions(handlers: makeHandlers(log: log)))
        let result = await registry.call(name: "stop_speaking", arguments: nil)
        #expect(result.isError != true)
        #expect(log.all == ["stop"])
    }
}

/// #379: speech is capped too; an over-cap text never reaches the voice.
extension VoiceMCPToolsTests {
    @Test("#379: speak refuses over-cap text with isError, and nothing is spoken")
    func speakCap() async {
        let log = HandlerLog()
        let registry = MCPToolRegistry(makeVoiceToolDefinitions(handlers: makeHandlers(log: log)))
        let long = String(repeating: "la ", count: MCPInput.maxText)
        let result = await registry.call(name: "speak", arguments: ["text": .string(long)])
        #expect(result.isError == true)
        #expect(log.all.isEmpty)
    }
}

/// The voice paragraph keys on tool NAMES; a rename here would silently drop
/// it from every agent's instructions (review on #483).
@Test func theRealVoiceToolsEarnTheVoiceInstructions() {
    let registry = MCPToolRegistry(makeVoiceToolDefinitions(handlers: makeHandlers(log: HandlerLog())))
    let text = M1K3ServerInstructions.text(toolNames: Set(registry.tools.map(\.name)))
    #expect(text.contains("`speak`"))
    #expect(text.contains("`get_status`"))
}
