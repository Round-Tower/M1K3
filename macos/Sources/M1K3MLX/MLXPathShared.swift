//
//  MLXPathShared.swift
//  M1K3MLX
//
//  What the LiteRT-LM brain (M1K3LiteRT, ADR 0013) borrows from the MLX path, at `package`
//  level so nothing outside this Swift package sees it and no MLX file changes shape. A
//  LiteRT brain renders its prompt with the SAME message mapping, chat template and tool
//  specs as the MLX gemma-4 brain, downloads through the SAME template-healing downloader (by
//  pinned revision; hash-checked only once its repos join the ADR 0002 manifest, owed), and parses calls with the SAME mlx-swift-lm processor; only the engine that
//  runs the prompt differs. One home, so the two engines can never drift on what the model
//  is shown.
//
//  Signed: Kev + claude-opus-5-5, 2026-12-17, Confidence 0.8. Prior: Unknown (new file).
//  Review: Kev + claude-opus-5-5, 2026-12-17 — the pinning claim narrowed: the LiteRT tokenizer repos are pinned
//  by revision, not yet in PinnedWeights (the review's finding). Confidence 0.8.

import Foundation
import M1K3Inference
import MLXLMCommon

package enum MLXPathShared {
    /// The transcript as the chat template sees it, exactly as `MLXToolTurnSession` builds it.
    package static func templateInputs(
        transcript: [ToolMessage], tools: [ToolDefinition], format: ToolCallFormat, imagesAllowed: Bool
    ) -> (chat: [Chat.Message], specs: [ToolSpec]?) {
        let specs = MLXToolMapping.prefixInputs(for: tools).specs
        return MLXToolMapping.templateInputs(
            chat: transcript.map {
                MLXToolMapping.chatMessage(from: $0, format: format, imagesAllowed: imagesAllowed, liquid: nil)
            },
            specs: specs, format: format, liquid: nil
        )
    }

    package static func parsedToolCall(_ call: MLXLMCommon.ToolCall) -> ParsedToolCall {
        MLXToolMapping.parsedToolCall(from: call)
    }

    package static func rejectionSummary(_ rejections: [RejectedToolCall]) -> String {
        ToolTurnDiagnostics.rejectionSummary(rejections)
    }

    package static func logRejected(_ rejection: RejectedToolCall, label: String) {
        ToolTurnDiagnostics.logRejected(rejection, label: label)
    }

    /// Fetch `files` of `repo` at `revision` into the app's model store (the container's
    /// Application Support, never Caches), through the downloader that pins and hash-checks what
    /// the PinnedWeights manifest lists and heals a stale Gemma 4 chat template on the way in. Returns the repo's local folder.
    package static func download(
        repo: String, revision: String?, files: [String],
        progress: @escaping @Sendable (Progress) -> Void = { _ in }
    ) async throws -> URL {
        try await HubApiDownloader.llmDefault.download(
            id: repo, revision: revision, matching: files, useLatest: false, progressHandler: progress
        )
    }

    /// The tokenizer the MLX path loads for a folder (swift-transformers' AutoTokenizer).
    package static func loadTokenizer(from directory: URL) async throws -> any MLXLMCommon.Tokenizer {
        try await TransformersTokenizerLoader().load(from: directory)
    }
}
