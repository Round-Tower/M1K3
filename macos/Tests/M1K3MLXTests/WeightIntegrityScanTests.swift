//
//  WeightIntegrityScanTests.swift
//  M1K3MLXTests
//
//  Real filesystem tests for the enforcement layer.
//
//  These exist because review correctly called out that the IO half had no
//  direct coverage, and that the reason given for it was wrong. The header of
//  WeightIntegrityScan claimed the metallib wall as the excuse — but that file
//  imports CryptoKit, Foundation and os, and nothing else. There is no Metal
//  here, so nothing stops a temp directory and a real SHA256 from running
//  under `swift test`. The excuse was inherited reflexively from the rest of
//  M1K3MLX rather than checked.
//
//  What actually cannot be tested here is the refusal reaching a real model
//  load, which needs the app bundle. Everything below — hashing, the receipt
//  round-trip, the throw — is ordinary file IO.
//
//  Signed (this contribution only): Kev + claude-opus-5-5, 2026-12-18 — the quarantine gate: a verified pin
//  with no weight file (the LiteRT tokenizer files) writes its receipt but never reclaims the folder's
//  quarantined partial; a pin holding a weight file still does; and the `isWeightFile` truth table. Then
//  `requireVerified`: a pinned file still missing is refused by name (`PinnedFilesIncomplete`), wrong bytes are
//  still tampering and deleted, and a whole folder passes. Confidence 0.85. Prior: Unknown.
//  Review: Kev + claude-opus-5-5, 2026-12-18 — a `.litertlm` bundle is a weight file: a verified bundle pin reclaims
//  the quarantine, and enforce leaves nothing of ours inside the repo folder (the receipt sits beside it, where
//  LiteRTFileCheck's retired marker did not). Confidence 0.85.
//

import Foundation
@testable import M1K3MLX
import Testing

struct WeightIntegrityScanTests {
    /// A temp directory that cleans itself up, standing in for a model cache.
    private struct Sandbox: ~Copyable {
        let url: URL

        init() throws {
            url = URL(fileURLWithPath: NSTemporaryDirectory())
                .appendingPathComponent("weight-integrity-\(UUID().uuidString)")
            try FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
        }

        func write(_ contents: String, to name: String) throws {
            try Data(contents.utf8).write(to: url.appendingPathComponent(name))
        }

        /// Mimics HubApi's own provenance record: `<dir>/.cache/huggingface/
        /// download/<file>.metadata`, whose first line is the commit the file
        /// was fetched at.
        func writeDownloadMetadata(commit: String, for name: String) throws {
            let dir = url.appendingPathComponent(".cache/huggingface/download")
            try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
            try Data("\(commit)\netag\n0\n".utf8)
                .write(to: dir.appendingPathComponent("\(name).metadata"))
        }

        deinit { try? FileManager.default.removeItem(at: url) }
    }

    private static func sha256Hex(_ text: String) -> String {
        // Mirrors the production hash so fixtures stay honest: the pin must
        // hold the digest of the bytes actually written, not a made-up one.
        var hasher = SHA256Fixture()
        hasher.update(Data(text.utf8))
        return hasher.hexDigest()
    }

    private static func pin(revision: String = "abc", contents: [String: String]) -> WeightIntegrity.Pin {
        var files: [String: WeightIntegrity.PinnedFile] = [:]
        for (name, body) in contents {
            files[name] = .init(size: Data(body.utf8).count, sha256: sha256Hex(body))
        }
        return .init(revision: revision, files: files)
    }

    @Test("matching bytes verify, and leave a receipt behind")
    func verifiesAndWritesReceipt() throws {
        let sandbox = try Sandbox()
        try sandbox.write("weights", to: "model.safetensors")
        let pin = Self.pin(contents: ["model.safetensors": "weights"])

        try WeightIntegrityScan.enforce(directory: sandbox.url, pin: pin, repoID: "org/repo")

        #expect(WeightIntegrityScan.receiptExists(forModelAt: sandbox.url))
    }

    @Test("a file whose bytes disagree with the pin is deleted with its Hub record, and the error is thrown")
    func tamperDeletesAndThrows() throws {
        let sandbox = try Sandbox()
        try sandbox.write("poisoned", to: "model.safetensors")
        try sandbox.writeDownloadMetadata(commit: "abc", for: "model.safetensors")
        // Pin the digest of different content of the SAME length, so this is a
        // digest disagreement rather than a size one.
        let pin = Self.pin(contents: ["model.safetensors": "weights!"])

        #expect(throws: WeightTamperError.self) {
            try WeightIntegrityScan.enforce(directory: sandbox.url, pin: pin, repoID: "org/repo")
        }

        let fm = FileManager.default
        #expect(!fm.fileExists(atPath: sandbox.url.appendingPathComponent("model.safetensors").path))
        #expect(!fm.fileExists(atPath: sandbox.url.appendingPathComponent(".cache/huggingface/download/model.safetensors.metadata").path))
        #expect(!WeightIntegrityScan.receiptExists(forModelAt: sandbox.url))
    }

    @Test("the evidence line names repo, file, revision, both hashes, both sizes and the source URL")
    func evidenceLine() {
        let pin = Self.pin(revision: "r".padding(toLength: 40, withPad: "r", startingAt: 0), contents: ["model.safetensors": "weights!"])
        let observed = ["model.safetensors": WeightIntegrity.ObservedFile(size: 8, sha256: Self.sha256Hex("poisoned"))]
        let line = WeightIntegrityScan.tamperEvidence(repoID: "org/repo", name: "model.safetensors", pin: pin, observed: observed)
        for piece in [
            "repo=org/repo", "file=model.safetensors", "revision=\(pin.revision)",
            "expectedSha256=\(Self.sha256Hex("weights!"))", "actualSha256=\(Self.sha256Hex("poisoned"))",
            "expectedSize=8", "actualSize=8", "source=https://huggingface.co/org/repo/resolve/\(pin.revision)/model.safetensors",
        ] {
            #expect(line.contains(piece), "missing \(piece)")
        }
    }

    @Test("a wrong-sized file is deleted too, and its evidence says the hash was skipped")
    func wrongSizeDeleted() throws {
        let sandbox = try Sandbox()
        try sandbox.write("short", to: "model.safetensors")
        let pin = Self.pin(contents: ["model.safetensors": "weights!"])
        #expect(throws: WeightTamperError.self) {
            try WeightIntegrityScan.enforce(directory: sandbox.url, pin: pin, repoID: "org/repo")
        }
        #expect(!FileManager.default.fileExists(atPath: sandbox.url.appendingPathComponent("model.safetensors").path))
        let line = WeightIntegrityScan.tamperEvidence(
            repoID: "o/r", name: "model.safetensors", pin: pin,
            observed: ["model.safetensors": .init(size: 5, sha256: "")]
        )
        #expect(line.contains("not hashed (size differs)"))
    }

    @Test("a file that matches the pin is left exactly as it was")
    func matchingFileUntouched() throws {
        let sandbox = try Sandbox()
        try sandbox.write("weights", to: "model.safetensors")
        let url = sandbox.url.appendingPathComponent("model.safetensors")
        let before = try FileManager.default.attributesOfItem(atPath: url.path)[.modificationDate] as? Date
        let pin = Self.pin(contents: ["model.safetensors": "weights"])
        try WeightIntegrityScan.enforce(directory: sandbox.url, pin: pin, repoID: "org/repo")
        #expect(try Data(contentsOf: url) == Data("weights".utf8))
        #expect(try FileManager.default.attributesOfItem(atPath: url.path)[.modificationDate] as? Date == before)
    }

    @Test("a download still in flight is incomplete, not an alarm, and writes no receipt")
    func inFlightDownloadIsSilent() throws {
        let sandbox = try Sandbox()
        let pin = Self.pin(contents: ["model.safetensors": "weights", "config.json": "{}"])

        // Nothing on disk yet — the ordinary first-run state.
        try WeightIntegrityScan.enforce(directory: sandbox.url, pin: pin, repoID: "org/repo")

        #expect(!WeightIntegrityScan.receiptExists(forModelAt: sandbox.url))
    }

    /// The receipt exists to avoid re-hashing gigabytes on every launch, so
    /// "it was actually reused" is the behaviour worth pinning — not merely
    /// that a file appeared.
    @Test("a second verification reuses the receipt instead of rehashing")
    func receiptIsReused() throws {
        let sandbox = try Sandbox()
        try sandbox.write("weights", to: "model.safetensors")
        let pin = Self.pin(contents: ["model.safetensors": "weights"])

        try WeightIntegrityScan.enforce(directory: sandbox.url, pin: pin, repoID: "org/repo")

        // Corrupt the bytes WITHOUT changing size or mtime. A rehash would now
        // fail; reuse of the receipt means it passes. That is exactly the trade
        // the receipt makes, and it is only sound because a genuine re-download
        // bumps mtime (covered by the next test).
        //
        // Both writes are stamped to the SAME fixed instant rather than reading
        // and restoring the original: setAttributes does not round-trip a Date
        // with full fidelity, so restoring "the old mtime" produced a value
        // that differed slightly and defeated the very reuse under test.
        let target = sandbox.url.appendingPathComponent("model.safetensors")
        let frozen = Date(timeIntervalSinceReferenceDate: 700_000_000)
        try FileManager.default.setAttributes([.modificationDate: frozen], ofItemAtPath: target.path)
        try WeightIntegrityScan.enforce(directory: sandbox.url, pin: pin, repoID: "org/repo")

        try Data("WEIGHTS".utf8).write(to: target)
        try FileManager.default.setAttributes([.modificationDate: frozen], ofItemAtPath: target.path)

        try WeightIntegrityScan.enforce(directory: sandbox.url, pin: pin, repoID: "org/repo")
    }

    /// The security-review finding that mattered most, end to end: a re-fetch
    /// at the same size must not inherit the old attestation.
    @Test("a re-downloaded file at the same size is rehashed, and refused if wrong")
    func refetchIsRehashed() throws {
        let sandbox = try Sandbox()
        try sandbox.write("weights", to: "model.safetensors")
        let pin = Self.pin(contents: ["model.safetensors": "weights"])

        try WeightIntegrityScan.enforce(directory: sandbox.url, pin: pin, repoID: "org/repo")

        // Same length, different bytes, and a fresh mtime — a hostile re-serve.
        let target = sandbox.url.appendingPathComponent("model.safetensors")
        try Data("WEIGHTS".utf8).write(to: target)
        try FileManager.default.setAttributes(
            [.modificationDate: Date().addingTimeInterval(60)],
            ofItemAtPath: target.path
        )

        #expect(throws: WeightTamperError.self) {
            try WeightIntegrityScan.enforce(directory: sandbox.url, pin: pin, repoID: "org/repo")
        }
    }

    @Test("a receipt planted in the model directory cannot vouch for anything")
    func plantedReceiptIsIgnored() throws {
        let sandbox = try Sandbox()
        try sandbox.write("poisoned", to: "model.safetensors")
        let pin = Self.pin(contents: ["model.safetensors": "weights!"])

        // The download globs include "*.json", so a hostile repo can ship a
        // file named like a receipt and have it land right here. Receipts
        // therefore live outside the directory the downloader writes to, and
        // anything planted inside it is inert.
        let forged = """
        {"revision":"abc","files":{"model.safetensors":{"size":8,"modified":0}}}
        """
        try sandbox.write(forged, to: ".m1k3-weight-receipt.json")
        try sandbox.write(forged, to: "m1k3-weight-receipt.json")

        #expect(throws: WeightTamperError.self) {
            try WeightIntegrityScan.enforce(directory: sandbox.url, pin: pin, repoID: "org/repo")
        }
    }

    /// A false accusation is its own kind of failure.
    ///
    /// After a re-pin (a brain promotion), a user still holding the PREVIOUS
    /// release's weights has bytes that legitimately disagree with the new
    /// manifest. Online that is invisible — the new revision downloads first.
    /// But `download`'s offline and auth-required exits hand back the stale
    /// local copy and then verify it, so an honest user launching without a
    /// network got `WeightTamperError`: a supply-chain accusation, on a path
    /// deliberately built never to self-heal.
    ///
    /// HubApi records the commit each file was fetched at, which distinguishes
    /// "these are last release's weights" from "these bytes are wrong".
    @Test("weights from a previous pinned revision read as stale, never as tampering")
    func staleRevisionIsNotTampering() throws {
        let sandbox = try Sandbox()
        try sandbox.write("old weights", to: "model.safetensors")
        try sandbox.writeDownloadMetadata(commit: "0000000000000000000000000000000000000000", for: "model.safetensors")

        // The pin expects different bytes at a different commit — exactly the
        // post-promotion state.
        let pin = Self.pin(
            revision: "1111111111111111111111111111111111111111",
            contents: ["model.safetensors": "new weights"]
        )

        #expect(throws: WeightsStaleError.self) {
            try WeightIntegrityScan.enforce(directory: sandbox.url, pin: pin, repoID: "org/repo")
        }
    }

    @Test("bytes that disagree at the PINNED commit are still tampering")
    func wrongBytesAtPinnedCommitStillTamper() throws {
        let sandbox = try Sandbox()
        try sandbox.write("poisoned!", to: "model.safetensors")
        try sandbox.writeDownloadMetadata(commit: "1111111111111111111111111111111111111111", for: "model.safetensors")

        let pin = Self.pin(
            revision: "1111111111111111111111111111111111111111",
            contents: ["model.safetensors": "weights!!"]
        )

        #expect(throws: WeightTamperError.self) {
            try WeightIntegrityScan.enforce(directory: sandbox.url, pin: pin, repoID: "org/repo")
        }
    }

    @Test("an unpinned repo is left alone entirely")
    func unpinnedIsUntouched() throws {
        let sandbox = try Sandbox()
        try sandbox.write("anything", to: "model.safetensors")

        try WeightIntegrityScan.enforce(directory: sandbox.url, pin: nil, repoID: "org/unpinned")

        #expect(!WeightIntegrityScan.receiptExists(forModelAt: sandbox.url))
    }

    // MARK: - isFullyPresentAndVerified (#72 item 1: the useLatest pre-network check)

    /// The decision `HubApiDownloader.download` needs before it ever touches
    /// the network (#72 item 1): every pinned file present AND byte-verified.
    /// Shares `enforce`'s own decision core rather than a second verdict path
    /// — the same idiom `WeightImport.verifiedAlready` already used, now
    /// factored out here so both callers reuse ONE implementation.
    @Test("a fully downloaded, byte-matching directory is fully present and verified")
    func fullyVerifiedDirectoryIsRecognised() throws {
        let sandbox = try Sandbox()
        try sandbox.write("weights", to: "model.safetensors")
        try sandbox.write("{}", to: "config.json")
        let pin = Self.pin(contents: ["model.safetensors": "weights", "config.json": "{}"])

        #expect(WeightIntegrityScan.isFullyPresentAndVerified(directory: sandbox.url, pin: pin, repoID: "org/repo"))
    }

    @Test("a partial download (missing pinned files) is NOT fully present and verified")
    func partialDownloadIsNotFullyVerified() throws {
        let sandbox = try Sandbox()
        try sandbox.write("weights", to: "model.safetensors")
        // config.json never arrived — an ordinary in-flight download.
        let pin = Self.pin(contents: ["model.safetensors": "weights", "config.json": "{}"])

        #expect(!WeightIntegrityScan.isFullyPresentAndVerified(directory: sandbox.url, pin: pin, repoID: "org/repo"))
    }

    @Test("a tampered file is NOT fully present and verified")
    func tamperedDirectoryIsNotFullyVerified() throws {
        let sandbox = try Sandbox()
        try sandbox.write("poisoned", to: "model.safetensors")
        let pin = Self.pin(contents: ["model.safetensors": "weights!"])

        #expect(!WeightIntegrityScan.isFullyPresentAndVerified(directory: sandbox.url, pin: pin, repoID: "org/repo"))
    }

    @Test("a directory holding a previous pinned revision's weights is NOT fully present and verified")
    func staleRevisionIsNotFullyVerified() throws {
        let sandbox = try Sandbox()
        try sandbox.write("old weights", to: "model.safetensors")
        try sandbox.writeDownloadMetadata(commit: "0000000000000000000000000000000000000000", for: "model.safetensors")
        let pin = Self.pin(
            revision: "1111111111111111111111111111111111111111",
            contents: ["model.safetensors": "new weights"]
        )

        #expect(!WeightIntegrityScan.isFullyPresentAndVerified(directory: sandbox.url, pin: pin, repoID: "org/repo"))
    }

    @Test("a verified directory also leaves a receipt behind, same as enforce")
    func fullyVerifiedWritesReceiptToo() throws {
        let sandbox = try Sandbox()
        try sandbox.write("weights", to: "model.safetensors")
        let pin = Self.pin(contents: ["model.safetensors": "weights"])

        #expect(WeightIntegrityScan.isFullyPresentAndVerified(directory: sandbox.url, pin: pin, repoID: "org/repo"))
        #expect(WeightIntegrityScan.receiptExists(forModelAt: sandbox.url))
    }

    // MARK: - 2026-12-18: the quarantine is reclaimed only on weight evidence

    /// A Hub-shaped `<org>/<repo>` folder inside the sandbox, with a quarantined partial beside it, so the
    /// quarantine and the receipt (both siblings of the repo folder) stay inside the sandbox too.
    private static func repoWithQuarantine(in sandbox: borrowing Sandbox) throws -> (repo: URL, quarantine: URL) {
        let repo = sandbox.url.appendingPathComponent("org/repo")
        try FileManager.default.createDirectory(at: repo, withIntermediateDirectories: true)
        let quarantine = ModelCacheIntegrity.quarantineURL(for: repo)
        try FileManager.default.createDirectory(at: quarantine, withIntermediateDirectories: true)
        try Data("partial".utf8).write(to: quarantine.appendingPathComponent("model-00001-of-00002.safetensors"))
        return (repo, quarantine)
    }

    /// The LiteRT tokenizer folder is also an MLX eval brain's folder. A pin of its tokenizer files alone must not
    /// delete that brain's quarantined partial: nothing in it says a good copy of the weights is in place.
    @Test("a verified pin with no weight file writes its receipt but leaves the quarantine alone")
    func tokenizerOnlyPinKeepsTheQuarantine() throws {
        let sandbox = try Sandbox()
        let (repo, quarantine) = try Self.repoWithQuarantine(in: sandbox)
        let contents = ["tokenizer.json": "{\"model\":{}}", "tokenizer_config.json": "{}"]
        for (name, body) in contents {
            try Data(body.utf8).write(to: repo.appendingPathComponent(name))
        }

        try WeightIntegrityScan.enforce(directory: repo, pin: Self.pin(contents: contents), repoID: "org/repo")

        #expect(WeightIntegrityScan.receiptExists(forModelAt: repo))
        #expect(FileManager.default.fileExists(atPath: quarantine.path))
    }

    @Test("a verified pin holding a weight file still reclaims the quarantine")
    func weightPinReclaimsTheQuarantine() throws {
        let sandbox = try Sandbox()
        let (repo, quarantine) = try Self.repoWithQuarantine(in: sandbox)
        try Data("weights".utf8).write(to: repo.appendingPathComponent("model.safetensors"))

        try WeightIntegrityScan.enforce(
            directory: repo, pin: Self.pin(contents: ["model.safetensors": "weights"]), repoID: "org/repo"
        )

        #expect(WeightIntegrityScan.receiptExists(forModelAt: repo))
        #expect(!FileManager.default.fileExists(atPath: quarantine.path))
    }

    /// A LiteRT bundle is the whole model in one file, so a verified bundle pin is weight evidence like a shard.
    @Test("a verified pin holding only a .litertlm bundle reclaims the quarantine")
    func bundlePinReclaimsTheQuarantine() throws {
        let sandbox = try Sandbox()
        let (repo, quarantine) = try Self.repoWithQuarantine(in: sandbox)
        try Data("bundle".utf8).write(to: repo.appendingPathComponent("gemma.litertlm"))

        try WeightIntegrityScan.enforce(
            directory: repo, pin: Self.pin(contents: ["gemma.litertlm": "bundle"]), repoID: "org/repo"
        )

        #expect(WeightIntegrityScan.receiptExists(forModelAt: repo))
        #expect(!FileManager.default.fileExists(atPath: quarantine.path))
    }

    /// The receipt lives beside the repo folder, never in it: a verified bundle leaves nothing of ours inside, so
    /// Hub's offline walk (which needs a `.metadata` for every visible file) never trips on a marker of ours.
    @Test("a verified bundle leaves only its pinned files in the repo folder: the receipt sits outside it")
    func verifiedBundleLeavesNoMarkerInside() throws {
        let sandbox = try Sandbox()
        let repo = sandbox.url.appendingPathComponent("org/repo")
        try FileManager.default.createDirectory(at: repo, withIntermediateDirectories: true)
        try Data("bundle".utf8).write(to: repo.appendingPathComponent("gemma.litertlm"))

        try WeightIntegrityScan.enforce(
            directory: repo, pin: Self.pin(contents: ["gemma.litertlm": "bundle"]), repoID: "org/repo"
        )

        #expect(WeightIntegrityScan.receiptExists(forModelAt: repo))
        #expect(try FileManager.default.contentsOfDirectory(atPath: repo.path).sorted() == ["gemma.litertlm"])
    }

    /// LiteRTFileCheck only refused a bundle that failed its pin. Through the shared seam ADR 0002's delete-and-retry
    /// applies to it as to MLX weights: the bad bytes go, so the next online load fetches a fresh copy.
    @Test("a same-size bundle with the wrong bytes is deleted and refused as tampering")
    func wrongBundleIsDeleted() throws {
        let sandbox = try Sandbox()
        try sandbox.write("bundlf", to: "gemma.litertlm")

        #expect(throws: WeightTamperError.self) {
            try WeightIntegrityScan.requireVerified(
                directory: sandbox.url, pin: Self.pin(contents: ["gemma.litertlm": "bundle"]), repoID: "org/repo"
            )
        }
        #expect(!FileManager.default.fileExists(atPath: sandbox.url.appendingPathComponent("gemma.litertlm").path))
    }

    // MARK: - 2026-12-18: a caller that needs every pinned file (LiteRT)

    private static let tokenizerContents = [
        "tokenizer.json": "{\"model\":{}}",
        "tokenizer_config.json": "{\"tokenizer_class\":\"GemmaTokenizer\"}",
        "chat_template.jinja": "{{ bos_token }}",
        "config.json": "{\"model_type\":\"gemma4\"}",
    ]

    /// `enforce` reads a missing file as a download in flight and returns. An offline fallback could then hand
    /// LiteRT a half-complete tokenizer folder, so its loads refuse a pinned file that never arrived, by name.
    @Test("a pinned file still missing after the download is refused by name")
    func missingTemplateIsRefused() throws {
        let sandbox = try Sandbox()
        for (name, body) in Self.tokenizerContents where name != "chat_template.jinja" {
            try sandbox.write(body, to: name)
        }
        let pin = Self.pin(contents: Self.tokenizerContents)

        #expect(throws: PinnedFilesIncomplete(repoID: "org/repo", files: ["chat_template.jinja"])) {
            try WeightIntegrityScan.requireVerified(directory: sandbox.url, pin: pin, repoID: "org/repo")
        }
        #expect(!WeightIntegrityScan.receiptExists(forModelAt: sandbox.url))
    }

    @Test("a missing tokenizer_config.json is refused too")
    func missingConfigIsRefused() throws {
        let sandbox = try Sandbox()
        for (name, body) in Self.tokenizerContents where name != "tokenizer_config.json" {
            try sandbox.write(body, to: name)
        }
        let pin = Self.pin(contents: Self.tokenizerContents)

        #expect(throws: PinnedFilesIncomplete(repoID: "org/repo", files: ["tokenizer_config.json"])) {
            try WeightIntegrityScan.requireVerified(directory: sandbox.url, pin: pin, repoID: "org/repo")
        }
    }

    @Test("every pinned file present and matching passes, and writes the receipt")
    func everyFilePresentPasses() throws {
        let sandbox = try Sandbox()
        for (name, body) in Self.tokenizerContents {
            try sandbox.write(body, to: name)
        }

        try WeightIntegrityScan.requireVerified(
            directory: sandbox.url, pin: Self.pin(contents: Self.tokenizerContents), repoID: "org/repo"
        )

        #expect(WeightIntegrityScan.receiptExists(forModelAt: sandbox.url))
    }

    @Test("a present file with the wrong bytes is refused as tampering and deleted, even with another missing")
    func wrongBytesBeatMissing() throws {
        let sandbox = try Sandbox()
        for (name, body) in Self.tokenizerContents where name != "config.json" {
            try sandbox.write(body, to: name)
        }
        try sandbox.write("{{ bos_tokem }}", to: "chat_template.jinja")
        let pin = Self.pin(contents: Self.tokenizerContents)

        #expect(throws: WeightTamperError.self) {
            try WeightIntegrityScan.requireVerified(directory: sandbox.url, pin: pin, repoID: "org/repo")
        }
        #expect(!FileManager.default.fileExists(atPath: sandbox.url.appendingPathComponent("chat_template.jinja").path))
        #expect(FileManager.default.fileExists(atPath: sandbox.url.appendingPathComponent("tokenizer.json").path))
    }

    @Test("a weight file is a .safetensors shard or a .litertlm bundle; tokenizer, template and config files are not")
    func weightFileRule() {
        #expect(WeightIntegrity.isWeightFile("model.safetensors"))
        #expect(WeightIntegrity.isWeightFile("model-00001-of-00002.safetensors"))
        #expect(WeightIntegrity.isWeightFile("gemma-4-E4B-it.litertlm"))
        let others = ["tokenizer.json", "tokenizer_config.json", "chat_template.jinja", "config.json", "README.md"]
        for name in others + ["model.safetensors.index.json", "gemma-4-E2B-it.litertlm.verified"] {
            #expect(!WeightIntegrity.isWeightFile(name), "\(name)")
        }
    }
}

/// Tiny SHA256 so fixtures compute the same digest the production path does,
/// without the test reaching into CryptoKit's API shape in two places.
private struct SHA256Fixture {
    private var data = Data()
    mutating func update(_ chunk: Data) {
        data.append(chunk)
    }

    func hexDigest() -> String {
        WeightIntegrityScan.sha256Hex(of: data)
    }
}
