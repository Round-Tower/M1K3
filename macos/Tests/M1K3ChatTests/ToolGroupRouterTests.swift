//
//  ToolGroupRouterTests.swift
//  M1K3ChatTests
//
//  The group head's math and its abstentions, the family-to-tool words, the pick
//  cascade (head, then Apple's pick, then the agent) and the all-tiers flag. The
//  shipping weights are pinned only by shape: the stub is untrained, and a Mac run
//  of tools/router/train_tool_router.py replaces it. The fixture suite holds either
//  way: a pick is an abstention or the tool the fixture must call.
//
//  Signed: Kev + claude-opus-5-5, 2026-10-07, Confidence 0.75. Prior: Unknown.
//
//  Review: Kev + claude-fable-5.1, 2026-10-09 — schedule-verb cases (any position, after the fold),
//  one-vector-per-turn pin (#512).
//  Review: Kev + claude-fable-5.1, 2026-10-09 — chain fixtures: `alsoCallTools` is pinned alongside `mustCallTool`.
//  Review: Kev + claude-opus-5-5, 2026-10-10 — the `tool-head-*` fixtures must make the shipped head
//  dispatch, each to its own tool (real NLEmbedding).
//  Review: Kev + claude-fable-5.1, 2026-10-25 — `pickerPrewarm` joins the flags-default-off pin (the prewarmed
//  picker arm).
//  Review: Kev + claude-opus-5.5, 2026-10-26 — `toolSearchHead` (#713) joins the flags-default-off pins; the route
//  carries the search head only with dispatch and the flag; gate and search head share the turn's one vector.
//  Confidence 0.85.
//  Review: Kev + claude-opus-5.5, 2026-10-26 (review fold) — both #713 pins can fail now: each route is required
//  before its `staysLocal` is read, and the head is asked before the gate, so its embed proves it reads the turn's
//  embedder and the gate's missing one proves the share. Confidence 0.9.
//  Review: Kev + claude-opus-5.5, 2026-10-27 — `macShipsTheSearchHeadOn`: Kev flipped the Mac to `whenUnset: true`;
//  the bare default (iOS) stays off. Confidence 0.85.
//  Review: Kev + claude-opus-5.5, 2026-11-19 — `toolNoneToAgent` joins the flag pins, and
//  `noneToAgentNeedsDispatchFlagAndNotMini` pins where a none pick may take the agent turn. Confidence 0.85.
//  Review: claude-opus-5-5, 2026-11-21 (pre-push review fold) — the stub pickers fail with a real error, and a cancelled pick is
//  pinned as the agent turn, not picker-failed. Confidence 0.85.
//  Review: Kev + claude-opus-5-6, 2026-12-25 — `quickPickWiring`: on for the Mac, off by default, never on Mini. Confidence 0.85.
//  Review: Kev + claude-opus-5-6, 2026-12-27 — `lookupCheckWiring`: on for the Mac on Lil, never on Mini or the phone. Confidence 0.85.
//  Review: Kev + claude-opus-5-6, 2026-12-28 — `webPassagesWiring`. Confidence 0.85.
//  Review: Kev + claude-opus-5-6, 2026-12-28 — `toolDayWords` and `toolLilPicksWeb` on the Mac for Lil only. Confidence 0.9.

import Foundation
@testable import M1K3Chat
@testable import M1K3Eval
import M1K3Inference
import NaturalLanguage
import Synchronization
import Testing

struct ToolGroupRouterTests {
    /// Two groups over a 2-d vector: the first axis is the user's notes, nothing is none.
    /// (A local family: the head leaves web turns to Apple's pick, #510 review.)
    private let head = ToolGroupRouter.Head(
        groups: ["none", "knowledge"], weights: [[0, 0], [1, 0]], biases: [0, 0], floor: 0.6
    )

    @Test("the reading is the softmax of the L2-normalised logits, whatever the vector's scale")
    func softmaxMath() throws {
        let reading = try #require(ToolGroupRouter.read([1, 0], head: head))
        #expect(reading.group == "knowledge")
        #expect(abs(reading.probability - exp(1) / (1 + exp(1))) < 1e-12)
        let scaled = try #require(ToolGroupRouter.read([9, 0], head: head))
        #expect(abs(scaled.probability - reading.probability) < 1e-12)
    }

    @Test("abstains when it can't score: no groups, a shape mismatch, a zero or non-finite vector")
    func abstainsWhenUnscorable() {
        let empty = ToolGroupRouter.Head(groups: [], weights: [], biases: [], floor: 0)
        #expect(ToolGroupRouter.read([1, 0], head: empty) == nil)
        #expect(ToolGroupRouter.read([1, 0, 0], head: head) == nil)
        #expect(ToolGroupRouter.read([0, 0], head: head) == nil)
        #expect(ToolGroupRouter.read([.nan, 0], head: head) == nil)
        let ragged = ToolGroupRouter.Head(groups: ["none", "knowledge"], weights: [[0, 0]], biases: [0, 0], floor: 0)
        #expect(ToolGroupRouter.read([1, 0], head: ragged) == nil)
    }

    @Test("below the floor, on no vector, or on a none reading it abstains; at the floor it picks")
    func floorAndNone() {
        let question = "my notes on the seal"
        #expect(ToolGroupRouter.pick(for: question, embed: { _ in [1, 0] }, head: head)?.tool == "search_knowledge")
        let strict = ToolGroupRouter.Head(groups: head.groups, weights: head.weights, biases: head.biases, floor: 0.99)
        #expect(ToolGroupRouter.pick(for: question, embed: { _ in [1, 0] }, head: strict) == nil)
        #expect(ToolGroupRouter.pick(for: question, embed: { _ in nil }, head: head) == nil)
        // The none axis wins: a tools verdict and a none reading disagree, so neither decides.
        let noneFirst = ToolGroupRouter.Head(groups: ["none", "knowledge"], weights: [[1, 0], [0, 0]], biases: [0, 0], floor: 0)
        #expect(ToolGroupRouter.pick(for: question, embed: { _ in [1, 0] }, head: noneFirst) == nil)
    }

    @Test("the device words name the tools a turn reads, whole words only")
    func deviceWords() {
        #expect(ToolGroupRouter.deviceTools("What time is it?") == ["datetime"])
        #expect(ToolGroupRouter.deviceTools("Check my calendar for Friday.") == ["calendar_peek"])
        #expect(ToolGroupRouter.deviceTools("Battery: how much juice left?") == ["battery_status"])
        #expect(ToolGroupRouter.deviceTools("How much room on the hard drive?") == ["system_status"])
        #expect(ToolGroupRouter.deviceTools("Whereabouts am I exactly?") == ["current_location"])
        #expect(ToolGroupRouter.deviceTools("What is the exact current date and time on this Mac right now?") == ["datetime"])
        // ADR 0009's spike: a per-group router called this a device question. It names none.
        #expect(ToolGroupRouter.deviceTools("What's 17 × 23?").isEmpty)
        // Two named: no single tool. Without chains the head abstains; with them it runs both.
        #expect(ToolGroupRouter.deviceTools("What's the time and my battery?") == ["battery_status", "datetime"])
        #expect(ToolGroupRouter.pick(group: "device", question: "What's the time and my battery?") == nil)
        #expect(ToolGroupRouter.pick(group: "device", question: "What's the time and my battery?", chain: true)
            == ToolPick(tool: "battery_status", query: "", then: [ToolPick(tool: "datetime", query: "")]))
        // Whole words only.
        #expect(ToolGroupRouter.deviceTools("daytime television").isEmpty)
        #expect(ToolGroupRouter.deviceTools("What day is it?") == ["datetime"])
        #expect(ToolGroupRouter.deviceTools("What does my day look like?") == ["calendar_peek"])
        #expect(ToolGroupRouter.deviceTools("Memory usage details.") == ["system_status"])
        #expect(ToolGroupRouter.deviceTools("Check your memory of what I said").isEmpty)
        // #510 review: a bare "time" or "charge" is not a device read.
        #expect(ToolGroupRouter.deviceTools("When was the last time we talked about this?").isEmpty)
        #expect(ToolGroupRouter.deviceTools("What's the charge for the meeting room?") == ["calendar_peek"])
        #expect(ToolGroupRouter.deviceTools("Tell me the time, please.") == ["datetime"])
        #expect(ToolGroupRouter.deviceTools("Any current events in Ukraine?").isEmpty)
        #expect(ToolGroupRouter.deviceTools("How big is the solar system?").isEmpty)
        #expect(ToolGroupRouter.deviceTools("When is the due date for my taxes?").isEmpty)
        #expect(ToolGroupRouter.deviceTools("Check system resources.") == ["system_status"])
    }

    /// Review, 2026-10-07: "schedule a meeting" names the calendar, but it's a write. A
    /// peek would answer it with a list, and the brain might say it booked it.
    @Test("a device write abstains, so the agent (with the tools that act) gets it")
    func deviceWritesAbstain() {
        #expect(ToolGroupRouter.deviceTools("Schedule a meeting with Sean at 3").isEmpty)
        #expect(ToolGroupRouter.deviceTools("Add an event for lunch tomorrow").isEmpty)
        #expect(ToolGroupRouter.deviceTools("Set a reminder for 5pm").isEmpty)
        #expect(ToolGroupRouter.deviceTools("My schedule for today.") == ["calendar_peek"])
        // #510 review 3: "schedule" as a verb is a write, however it's phrased.
        #expect(ToolGroupRouter.deviceTools("Schedule lunch with Sean tomorrow").isEmpty)
        #expect(ToolGroupRouter.deviceTools("schedule time with Anna").isEmpty)
        #expect(ToolGroupRouter.deviceTools("Could you schedule it for 3?").isEmpty)
        #expect(ToolGroupRouter.deviceTools("What's on the schedule today?") == ["calendar_peek"])
        // Code-quality fold: the verb mid-sentence, beside a calendar cue, is still a write.
        #expect(ToolGroupRouter.deviceTools("Can you schedule time with Anna for the meeting?").isEmpty)
        #expect(ToolGroupRouter.deviceTools("Please schedule a meeting with Sean").isEmpty)
        #expect(ToolGroupRouter.deviceTools("What's on today's schedule for my meeting?") == ["calendar_peek"])
        #expect(ToolGroupRouter.schedulesSomething("What's on today's schedule?") == false)
        #expect(ToolGroupRouter.deviceTools("Show me the schedule for the meeting") == ["calendar_peek"])
        #expect(ToolGroupRouter.schedulesSomething("my schedule") == false)
        #expect(ToolGroupRouter.schedulesSomething("schedule") == true)
    }

    @Test("each local family names its tool; web and script are left to Apple's pick")
    func familyTools() {
        #expect(ToolGroupRouter.pick(group: "knowledge", question: "my notes on the seal") == ToolPick(tool: "search_knowledge", query: ""))
        #expect(ToolGroupRouter.pick(group: "activity", question: "what did we do this week") == ToolPick(tool: "recent_activity", query: ""))
        // The thinnest class: Apple's pick decides (it can still say action).
        #expect(ToolGroupRouter.pick(group: "script", question: "run the backup") == nil)
        // #510 review: a wrong web pick is egress, so the head leaves every web turn to Apple's pick.
        #expect(ToolGroupRouter.pick(group: "web", question: "Fetch m1k3.app and give me your read") == nil)
        #expect(ToolGroupRouter.pick(group: "web", question: "Who won the hurling final this year?") == nil)
        #expect(ToolGroupRouter.pick(group: "none", question: "anything") == nil)
        #expect(ToolGroupRouter.pick(group: "weather", question: "anything") == nil)
    }

    @Test("every tool the head can name is one the app may dispatch")
    func namesOnlyDispatchableTools() {
        let named = ToolGroupRouter.deviceCues.map { $0.tool } + ["search_knowledge", "recent_activity"]
        #expect(Set(named).isSubset(of: ToolDispatch.dispatchable))
    }

    @Test("the shipping head's arrays agree in shape and name only known groups")
    func shippingShape() {
        let shipping = ToolGroupRouter.Head.shipping
        #expect(shipping.weights.count == shipping.groups.count)
        #expect(shipping.biases.count == shipping.groups.count)
        #expect(Set(shipping.weights.map(\.count)).count <= 1)
        #expect(Set(shipping.groups).isSubset(of: ["none", "device", "knowledge", "web", "activity", "script"]))
    }
}

/// The shipping head over the real embedder on the tool-use fixtures it never trained
/// on: it may abstain (Apple's pick takes over), never name another tool.
@Suite(.enabled(if: NLEmbedding.sentenceEmbedding(for: .english) != nil))
struct ToolGroupRouterFixtureTests {
    private let embedder = NLSentenceEmbedder()

    @Test("a tool-use fixture gets its own tool or an abstention")
    func fixturesGetTheirToolOrNothing() {
        let wrong = ChatEvalFixtures.toolUse.compactMap { fixture -> String? in
            guard let expected = fixture.expectation.mustCallTool,
                  let pick = ToolGroupRouter.pick(for: fixture.prompt, embed: embedder.vector),
                  pick.tool != expected,
                  !fixture.expectation.alsoCallTools.contains(pick.tool)
            else { return nil }
            return "\(fixture.id) → \(pick.tool)"
        }
        #expect(wrong.isEmpty, "wrong picks: \(wrong)")
    }

    @Test("the tool-head-* fixtures make the shipped head speak, each to its own tool")
    func headFixturesDispatch() {
        // 2026-10-10: the 10-09 router arm's fixtures never reached the head's floor, so the head was
        // never tested. These are scored above it (tools/router/score_head.py) and pinned here.
        let head = ChatEvalFixtures.toolUse.filter { $0.id.hasPrefix("tool-head-") }
        #expect(head.count == 6)
        for fixture in head {
            let pick = ToolGroupRouter.pick(for: fixture.prompt, embed: embedder.vector)
            #expect(pick?.tool == fixture.expectation.mustCallTool, "\(fixture.id) → \(pick?.tool ?? "abstained")")
        }
    }
}

/// The cascade's order and the two new flags.
/// A picker that fails for real (an outage), never a cancelled turn.
private struct StubPickFailure: Error {}

struct ToolPickCascadeTests {
    private actor RecordingPicker: ToolPicking {
        private(set) var calls = 0
        private(set) var heard: [(message: String, instructions: String)] = []
        private let answer: (tool: String, query: String)?

        init(answer: (tool: String, query: String)?) {
            self.answer = answer
        }

        func pickTool(message: String, instructions: String) async throws -> (tool: String, query: String) {
            calls += 1
            heard.append((message, instructions))
            guard let answer else { throw StubPickFailure() }
            return answer
        }
    }

    private struct OtherBrain: InferenceProvider {
        let name = "other"
        let isAvailable = true
        func generate(prompt _: String) async throws -> String {
            ""
        }

        func generateStreaming(prompt _: String) -> AsyncStream<String> {
            AsyncStream { $0.finish() }
        }
    }

    @Test("the head speaks first, and Apple's pick is never asked when it does")
    func headFirst() async {
        let fallback = RecordingPicker(answer: ("web_search", "x"))
        let pick = await ToolRouterWiring.cascade(
            question: "q", menu: "m", classify: { _ in ToolPick(tool: "datetime", query: "") }, fallback: fallback
        )
        #expect(pick == ToolPick(tool: "datetime", query: ""))
        #expect(await fallback.calls == 0)
    }

    @Test("Apple's pick reads the user's last message beside the new one, with the rule for it; the head reads the new one")
    func lastMessageReachesApplesPick() async throws {
        let picker = RecordingPicker(answer: ("web_search", "Munster try scorers"))
        let head = Mutex<[String]>([])
        _ = await ToolRouterWiring.cascade(
            question: "Who got the tries?", menu: "MENU", before: "Did Munster win last night?",
            classify: { question in
                head.withLock { $0.append(question) }
                return nil
            }, fallback: picker
        )
        let heard = try #require(await picker.heard.first)
        #expect(heard.message == "Said before: Did Munster win last night?\nNew message: Who got the tries?")
        #expect(heard.instructions.contains(ToolDispatch.saidBeforeInstructions))
        #expect(heard.instructions.hasSuffix("\n\nMENU"))
        #expect(head.withLock { $0 } == ["Who got the tries?"])
    }

    @Test("with nothing before it, Apple's pick is asked exactly as it was")
    func firstMessageIsUnchanged() async throws {
        let picker = RecordingPicker(answer: ("web_search", "x"))
        _ = await ToolRouterWiring.cascade(question: "q", menu: "m", classify: nil, fallback: picker)
        let heard = try #require(await picker.heard.first)
        #expect(heard.message == "q")
        #expect(heard.instructions == ToolDispatch.pickerInstructions + "\n\nm")
    }

    @Test("the last message rides on the Mac by default, off elsewhere and never on Mini, and the eval can turn it off")
    func lastMessageWiring() throws {
        var root = URL(filePath: #filePath).deletingLastPathComponent()
        while !FileManager.default.fileExists(atPath: root.appending(path: "Package.swift").path) {
            root = root.deletingLastPathComponent()
            try #require(root.path != "/", "no Package.swift above \(#filePath)")
        }
        let shell = try String(
            contentsOf: root.appending(path: "M1K3App/AppEnvironment+ChatHistory.swift"), encoding: .utf8
        )
        #expect(shell.contains("seesLastMessage: ToolRouterWiring.seesLastMessageEnabled(whenUnset: true)"))
        let suite = "ToolPickCascadeTests.\(UUID().uuidString)"
        let defaults = try #require(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }
        #expect(!ToolRouterWiring.seesLastMessageEnabled(defaults))
        defaults.set(false, forKey: ToolRouterWiring.seesLastMessageKey)
        #expect(!ToolRouterWiring.seesLastMessageEnabled(defaults, whenUnset: true))
        let phone = try String(contentsOf: root.appending(path: "M1K3iOSApp/AppCore.swift"), encoding: .utf8)
        #expect(!phone.contains("seesLastMessage"), "off on iOS until a phone run")
        let mini = AppleFoundationModelsProvider(), lil = OtherBrain()
        func sees(_ provider: any InferenceProvider, dispatch: Bool = true, flag: Bool = true) -> Bool? {
            ToolRouterWiring.route(
                provider: provider, enabled: true, dispatch: dispatch, allTiers: true, seesLastMessage: flag
            )?.seesLastMessage
        }
        #expect(sees(lil) == true)
        #expect(sees(lil, flag: false) == false && sees(lil, dispatch: false) == false && sees(mini) == false)
    }

    @Test("a web answer is checked first on the Mac while Lil answers, off elsewhere and never on Mini")
    func lookupCheckWiring() throws {
        var root = URL(filePath: #filePath).deletingLastPathComponent()
        while !FileManager.default.fileExists(atPath: root.appending(path: "Package.swift").path) {
            root = root.deletingLastPathComponent()
            try #require(root.path != "/", "no Package.swift above \(#filePath)")
        }
        let shell = try String(contentsOf: root.appending(path: "M1K3App/AppEnvironment+ChatHistory.swift"), encoding: .utf8)
        #expect(shell.contains("checksLookups: ToolRouterWiring.checksLookupsEnabled(whenUnset: Self.lilIsAnswering("))
        let phone = try String(contentsOf: root.appending(path: "M1K3iOSApp/AppCore.swift"), encoding: .utf8)
        #expect(!phone.contains("checksLookups"), "off on iOS until it is timed on a phone")
        #expect(shell.contains("namesDays: ToolRouterWiring.namesDaysEnabled(whenUnset: Self.lilIsAnswering("))
        #expect(!phone.contains("namesDays"), "measured on Lil, on the Mac")
        #expect(shell.contains("lilPicksWeb: ToolRouterWiring.lilPicksWebEnabled(whenUnset: Self.lilIsAnswering("))
        #expect(!phone.contains("lilPicksWeb"), "measured on Lil, on the Mac")
        let suite = "ToolPickCascadeTests.\(UUID().uuidString)"
        let defaults = try #require(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }
        #expect(!ToolRouterWiring.checksLookupsEnabled(defaults))
        defaults.set(false, forKey: ToolRouterWiring.checksLookupsKey)
        #expect(!ToolRouterWiring.checksLookupsEnabled(defaults, whenUnset: true))
        func checks(_ provider: any InferenceProvider, dispatch: Bool = true, flag: Bool = true) -> Bool? {
            ToolRouterWiring.route(
                provider: provider, enabled: true, dispatch: dispatch, allTiers: true, checksLookups: flag
            )?.checksLookups
        }
        #expect(checks(OtherBrain()) == true)
        #expect(checks(OtherBrain(), flag: false) == false && checks(OtherBrain(), dispatch: false) == false)
        #expect(checks(AppleFoundationModelsProvider()) == false)
        #expect(!ToolRouterWiring.namesDaysEnabled(defaults) && ToolRouterWiring.namesDaysEnabled(defaults, whenUnset: true))
        defaults.set(false, forKey: ToolRouterWiring.namesDaysKey)
        #expect(!ToolRouterWiring.namesDaysEnabled(defaults, whenUnset: true))
        #expect(!ToolRouterWiring.lilPicksWebEnabled(defaults) && ToolRouterWiring.lilPicksWebEnabled(defaults, whenUnset: true))
        defaults.set(false, forKey: ToolRouterWiring.lilPicksWebKey)
        #expect(!ToolRouterWiring.lilPicksWebEnabled(defaults, whenUnset: true))
        func names(_ provider: any InferenceProvider, flag: Bool = true) -> Bool? {
            ToolRouterWiring.route(provider: provider, enabled: true, dispatch: true, allTiers: true, namesDays: flag)?.namesDays
        }
        #expect(names(OtherBrain()) == true && names(OtherBrain(), flag: false) == false)
        #expect(names(AppleFoundationModelsProvider()) == false)
    }

    @Test("a search's passages are chosen by the measured embedder, on the Mac while Lil answers, and can be turned off")
    func webPassagesWiring() throws {
        var root = URL(filePath: #filePath).deletingLastPathComponent()
        while !FileManager.default.fileExists(atPath: root.appending(path: "Package.swift").path) {
            root = root.deletingLastPathComponent()
            try #require(root.path != "/", "no Package.swift above \(#filePath)")
        }
        let shell = try String(contentsOf: root.appending(path: "M1K3App/AppEnvironment+ChatHistory.swift"), encoding: .utf8)
        #expect(shell.contains("embedder.fingerprint.hasPrefix(EmbedderFloors.embeddingGemma2IdentityPrefix)"))
        #expect(shell.contains("ToolRouterWiring.webPassagesEnabled(whenUnset: Self.lilIsAnswering("))
        #expect(shell.contains("WebSearchTool(deepReader: deepReader, ranker: ranker)"))
        let phone = try String(contentsOf: root.appending(path: "M1K3iOSApp/AppCore.swift"), encoding: .utf8)
        #expect(!phone.contains("PassageRanker"), "the phone has no embedding model to score with")
        let suite = "ToolPickCascadeTests.\(UUID().uuidString)"
        let defaults = try #require(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }
        #expect(!ToolRouterWiring.webPassagesEnabled(defaults))
        #expect(ToolRouterWiring.webPassagesEnabled(defaults, whenUnset: true))
        defaults.set(false, forKey: ToolRouterWiring.webPassagesKey)
        #expect(!ToolRouterWiring.webPassagesEnabled(defaults, whenUnset: true))
    }

    @Test("an abstaining or absent head hands over to Apple's pick; a failed pick is the agent's")
    func fallsThrough() async {
        let fallback = RecordingPicker(answer: ("web_search", "news"))
        #expect(await ToolRouterWiring.cascade(question: "q", menu: "m", classify: { _ in nil }, fallback: fallback)
            == ToolPick(tool: "web_search", query: "news"))
        #expect(await ToolRouterWiring.cascade(question: "q", menu: "m", classify: nil, fallback: fallback)
            == ToolPick(tool: "web_search", query: "news"))
        #expect(await fallback.calls == 2)
        let failing = RecordingPicker(answer: nil)
        #expect(await ToolRouterWiring.cascade(question: "q", menu: "m", classify: nil, fallback: failing) == nil)
        #expect(await ToolRouterWiring.cascade(question: "q", menu: "m", classify: nil, fallback: nil) == nil)
    }

    @Test("a pick that throws is recorded as picker-failed, apart from an honest no-tool turn (2026-11-20)")
    func failedPickIsItsOwnStage() async {
        let failed = PickStageRecorder()
        let pick = await ToolRouterWiring.$pickRecorder.withValue(failed) {
            let failing = RecordingPicker(answer: nil)
            return await ToolRouterWiring.cascade(question: "q", menu: "m", classify: nil, fallback: failing)
        }
        #expect(pick == nil)
        #expect(failed.stages == [.pickerFailed])
        #expect(PickStage.pickerFailed.rawValue == "picker-failed")
        let absent = PickStageRecorder()
        _ = await ToolRouterWiring.$pickRecorder.withValue(absent) {
            await ToolRouterWiring.cascade(question: "q", menu: "m", classify: nil, fallback: nil)
        }
        #expect(absent.stages == [.agent])
    }

    @Test("a stopped turn is not an outage: a picker cancelled mid-pick records the agent turn, not picker-failed")
    func cancelledPickIsNotAFailure() async {
        let recorder = PickStageRecorder()
        let pick = await ToolRouterWiring.$pickRecorder.withValue(recorder) {
            await ToolRouterWiring.cascade(question: "q", menu: "m", classify: nil, fallback: CancelledPicker())
        }
        #expect(pick == nil)
        #expect(recorder.stages == [.agent])
        #expect(await ToolRouterWiring.attempt(with: CancelledPicker(), question: "q", menu: "m").failure == nil)
    }

    private struct CancelledPicker: ToolPicking {
        func pickTool(message _: String, instructions _: String) async throws -> (tool: String, query: String) {
            throw CancellationError()
        }
    }

    @Test("the gate and the head share one sentence vector per turn; a new turn embeds again (#512)")
    func vectorCachedPerTurn() {
        let calls = Mutex<[String]>([])
        let cache = OneTurnEmbedder { text in
            calls.withLock { $0.append(text) }
            return [1, 2, 3]
        }
        #expect(cache.vector("what time is it?") == [1, 2, 3])
        #expect(cache.vector("what time is it?") == [1, 2, 3])
        #expect(calls.withLock { $0 } == ["what time is it?"])
        _ = cache.vector("and my battery?")
        #expect(calls.withLock { $0 } == ["what time is it?", "and my battery?"])
    }

    /// Kev's iPhone, 2026-11-02: the sentence asset is missing at launch and there a moment
    /// later. A cached miss would keep a repeated turn ("hi", a retry) at `p=none`.
    @Test("a miss is not cached: the same text asks the embedder again")
    func missIsNotCached() {
        let calls = Mutex(0)
        let cache = OneTurnEmbedder { _ in
            let call = calls.withLock { count in
                count += 1
                return count
            }
            return call > 1 ? [1, 2, 3] : nil
        }
        #expect(cache.vector("hi") == nil)
        #expect(cache.vector("hi") == [1, 2, 3])
        #expect(cache.vector("hi") == [1, 2, 3])
        #expect(calls.withLock { $0 } == 2)
    }

    private actor ChainPicker: ToolPicking {
        private(set) var chained = 0

        func pickTool(message _: String, instructions _: String) async throws -> (tool: String, query: String) {
            ("web_search", "weather")
        }

        func pickTools(message _: String, instructions: String) async throws -> [(tool: String, query: String)] {
            chained += 1
            #expect(instructions.contains(ToolDispatch.chainInstructions))
            return [(tool: "web_search", query: "weather"), (tool: "calendar_peek", query: "")]
        }
    }

    @Test("with chains on, Apple's pick is asked for two and the second rides as then; off, it names one")
    func chainedPick() async {
        let picker = ChainPicker()
        let chained = await ToolRouterWiring.cascade(question: "q", menu: "m", classify: nil, fallback: picker, chain: true)
        #expect(chained == ToolPick(tool: "web_search", query: "weather", then: [ToolPick(tool: "calendar_peek", query: "")]))
        let single = await ToolRouterWiring.cascade(question: "q", menu: "m", classify: nil, fallback: picker)
        #expect(single == ToolPick(tool: "web_search", query: "weather"))
        #expect(await picker.chained == 1)
    }

    @Test("a picker that can't chain names one tool even with chains on")
    func singlePickerWithChainOn() async {
        let picker = RecordingPicker(answer: ("datetime", ""))
        let pick = await ToolRouterWiring.cascade(question: "q", menu: "m", classify: nil, fallback: picker, chain: true)
        #expect(pick == ToolPick(tool: "datetime", query: ""))
        #expect(await picker.calls == 1)
    }

    @Test("all tiers gives any brain the route; off, it stays Mini's")
    func allTiers() {
        #expect(ToolRouterWiring.route(provider: OtherBrain(), enabled: true) == nil)
        #expect(ToolRouterWiring.route(provider: OtherBrain(), enabled: true, allTiers: true) != nil)
        #expect(ToolRouterWiring.route(provider: OtherBrain(), enabled: false, allTiers: true) == nil)
        #expect(ToolRouterWiring.route(provider: OtherBrain(), enabled: true, dispatch: true, allTiers: true)?.pick != nil)
    }

    @Test("the new flags default OFF: absent reads off, an explicit true reads on")
    func flagsDefaultOff() throws {
        let suite = "ToolPickCascadeTests.\(UUID().uuidString)"
        let defaults = try #require(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }
        #expect(!ToolRouterWiring.groupRouterEnabled(defaults))
        #expect(!ToolRouterWiring.allTiersEnabled(defaults))
        #expect(!ToolRouterWiring.chainEnabled(defaults))
        #expect(!ToolRouterWiring.pickerPrewarmEnabled(defaults), "the prewarmed picker is an arm until its eval")
        #expect(!ToolRouterWiring.pickerPrewarmPrefixEnabled(defaults))
        #expect(!ToolRouterWiring.searchHeadEnabled(defaults), "an arm until its teacher pass and eval")
        #expect(!ToolRouterWiring.noneToAgentEnabled(defaults), "iOS keeps the plain turn until a phone run")
        defaults.set(true, forKey: ToolRouterWiring.groupRouterKey)
        defaults.set(true, forKey: ToolRouterWiring.allTiersKey)
        defaults.set(true, forKey: ToolRouterWiring.chainKey)
        defaults.set(true, forKey: ToolRouterWiring.pickerPrewarmKey)
        defaults.set(true, forKey: ToolRouterWiring.pickerPrewarmPrefixKey)
        defaults.set(true, forKey: ToolRouterWiring.searchHeadKey)
        defaults.set(true, forKey: ToolRouterWiring.noneToAgentKey)
        #expect(ToolRouterWiring.groupRouterEnabled(defaults))
        #expect(ToolRouterWiring.allTiersEnabled(defaults))
        #expect(ToolRouterWiring.chainEnabled(defaults))
        #expect(ToolRouterWiring.pickerPrewarmEnabled(defaults))
        #expect(ToolRouterWiring.pickerPrewarmPrefixEnabled(defaults))
        #expect(ToolRouterWiring.searchHeadEnabled(defaults))
        #expect(ToolRouterWiring.noneToAgentEnabled(defaults))
    }

    @Test("a shell picks the unset default (the Mac: on, after the 10-10 arm); an explicit setting still wins")
    func unsetDefaultIsTheShells() throws {
        let suite = "ToolPickCascadeTests.\(UUID().uuidString)"
        let defaults = try #require(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }
        #expect(ToolRouterWiring.groupRouterEnabled(defaults, whenUnset: true))
        #expect(ToolRouterWiring.allTiersEnabled(defaults, whenUnset: true))
        #expect(ToolRouterWiring.chainEnabled(defaults, whenUnset: true))
        #expect(ToolRouterWiring.searchHeadEnabled(defaults, whenUnset: true))
        #expect(ToolRouterWiring.noneToAgentEnabled(defaults, whenUnset: true))
        defaults.set(false, forKey: ToolRouterWiring.groupRouterKey)
        defaults.set(false, forKey: ToolRouterWiring.allTiersKey)
        defaults.set(false, forKey: ToolRouterWiring.chainKey)
        defaults.set(false, forKey: ToolRouterWiring.searchHeadKey)
        defaults.set(false, forKey: ToolRouterWiring.noneToAgentKey)
        #expect(!ToolRouterWiring.groupRouterEnabled(defaults, whenUnset: true))
        #expect(!ToolRouterWiring.allTiersEnabled(defaults, whenUnset: true))
        #expect(!ToolRouterWiring.chainEnabled(defaults, whenUnset: true))
        #expect(!ToolRouterWiring.searchHeadEnabled(defaults, whenUnset: true))
        #expect(!ToolRouterWiring.noneToAgentEnabled(defaults, whenUnset: true))
    }

    /// 2026-11-19 route control: Lil's routed puzzles that Apple's picker answered `none` scored 16/24 on the plain
    /// turn and 15/16 on the agent turn. Mini keeps its plain turn: its native agent session overflowed (#427).
    @Test("a none pick takes the agent turn only under dispatch, with the flag, on a brain that isn't Mini")
    func noneToAgentNeedsDispatchFlagAndNotMini() throws {
        let embedder = OneTurnEmbedder { _ in nil }
        func takes(_ provider: any InferenceProvider, dispatch: Bool, flag: Bool) throws -> Bool {
            try #require(ToolRouterWiring.compose(
                provider: provider, enabled: true, dispatch: dispatch, allTiers: true, noneToAgent: flag,
                embedder: embedder
            )).noneTakesAgent
        }
        #expect(try takes(OtherBrain(), dispatch: true, flag: true))
        #expect(try !takes(OtherBrain(), dispatch: true, flag: false))
        #expect(try !takes(OtherBrain(), dispatch: false, flag: true), "no picker, no none pick")
        #expect(try !takes(AppleFoundationModelsProvider(), dispatch: true, flag: true), "Mini keeps the plain turn")
    }

    @Test("the Mac ships the quick pick on, iOS stays off, and it needs dispatch, its flag and a brain that isn't Mini")
    func quickPickWiring() throws {
        var root = URL(filePath: #filePath).deletingLastPathComponent()
        while !FileManager.default.fileExists(atPath: root.appending(path: "Package.swift").path) {
            root = root.deletingLastPathComponent()
            try #require(root.path != "/", "no Package.swift above \(#filePath)")
        }
        let shell = try String(
            contentsOf: root.appending(path: "M1K3App/AppEnvironment+ChatHistory.swift"), encoding: .utf8
        )
        #expect(shell.contains("quickPick: ToolRouterWiring.quickPickEnabled(whenUnset: true)"))
        let suite = "QuickPickWiring.\(UUID().uuidString)"
        let defaults = try #require(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }
        #expect(!ToolRouterWiring.quickPickEnabled(defaults))
        defaults.set(false, forKey: ToolRouterWiring.quickPickKey)
        #expect(!ToolRouterWiring.quickPickEnabled(defaults, whenUnset: true))
        let mini = AppleFoundationModelsProvider(), lil = OtherBrain()
        func has(_ provider: any InferenceProvider, dispatch: Bool, quick: Bool) -> Bool {
            ToolRouterWiring.route(
                provider: provider, enabled: true, dispatch: dispatch, allTiers: true, quickPick: quick
            )?.quickPick != nil
        }
        #expect(has(lil, dispatch: true, quick: true))
        #expect(!has(lil, dispatch: false, quick: true) && !has(lil, dispatch: true, quick: false))
        #expect(!has(mini, dispatch: true, quick: true))
    }

    /// Kev, 2026-10-27: the Mac ships the search head ON. The head itself ships as the untrained stub, which never
    /// vetoes, so nothing changes for a user until trained weights pass the gate; then they are live with no flag move.
    @Test("the Mac shell ships the search head on (whenUnset: true); the function's own default stays off for iOS")
    func macShipsTheSearchHeadOn() throws {
        var root = URL(filePath: #filePath).deletingLastPathComponent()
        while !FileManager.default.fileExists(atPath: root.appending(path: "Package.swift").path) {
            root = root.deletingLastPathComponent()
            try #require(root.path != "/", "no Package.swift above \(#filePath)")
        }
        let shell = try String(
            contentsOf: root.appending(path: "M1K3App/AppEnvironment+ChatHistory.swift"), encoding: .utf8
        )
        #expect(shell.contains("searchHead: ToolRouterWiring.searchHeadEnabled(whenUnset: true)"))
        #expect(!shell.contains("searchHeadEnabled(whenUnset: false)"))
        let suite = "ToolPickCascadeTests.\(UUID().uuidString)"
        let defaults = try #require(UserDefaults(suiteName: suite))
        defer { defaults.removePersistentDomain(forName: suite) }
        #expect(!ToolRouterWiring.searchHeadEnabled(defaults), "iOS calls the bare default: still off there")
    }

    /// Each route is required first: a nil route also has a nil `staysLocal`, which would pass the off cases.
    @Test("the route carries the search head only with dispatch and the flag: there is no veto point without a pick")
    func searchHeadRidesTheDispatchRoute() throws {
        let off = try #require(
            ToolRouterWiring.route(provider: OtherBrain(), enabled: true, dispatch: true, allTiers: true)
        )
        #expect(off.staysLocal == nil)
        let on = try #require(ToolRouterWiring.route(
            provider: OtherBrain(), enabled: true, dispatch: true, allTiers: true, searchHead: true
        ))
        #expect(on.staysLocal != nil)
        let pickless = try #require(
            ToolRouterWiring.route(provider: OtherBrain(), enabled: true, allTiers: true, searchHead: true)
        )
        #expect(pickless.staysLocal == nil)
    }

    /// The head is asked FIRST on each turn, so the embed it causes proves it reads the injected one-turn
    /// embedder; the gate after it then embeds nothing, which proves the two share the vector.
    @Test("the search head reads the turn's one vector, and the gate reuses it: one embed per turn (#512)")
    func searchHeadSharesTheTurnVector() throws {
        let calls = Mutex<[String]>([])
        let embedder = OneTurnEmbedder { text in
            calls.withLock { $0.append(text) }
            return [Double](repeating: 0.1, count: 512)
        }
        let route = try #require(ToolRouterWiring.compose(
            provider: OtherBrain(), enabled: true, dispatch: true, allTiers: true, searchHead: true, embedder: embedder
        ))
        let staysLocal = try #require(route.staysLocal)
        var expected: [String] = []
        for text in ["tell me the history of Dublin", "what about Cork?"] {
            _ = staysLocal(text)
            expected.append(text)
            #expect(calls.withLock { $0 } == expected, "the head embedded through the turn's embedder")
            _ = route.decide(text)
            #expect(calls.withLock { $0 } == expected, "the gate embedded the turn a second time")
        }
    }
}

/// The challenger on the flip (2026-10-10): only the device family guarded writes, so "forget
/// what I told you about my address" could dispatch a read (activity 0.679, near the floor).
/// An abstention is only slower; a wrong tool is a wrong answer.
struct ToolGroupRouterWriteGuardTests {
    @Test("a memory write abstains on the knowledge and activity families too")
    func memoryWritesAbstain() {
        #expect(ToolGroupRouter.pick(group: "activity", question: "Forget what I told you about my address") == nil)
        #expect(ToolGroupRouter.pick(group: "knowledge", question: "Remember that my sister is called Aoife") == nil)
        let saveIt = "Save this to my notes: the boiler code is 4471"
        #expect(ToolGroupRouter.pick(group: "knowledge", question: saveIt) == nil)
        #expect(ToolGroupRouter.pick(group: "knowledge", question: "Delete my note about the seal") == nil)
        #expect(ToolGroupRouter.pick(group: "activity", question: "Add yesterday's walk to my activity") == nil)
    }

    @Test("reads still dispatch: a bare 'note' or 'notes' is a read")
    func readsStillDispatch() {
        #expect(ToolGroupRouter.pick(group: "knowledge", question: "What did I note about the boiler?")
            == ToolPick(tool: "search_knowledge", query: ""))
        #expect(ToolGroupRouter.pick(group: "activity", question: "What have I been doing today?")
            == ToolPick(tool: "recent_activity", query: ""))
    }
}

/// The router arm (2026-10-09) couldn't tell which stage picked: the head's notice went to
/// os_log, never the eval JSON, so a head that never fired looked like a head that won.
struct PickStageRecorderTests {
    private actor StubPicker: ToolPicking {
        private let answer: (tool: String, query: String)?

        init(answer: (tool: String, query: String)?) {
            self.answer = answer
        }

        func pickTool(message _: String, instructions _: String) async throws -> (tool: String, query: String) {
            guard let answer else { throw StubPickFailure() }
            return answer
        }
    }

    @Test("the cascade tells a recorder which stage named the pick: head, Apple's picker, a failed picker, or the agent")
    func recordsStages() async {
        let recorder = PickStageRecorder()
        await ToolRouterWiring.$pickRecorder.withValue(recorder) {
            _ = await ToolRouterWiring.cascade(
                question: "q", menu: "m", classify: { _ in ToolPick(tool: "datetime", query: "") },
                fallback: StubPicker(answer: nil)
            )
            _ = await ToolRouterWiring.cascade(
                question: "q", menu: "m", classify: { _ in nil }, fallback: StubPicker(answer: ("web_search", "news"))
            )
            _ = await ToolRouterWiring.cascade(
                question: "q", menu: "m", classify: nil, fallback: StubPicker(answer: nil)
            )
            _ = await ToolRouterWiring.cascade(question: "q", menu: "m", classify: nil, fallback: nil)
        }
        // A picker that throws is a failed pick, its own stage (an outage must not read as agent routes).
        #expect(recorder.stages == [.head, .picker, .pickerFailed, .agent])
    }

    @Test("with no recorder (every shipping turn) the cascade picks exactly as before")
    func noRecorderNoChange() async {
        let recorder = PickStageRecorder()
        let pick = await ToolRouterWiring.cascade(
            question: "q", menu: "m", classify: { _ in ToolPick(tool: "datetime", query: "") }, fallback: nil
        )
        #expect(pick == ToolPick(tool: "datetime", query: ""))
        #expect(recorder.stages.isEmpty)
    }
}
