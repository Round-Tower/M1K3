//
//  ResumableDownloadIntegrationTests.swift
//  M1K3MLXTests
//
//  Off by default (`M1K3_RESUME_INTEGRATION=1`, locally, never in CI): resumes a REAL small file from
//  huggingface.co to prove the two things the stub can only assume: that a Range + If-Range request survives
//  the Hub -> CDN redirect and comes back 206 with the Content-Range the rules expect, and that appending
//  the tail onto a partial gives the same bytes as a whole download. Everything lives in a temp directory:
//  it never touches the app container or the model cache.
//
//  Signed: Kev + claude-opus-5.5, 2026-11-30, Confidence 0.7. Prior: none (new file).
//

import CryptoKit
import Foundation
@testable import M1K3MLX
import Testing

@Suite(.enabled(if: ProcessInfo.processInfo.environment["M1K3_RESUME_INTEGRATION"] == "1"))
struct ResumableDownloadIntegrationTests {
    private let url = URL(string: "https://huggingface.co/openai-community/gpt2/resolve/main/tokenizer.json")!

    @Test("a real Range + If-Range request through the Hub redirect returns 206 and resumes to identical bytes")
    func resumesRealFile() async throws {
        // The whole file, and the validator the CDN served it with.
        var whole = URLRequest(url: url)
        whole.setValue("identity", forHTTPHeaderField: "Accept-Encoding")
        let (reference, response) = try await URLSession.shared.data(for: whole)
        let http = try #require(response as? HTTPURLResponse)
        #expect(http.statusCode == 200)
        let etag = try #require(http.value(forHTTPHeaderField: "ETag"))
        #expect(reference.count > 100_000)

        // The server honours Range through the redirect.
        let offset = reference.count * 4 / 10
        var ranged = whole
        ranged.setValue("bytes=\(offset)-", forHTTPHeaderField: "Range")
        ranged.setValue(etag, forHTTPHeaderField: "If-Range")
        let (tail, rangedResponse) = try await URLSession.shared.data(for: ranged)
        let rangedHTTP = try #require(rangedResponse as? HTTPURLResponse)
        #expect(rangedHTTP.statusCode == 206)
        #expect(rangedHTTP.value(forHTTPHeaderField: "Content-Range")?.hasPrefix("bytes \(offset)-") == true)
        #expect(tail.count == reference.count - offset)

        // Our downloader: a partial holding the first 40%, resumed.
        let directory = FileManager.default.temporaryDirectory.appendingPathComponent("resume-live-\(UUID().uuidString)")
        defer { try? FileManager.default.removeItem(at: directory) }
        let spec = ResumeSpec(
            name: "tokenizer.json", url: url, revision: "main", expectedSize: reference.count,
            expectedSHA256: SHA256.hash(data: reference).map { String(format: "%02x", $0) }.joined(),
            repoDirectory: directory
        )
        try FileManager.default.createDirectory(at: spec.partialURL.deletingLastPathComponent(), withIntermediateDirectories: true)
        try reference.prefix(offset).write(to: spec.partialURL)
        try ResumablePartials.writeRecord(
            PartialRecord(url: url.absoluteString, revision: "main", expectedSize: reference.count, etag: etag, spliced: false),
            at: spec.recordURL
        )
        try await ResumableFileDownloader().download(spec) { _ in }
        #expect(try Data(contentsOf: spec.destination) == reference)
    }
}
