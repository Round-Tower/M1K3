//
//  RawGenerationStreamTests.swift
//  M1K3MLXTests
//
//  mlx-swift-lm 3.33 (#563) moves a `<think>` family's reasoning onto `Generation.reasoning`
//  whenever the loaded configuration resolves a `reasoningConfig`. Every M1K3 stream loop
//  reads `.chunk` and parses the think tags itself, and drops any other event, so the split
//  would discard Lil's thinking without a compile error. These pin the seam that keeps the
//  3.32 byte stream: the configuration loses its reasoningConfig, and the brain applies it
//  to every container it loads.
//
//  Signed: Kev + claude-opus-5-5, 2026-11-28, Confidence 0.8, Prior: none (new file).
//  Review: Kev + claude-opus-5-5, 2026-11-29 (#911's second pass) — the load guard scans all of Sources/ with a
//  whitespace-tolerant matcher for every entry point (factory load/loadContainer, loadModelContainer, a
//  hand-built ModelContainer/ModelContext), proven on split-line and renamed snippets; the embedder's one
//  load is named. Confidence 0.85.
//  Review: Kev + claude-opus-5-5, 2026-11-29 — style only: the pattern is one alternative per line and the
//  hand-out lookup wraps, so the file fits 120 columns (SwiftLint clean). Confidence 0.95.
//

import Foundation
@testable import M1K3MLX
import MLXLMCommon
import Testing

struct RawGenerationStreamTests {
    @Test("clears a resolved reasoningConfig and keeps the rest of the configuration")
    func clearsReasoningConfig() {
        let resolved = ModelConfiguration(
            id: "mlx-community/Qwen3.5-4B-MLX-4bit",
            extraEOSTokens: ["<|im_end|>"],
            reasoningConfig: QwenReasoningProtocol.qwen35
        )
        #expect(resolved.reasoningConfig != nil)

        let raw = RawGenerationStream.configuration(resolved)

        #expect(raw.reasoningConfig == nil)
        #expect(raw.name == resolved.name)
        #expect(raw.extraEOSTokens == resolved.extraEOSTokens)
    }

    @Test("a configuration with no reasoningConfig passes through unchanged")
    func passesThroughPlainConfiguration() {
        let plain = ModelConfiguration(id: "mlx-community/LFM2.5-1.2B-Instruct-4bit")
        #expect(RawGenerationStream.configuration(plain) == plain)
    }

    /// Live (non-comment) lines of one source file, in order.
    private static func liveLines(_ url: URL) throws -> [String] {
        try String(contentsOf: url, encoding: .utf8)
            .components(separatedBy: "\n")
            .filter { !$0.trimmingCharacters(in: .whitespaces).hasPrefix("//") }
    }

    private static var macosRoot: URL {
        URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent() // M1K3MLXTests/
            .deletingLastPathComponent() // Tests/
            .deletingLastPathComponent() // macos/
    }

    private static var mlxSources: URL {
        macosRoot.appendingPathComponent("Sources/M1K3MLX")
    }

    /// Every way to get a model that can generate: a factory's `load`/`loadContainer`, the free
    /// `loadModelContainer`, any `.loadContainer(`, or a hand-built `ModelContainer(`/`ModelContext(`.
    /// Whitespace-tolerant, so a call split across lines (`.shared\n.loadContainer(`) still counts.
    static let loadEntryPoint = [
        #"ModelFactory\s*\.\s*shared\s*\.\s*load(?:Container)?\s*\("#,
        #"\bloadModelContainer\s*\("#,
        #"\.loadContainer\s*\("#,
        #"\bModelContainer\s*\("#,
        #"\bModelContext\s*\("#,
    ].joined(separator: "|")

    /// How many load entry points the live text of one file holds.
    static func loadSites(in source: String) -> Int {
        let live = source.components(separatedBy: "\n")
            .filter { !$0.trimmingCharacters(in: .whitespaces).hasPrefix("//") }
            .joined(separator: "\n")
        // Built per call: `Regex` is not Sendable, so it cannot be a static let.
        guard let regex = try? Regex(loadEntryPoint) else { return -1 }
        return live.matches(of: regex).count
    }

    @Test("the load matcher sees split lines, other entry points and hand-built containers, not comments")
    func loadMatcherCoversEveryEntryPoint() {
        #expect(Self.loadSites(in: "try await LLMModelFactory.shared.loadContainer(") == 1)
        #expect(Self.loadSites(in: "try await VLMModelFactory.shared\n    .loadContainer(") == 1)
        #expect(Self.loadSites(in: "let c = try await loadModelContainer(id: id)") == 1)
        #expect(Self.loadSites(in: "let ctx = try await LLMModelFactory.shared.load(") == 1)
        #expect(Self.loadSites(in: "let c = ModelContainer(context: ctx)") == 1)
        #expect(Self.loadSites(in: "let ctx = ModelContext(configuration: c, model: m)") == 1)
        #expect(Self.loadSites(in: "// LLMModelFactory.shared.loadContainer(") == 0)
        #expect(Self.loadSites(in: "let container: ModelContainer = box") == 0)
    }

    @Test("every model load in Sources/ is a known site: the brain's two (behind the seam) and the embedder's")
    func generatingLoadsLiveInOnePlace() throws {
        let files = try #require(
            FileManager.default.enumerator(
                at: Self.macosRoot.appendingPathComponent("Sources"), includingPropertiesForKeys: nil
            )
        )
        .compactMap { $0 as? URL }
        .filter { $0.pathExtension == "swift" }
        var sites: [String: Int] = [:]
        for file in files {
            let count = try Self.loadSites(in: String(contentsOf: file, encoding: .utf8))
            if count > 0 { sites[file.lastPathComponent, default: 0] += count }
        }
        // MLXEmbeddingService loads through EmbedderModelFactory, which never streams a Generation.
        #expect(
            sites == ["MLXBrainProvider.swift": 2, "MLXEmbeddingService.swift": 1],
            "a new model load must go through RawGenerationStream (or be an embedder): \(sites)"
        )
    }

    @Test("MLXBrainProvider applies the seam after the last load and before the container is handed out")
    func brainAppliesSeamAfterLoad() throws {
        let lines = try Self.liveLines(Self.mlxSources.appendingPathComponent("MLXBrainProvider.swift"))
        let lastLoad = try #require(lines.lastIndex { Self.loadSites(in: $0) > 0 })
        let seam = try #require(
            lines.firstIndex { $0.contains("container.update") && $0.contains("RawGenerationStream.configuration(") },
            "every loaded container must drop reasoningConfig, or Lil's thinking is silently discarded"
        )
        let handOut = try #require(
            lines[seam...].firstIndex { $0.trimmingCharacters(in: .whitespaces) == "return container" }
        )
        #expect(lastLoad < seam)
        #expect(seam < handOut)
    }
}
