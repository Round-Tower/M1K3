//
//  ResumableDownload.swift
//  M1K3MLX
//
//  An interrupted weight download used to restart from zero: swift-transformers' downloader streams into
//  a URLSession temp file that nothing can resume (Kev's iPhone, 2026-10-30; #919: new installs on
//  cellular losing the first ~1 GB Pocket shard). This is the resumable path for the big PINNED shards,
//  and only those. Everything else (config, tokenizer, unpinned repos) still goes through Hub unchanged.
//
//  THE DESIGN
//  - The partial lives at `<repo>/.cache/m1k3/download/<file>.incomplete`, with a JSON sidecar beside it
//    (`PartialRecord`: URL, pinned revision, expected size, the server's validator). It sits under `.cache`
//    and ends in `.incomplete` on purpose: `ModelCacheIntegrity.scan` reads that as "a download to resume",
//    not "a torn cache to quarantine" (which would delete the very bytes we are keeping), and Hub's offline
//    walk skips the dot folder. It never carries a `.safetensors` name, so `isInstalled`, `installState`
//    and the integrity scan can never mistake it for the finished shard. Removing the repo removes it.
//  - A retry sends `Range: bytes=<have>-` with `If-Range: <ETag>`. 206 with a matching Content-Range
//    appends. 200 means the server ignored the range (or the validator moved): truncate and restart.
//    416, a Content-Range that doesn't start where we asked, a changed ETag, or a size that disagrees
//    with the pin: discard and start that attempt over (once). Never an append on a guess.
//  - It becomes the real file only at EXACTLY the pinned size. A file we resumed (this launch or an
//    earlier one, the sidecar remembers) is hashed against the pin before the rename, because a splice of
//    two different byte streams is the one corruption resuming can add; a mismatch deletes it and starts
//    clean. A clean single-stream download is left to the integrity scan, which is the final truth.
//  - Transient network errors retry INSIDE one call under `ResumeRetryPolicy` (shared by Mac and phone),
//    each retry resuming; spent, it throws `ResumeRetriesExhausted` (not retryable by outer loops).
//  - Logs at `.notice` in `model-download`: resume offset, response code, restart reason.
//
//  Signed: Kev + claude-opus-5.5, 2026-11-30, Confidence 0.75 (the state machine and the stub-server cases
//  are pinned by ResumableDownloadTests; real huggingface.co redirects, Range on the CDN and an airplane-mode
//  toggle are device checks owed). Prior: none (new file).
//

import Foundation
import M1K3Inference
import os
import Synchronization

private let resumeLog = Logger(subsystem: "app.m1k3", category: "model-download")

// MARK: - Record, plan, response verdict (pure)

/// What the sidecar remembers about the bytes beside it.
struct PartialRecord: Codable, Equatable {
    var url: String
    var revision: String
    var expectedSize: Int
    /// The ETag of the response that supplied the bytes (the CDN's, the one `If-Range` is compared with).
    var etag: String?
    /// `X-Linked-Etag` from the Hub's redirect: the LFS sha256. A fallback validator and a diagnostic.
    var linkedEtag: String?
    /// True once bytes were appended to a non-empty partial: the file is then hash-checked before promotion.
    var spliced: Bool?
    var updated: Date?
}

struct ResumeSpec: Equatable {
    /// Repo-relative name, e.g. `model.safetensors`.
    let name: String
    let url: URL
    let revision: String
    let expectedSize: Int
    /// The pinned digest. Verifies a resumed file before promotion, and doubles as the fallback validator.
    let expectedSHA256: String
    let repoDirectory: URL

    var destination: URL {
        repoDirectory.appendingPathComponent(name)
    }

    var partialURL: URL {
        ResumablePartials.partialURL(repoDirectory: repoDirectory, name: name)
    }

    var recordURL: URL {
        ResumablePartials.recordURL(repoDirectory: repoDirectory, name: name)
    }
}

enum ResumePlan: Equatable {
    /// Ask for the whole file. `reason` says why a partial was dropped (nil: there was none).
    case fresh(reason: String?)
    case resume(offset: Int, validator: String?)
    /// The partial is already the pinned size (a launch killed between the last byte and the rename).
    case whole

    static func make(record: PartialRecord?, partialSize: Int?, spec: ResumeSpec) -> ResumePlan {
        guard let partialSize, partialSize > 0 else { return .fresh(reason: nil) }
        guard let record else { return .fresh(reason: "no sidecar for \(partialSize) bytes") }
        guard record.url == spec.url.absoluteString, record.revision == spec.revision,
              record.expectedSize == spec.expectedSize
        else { return .fresh(reason: "sidecar is for a different url, revision or size") }
        if partialSize > spec.expectedSize { return .fresh(reason: "partial \(partialSize) is over the expected \(spec.expectedSize)") }
        if partialSize == spec.expectedSize { return .whole }
        return .resume(offset: partialSize, validator: record.etag ?? record.linkedEtag)
    }
}

/// The parts of an HTTP response the resume rules read.
struct ResumeResponse: Equatable {
    var status: Int
    var contentRange: String?
    var contentLength: Int?
    var etag: String?

    enum Verdict: Equatable {
        /// 206 that starts at our offset and agrees with the pin: append.
        case append
        /// 200: the whole file is coming. Truncate the partial and write from 0.
        case restartStream(reason: String?)
        /// Abandon this request, drop the partial, ask again from 0.
        case discardAndRetry(reason: String)
        /// The server's file is not the pinned file. Permanent.
        case sizeMismatch(got: Int)
        case httpError(Int)
    }

    func verdict(plan: ResumePlan, spec: ResumeSpec, recordedEtag: String?) -> Verdict {
        let offset: Int
        switch plan {
        case let .resume(have, _): offset = have
        default: offset = 0
        }
        switch status {
        case 206:
            guard let range = Self.parseContentRange(contentRange) else {
                return .discardAndRetry(reason: "206 without a usable Content-Range")
            }
            guard range.start == offset else {
                return .discardAndRetry(reason: "206 starts at \(range.start), asked for \(offset)")
            }
            guard range.total == spec.expectedSize else {
                return .discardAndRetry(reason: "206 total \(range.total.map(String.init) ?? "unknown") is not the pinned \(spec.expectedSize)")
            }
            if let recordedEtag, let etag, offset > 0, etag != recordedEtag {
                return .discardAndRetry(reason: "ETag changed under a 206")
            }
            if let contentLength, contentLength != spec.expectedSize - offset {
                return .discardAndRetry(reason: "206 length \(contentLength) disagrees with the range")
            }
            return .append
        case 200:
            if let contentLength, contentLength != spec.expectedSize { return .sizeMismatch(got: contentLength) }
            guard offset > 0 else { return .restartStream(reason: nil) }
            if let recordedEtag, let etag, etag != recordedEtag { return .restartStream(reason: "validator changed (ETag differs)") }
            return .restartStream(reason: "server ignored Range")
        case 416:
            return offset > 0 ? .discardAndRetry(reason: "416 range not satisfiable") : .httpError(416)
        default:
            return .httpError(status)
        }
    }

    /// `bytes 100-999/1000` -> (100, 999, 1000). `total` is nil for `*`.
    static func parseContentRange(_ header: String?) -> (start: Int, end: Int, total: Int?)? {
        guard let header else { return nil }
        let trimmed = header.trimmingCharacters(in: .whitespaces)
        guard trimmed.lowercased().hasPrefix("bytes ") else { return nil }
        let body = trimmed.dropFirst("bytes ".count)
        let halves = body.split(separator: "/", maxSplits: 1)
        guard halves.count == 2 else { return nil }
        let span = halves[0].split(separator: "-", maxSplits: 1)
        guard span.count == 2, let start = Int(span[0]), let end = Int(span[1]), end >= start else { return nil }
        return (start, end, Int(halves[1]))
    }
}

enum ResumableDownloadError: LocalizedError, DownloadFailureClassifying {
    case httpStatus(Int)
    case sizeMismatch(expected: Int, got: Int)
    case unexpectedResponse(String)

    var errorDescription: String? {
        switch self {
        case let .httpStatus(code): "The download server answered \(code)."
        case let .sizeMismatch(expected, got): "The server's file is \(got) bytes, not the \(expected) this version expects."
        case let .unexpectedResponse(why): "The download server sent something unexpected (\(why))."
        }
    }

    /// A busy or failing server is worth a resume; a 4xx or a wrong-sized file is not.
    var downloadFailureKind: DownloadFailureKind? {
        if case let .httpStatus(code) = self, code == 408 || code == 429 || (500 ..< 600).contains(code) { return .offline }
        return nil
    }
}

// MARK: - Partial store

enum ResumablePartials {
    static let folder = ".cache/m1k3/download"
    /// A partial untouched this long belongs to a download nobody is finishing.
    static let maxAge: TimeInterval = 30 * 24 * 3600

    static func directory(repoDirectory: URL) -> URL {
        repoDirectory.appendingPathComponent(folder, isDirectory: true)
    }

    static func partialURL(repoDirectory: URL, name: String) -> URL {
        directory(repoDirectory: repoDirectory).appendingPathComponent(name + ".incomplete")
    }

    static func recordURL(repoDirectory: URL, name: String) -> URL {
        directory(repoDirectory: repoDirectory).appendingPathComponent(name + ".incomplete.json")
    }

    static func readRecord(at url: URL) -> PartialRecord? {
        guard let data = try? Data(contentsOf: url) else { return nil }
        return try? JSONDecoder().decode(PartialRecord.self, from: data)
    }

    static func writeRecord(_ record: PartialRecord, at url: URL) throws {
        try FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
        try JSONEncoder().encode(record).write(to: url, options: .atomic)
    }

    static func size(of url: URL) -> Int? {
        (try? FileManager.default.attributesOfItem(atPath: url.path))?[.size] as? Int
    }

    static func discard(_ spec: ResumeSpec) {
        try? FileManager.default.removeItem(at: spec.partialURL)
        try? FileManager.default.removeItem(at: spec.recordURL)
    }

    /// Drop partials that can no longer be used: a sidecar for another revision (the pin moved), one with no
    /// partial or the reverse, an unreadable one, or one older than `maxAge`. Returns what it removed.
    @discardableResult
    static func sweep(repoDirectory: URL, currentRevision: String, now: Date = Date()) -> Int {
        let root = directory(repoDirectory: repoDirectory)
        guard let walker = FileManager.default.enumerator(at: root, includingPropertiesForKeys: nil) else { return 0 }
        var removed = 0
        let fm = FileManager.default
        for case let url as URL in walker {
            let name = url.lastPathComponent
            if name.hasSuffix(".incomplete.json") {
                let partial = URL(fileURLWithPath: String(url.path.dropLast(".json".count)))
                let record = readRecord(at: url)
                let modified = (try? fm.attributesOfItem(atPath: url.path))?[.modificationDate] as? Date
                let stale = record == nil
                    || record?.revision != currentRevision
                    || !fm.fileExists(atPath: partial.path)
                    || (modified.map { now.timeIntervalSince($0) > maxAge } ?? false)
                if stale {
                    try? fm.removeItem(at: url)
                    try? fm.removeItem(at: partial)
                    removed += 1
                    resumeLog.notice("swept stale partial \(name, privacy: .public)")
                }
            } else if name.hasSuffix(".incomplete"), !fm.fileExists(atPath: url.path + ".json") {
                try? fm.removeItem(at: url)
                removed += 1
                resumeLog.notice("swept orphan partial \(name, privacy: .public)")
            }
        }
        return removed
    }
}

// MARK: - The downloader

struct ResumableFileDownloader {
    /// Tests put a stub `URLProtocol` in here; production uses `defaultConfiguration`.
    var configuration: URLSessionConfiguration
    var retry: ResumeRetryPolicy
    /// Backoff sleeps go through here so tests don't wait.
    var sleep: @Sendable (Duration) async throws -> Void

    init(
        configuration: URLSessionConfiguration = Self.defaultConfiguration(),
        retry: ResumeRetryPolicy = .standard,
        sleep: @escaping @Sendable (Duration) async throws -> Void = { try await Task.sleep(for: $0) }
    ) {
        self.configuration = configuration
        self.retry = retry
        self.sleep = sleep
    }

    static func defaultConfiguration() -> URLSessionConfiguration {
        let configuration = URLSessionConfiguration.default
        configuration.timeoutIntervalForRequest = 60
        configuration.timeoutIntervalForResource = 12 * 3600
        configuration.requestCachePolicy = .reloadIgnoringLocalCacheData
        configuration.urlCache = nil
        configuration.waitsForConnectivity = false
        return configuration
    }

    /// Fetch `spec` to its destination, resuming across transient failures. `progress` gets the bytes the
    /// partial holds (resumed bytes included). Returns when the file is in place at the pinned size.
    func download(_ spec: ResumeSpec, progress: @escaping @Sendable (Int) -> Void) async throws {
        var attempt = 0
        var stalled = 0
        while true {
            attempt += 1
            let stats = AttemptStats()
            do {
                try Task.checkCancellation()
                try await runAttempt(spec, stats: stats, progress: progress)
                return
            } catch {
                if Task.isCancelled || error is CancellationError { throw CancellationError() }
                stalled = stats.bytesReceived > 0 ? 0 : stalled + 1
                switch retry.decision(after: error, attempt: attempt, stalledAttempts: stalled) {
                case let .retry(delay):
                    resumeLog.notice(
                        "\(spec.name, privacy: .public) attempt \(attempt) failed (\(error.localizedDescription, privacy: .public)), received=\(stats.bytesReceived); resuming in \(delay.components.seconds)s"
                    )
                    try await sleep(delay)
                case .giveUp:
                    guard RetryPolicy.isTransientNetworkError(error) else { throw error }
                    resumeLog.error(
                        "\(spec.name, privacy: .public) gave up after \(attempt) attempts: \(error.localizedDescription, privacy: .public); partial kept"
                    )
                    throw ResumeRetriesExhausted(underlying: error, attempts: attempt)
                }
            }
        }
    }

    // MARK: One attempt

    /// One pass: plan from what is on disk, request, stream, promote. A request the rules reject (416, a
    /// changed validator, a bad Content-Range) is dropped and asked again from 0, once.
    private func runAttempt(_ spec: ResumeSpec, stats: AttemptStats, progress: @escaping @Sendable (Int) -> Void) async throws {
        var restarts = 0
        while true {
            let record = ResumablePartials.readRecord(at: spec.recordURL)
            let have = ResumablePartials.size(of: spec.partialURL)
            let plan = ResumePlan.make(record: record, partialSize: have, spec: spec)
            if case let .fresh(reason) = plan, let reason {
                resumeLog.notice("\(spec.name, privacy: .public) restart from 0: \(reason, privacy: .public)")
                ResumablePartials.discard(spec)
            }
            if case .whole = plan {
                resumeLog.notice("\(spec.name, privacy: .public) partial already whole (\(spec.expectedSize) bytes), promoting")
                if try promote(spec, record: record) { return }
                continue // the hash said no: partial discarded, go again from 0
            }

            switch try await stream(spec, plan: plan, record: record, stats: stats, progress: progress) {
            case .finished:
                if try promote(spec, record: ResumablePartials.readRecord(at: spec.recordURL)) { return }
                // The resumed bytes failed the pinned hash and were discarded; the next pass is a clean stream,
                // which is not hashed here (the integrity scan judges it). Twice running is not a splice.
                restarts += 1
                guard restarts <= 1 else {
                    throw ResumableDownloadError.unexpectedResponse("resumed bytes keep failing the pinned hash")
                }
            case let .rejected(reason):
                restarts += 1
                resumeLog.notice("\(spec.name, privacy: .public) restart from 0: \(reason, privacy: .public)")
                ResumablePartials.discard(spec)
                guard restarts <= 1 else { throw ResumableDownloadError.unexpectedResponse(reason) }
            }
        }
    }

    private enum StreamOutcome {
        case finished
        case rejected(String)
    }

    private func stream(
        _ spec: ResumeSpec, plan: ResumePlan, record: PartialRecord?, stats: AttemptStats,
        progress: @escaping @Sendable (Int) -> Void
    ) async throws -> StreamOutcome {
        var request = URLRequest(url: spec.url)
        // Identity encoding: a gzip'd range is a different byte stream from the file it ranges over.
        request.setValue("identity", forHTTPHeaderField: "Accept-Encoding")
        switch plan {
        case let .resume(offset, validator):
            request.setValue("bytes=\(offset)-", forHTTPHeaderField: "Range")
            if let validator { request.setValue(validator, forHTTPHeaderField: "If-Range") }
            resumeLog.notice(
                "\(spec.name, privacy: .public) resuming at offset=\(offset) of \(spec.expectedSize) validator=\(validator != nil)"
            )
        default:
            resumeLog.notice("\(spec.name, privacy: .public) starting at offset=0 of \(spec.expectedSize)")
        }

        let delegate = StreamDelegate(spec: spec, plan: plan, record: record, stats: stats, progress: progress)
        let session = URLSession(configuration: configuration, delegate: delegate, delegateQueue: nil)
        defer { session.finishTasksAndInvalidate() }
        let task = session.dataTask(with: request)
        try await withTaskCancellationHandler {
            try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<Void, Error>) in
                delegate.start(task: task, continuation: continuation)
            }
        } onCancel: {
            task.cancel()
        }
        if let reason = delegate.rejection { return .rejected(reason) }
        return .finished
    }

    // MARK: Promotion

    /// Rename the partial to its real name if it is exactly the pinned size. A resumed file is hashed first.
    /// Returns false when that hash disagreed and the partial was discarded (the caller starts clean).
    private func promote(_ spec: ResumeSpec, record: PartialRecord?) throws -> Bool {
        let fm = FileManager.default
        guard let size = ResumablePartials.size(of: spec.partialURL) else {
            throw ResumableDownloadError.unexpectedResponse("partial vanished before promotion")
        }
        if size < spec.expectedSize {
            // The server closed early without an error. Same thing as a dropped connection: resume.
            throw URLError(.networkConnectionLost)
        }
        guard size == spec.expectedSize else {
            ResumablePartials.discard(spec)
            throw ResumableDownloadError.sizeMismatch(expected: spec.expectedSize, got: size)
        }
        if record?.spliced == true || record == nil {
            guard let digest = WeightIntegrityScan.sha256(of: spec.partialURL) else {
                throw ResumableDownloadError.unexpectedResponse("could not read the partial to verify it")
            }
            if digest != spec.expectedSHA256 {
                resumeLog.error("\(spec.name, privacy: .public) resumed bytes fail the pinned hash; discarding and starting clean")
                ResumablePartials.discard(spec)
                return false
            }
        }
        try fm.createDirectory(at: spec.destination.deletingLastPathComponent(), withIntermediateDirectories: true)
        if fm.fileExists(atPath: spec.destination.path) { try fm.removeItem(at: spec.destination) }
        try fm.moveItem(at: spec.partialURL, to: spec.destination)
        try? fm.removeItem(at: spec.recordURL)
        resumeLog.notice("\(spec.name, privacy: .public) complete at \(size) bytes")
        return true
    }
}

/// Bytes an attempt received, read by the retry loop to tell a stall from headway.
final class AttemptStats: Sendable {
    private let received = Mutex(0)
    var bytesReceived: Int {
        received.withLock { $0 }
    }

    func add(_ count: Int) {
        received.withLock { $0 += count }
    }
}

// MARK: - URLSession delegate

/// Streams one response into the partial file. Callbacks arrive serially on the session's delegate queue,
/// so its mutable state is touched from one queue at a time (the continuation is the one cross-thread
/// hand-off, behind a lock). `@unchecked Sendable` rests on that.
private final class StreamDelegate: NSObject, URLSessionDataDelegate, @unchecked Sendable {
    private let spec: ResumeSpec
    private let plan: ResumePlan
    private var record: PartialRecord?
    private let stats: AttemptStats
    private let progress: @Sendable (Int) -> Void

    private let continuation = Mutex<CheckedContinuation<Void, Error>?>(nil)
    private var handle: FileHandle?
    private var written = 0
    private var linkedEtag: String?
    private var failure: Error?
    private let rejectionBox = Mutex<String?>(nil)
    var rejection: String? {
        rejectionBox.withLock { $0 }
    }

    init(spec: ResumeSpec, plan: ResumePlan, record: PartialRecord?, stats: AttemptStats, progress: @escaping @Sendable (Int) -> Void) {
        self.spec = spec
        self.plan = plan
        self.record = record
        self.stats = stats
        self.progress = progress
    }

    func start(task: URLSessionDataTask, continuation: CheckedContinuation<Void, Error>) {
        self.continuation.withLock { $0 = continuation }
        task.resume()
    }

    private func finish(_ error: Error?) {
        try? handle?.close()
        handle = nil
        let pending = continuation.withLock { value -> CheckedContinuation<Void, Error>? in
            defer { value = nil }
            return value
        }
        if let error { pending?.resume(throwing: error) } else { pending?.resume() }
    }

    /// The redirect Hub -> CDN: remember the LFS etag, and keep our Range / If-Range on the new request.
    func urlSession(
        _: URLSession, task _: URLSessionTask, willPerformHTTPRedirection response: HTTPURLResponse,
        newRequest request: URLRequest, completionHandler: @escaping (URLRequest?) -> Void
    ) {
        if let linked = response.value(forHTTPHeaderField: "X-Linked-Etag") { linkedEtag = Self.normalize(linked) }
        var next = request
        if case let .resume(offset, validator) = plan {
            next.setValue("bytes=\(offset)-", forHTTPHeaderField: "Range")
            if let validator { next.setValue(validator, forHTTPHeaderField: "If-Range") }
        }
        next.setValue("identity", forHTTPHeaderField: "Accept-Encoding")
        completionHandler(next)
    }

    func urlSession(
        _: URLSession, dataTask _: URLSessionDataTask, didReceive response: URLResponse,
        completionHandler: @escaping (URLSession.ResponseDisposition) -> Void
    ) {
        guard let http = response as? HTTPURLResponse else {
            failure = ResumableDownloadError.unexpectedResponse("not an HTTP response")
            return completionHandler(.cancel)
        }
        let etag = http.value(forHTTPHeaderField: "ETag").map(Self.normalize)
        let length = http.expectedContentLength >= 0 ? Int(http.expectedContentLength) : nil
        let parsed = ResumeResponse(
            status: http.statusCode, contentRange: http.value(forHTTPHeaderField: "Content-Range"),
            contentLength: length, etag: etag
        )
        let recordedEtag: String?
        if case .resume = plan { recordedEtag = record?.etag } else { recordedEtag = nil }
        let verdict = parsed.verdict(plan: plan, spec: spec, recordedEtag: recordedEtag)
        let name = spec.name
        resumeLog.notice(
            "\(name, privacy: .public) response=\(http.statusCode) verdict=\(String(describing: verdict), privacy: .public)"
        )
        do {
            switch verdict {
            case .append:
                try open(truncate: false, etag: etag)
                completionHandler(.allow)
            case let .restartStream(reason):
                if let reason { resumeLog.notice("\(name, privacy: .public) restart from 0: \(reason, privacy: .public)") }
                try open(truncate: true, etag: etag)
                completionHandler(.allow)
            case let .discardAndRetry(reason):
                rejectionBox.withLock { $0 = reason }
                completionHandler(.cancel)
            case let .sizeMismatch(got):
                failure = ResumableDownloadError.sizeMismatch(expected: spec.expectedSize, got: got)
                completionHandler(.cancel)
            case let .httpError(code):
                failure = ResumableDownloadError.httpStatus(code)
                completionHandler(.cancel)
            }
        } catch {
            failure = error
            completionHandler(.cancel)
        }
    }

    private func open(truncate: Bool, etag: String?) throws {
        let fm = FileManager.default
        try fm.createDirectory(at: spec.partialURL.deletingLastPathComponent(), withIntermediateDirectories: true)
        if !fm.fileExists(atPath: spec.partialURL.path) { fm.createFile(atPath: spec.partialURL.path, contents: nil) }
        let handle = try FileHandle(forWritingTo: spec.partialURL)
        if truncate {
            try handle.truncate(atOffset: 0)
            written = 0
        } else {
            written = try Int(handle.seekToEnd())
        }
        self.handle = handle
        var next = record ?? PartialRecord(
            url: spec.url.absoluteString, revision: spec.revision, expectedSize: spec.expectedSize
        )
        // Bytes are about to land after bytes from another request: remember that.
        next.spliced = truncate ? false : (next.spliced ?? false) || written > 0
        next.etag = etag ?? (truncate ? nil : next.etag)
        next.linkedEtag = linkedEtag ?? (truncate ? nil : next.linkedEtag)
        next.updated = Date()
        try ResumablePartials.writeRecord(next, at: spec.recordURL)
        record = next
    }

    func urlSession(_: URLSession, dataTask task: URLSessionDataTask, didReceive data: Data) {
        guard let handle, failure == nil else { return }
        do {
            try handle.write(contentsOf: data)
            written += data.count
            stats.add(data.count)
            progress(written)
        } catch {
            failure = error
            task.cancel()
        }
    }

    func urlSession(_: URLSession, task _: URLSessionTask, didCompleteWithError error: Error?) {
        if let failure { return finish(failure) }
        if rejection != nil { return finish(nil) }
        finish(error)
    }

    /// Drops a weak marker (`W/`) and keeps the quotes: `If-Range` echoes the header exactly as served.
    private static func normalize(_ etag: String) -> String {
        var value = etag.trimmingCharacters(in: .whitespaces)
        if value.hasPrefix("W/") { value.removeFirst(2) }
        return value
    }
}
