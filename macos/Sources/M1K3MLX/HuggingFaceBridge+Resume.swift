//
//  HuggingFaceBridge+Resume.swift
//  M1K3MLX
//
//  The seam between `HubApiDownloader.download` and `ResumableFileDownloader`: which files take the
//  resumable path (a pinned repo's weight files, `WeightIntegrity.isWeightFile`: MLX `.safetensors` shards and a
//  LiteRT `.litertlm` bundle, nothing else), where they come from, and how a failure maps back onto the errors
//  the bridge's existing catch arms already understand.
//
//  It runs BEFORE `hub.snapshot`. When it has put a shard in place at its pinned size and written Hub's own
//  `.metadata` for it, Hub finds the file present and matching and skips it, then fetches the small files
//  as it always did. If anything here is skipped (unpinned repo, shard already whole), Hub does the job
//  exactly as before, so the worst case of this file being wrong is today's behaviour.
//
//  Signed: Kev + claude-opus-5.5, 2026-11-30, Confidence 0.75 (pure selection and error mapping pinned;
//  the live Hub handshake is a device check owed). Prior: none (new file).
//  Review: Kev + claude-opus-5-5, 2026-12-18 — `resumableShards` picks weights by `WeightIntegrity.isWeightFile`, the
//  rule `fetchedCut` and the quarantine reclaim read too. Still `.safetensors` only: no behaviour change.
//  Confidence 0.9.
//  Review: Kev + claude-opus-5-5, 2026-12-18 — the rule now takes `.litertlm` too, so LiteRT's 2.5–3.5 GB bundle
//  (pinned in LiteRTCatalogue, handed in per call) resumes with Range instead of restarting from zero, and gets Hub's
//  `.metadata` with its sha256 as the etag. `enforce` still judges it before the load returns. Confidence 0.8 — the
//  kill-at-half-and-relaunch drill is a launch check owed.
//

import Foundation
import Hub
import M1K3Inference
import os

private let resumeBridgeLog = Logger(subsystem: "app.m1k3", category: "model-download")

extension HubApiDownloader {
    /// The pinned weight shards a download matching `patterns` fetches: the files that take the resumable path.
    static func resumableShards(pin: WeightIntegrity.Pin?, patterns: [String]) -> [(name: String, file: WeightIntegrity.PinnedFile)] {
        guard let pin else { return [] }
        return pin.files
            .filter { name, _ in
                WeightIntegrity.isWeightFile(name)
                    && patterns.contains { RepoSizeEstimate.matches(repoPath: name, pattern: $0) }
            }
            .map { (name: $0.key, file: $0.value) }
            .sorted { $0.name < $1.name }
    }

    /// `https://huggingface.co/<repo>/resolve/<revision>/<name>`, built the way Hub builds its own source URL.
    static func resolveURL(endpoint: URL, repoID: String, revision: String, name: String) -> URL {
        endpoint.appending(path: repoID).appending(path: "resolve").appending(component: revision).appending(path: name)
    }

    /// Put every missing pinned shard in place, resuming what an earlier attempt left. `progress` gets
    /// `(bytes held for the shard being fetched, its pinned size)`.
    static func fetchShardsResumably(
        repoID: String,
        revision: String,
        directory: URL,
        pin: WeightIntegrity.Pin?,
        patterns: [String],
        endpoint: URL = URL(string: "https://huggingface.co")!,
        downloader: ResumableFileDownloader = ResumableFileDownloader(),
        progress: @escaping @Sendable (Int, Int) -> Void = { _, _ in }
    ) async throws {
        let shards = resumableShards(pin: pin, patterns: patterns)
        guard !shards.isEmpty else { return }
        let removed = ResumablePartials.sweep(repoDirectory: directory, currentRevision: revision)
        if removed > 0 { resumeBridgeLog.notice("\(repoID, privacy: .public) swept \(removed) stale partial(s)") }

        let fm = FileManager.default
        for (name, file) in shards {
            let destination = directory.appendingPathComponent(name)
            if let size = ResumablePartials.size(of: destination) {
                // Whole: Hub judges it (metadata, hash) as before. Wrong size is wrong whatever it holds, and it
                // would sit on the name the finished shard needs.
                if size == file.size { continue }
                resumeBridgeLog.notice("\(name, privacy: .public) on disk is \(size) bytes, pinned is \(file.size); removing it")
                try? fm.removeItem(at: destination)
            }
            let spec = ResumeSpec(
                name: name,
                url: resolveURL(endpoint: endpoint, repoID: repoID, revision: revision, name: name),
                revision: revision,
                expectedSize: file.size,
                expectedSHA256: file.sha256,
                repoDirectory: directory
            )
            do {
                try await downloader.download(spec) { progress($0, file.size) }
            } catch {
                throw hubError(for: error, name: name)
            }
            writeHubMetadata(commit: revision, etag: file.sha256, name: name, directory: directory)
        }
    }

    /// The existing catch arms in `download` speak Hub's errors: `authorizationRequired` falls back to a local copy
    /// (Hub's own "the repo isn't there" shape: 401 or 404 on the Hub). A 403 is NOT mapped to it: mid-download it is
    /// the CDN refusing (an expired signature, a block), and falling back to a partial folder would hide it.
    static func hubError(for error: Error, name _: String) -> Error {
        guard case let ResumableDownloadError.httpStatus(code, _) = error else { return error }
        switch code {
        case 401, 404: return Hub.HubClientError.authorizationRequired
        default: return Hub.HubClientError.httpStatusCode(code)
        }
    }

    /// Hub's `<commit>\n<etag>\n<timestamp>\n` record, so its own pass sees the shard as already fetched instead
    /// of hashing a gigabyte to find out. The etag of an LFS file is its sha256, which is what the pin holds.
    static func writeHubMetadata(commit: String, etag: String, name: String, directory: URL) {
        let url = directory.appendingPathComponent(".cache/huggingface/download").appendingPathComponent(name + ".metadata")
        let body = "\(commit)\n\(etag)\n\(Date().timeIntervalSince1970)\n"
        try? FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
        try? body.write(to: url, atomically: true, encoding: .utf8)
    }
}
