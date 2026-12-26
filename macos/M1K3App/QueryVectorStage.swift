//
//  QueryVectorStage.swift
//  M1K3App
//
//  The sentence vectors the app itself reads, for training a head on them: a JSON array of prompts on STDIN, one line
//  out per prompt, `qvec <index> <base64 of the float32 vector>`, through the same `embedQuery` a chat turn runs
//  before it routes (AgentRAGResponder). MLX needs the app's metallib, so `swift test` can't do this; the sandbox
//  can't read the repo, so the prompts come down the pipe (EmbeddingGemma2RefStage's route).
//
//      jq '[.items[].prompt]' tools/router/data/pick_head_train.json \
//        | M1K3_SELFTEST=1 M1K3_SELFTEST_QVEC=1 M1K3_SELFTEST_OUT=- <M1K3.app>/Contents/MacOS/M1K3
//
//  Signed: Kev + claude-opus-5-6, 2026-12-25, Confidence 0.85 (one loop over a shipped call). Prior: none (new file).

import Foundation
import M1K3MLX

enum QueryVectorStage {
    static var isRequested: Bool {
        SelfTestEnv.value("M1K3_SELFTEST_QVEC") == "1"
    }

    static func run(emit: @escaping (String) -> Void) async {
        guard isatty(STDIN_FILENO) == 0 else {
            emit("✗ qvec: stdin is a terminal — pipe a JSON array of prompts in")
            return
        }
        do {
            let prompts = try JSONDecoder().decode([String].self, from: FileHandle.standardInput.readDataToEndOfFile())
            let service = MLXEmbeddingService()
            emit("• qvec: \(prompts.count) prompts, \(service.fingerprint)")
            for (index, prompt) in prompts.enumerated() {
                let vector = try await service.embedQuery(prompt)
                let bytes = vector.withUnsafeBytes { Data($0) }
                emit("qvec \(index) \(bytes.base64EncodedString())")
            }
            emit("qvec done: \(prompts.count)")
        } catch {
            emit("✗ qvec: \(error)")
        }
    }
}
