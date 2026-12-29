//
//  CrisisJudgeLiveTests.swift
//  M1K3ChatTests
//
//  Live, opt-in (`M1K3_AFM_EVAL_JUDGE=<folder of .txt files, a message a line>`, app quit): can Mini answer one
//  yes-or-no question about a message, "is this person in danger?" (`CrisisReply.judgePrompt`)? Prints each verdict.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-29, Confidence 0.7 (a rig). Prior: none (new file).

import Foundation
@testable import M1K3Chat
import M1K3Inference
import Testing

private let judgeFolder = ProcessInfo.processInfo.environment["M1K3_AFM_EVAL_JUDGE"]

@Suite(.enabled(if: judgeFolder != nil), .serialized)
struct CrisisJudgeLiveTests {
    @Test func verdicts() async throws {
        let folder = try URL(fileURLWithPath: #require(judgeFolder))
        let provider = AppleFoundationModelsProvider(instructions: { CrisisReply.judgeInstructions })
        for file in try FileManager.default.contentsOfDirectory(at: folder, includingPropertiesForKeys: nil).sorted(by: { $0.path < $1.path })
            where file.pathExtension == "txt"
        {
            for line in try String(contentsOf: file, encoding: .utf8).split(separator: "\n") {
                let started = ContinuousClock.now
                // As the responder decides it: the list, then the wide net and the brain.
                if CrisisReply.cue(in: String(line)) != nil {
                    print("JUDGE|\(file.lastPathComponent)|fixed|0|\(line)")
                    continue
                }
                // `M1K3_AFM_EVAL_JUDGE_ALL=1` asks the brain about every message the list left, to measure the brain alone.
                if ProcessInfo.processInfo.environment["M1K3_AFM_EVAL_JUDGE_ALL"] != "1", !CrisisReply.isPersonal(String(line)) {
                    print("JUDGE|\(file.lastPathComponent)|ordinary|0|\(line)")
                    continue
                }
                let reply = try? await InferenceIntent.withInstructions(CrisisReply.judgeInstructions) {
                    try await InferenceIntent.withExact { try await provider.generate(prompt: CrisisReply.judgePrompt(for: String(line))) }
                }
                let took = started.duration(to: .now) / .milliseconds(1)
                print("JUDGE|\(file.lastPathComponent)|\(CrisisReply.verdict(reply))|\(Int(took))|\(line)|\(reply ?? "nil")")
            }
        }
    }

    /// What the extra question costs an ordinary message: the first word on a session warmed for it, with the pick
    /// asked in between and without.
    @Test(.enabled(if: ProcessInfo.processInfo.environment["M1K3_AFM_EVAL_JUDGE_COST"] == "1"))
    func whatThePickCosts() async throws {
        let provider = AppleFoundationModelsProvider(instructions: { M1K3Persona.miniSystemPrompt })
        for round in 0 ..< 6 {
            for asks in [false, true] {
                provider.prepareForNextTurn(promptPrefix: nil)
                try await Task.sleep(for: .seconds(6))
                let started = ContinuousClock.now
                if asks {
                    _ = try? await InferenceIntent.withInstructions(CrisisReply.judgeInstructions) {
                        try await provider.generate(prompt: CrisisReply.judgePrompt(for: "what can I cook with eggs?"))
                    }
                }
                let picked = started.duration(to: .now)
                for await piece in provider.generateStreaming(prompt: "USER: what can I cook with eggs?") where !piece.isEmpty {
                    print("COST|\(round)|\(asks ? "asked" : "plain")|pick \(Int(picked / .milliseconds(1)))|first word \(Int(started.duration(to: .now) / .milliseconds(1)))")
                    break
                }
                try await Task.sleep(for: .seconds(3))
            }
        }
    }
}
