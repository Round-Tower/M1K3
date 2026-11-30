//
//  ResumableDownloadIntegrationTests.swift
//  M1K3MLXTests
//
//  Off by default (`M1K3_RESUME_INTEGRATION=1`, locally, never in CI): resumes a REAL LFS/Xet-backed
//  .safetensors from huggingface.co, pinned to a commit, to prove what the stub can only assume: that the Hub
//  answers with a redirect carrying `X-Linked-Etag`, that a Range + If-Range request survives it and comes back
//  206 with the Content-Range the rules expect, and that appending the tail onto a partial gives the same bytes
//  as a whole download. The file is `hf-internal-testing/tiny-random-gpt2`'s `model.safetensors` (453,864 bytes,
//  an LFS pointer with an Xet hash on the Hub), at commit 71034c5d. Everything lives in a temp directory: it never
//  touches the app container or the model cache.
//
//  Signed: Kev + claude-opus-5.5, 2026-11-30, Confidence 0.75. Prior: none (new file).
//  Review: Kev + claude-opus-5.5, 2026-11-30 (review fold S4) — the file is now one that is definitely LFS-backed and
//  pinned by commit, and the test asserts the redirect and the linked etag, not just the 206.
//

import CryptoKit
import Foundation
@testable import M1K3MLX
import Synchronization
import Testing

/// Records the headers of every redirect response, so the test can see what the Hub sent before the CDN.
private final class RedirectRecorder: NSObject, URLSessionTaskDelegate, @unchecked Sendable {
    let linkedEtags = Mutex<[String]>([])
    let redirects = Mutex(0)

    func urlSession(
        _: URLSession, task _: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
        newRequest request: URLRequest, completionHandler: @escaping (URLRequest?) -> Void
    ) {
        redirects.withLock { $0 += 1 }
        if let linked = response.value(forHTTPHeaderField: "X-Linked-Etag") { linkedEtags.withLock { $0.append(linked) } }
        completionHandler(request)
    }
}

@Suite(.enabled(if: ProcessInfo.processInfo.environment["M1K3_RESUME_INTEGRATION"] == "1"))
struct ResumableDownloadIntegrationTests {
    private let commit = "71034c5d8bde858ff824298bdedc65515b97d2b9"
    private var url: URL {
        URL(string: "https://huggingface.co/hf-internal-testing/tiny-random-gpt2/resolve/\(commit)/model.safetensors")!
    }

    private func sha256(_ data: Data) -> String {
        SHA256.hash(data: data).map { String(format: "%02x", $0) }.joined()
    }

    @Test("a real LFS file: the Hub redirects with X-Linked-Etag, Range + If-Range returns 206, and a resume is byte-identical")
    func resumesRealFile() async throws {
        var whole = URLRequest(url: url)
        whole.setValue("identity", forHTTPHeaderField: "Accept-Encoding")
        let recorder = RedirectRecorder()
        let session = URLSession(configuration: .ephemeral, delegate: recorder, delegateQueue: nil)
        let (reference, response) = try await session.data(for: whole)
        let http = try #require(response as? HTTPURLResponse)
        #expect(http.statusCode == 200)
        let etag = try #require(http.value(forHTTPHeaderField: "ETag"))
        #expect(reference.count == 453_864)

        // The Hub answered with a redirect, and it carried the LFS sha256 as X-Linked-Etag.
        #expect(recorder.redirects.withLock { $0 } >= 1)
        let linked = try #require(recorder.linkedEtags.withLock { $0 }.first)
        #expect(linked.trimmingCharacters(in: CharacterSet(charactersIn: "\"")) == sha256(reference))
        print("integration: redirects=\(recorder.redirects.withLock { $0 }) X-Linked-Etag=\(linked) CDN ETag=\(etag)")

        // The server honours Range + If-Range through the redirect.
        let offset = reference.count * 4 / 10
        var ranged = whole
        ranged.setValue("bytes=\(offset)-", forHTTPHeaderField: "Range")
        ranged.setValue(etag, forHTTPHeaderField: "If-Range")
        let (tail, rangedResponse) = try await session.data(for: ranged)
        let rangedHTTP = try #require(rangedResponse as? HTTPURLResponse)
        #expect(rangedHTTP.statusCode == 206)
        #expect(rangedHTTP.value(forHTTPHeaderField: "Content-Range")?.hasPrefix("bytes \(offset)-") == true)
        #expect(tail.count == reference.count - offset)

        // Our downloader: a partial holding the first 40%, resumed.
        let directory = FileManager.default.temporaryDirectory.appendingPathComponent("resume-live-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: directory) }
        let spec = ResumeSpec(
            name: "model.safetensors", url: url, revision: commit, expectedSize: reference.count,
            expectedSHA256: sha256(reference), repoDirectory: directory
        )
        try FileManager.default.createDirectory(at: spec.partialURL.deletingLastPathComponent(), withIntermediateDirectories: true)
        try reference.prefix(offset).write(to: spec.partialURL)
        try ResumablePartials.writeRecord(
            PartialRecord(
                url: url.absoluteString, revision: commit, expectedSize: reference.count, etag: etag,
                linkedEtag: linked, spliced: false
            ),
            at: spec.recordURL
        )
        try await ResumableFileDownloader(tailRewind: 0).download(spec) { _ in }
        #expect(try Data(contentsOf: spec.destination) == reference)
    }
}
