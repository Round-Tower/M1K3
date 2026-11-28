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

    private static var mlxSources: URL {
        URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent() // M1K3MLXTests/
            .deletingLastPathComponent() // Tests/
            .deletingLastPathComponent() // macos/
            .appendingPathComponent("Sources/M1K3MLX")
    }

    private static let generatingLoads = ["LLMModelFactory.shared.loadContainer(", "VLMModelFactory.shared.loadContainer("]

    @Test("a generating container is loaded in MLXBrainProvider only, so the seam below covers every one")
    func generatingLoadsLiveInOnePlace() throws {
        let files = try #require(FileManager.default.enumerator(at: Self.mlxSources, includingPropertiesForKeys: nil))
            .compactMap { $0 as? URL }
            .filter { $0.pathExtension == "swift" }
        var sites: [String] = []
        for file in files {
            for line in try Self.liveLines(file) where Self.generatingLoads.contains(where: line.contains) {
                sites.append(file.lastPathComponent)
            }
        }
        #expect(
            sites == ["MLXBrainProvider.swift", "MLXBrainProvider.swift"],
            "a new LLM/VLM load site must go through RawGenerationStream too: \(sites)"
        )
    }

    @Test("MLXBrainProvider applies the seam after the last load and before the container is handed out")
    func brainAppliesSeamAfterLoad() throws {
        let lines = try Self.liveLines(Self.mlxSources.appendingPathComponent("MLXBrainProvider.swift"))
        let lastLoad = try #require(lines.lastIndex { line in Self.generatingLoads.contains(where: line.contains) })
        let seam = try #require(
            lines.firstIndex { $0.contains("container.update") && $0.contains("RawGenerationStream.configuration(") },
            "every loaded container must drop reasoningConfig, or Lil's thinking is silently discarded"
        )
        let handOut = try #require(lines[seam...].firstIndex { $0.trimmingCharacters(in: .whitespaces) == "return container" })
        #expect(lastLoad < seam)
        #expect(seam < handOut)
    }
}
