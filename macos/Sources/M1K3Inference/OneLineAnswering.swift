//
//  OneLineAnswering.swift
//  M1K3Inference
//
//  A brain that keeps a set of instructions read, and answers each new message under them with one short line. The web
//  pick asks Lil this way (`LilPick`): Apple's picker reads its rules and menu afresh every time, about 2.2 s; Lil reads
//  only the message.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-28, Confidence 0.85. Prior: none (new file).

import Foundation

public protocol OneLineAnswering: InferenceProvider {
    /// The likeliest line, without the persona or any thinking. Nil when this brain can't, or wasn't measured doing it.
    func oneLine(instructions: String, message: String) async -> String?
}
