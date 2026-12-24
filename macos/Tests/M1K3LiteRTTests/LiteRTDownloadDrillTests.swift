//
//  LiteRTDownloadDrillTests.swift
//  M1K3LiteRTTests
//
//  The launch checks ADR 0013 owed for LiteRT's files, as steps `tools/eval/litert_drill.py` runs one process at a
//  time: it kills one half way, spoils a byte between two, and takes the network from others. Opt-in, one step per
//  process: `M1K3_LITERT_DRILL=<step>`. The files go to `M1K3_LITERT_DRILL_DIR`, never the model store, except
//  `load`, which reads the live tests' store the way a real load does.
//
//  Signed: Kev + Claude Code, 2026-12-24, Confidence 0.8. Prior: none (new file).
//

#if canImport(LiteRTLM)
    import Foundation
    import Hub
    @testable import M1K3LiteRT
    @testable import M1K3MLX
    import Testing

    private let drill = ProcessInfo.processInfo.environment["M1K3_LITERT_DRILL"]

    @Suite(.serialized)
    struct LiteRTDownloadDrillTests {
        private static let model = LiteRTCatalogue.gemma4E2B

        private static func download() async throws -> URL {
            let folder = try #require(ProcessInfo.processInfo.environment["M1K3_LITERT_DRILL_DIR"])
            let base = URL(fileURLWithPath: folder, isDirectory: true)
            let downloader = HubApiDownloader(
                hub: HubApi(downloadBase: base, cache: nil), tempDirectory: base.appendingPathComponent("tmp")
            )
            return try await MLXPathShared.download(repo: model.id, pin: model.bundlePin, using: downloader)
        }

        @Test("fetch: the bundle arrives, whole and verified", .enabled(if: drill == "fetch"))
        func fetch() async throws {
            let clock = ContinuousClock()
            let started = clock.now
            let file = try await Self.download().appendingPathComponent(Self.model.file)
            let size = try FileManager.default.attributesOfItem(atPath: file.path)[.size] as? Int
            #expect(size == Self.model.bytes)
            print("DRILL fetch ok bytes=\(size ?? -1) seconds=\((clock.now - started).components.seconds)")
        }

        @Test("tampered: spoiled bytes are never handed back, and the file is gone", .enabled(if: drill == "tampered"))
        func tampered() async throws {
            let error = await #expect(throws: (any Error).self) { try await Self.download() }
            let folder = try #require(ProcessInfo.processInfo.environment["M1K3_LITERT_DRILL_DIR"])
            let file = URL(fileURLWithPath: folder).appendingPathComponent("models/\(Self.model.id)/\(Self.model.file)")
            #expect(!FileManager.default.fileExists(atPath: file.path))
            print("DRILL tampered refused with \(error.map { String(describing: $0) } ?? "nothing")")
        }

        @Test("load: files on disk to a working brain and one answer", .enabled(if: drill == "load"))
        func load() async throws {
            let provider = LiteRTBrainProvider(model: Self.model, maxTokens: 64, windowTokens: 8192)
            let answer = try await provider.generate(prompt: "What is 2 + 2? Reply with the number only.")
            #expect(answer.contains("4"), "answer: \(answer)")
            print("DRILL load ok answer=\(answer)")
            // Long enough for the runner to read the process's byte totals after the load.
            try await Task.sleep(for: .seconds(6))
        }

        @Test("overlong: a prompt past the window is refused by name, and the brain still answers", .enabled(if: drill == "overlong"))
        func overlong() async throws {
            let provider = LiteRTBrainProvider(model: Self.model, maxTokens: 1024, windowTokens: 8192)
            let long = String(repeating: "The keeper climbed the stairs and lit the lamp for the boats at sea. ", count: 800)
            let error = await #expect(throws: LiteRTContextTooLong.self) { try await provider.generate(prompt: long) }
            // Crowded but not over (about 7,600 tokens with the persona, so less room than the 1,024 cap): the answer is
            // held to the room, and the send does not fail.
            let crowded = String(repeating: "The keeper climbed the stairs and lit the lamp for the boats at sea. ", count: 400)
            let retold = try await provider.generate(prompt: "Retell this at length: " + crowded)
            let cap = provider.runner.lastAnswerCap
            let after = try await provider.generate(prompt: "What is 2 + 2? Reply with the number only.")
            #expect(after.contains("4"), "answer: \(after)")
            #expect(!retold.isEmpty)
            #expect(cap >= LiteRTSendBudget.smallestAnswer && cap < 1024, "the crowded send's cap: \(cap)")
            print("DRILL overlong \(error.map { $0.description } ?? "not refused") crowdedCap=\(cap) crowdedChars=\(retold.count) after=\(after)")
        }
    }
#endif
