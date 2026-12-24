//
//  MLXPathShared.swift
//  M1K3MLX
//
//  What the LiteRT-LM brain (M1K3LiteRT, ADR 0013) borrows from the MLX path, at `package`
//  level so nothing outside this Swift package sees it and no MLX file changes shape. A
//  LiteRT brain renders its prompt with the SAME message mapping, chat template and tool
//  specs as the MLX gemma-4 brain, downloads through the SAME template-healing downloader and
//  `WeightIntegrityScan` (by commit, size and sha256, with the pin `LiteRTCatalogue` hands over per
//  call), and parses calls with the SAME mlx-swift-lm processor; only the engine that runs the
//  prompt differs. One home, so the two engines can never drift on what the model is shown.
//
//  Signed: Kev + claude-opus-5-5, 2026-12-17, Confidence 0.8. Prior: Unknown (new file).
//  Review: Kev + claude-opus-5-5, 2026-12-17 — the pinning claim narrowed: the LiteRT tokenizer repos are pinned
//  by revision, not yet in PinnedWeights (the review's finding). Confidence 0.8.
//  Review: Kev + claude-opus-5-5, 2026-12-18 — `download(repo:pin:)` replaces `download(repo:revision:files:)`: it
//  asks for exactly the pin's files through the downloader's per-call pin, so they are hash-checked and a verified
//  load makes no Hub call, then requires every pinned file (`WeightIntegrityScan.requireVerified`), so an offline
//  fallback can't hand LiteRT a half-complete folder. That closes the 2026-12-17 narrowing: the pins live in
//  LiteRTCatalogue, not PinnedWeights (ADR 0013 says why). Confidence 0.85 — the zero-network load is owed a
//  launch check.
//  Review: Kev + claude-opus-5-5, 2026-12-18 — `localFolder(repo:)`: the store folder a download fills, so LiteRT can
//  clear the retired LiteRTFileCheck's `.verified` marker from its bundle folder before the download. Path only.
//  Confidence 0.9.
//  Review: Kev + Claude Code, 2026-12-24 — a download cancelled between files throws `CancellationError` before
//  `requireVerified`, so a deliberate stop never reads as missing pinned files. Confidence 0.9.

import Foundation
import Hub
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

    /// Fetch exactly the files `pin` names, at its commit, into the app's model store (the container's Application
    /// Support, never Caches), and return the repo's local folder only when every one of them is there and matches.
    /// It goes through the same downloader and `WeightIntegrityScan` the MLX brains use, with `pin` handed over for
    /// this call: a verified folder returns before any Hub call, a stale Gemma 4 template is healed on the way in,
    /// a mismatch is deleted and refused (`WeightTamperError`), and a pinned file still missing is refused by name
    /// (`PinnedFilesIncomplete`). The pins live in `LiteRTCatalogue`, never in PinnedWeights (ADR 0013).
    package static func download(
        repo: String, pin: WeightIntegrity.Pin,
        progress: @escaping @Sendable (Progress) -> Void = { _ in }
    ) async throws -> URL {
        try await download(repo: repo, pin: pin, using: .llmDefault, progress: progress)
    }

    /// The seam: the same download through any downloader (a test's offline HubApi over a temp folder).
    static func download(
        repo: String, pin: WeightIntegrity.Pin, using downloader: HubApiDownloader,
        progress: @escaping @Sendable (Progress) -> Void = { _ in }
    ) async throws -> URL {
        let folder = try await downloader.download(
            id: repo, revision: pin.revision, matching: pin.files.keys.sorted(), useLatest: false, pin: pin,
            progressHandler: progress
        )
        // Hub's snapshot returns early, without throwing, when the task is cancelled between files: the files that leaves
        // missing are a stop, not a refusal.
        try Task.checkCancellation()
        try WeightIntegrityScan.requireVerified(directory: folder, pin: pin, repoID: repo)
        return folder
    }

    /// The repo's folder in the app's model store: where `download(repo:pin:)` puts its files, whether or not they
    /// are there yet. Path resolution only, nothing is created or read.
    package static func localFolder(repo: String) -> URL {
        HubApiDownloader.llmDefault.hub.localRepoLocation(Hub.Repo(id: repo))
    }

    /// The tokenizer the MLX path loads for a folder (swift-transformers' AutoTokenizer).
    package static func loadTokenizer(from directory: URL) async throws -> any MLXLMCommon.Tokenizer {
        try await TransformersTokenizerLoader().load(from: directory)
    }
}
