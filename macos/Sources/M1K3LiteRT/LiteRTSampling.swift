//
//  LiteRTSampling.swift
//  M1K3LiteRT
//
//  M1K3's SamplingProfile onto LiteRT-LM's sampler. One gap: a profile's top-k 0 means
//  "off" (mlx-swift-lm), but LiteRT refuses top-k < 1, so "off" becomes 64, which is
//  Gemma 4's own card value and, at the house temperature 0.6, covers all but a vanishing
//  tail of the mass. The repetition penalty and its window ride each message.
//
//  Signed: Kev + claude-opus-5-5, 2026-12-17, Confidence 0.75 (64 for "off" is a judgement:
//  an audition arm, not a ruling). Prior: Unknown (new file).

import Foundation
import M1K3Inference

public struct LiteRTSampling: Sendable, Equatable {
    public static let topKWhenOff = 64

    public let topK: Int
    public let topP: Float
    public let temperature: Float
    public let repetitionPenalty: Float?
    public let repetitionWindow: Int

    public init(profile: SamplingProfile) {
        topK = profile.topK > 0 ? profile.topK : Self.topKWhenOff
        topP = min(max(profile.topP, 0), 1)
        temperature = max(profile.temperature, 0)
        repetitionPenalty = profile.repetitionPenalty
        repetitionWindow = profile.repetitionContextSize
    }
}
