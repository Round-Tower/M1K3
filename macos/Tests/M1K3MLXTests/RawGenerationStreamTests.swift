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

    @Test("MLXBrainProvider applies the seam to the container it loads")
    func brainAppliesSeamAfterLoad() throws {
        let source = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent() // M1K3MLXTests/
            .deletingLastPathComponent() // Tests/
            .deletingLastPathComponent() // macos/
            .appendingPathComponent("Sources/M1K3MLX/MLXBrainProvider.swift")
        let text = try String(contentsOf: source, encoding: .utf8)
        #expect(
            text.contains("RawGenerationStream.configuration("),
            "every loaded container must drop reasoningConfig, or Lil's thinking is silently discarded"
        )
    }
}
