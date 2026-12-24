//
//  BrainModel.swift
//  M1K3Inference
//
//  The open model behind a brain, as a person reads it: "Qwen3.5 4B · Alibaba". Mini, Lil and Big stay the
//  names; this is the byline under them. Names and makers are brand names, so none of it is localised.
//
//  Plain text on purpose, no logos: each maker's mark has its own brand rules.
//
//  Signed: Kev + claude-opus-5.6, 2026-12-24, Confidence 0.9 (pure and tested; `everyPinnedModelIsNamed` fails a
//  brain swap that forgets its name here). Prior: none (new file).
//  Context: Kev, 2026-12-24: "leaning in on the models we support… sized for your machine, with tools and memory
//  attached". Curated, not a catalogue: only the models M1K3 pins are named.
//

public struct BrainModel: Sendable, Equatable {
    public let name: String
    /// Who made the model, or nil where the name already says it (Apple) or nobody has named it yet.
    public let maker: String?

    public init(name: String, maker: String?) {
        self.name = name
        self.maker = maker
    }

    /// The model for a Hugging Face id; an id missing from `known` reads as its repo name, without the org.
    public init(modelID: String) {
        self = Self.known[modelID]
            ?? BrainModel(name: modelID.split(separator: "/").last.map(String.init) ?? modelID, maker: nil)
    }

    public static let apple = BrainModel(name: "Apple Foundation Models", maker: nil)

    private static let known: [String: BrainModel] = [
        BrainTier.pocketLFM3: BrainModel(name: "LFM3 1.7B", maker: "Liquid AI"),
        BrainTier.pocketLFM25: BrainModel(name: "LFM2.5 1.2B", maker: "Liquid AI"),
        "mlx-community/Qwen3.5-4B-MLX-4bit": BrainModel(name: "Qwen3.5 4B", maker: "Alibaba"),
        "mlx-community/gemma-4-12B-it-4bit": BrainModel(name: "Gemma 4 12B", maker: "Google"),
    ]

    /// "Qwen3.5 4B · Alibaba", or the name alone without a maker.
    public var byline: String {
        maker.map { "\(name) · \($0)" } ?? name
    }
}
