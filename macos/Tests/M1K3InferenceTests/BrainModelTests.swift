//
//  BrainModelTests.swift
//  M1K3InferenceTests
//
//  The names a person reads for the models M1K3 pins: a brain swap that forgets its name fails here.
//
//  Signed: Kev + claude-opus-5.6, 2026-12-24, Confidence 0.9. Prior: none (new file).
//

@testable import M1K3Inference
import Testing

struct BrainModelTests {
    @Test("a brain swap names its new model: every pinned repo has a maker, never the raw-repo fallback")
    func everyPinnedModelIsNamed() {
        let pinned = BrainTier.allCases.compactMap(\.mlxModelID) + [BrainTier.pocketLFM3, BrainTier.pocketLFM25]
        for id in pinned {
            #expect(BrainModel(modelID: id).maker != nil, "name \(id) in BrainModel.known")
        }
        // An id nobody named still reads as itself, without its org.
        #expect(BrainModel(modelID: "someone/New-Model-4bit") == BrainModel(name: "New-Model-4bit", maker: nil))
        #expect(BrainModel(modelID: "local-model") == BrainModel(name: "local-model", maker: nil))
    }

    @Test("the byline is the model and its maker, or the model alone")
    func byline() {
        #expect(BrainTier.lil.model.byline == "Qwen3.5 4B · Alibaba")
        #expect(BrainTier.mini.model.byline == "Apple Foundation Models")
    }
}
