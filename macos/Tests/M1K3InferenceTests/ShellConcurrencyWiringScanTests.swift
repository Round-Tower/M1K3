//
//  ShellConcurrencyWiringScanTests.swift
//  M1K3InferenceTests
//
//  The app shells have no unit tests, and seven fixes from the 2026-07-16 concurrency audit live in them as
//  wiring: where a guard sits, which call reads a file, whether a loop spawns a task per item. An eighth
//  (the call recorder's mic start) is OS glue in the package that no test can drive. The logic each
//  one leans on is tested in its package (`BrainSwitcher.preloadCompletion`, `DocumentIngester.ingest(fileURL:)`,
//  `KnowledgeStore.chunkCounts()`); this scan holds the shells to using it, so a later edit cannot quietly put
//  the old shape back.
//
//  Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.7 (a text tripwire, like WeightsRefreshWiringScanTests:
//  it catches the spelling, not every way to write the same bug). Prior: none (new file).

import Foundation
import Testing

struct ShellConcurrencyWiringScanTests {
    private static let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()

    private static func source(_ path: String) throws -> String {
        try String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)
    }

    /// A type member's text, from its signature to the closing brace at member indentation.
    private static func member(_ signature: String, in source: String) throws -> Substring {
        let start = try #require(source.range(of: signature), "no `\(signature)` to scan")
        // The member's own indent: the recorder sits one level deeper, inside `#if os(macOS)`.
        let head = source[..<start.lowerBound]
        let lineStart = head.lastIndex(of: "\n").map { source.index(after: $0) } ?? source.startIndex
        let indent = source[lineStart ..< start.lowerBound].prefix { $0 == " " }
        let end = try #require(source.range(of: "\n\(indent)}\n", range: start.upperBound ..< source.endIndex))
        return source[start.lowerBound ..< end.upperBound]
    }

    @Test("send refuses a turn already streaming before any of its side effects run (finding 5)")
    func sendGuardsReentryFirst() throws {
        let send = try Self.member(
            "func send(_ text: String, images: [ImageAttachment] = []) async {",
            in: Self.source("M1K3App/AppEnvironment.swift")
        )
        let guardLine = try #require(send.range(of: "guard isReady, !chat.isResponding else { return }"))
        // Every effect the audit named sits after the guard: auto-route can release the brain mid-answer.
        for effect in ["applyAutoRouteIfEnabled()", "applyCoolHead()", "preemptForLocalTurn()", "avatar.setActivity("] {
            let first = try #require(send.range(of: effect), "send no longer calls \(effect): update this scan")
            #expect(guardLine.upperBound <= first.lowerBound, "\(effect) runs before the re-entry guard")
        }
    }

    @Test("a preload asks whether it was superseded at every write site, and before the persona warm (finding 7)")
    func preloadChecksSupersession() throws {
        let environment = try Self.source("M1K3App/AppEnvironment.swift")
        let preload = try Self.member("private func preloadGemma() async {", in: environment)
        // On success, again after the ready ping's await, and on failure.
        #expect(preload.components(separatedBy: "preloadCompletion(of: mlx)").count - 1 == 3)
        // The progress hop is the fourth writer: a superseded frame's fraction must not move the new bar.
        let hopGuard = try Regex(
            #"guard ObjectIdentifier\(self\.currentMLXProvider\) == provider, self\.selectionIsMLX else"#
        )
        #expect(preload.firstMatch(of: hopGuard) != nil)
        // Order: the superseded return, then the one `.ready` write, then the re-check, then the warm.
        let superseded = try #require(preload.range(of: "case .superseded:"))
        let ready = try #require(preload.range(of: "modelLoad = .ready"))
        let recheck = try #require(preload.range(of: "guard preloadCompletion(of: mlx) == .ready else { return }"))
        let warm = try #require(preload.range(of: "warmPersonaPrefixAfterLoad(mlx)"))
        #expect(superseded.upperBound < ready.lowerBound)
        #expect(ready.upperBound < recheck.lowerBound)
        #expect(recheck.upperBound < warm.lowerBound)
        #expect(preload.components(separatedBy: "modelLoad = .ready").count - 1 == 1)
        // The frame's question is asked with real inputs: its own provider, and whether the selection is MLX at all.
        let ask = try Self.member("private func preloadCompletion(of mlx: MLXBrainProvider)", in: environment)
        let inputs = try Regex(
            #"providerIsCurrent:\s*mlx === currentMLXProvider,\s*selectionIsMLX:\s*selectionIsMLX"#
        )
        #expect(ask.firstMatch(of: inputs) != nil)
    }

    @Test("neither shell reads a dropped file on the main actor: the ingester reads it (findings 22 and 31)")
    func ingestReadsOffMain() throws {
        for path in ["M1K3App/AppEnvironment.swift", "M1K3iOSApp/AppCore.swift"] {
            let ingest = try Self.member("func ingest(url: URL) async {", in: Self.source(path))
            let handsOver = try Regex(#"ingester\.ingest\(\s*fileURL:\s*url"#)
            #expect(ingest.firstMatch(of: handsOver) != nil, "\(path) does not hand the URL to the ingester")
            #expect(!ingest.contains("contentsOf:"), "\(path) reads the file itself, on the main actor")
        }
    }

    @Test("several files ingest one at a time: no task per file (finding 28)")
    func multiFileIngestIsSerial() throws {
        for path in ["M1K3App/ContentView.swift", "M1K3App/DocumentsView.swift"] {
            let source = try Self.source(path)
            #expect(source.contains("env.ingest(url: url)"), "\(path) no longer ingests: update this scan")
            // The old shape, in any spelling: a loop over the files whose body opens a task.
            let perFileTask = try Regex(
                #"(for url in urls|urls\.forEach)[^\n]*\{\s*Task(\.detached)?\s*(\([^)]*\)\s*)?\{"#
            )
            #expect(source.firstMatch(of: perFileTask) == nil, "\(path) starts one ingest task per file")
            // Every ingest call sits in a loop that awaits it: one file finishes before the next starts.
            let calls = source.components(separatedBy: "env.ingest(url: url)").count - 1
            let serialLoop = try Regex(#"for url in urls \{\s*await env\.ingest\(url: url\)"#)
            let awaitedInLoop = source.matches(of: serialLoop).count
            #expect(calls == awaitedInLoop, "\(path): \(calls) ingest calls, \(awaitedInLoop) awaited in a loop")
        }
    }

    @Test("the brain-upgrade path monitor has one ordered consumer, never a task per update (finding 34)")
    func pathMonitorIsOrdered() throws {
        let start = try Self.member(
            "private func startNetworkMonitorIfNeeded() {", in: Self.source("M1K3App/AppEnvironment+BrainUpgrade.swift")
        )
        #expect(start.contains("for await path in updates"))
        let yieldsOnly = "monitor.pathUpdateHandler = { continuation.yield($0) }"
        #expect(start.contains(yieldsOnly), "the handler does more than yield")
        let stop = try Self.member(
            "private func stopBrainUpgradePathMonitor() {", in: Self.source("M1K3App/AppEnvironment+BrainUpgrade.swift")
        )
        #expect(stop.contains("brainUpgradePathTask?.cancel()"), "stopping the monitor leaves its consumer running")
    }

    @Test("the review panel's model releases its file grant when it is dropped (finding 35)")
    func reviewModelReleasesOnDeinit() throws {
        let model = try Self.source("M1K3App/ReviewModel.swift")
        #expect(try model.firstMatch(of: Regex(#"\n\s*isolated deinit\s*\{\s*releaseScopedAccess\(\)"#)) != nil)
    }

    @Test("a mic engine that fails to start takes its tap with it (finding 18)")
    func failedMicStartRemovesItsTap() throws {
        // OS glue no package test can drive: the engine cannot be made to refuse a start here.
        // Anchored on the name alone: the function's parameters are free to change.
        let start = try Self.member(
            "private func startMic(", in: Self.source("Sources/M1K3Calls/StereoCallRecorder.swift")
        )
        let begin = try #require(start.range(of: "try engine.start()"))
        let removal = try #require(start.range(of: "input.removeTap(onBus: 0)"), "no tap removal in startMic")
        #expect(begin.upperBound < removal.lowerBound)
        #expect(start[removal.upperBound...].contains("throw error"))
    }

    @Test("the Documents list reads its chunk counts once per reload, never from a row (finding 23)")
    func documentRowsDoNotQuery() throws {
        let view = try Self.source("M1K3App/DocumentsView.swift")
        #expect(view.contains("chunkCounts = env.chunkCounts()"))
        #expect(!view.contains("env.chunkCount(for:"))
        let environment = try Self.source("M1K3App/AppEnvironment.swift")
        #expect(!environment.contains("store.chunks(forItem: id).count"), "a count that decodes every chunk's text")
    }
}
