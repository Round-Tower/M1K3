//
//  WeightIntegrityScan.swift
//  M1K3MLX
//
//  The IO half of `WeightIntegrity`: hash what is on disk, ask the pure core
//  for a verdict, and refuse the load if the bytes disagree with the manifest.
//
//  WHERE THIS RUNS, AND WHY IT MATTERS. Enforcement sits inside
//  `HubApiDownloader.download` — the single choke point every weight fetch
//  passes through, including `loadContainer`'s own (the factories take our
//  downloader as their `Downloader`). That placement is load-bearing: it is
//  after the snapshot completes but before any factory reads a tensor, which
//  is the only window where refusal actually prevents poisoned weights from
//  being loaded. Checking before the download instead would pass trivially on
//  a first run (empty directory) and leave onboarding — the exact case this
//  work exists to protect — unguarded.
//
//  All three of `download`'s exits are covered, including the offline and
//  auth-required fallbacks that hand back a pre-existing local copy. A cache
//  poisoned on a previous run must not become trusted merely because the
//  network is down this time.
//
//  COST. Hashing ~6.7 GB on every launch would be indefensible, so a verified
//  directory writes a receipt naming the revision and the sizes it verified;
//  a later load with the same revision and unchanged sizes trusts it and skips
//  hashing. This is sound under the threat model, which is a POISONED
//  DOWNLOAD, not local tampering: an attacker who can already write inside our
//  sandbox container owns the app regardless of what we hash. The receipt is a
//  cache of "these bytes were checked at acquisition", nothing more.
//
//  Signed: Kev + claude-opus-4-8, 2026-07-21, Confidence 0.85 (the verdict
//  rules are pure and pinned; the choke-point placement is verified against
//  the factories' Downloader seam; the receipt's reuse condition is explicit
//  about its threat model). Honest caveat: refusal and the receipt round-trip
//  are verify-by-launch — MLX paths cannot run under `swift test` (metallib
//  wall), so this is the same standing caveat as every other file in M1K3MLX.
//  Prior: Unknown
//
//  Review: Kev + claude-opus-4-8, 2026-07-21, Confidence 0.9. THE CAVEAT ABOVE
//  WAS WRONG and is retracted: this file imports CryptoKit, Foundation and os
//  and nothing else, so there is no metallib to wall it off — the excuse was
//  inherited reflexively from the rest of M1K3MLX rather than checked against
//  this file's own imports. `WeightIntegrityScanTests` now covers hashing, the
//  receipt round-trip and both throw paths against real temp directories.
//  Three review folds ride with it: receipts moved OUT of the model directory
//  (the download globs include `*.json`, so a hostile repo could otherwise
//  plant one, and the manifest it would need to forge is public); a mid-read
//  I/O error now returns nil instead of a silently-partial digest that would
//  read as tampering forever; and a present-but-unreadable file is now
//  `.unverifiable` rather than taking the benign in-flight path unchecked.
//  Review: Kev + claude-opus-5-5, 2026-10-19 — doc only: the repo-id `enforce` judges the FULL pin, while a download
//  is judged by its fetched cut (`HubApiDownloader.enforcedPin`); named so a new caller doesn't mix the two.
//  Prior: Kev + claude-opus-4-8.
//  Review: Kev + claude-opus-5.5, 2026-11-30 — `sha256(of:)` is internal: the resumable download hashes a file it
//  spliced from two requests against the pin before renaming it into place (ResumableDownload.swift). The tamper
//  policy above is unchanged: a CLEAN single-stream download that mismatches is still left in place for `enforce`.
//  Review: Kev + claude-opus-5.5, 2026-11-30 — Kev's call, "Delete and retry": `enforce` now DELETES a file that fails
//  the pinned hash (plus its Hub `.metadata` and the receipt), logs the evidence at `.error` in `weight-integrity`
//  (repo, file, revision, expected and actual sha256, sizes, source URL) and throws `WeightTamperError` as before.
//  Nothing loads it, nothing re-fetches by itself, and the error is still not transient, so a fresh copy that also
//  mismatches fails and stops. The "evidence, never retried" paragraphs in the header and in `WeightIntegrity.swift`
//  describe the retired policy. Confidence 0.8 — the delete is pinned by tests; the loop-freedom rests on nothing
//  upstream auto-retrying an integrity error (pinned by DownloadErrorsTests).
//  Review: Kev + claude-opus-5-5, 2026-12-18 — a verified pin reclaims the quarantine only when it holds a weight file
//  (`WeightIntegrity.isWeightFile`). The receipt is still written. Why: LiteRT checks its four tokenizer files in the
//  folder an MLX eval brain of the same repo uses, and that check says nothing about the weights a quarantined partial
//  held. No PinnedWeights pin changes: each holds a `.safetensors`. Confidence 0.85.
//  Review: Kev + claude-opus-5-5, 2026-12-18 — `requireVerified`: `enforce`, then every pinned file must be on disk,
//  or `PinnedFilesIncomplete` names the missing ones. For LiteRT's loads (MLXPathShared), where the downloader's
//  offline fallback could otherwise return a half-complete tokenizer folder. Wrong bytes are judged first, so they
//  are still tampering. Confidence 0.85.
//

import CryptoKit
import Foundation
import os

private let integrityLog = Logger(subsystem: "app.m1k3", category: "weight-integrity")

public enum WeightIntegrityScan {
    /// ⚠️ Receipts live OUTSIDE the model directory, and that is a security
    /// property rather than tidiness.
    ///
    /// The download globs include `*.json`, so anything the remote repo
    /// contains — including a file named exactly like a receipt — lands inside
    /// the model directory. A receipt read from there would therefore be
    /// attacker-supplied, and since `PinnedWeights.swift` ships in a public
    /// repo, the revision and sizes it would need to forge are public too.
    /// Storing receipts in a sibling directory the downloader never writes to
    /// removes the forgery surface entirely, instead of relying on a filename
    /// that happens not to match today's glob list (which upstream controls).
    static let receiptsDirectoryName = ".m1k3-receipts"

    /// Where the receipt for a model directory lives: a sibling of the repo
    /// folder, under the org directory that `HubApi` lays out.
    static func receiptURL(forModelAt directory: URL) -> URL {
        directory
            .deletingLastPathComponent()
            .appendingPathComponent(receiptsDirectoryName)
            .appendingPathComponent("\(directory.lastPathComponent).receipt")
    }

    static func receiptExists(forModelAt directory: URL) -> Bool {
        FileManager.default.fileExists(atPath: receiptURL(forModelAt: directory).path)
    }

    /// Verify the weights for `repoID` against the shipped manifest — the FULL pin. A download is
    /// judged by the pinned files its patterns fetch instead (`HubApiDownloader.enforcedPin`), so
    /// for the embedder (its pin lists a README.md no load fetches) this reads `.incomplete` on a
    /// directory the downloader calls verified.
    public static func enforce(directory: URL, repoID: String) throws {
        try enforce(directory: directory, pin: PinnedWeights.pin(for: repoID), repoID: repoID)
    }

    /// Verify `directory` against `pin`.
    ///
    /// Throws `WeightTamperError` when a present file's bytes disagree with the
    /// pin, and `WeightUnverifiableError` when a present file could not be read
    /// to check at all. Unpinned repos and in-flight downloads return normally:
    /// this is a tripwire on the bytes we ship, not a gate on everything
    /// loadable.
    ///
    /// A digest mismatch DELETES the offending file (and Hub's `.metadata` record of it, and the receipt), logs the
    /// evidence (`tamperEvidence`), and throws `WeightTamperError`. Nothing loads it, and nothing re-fetches by
    /// itself: the next attempt, or the person's Try again, downloads fresh, and a fresh copy that also mismatches
    /// fails the same way and stops (Kev, 2026-11-30: "Delete and retry"; it was "files left in place as evidence,
    /// not retried", which stranded a one-off CDN corruption until the brain was removed by hand).
    ///
    /// The `pin` is a parameter rather than a lookup so the whole enforcement
    /// path is testable against fixtures without touching the shipped manifest.
    static func enforce(directory: URL, pin: WeightIntegrity.Pin?, repoID: String) throws {
        guard let pin else { return }

        if trustsReceipt(directory: directory, pin: pin) { return }

        // Before judging the bytes, check WHICH revision they are. A cache from
        // an earlier release disagrees with the manifest for an entirely honest
        // reason, and calling that tampering would have this feature accuse its
        // own users every time a brain is promoted and someone launches offline.
        if let local = recordedCommit(in: directory), local != pin.revision {
            integrityLog.notice(
                """
                \(repoID, privacy: .public) cache is at \(local, privacy: .public) but this \
                build pins \(pin.revision, privacy: .public) — stale, not tampered.
                """
            )
            throw WeightsStaleError(repoID: repoID, localRevision: local, pinnedRevision: pin.revision)
        }

        let (observed, unreadable) = observe(directory: directory, pin: pin)

        switch WeightIntegrity.verdict(pin: pin, observed: observed, unreadable: unreadable) {
        case .unpinned, .incomplete:
            // Nothing to attest yet — a download still in flight. No receipt.
            return
        case let .tampered(files):
            integrityLog.fault(
                """
                REFUSING \(repoID, privacy: .public): downloaded weights disagree with the \
                pinned manifest (\(files.joined(separator: ", "), privacy: .public)). \
                Deleting them; the next attempt downloads fresh.
                """
            )
            for name in files {
                integrityLog.error(
                    "\(tamperEvidence(repoID: repoID, name: name, pin: pin, observed: observed), privacy: .public)"
                )
            }
            deleteMismatched(files, in: directory)
            throw WeightTamperError(repoID: repoID, files: files)
        case let .unverifiable(files):
            integrityLog.error(
                """
                cannot verify \(repoID, privacy: .public): unreadable \
                (\(files.joined(separator: ", "), privacy: .public)). Failing closed rather \
                than loading unchecked weights.
                """
            )
            throw WeightUnverifiableError(repoID: repoID, files: files)
        case .verified:
            integrityLog.notice(
                "verified \(repoID, privacy: .public) against pinned revision \(pin.revision, privacy: .public)"
            )
            writeReceipt(directory: directory, pin: pin)
            // A verified copy is in place, so any partial `healBeforeLoad` set
            // aside has done its job. This is the only moment the old bytes are
            // provably no longer worth keeping — which is exactly why the
            // reclaim hangs off verification rather than off the heal itself.
            // Only on weight evidence, though: a pin of tokenizer files alone
            // (LiteRT's, in a folder an MLX eval brain shares) says nothing
            // about the weights that partial was holding.
            if pin.files.keys.contains(where: WeightIntegrity.isWeightFile) {
                ModelCacheIntegrity.reclaimQuarantine(for: directory)
            }
        }
    }

    /// One log line of evidence for a file that failed the pin: where it came from and how it differed.
    static func tamperEvidence(
        repoID: String,
        name: String,
        pin: WeightIntegrity.Pin,
        observed: [String: WeightIntegrity.ObservedFile]
    ) -> String {
        let expected = pin.files[name]
        let actual = observed[name]
        let actualHash = (actual?.sha256).flatMap { $0.isEmpty ? nil : $0 } ?? "not hashed (size differs)"
        return "weight mismatch repo=\(repoID) file=\(name) revision=\(pin.revision) "
            + "expectedSha256=\(expected?.sha256 ?? "?") actualSha256=\(actualHash) "
            + "expectedSize=\(expected?.size ?? -1) actualSize=\(actual?.size ?? -1) "
            + "source=https://huggingface.co/\(repoID)/resolve/\(pin.revision)/\(name)"
    }

    /// Remove `files` from `directory` with Hub's record of each, plus the directory's receipt, so the next
    /// attempt sees them missing and fetches them again.
    private static func deleteMismatched(_ files: [String], in directory: URL) {
        let fm = FileManager.default
        for name in files {
            try? fm.removeItem(at: directory.appendingPathComponent(name))
            try? fm.removeItem(at: directory.appendingPathComponent(".cache/huggingface/download/\(name).metadata"))
        }
        try? fm.removeItem(at: receiptURL(forModelAt: directory))
    }

    /// True when `directory` already verifies FULLY against `pin` — every
    /// pinned file present on disk with bytes matching the manifest (the
    /// receipt fast path applies here too, so a hot cache costs a stat, not a
    /// rehash).
    ///
    /// Reuses `enforce`'s own decision core rather than a second verdict
    /// path. `enforce` returns normally for BOTH `.verified` and
    /// `.incomplete` (an empty or partial directory is not an error — it's
    /// the ordinary pre-download or mid-download state), so a not-throwing
    /// result alone cannot mean "fully present"; every pinned file must
    /// actually exist too. This is the exact idiom `WeightImport.
    /// verifiedAlready` already used privately — factored out here so
    /// `HubApiDownloader.download`'s #72 pre-network check shares ONE
    /// implementation with it instead of a second copy of the same logic.
    static func isFullyPresentAndVerified(
        directory: URL,
        pin: WeightIntegrity.Pin,
        repoID: String
    ) -> Bool {
        do {
            try enforce(directory: directory, pin: pin, repoID: repoID)
        } catch {
            return false
        }
        let fm = FileManager.default
        return pin.files.keys.allSatisfy { fm.fileExists(atPath: directory.appendingPathComponent($0).path) }
    }

    /// `enforce`, for a caller that needs EVERY pinned file: a file still missing is refused by name
    /// (`PinnedFilesIncomplete`) instead of read as a download in flight. Wrong bytes are judged first, by `enforce`,
    /// so a tampered file is deleted and refused as tampering even when another file is also missing.
    static func requireVerified(directory: URL, pin: WeightIntegrity.Pin, repoID: String) throws {
        try enforce(directory: directory, pin: pin, repoID: repoID)
        let fm = FileManager.default
        let missing = pin.files.keys.filter { !fm.fileExists(atPath: directory.appendingPathComponent($0).path) }
        guard missing.isEmpty else {
            integrityLog.error(
                """
                not loading \(repoID, privacy: .public): pinned files missing after the download \
                (\(missing.sorted().joined(separator: ", "), privacy: .public))
                """
            )
            throw PinnedFilesIncomplete(repoID: repoID, files: missing.sorted())
        }
    }

    // MARK: - Receipt

    /// True when a previous run hashed THESE bytes under THIS revision and
    /// nothing has been rewritten since. The modification-time clause is what
    /// makes the shortcut safe: a re-download from a compromised host bumps
    /// mtime even if the replacement shard is byte-for-byte the same size, so
    /// it forces a fresh hash rather than inheriting the old attestation.
    private static func trustsReceipt(directory: URL, pin: WeightIntegrity.Pin) -> Bool {
        guard
            let data = try? Data(contentsOf: receiptURL(forModelAt: directory)),
            let receipt = try? JSONDecoder().decode(WeightIntegrity.Receipt.self, from: data)
        else { return false }

        return WeightIntegrity.receiptStillValid(
            receipt: receipt,
            pin: pin,
            observed: stamps(in: directory, for: pin)
        )
    }

    private static func writeReceipt(directory: URL, pin: WeightIntegrity.Pin) {
        let receipt = WeightIntegrity.Receipt(
            revision: pin.revision,
            files: stamps(in: directory, for: pin)
        )
        guard let data = try? JSONEncoder().encode(receipt) else { return }
        let destination = receiptURL(forModelAt: directory)
        try? FileManager.default.createDirectory(
            at: destination.deletingLastPathComponent(),
            withIntermediateDirectories: true
        )
        try? data.write(to: destination)
    }

    // MARK: - IO

    /// Size + mtime for each pinned file present on disk.
    private static func stamps(
        in directory: URL,
        for pin: WeightIntegrity.Pin
    ) -> [String: WeightIntegrity.FileStamp] {
        var result: [String: WeightIntegrity.FileStamp] = [:]
        for name in pin.files.keys {
            let path = directory.appendingPathComponent(name).path
            guard
                let attributes = try? FileManager.default.attributesOfItem(atPath: path),
                let size = attributes[.size] as? Int,
                let modified = attributes[.modificationDate] as? Date
            else { continue }
            result[name] = .init(size: size, modified: modified.timeIntervalSinceReferenceDate)
        }
        return result
    }

    /// The commit the local snapshot was fetched at, per HubApi's own download
    /// metadata (`<dir>/.cache/huggingface/download/<file>.metadata`, first
    /// line). Nil when there is no metadata, or when files disagree about it —
    /// a mixed directory has no single answer, so it falls through to the
    /// digest check rather than guessing.
    ///
    /// Reading another library's cache layout is a real coupling, taken
    /// deliberately: it is the only place the provenance of these bytes is
    /// recorded, and without it "old release" and "wrong bytes" are
    /// indistinguishable. `tools/weights/pin_weights.py` reads the same file
    /// for the same reason.
    static func recordedCommit(in directory: URL) -> String? {
        let metadataRoot = directory.appendingPathComponent(".cache/huggingface/download")
        guard let walker = FileManager.default.enumerator(
            at: metadataRoot, includingPropertiesForKeys: nil
        ) else { return nil }

        var commits: Set<String> = []
        for case let url as URL in walker where url.pathExtension == "metadata" {
            guard
                let text = try? String(contentsOf: url, encoding: .utf8),
                let first = text.split(separator: "\n").first
            else { continue }
            commits.insert(String(first).trimmingCharacters(in: .whitespaces))
        }
        return commits.count == 1 ? commits.first : nil
    }

    /// Hash every pinned file present in `directory` and report what is
    /// there. Not `private`: `WeightImport` reuses this exact scan to check a
    /// user-supplied folder against the same manifest, and it must reuse the
    /// hashing rather than restate it — a second implementation is a second
    /// place for the do/catch-vs-`try?` bug above to be reintroduced.
    ///
    /// Deliberately has no opinion on receipts or revision staleness — those
    /// are `enforce`'s concerns (an acquired-and-cached directory can be
    /// legitimately stale; an arbitrary folder someone hands the app has no
    /// such history). This function only ever answers "what do these bytes
    /// look like against this pin", which is exactly the primitive both
    /// callers need.
    static func observe(
        directory: URL,
        pin: WeightIntegrity.Pin
    ) -> (observed: [String: WeightIntegrity.ObservedFile], unreadable: Set<String>) {
        var observed: [String: WeightIntegrity.ObservedFile] = [:]
        var unreadable: Set<String> = []
        for (name, expected) in pin.files {
            let fileURL = directory.appendingPathComponent(name)
            // Absent is the ordinary in-flight case and must stay benign, so
            // existence is checked separately from readability: only a file
            // that IS there but resists reading counts as unverifiable.
            guard FileManager.default.fileExists(atPath: fileURL.path) else { continue }
            guard let size = fileSize(at: fileURL) else {
                unreadable.insert(name)
                continue
            }
            // A size disagreement is already conclusive, so skip the hash —
            // this also means a truncated multi-GB shard costs nothing to reject.
            guard size == expected.size else {
                observed[name] = .init(size: size, sha256: "")
                continue
            }
            guard let digest = sha256(of: fileURL) else {
                unreadable.insert(name)
                continue
            }
            observed[name] = .init(size: size, sha256: digest)
        }
        return (observed, unreadable)
    }

    private static func fileSize(at url: URL) -> Int? {
        (try? FileManager.default.attributesOfItem(atPath: url.path))?[.size] as? Int
    }

    /// Streaming sha256 — the shards are gigabytes, so never materialise one.
    ///
    /// ⚠️ The read loop is do/catch, NOT `try?`, and the difference is a real
    /// bug that review caught. `FileHandle.read(upToCount:)` returns empty Data
    /// at EOF but THROWS on an I/O error, and `try?` collapsed both into "stop
    /// looping" — so a disk hiccup partway through a 6.7 GB shard finalised a
    /// hash over only the bytes read so far and returned it as if it were the
    /// whole file. That digest would then disagree with the pin and be reported
    /// as tampering, on a path deliberately built never to self-heal: a
    /// transient read error turned into a permanent, accusatory refusal.
    /// A failed read must return nil (unverifiable), never a confident answer.
    static func sha256(of url: URL) -> String? {
        guard let handle = try? FileHandle(forReadingFrom: url) else { return nil }
        defer { try? handle.close() }
        var hasher = SHA256()
        do {
            while let chunk = try handle.read(upToCount: 8 * 1024 * 1024), !chunk.isEmpty {
                hasher.update(data: chunk)
            }
        } catch {
            return nil
        }
        return hasher.finalize().map { String(format: "%02x", $0) }.joined()
    }

    /// sha256 of in-memory bytes. Exists so tests can compute the same digest
    /// the production path does, rather than restating CryptoKit's shape.
    static func sha256Hex(of data: Data) -> String {
        var hasher = SHA256()
        hasher.update(data: data)
        return hasher.finalize().map { String(format: "%02x", $0) }.joined()
    }
}
