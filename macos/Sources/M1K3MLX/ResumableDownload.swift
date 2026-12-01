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
//  - ONE writer per partial: an `flock` on `<partial>.lock` is held for the whole call (a cancelled task that is
//    still draining, a second launch, a second downloader), and an append is accepted only when the file is
//    still exactly as long as the offset that was asked for. Anything else re-plans without discarding.
//  - Validators: `If-Range` carries only a STRONG ETag the CDN served; a weak one, or none, resumes on the
//    pinned revision, the 206's Content-Range total and the pinned hash alone. On a first attempt the partial
//    is rewound 1 MiB (a power loss can tear its tail), and the file is `synchronize`d when a stream ends.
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
        return .resume(offset: partialSize, validator: record.etag.flatMap { ResumeResponse.isStrong($0) ? $0 : nil })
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
            if let recordedEtag, let etag, offset > 0, Self.differ(etag, recordedEtag) {
                return .discardAndRetry(reason: "ETag changed under a 206")
            }
            if let contentLength, contentLength != spec.expectedSize - offset {
                return .discardAndRetry(reason: "206 length \(contentLength) disagrees with the range")
            }
            return .append
        case 200:
            if let contentLength, contentLength != spec.expectedSize { return .sizeMismatch(got: contentLength) }
            guard offset > 0 else { return .restartStream(reason: nil) }
            if let recordedEtag, let etag, Self.differ(etag, recordedEtag) {
                return .restartStream(reason: "validator changed (ETag differs)")
            }
            return .restartStream(reason: "server ignored Range")
        case 416:
            return offset > 0 ? .discardAndRetry(reason: "416 range not satisfiable") : .httpError(416)
        default:
            return .httpError(status)
        }
    }

    /// A strong ETag is quoted and not `W/`: the only kind `If-Range` and a byte comparison may rest on.
    static func isStrong(_ etag: String) -> Bool {
        etag.hasPrefix("\"") && !etag.hasPrefix("W/")
    }

    /// Two ETags disagree only when BOTH are strong and differ. A weak one proves nothing either way: the pinned
    /// revision, the Content-Range total and the hash decide.
    static func differ(_ lhs: String, _ rhs: String) -> Bool {
        isStrong(lhs) && isStrong(rhs) && lhs != rhs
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
    case httpStatus(Int, retryAfter: TimeInterval? = nil)
    case sizeMismatch(expected: Int, got: Int)
    case unexpectedResponse(String)

    var errorDescription: String? {
        switch self {
        case let .httpStatus(code, _): "The download server answered \(code)."
        case let .sizeMismatch(expected, got): "The server's file is \(got) bytes, not the \(expected) this version expects."
        case let .unexpectedResponse(why): "The download server sent something unexpected (\(why))."
        }
    }

    /// A busy or failing server is worth a resume; a 4xx or a wrong-sized file is not.
    var downloadFailureKind: DownloadFailureKind? {
        if case let .httpStatus(code, _) = self, code == 408 || code == 429 || (500 ..< 600).contains(code) { return .offline }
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

    /// Nothing younger than this is an orphan: a writer creates the sidecar and the partial a moment apart.
    static let orphanGrace: TimeInterval = 60

    static func lockURL(forPartial partial: URL) -> URL {
        URL(fileURLWithPath: partial.path + ".lock")
    }

    static func age(of url: URL, now: Date) -> TimeInterval? {
        ((try? FileManager.default.attributesOfItem(atPath: url.path))?[.modificationDate] as? Date)
            .map { now.timeIntervalSince($0) }
    }

    /// Drop partials that can no longer be used: a sidecar for another revision (the pin moved), one with no
    /// partial or the reverse (once past `orphanGrace`), an unreadable one, or one older than `maxAge`. A partial
    /// somebody holds the lock on is never touched. Returns what it removed.
    @discardableResult
    static func sweep(repoDirectory: URL, currentRevision: String, now: Date = Date()) -> Int {
        let root = directory(repoDirectory: repoDirectory)
        guard let walker = FileManager.default.enumerator(at: root, includingPropertiesForKeys: nil) else { return 0 }
        let fm = FileManager.default
        var removed = 0
        var doomed: [(sidecar: URL?, partial: URL)] = []
        for case let url as URL in walker {
            let name = url.lastPathComponent
            if name.hasSuffix(".incomplete.json") {
                let partial = URL(fileURLWithPath: String(url.path.dropLast(".json".count)))
                let record = readRecord(at: url)
                let age = age(of: url, now: now) ?? 0
                let partialExists = fm.fileExists(atPath: partial.path)
                let stale = (record == nil && age > orphanGrace)
                    || (record != nil && record?.revision != currentRevision)
                    || (!partialExists && age > orphanGrace)
                    || age > maxAge
                if stale { doomed.append((url, partial)) }
            } else if name.hasSuffix(".incomplete"), !fm.fileExists(atPath: url.path + ".json"),
                      (age(of: url, now: now) ?? 0) > orphanGrace
            {
                doomed.append((nil, url))
            }
        }
        for item in doomed {
            guard let lock = PartialLock.tryAcquire(lockURL(forPartial: item.partial)) else { continue }
            if let sidecar = item.sidecar { try? fm.removeItem(at: sidecar) }
            try? fm.removeItem(at: item.partial)
            lock.release()
            try? fm.removeItem(at: lockURL(forPartial: item.partial))
            removed += 1
            resumeLog.notice("swept stale partial \(item.partial.lastPathComponent, privacy: .public)")
        }
        return removed
    }
}

/// An exclusive `flock` on `<partial>.lock`: one writer per partial, across tasks and processes. `flock` locks belong
/// to the open file description, so two descriptors in one process exclude each other too.
final class PartialLock: @unchecked Sendable {
    private var descriptor: Int32

    private init(descriptor: Int32) {
        self.descriptor = descriptor
    }

    deinit { release() }

    static func tryAcquire(_ url: URL) -> PartialLock? {
        try? FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
        let fd = open(url.path, O_CREAT | O_RDWR, 0o644)
        guard fd >= 0 else { return nil }
        guard flock(fd, LOCK_EX | LOCK_NB) == 0 else {
            close(fd)
            return nil
        }
        return PartialLock(descriptor: fd)
    }

    /// Wait for the lock, polling: a cancelled task that is still draining lets go within moments. The cap is a
    /// hang guard, not a policy.
    static func acquire(_ url: URL, polls: Int = 600) async throws -> PartialLock {
        for _ in 0 ..< polls {
            if let lock = tryAcquire(url) { return lock }
            try await Task.sleep(for: .milliseconds(100))
        }
        throw ResumableDownloadError.unexpectedResponse("another download holds this file")
    }

    func release() {
        guard descriptor >= 0 else { return }
        flock(descriptor, LOCK_UN)
        close(descriptor)
        descriptor = -1
    }
}

// MARK: - Progress throttle (pure)

/// A progress callback becomes a main-actor hop and a SwiftUI invalidation downstream, and a 3 GB file is ~10^5
/// chunks: emit at most every `interval`, or every `step` bytes, whichever comes first; `force` always emits.
struct ProgressThrottle {
    let step: Int
    let interval: Duration
    private var lastBytes: Int?
    private var lastAt: ContinuousClock.Instant?

    init(expectedSize: Int, interval: Duration = .milliseconds(250)) {
        step = max(expectedSize / 200, 1) // 0.5% of the file
        self.interval = interval
    }

    mutating func shouldEmit(written: Int, now: ContinuousClock.Instant, force: Bool = false) -> Bool {
        guard let lastBytes, let lastAt else {
            record(written, now)
            return true
        }
        guard force ? written != lastBytes : (written - lastBytes >= step || now - lastAt >= interval) else { return false }
        record(written, now)
        return true
    }

    private mutating func record(_ written: Int, _ now: ContinuousClock.Instant) {
        lastBytes = written
        lastAt = now
    }
}

// MARK: - The downloader

struct ResumableFileDownloader {
    /// Tests put a stub `URLProtocol` in here; production uses `defaultConfiguration`.
    var configuration: URLSessionConfiguration
    var retry: ResumeRetryPolicy
    /// Bytes shaved off a partial left by an EARLIER call before resuming: a power loss can tear the tail of a file
    /// the OS never flushed. Only a call's first attempt rewinds; a retry inside the call has the page cache.
    var tailRewind: Int
    /// Backoff sleeps go through here so tests don't wait.
    var sleep: @Sendable (Duration) async throws -> Void
    /// Spreads simultaneous retries; tests pass identity.
    var jitter: @Sendable (Duration) -> Duration
    /// Longest gap between progress callbacks (`.zero`: every chunk, for tests that wait on exact byte counts).
    var progressInterval: Duration

    /// The longest a server's `Retry-After` can hold a retry.
    static let maxRetryAfter: TimeInterval = 60

    init(
        configuration: URLSessionConfiguration = Self.defaultConfiguration(),
        retry: ResumeRetryPolicy = .standard,
        tailRewind: Int = 1 << 20,
        sleep: @escaping @Sendable (Duration) async throws -> Void = { try await Task.sleep(for: $0) },
        jitter: @escaping @Sendable (Duration) -> Duration = { $0 * Double.random(in: 1.0 ... 1.25) },
        progressInterval: Duration = .milliseconds(250)
    ) {
        self.progressInterval = progressInterval
        self.configuration = configuration
        self.retry = retry
        self.tailRewind = max(0, tailRewind)
        self.sleep = sleep
        self.jitter = jitter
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
    /// partial holds (resumed bytes included), throttled. Returns when the file is in place at the pinned size.
    /// `@concurrent`: the hash of a multi-GB file in `promote` must never run on the main actor.
    @concurrent
    func download(_ spec: ResumeSpec, progress: @escaping @Sendable (Int) -> Void) async throws {
        let lock = try await PartialLock.acquire(ResumablePartials.lockURL(forPartial: spec.partialURL))
        defer { lock.release() }
        var attempt = 0
        var stalled = 0
        while true {
            attempt += 1
            let stats = AttemptStats()
            do {
                try Task.checkCancellation()
                try await runAttempt(spec, stats: stats, rewind: attempt == 1, progress: progress)
                return
            } catch {
                if Task.isCancelled || error is CancellationError { throw CancellationError() }
                // A restart from zero after a resume attempt got nowhere, however many bytes it re-sent.
                stalled = (stats.bytesReceived > 0 && !stats.restartedFromResume) ? 0 : stalled + 1
                switch retry.decision(after: error, attempt: attempt, stalledAttempts: stalled) {
                case let .retry(base):
                    let delay = jitter(Self.delay(base, honouring: error))
                    resumeLog.notice(
                        "\(spec.name, privacy: .public) attempt \(attempt) failed (\(error.localizedDescription, privacy: .public)), received=\(stats.bytesReceived) restarted=\(stats.restartedFromResume); resuming in \(delay.components.seconds)s"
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

    /// The policy's backoff, stretched to the server's `Retry-After` (capped) when it asked for longer.
    static func delay(_ base: Duration, honouring error: Error) -> Duration {
        guard case let ResumableDownloadError.httpStatus(_, retryAfter?) = error else { return base }
        return max(base, .seconds(min(max(retryAfter, 0), maxRetryAfter)))
    }

    // MARK: One attempt

    /// One pass: plan from what is on disk, request, stream, promote. A request the rules reject (416, a changed
    /// validator, a bad Content-Range) drops the partial and asks again from 0, once. A partial that changed
    /// under us between planning and writing is re-planned from what is there now, without discarding.
    private func runAttempt(
        _ spec: ResumeSpec, stats: AttemptStats, rewind: Bool, progress: @escaping @Sendable (Int) -> Void
    ) async throws {
        var restarts = 0
        var replans = 0
        var rewindNow = rewind
        var throttle = ProgressThrottle(expectedSize: spec.expectedSize, interval: progressInterval)
        let clock = ContinuousClock()
        let emit: @Sendable (Int) -> Void = progress
        while true {
            // Another call finished this file while we waited for its lock.
            if ResumablePartials.size(of: spec.partialURL) == nil,
               ResumablePartials.size(of: spec.destination) == spec.expectedSize
            {
                resumeLog.notice("\(spec.name, privacy: .public) already in place, nothing to fetch")
                return
            }
            if rewindNow { Self.rewindTail(of: spec, by: tailRewind) }
            rewindNow = false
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

            let gate = Mutex(throttle)
            let outcome = try await stream(spec, plan: plan, record: record, stats: stats) { written, force in
                if gate.withLock({ $0.shouldEmit(written: written, now: clock.now, force: force) }) { emit(written) }
            }
            throttle = gate.withLock { $0 }
            switch outcome {
            case .finished:
                if try promote(spec, record: ResumablePartials.readRecord(at: spec.recordURL)) { return }
                // The resumed bytes failed the pinned hash and were discarded; the next pass is a clean stream,
                // which is not hashed here (the integrity scan judges it). Twice running is not a splice.
                restarts += 1
                guard restarts <= 1 else {
                    throw ResumableDownloadError.unexpectedResponse("resumed bytes keep failing the pinned hash")
                }
            case let .rejected(reason, discard):
                if discard {
                    restarts += 1
                    resumeLog.notice("\(spec.name, privacy: .public) restart from 0: \(reason, privacy: .public)")
                    ResumablePartials.discard(spec)
                    guard restarts <= 1 else { throw ResumableDownloadError.unexpectedResponse(reason) }
                } else {
                    replans += 1
                    resumeLog.notice("\(spec.name, privacy: .public) re-planning (partial kept): \(reason, privacy: .public)")
                    guard replans <= 3 else { throw ResumableDownloadError.unexpectedResponse(reason) }
                }
            }
        }
    }

    /// Shave `amount` bytes off a partial that will be resumed (not off a whole one, not off one with no sidecar).
    private static func rewindTail(of spec: ResumeSpec, by amount: Int) {
        guard amount > 0, let size = ResumablePartials.size(of: spec.partialURL), size > 0, size < spec.expectedSize,
              ResumablePartials.readRecord(at: spec.recordURL) != nil,
              let handle = try? FileHandle(forWritingTo: spec.partialURL)
        else { return }
        defer { try? handle.close() }
        let target = max(0, size - amount)
        try? handle.truncate(atOffset: UInt64(target))
        resumeLog.notice("\(spec.name, privacy: .public) rewound the partial tail \(size) -> \(target)")
    }

    private enum StreamOutcome {
        case finished
        case rejected(String, discard: Bool)
    }

    private func stream(
        _ spec: ResumeSpec, plan: ResumePlan, record: PartialRecord?, stats: AttemptStats,
        progress: @escaping @Sendable (Int, Bool) -> Void
    ) async throws -> StreamOutcome {
        var request = URLRequest(url: spec.url)
        // Identity encoding: a gzip'd range is a different byte stream from the file it ranges over.
        request.setValue("identity", forHTTPHeaderField: "Accept-Encoding")
        switch plan {
        case let .resume(offset, validator):
            request.setValue("bytes=\(offset)-", forHTTPHeaderField: "Range")
            if let validator { request.setValue(validator, forHTTPHeaderField: "If-Range") }
            resumeLog.notice(
                "\(spec.name, privacy: .public) resuming at offset=\(offset) of \(spec.expectedSize) If-Range=\(validator != nil ? "strong ETag" : "none (pinned revision + Content-Range + hash)", privacy: .public)"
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
        if let rejection = delegate.rejection { return .rejected(rejection.reason, discard: rejection.discard) }
        return .finished
    }

    // MARK: Promotion

    /// Rename the partial to its real name if it is exactly the pinned size. A resumed file is hashed first (on the
    /// cooperative pool: `download` is `@concurrent`). Returns false when that hash disagreed and the partial was
    /// discarded (the caller starts clean).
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
                resumeLog.error(
                    "\(spec.name, privacy: .public) resumed bytes fail the pinned hash (expected \(spec.expectedSHA256, privacy: .public), got \(digest, privacy: .public)); discarding and starting clean"
                )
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

/// What an attempt received, read by the retry loop to tell a stall from headway.
final class AttemptStats: Sendable {
    private let state = Mutex<(received: Int, restarted: Bool)>((0, false))
    var bytesReceived: Int {
        state.withLock { $0.received }
    }

    /// The server answered a resume with a whole file (200): the bytes sent made no net headway.
    var restartedFromResume: Bool {
        state.withLock { $0.restarted }
    }

    func add(_ count: Int) {
        state.withLock { $0.received += count }
    }

    func markRestartedFromResume() {
        state.withLock { $0.restarted = true }
    }
}

// MARK: - URLSession delegate

/// Why a response was turned away, and whether the partial goes with it (a re-plan keeps it).
struct StreamRejection {
    let reason: String
    let discard: Bool
}

/// Streams one response into the partial file. Callbacks arrive serially on the session's delegate queue,
/// so its mutable state is touched from one queue at a time (the continuation is the one cross-thread
/// hand-off, behind a lock). `@unchecked Sendable` rests on that.
private final class StreamDelegate: NSObject, URLSessionDataDelegate, @unchecked Sendable {
    private let spec: ResumeSpec
    private let plan: ResumePlan
    private var record: PartialRecord?
    private let stats: AttemptStats
    private let progress: @Sendable (Int, Bool) -> Void

    private let continuation = Mutex<CheckedContinuation<Void, Error>?>(nil)
    private var handle: FileHandle?
    private var written = 0
    private var linkedEtag: String?
    private var failure: Error?
    private let rejectionBox = Mutex<StreamRejection?>(nil)
    var rejection: StreamRejection? {
        rejectionBox.withLock { $0 }
    }

    init(
        spec: ResumeSpec, plan: ResumePlan, record: PartialRecord?, stats: AttemptStats,
        progress: @escaping @Sendable (Int, Bool) -> Void
    ) {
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
        if written > 0 { progress(written, true) }
        // Durable before anything else believes these bytes: a torn tail after a power loss is also rewound on resume.
        try? handle?.synchronize()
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
        if let linked = response.value(forHTTPHeaderField: "X-Linked-Etag") { linkedEtag = linked }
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
        // The raw ETag: a weak one must stay weak so it is never sent as If-Range or compared as a byte identity.
        let etag = http.value(forHTTPHeaderField: "ETag")?.trimmingCharacters(in: .whitespaces)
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
                guard try open(truncate: false, etag: etag) else { return completionHandler(.cancel) }
                completionHandler(.allow)
            case let .restartStream(reason):
                if let reason {
                    resumeLog.notice("\(name, privacy: .public) restart from 0: \(reason, privacy: .public)")
                    stats.markRestartedFromResume()
                }
                _ = try open(truncate: true, etag: etag)
                completionHandler(.allow)
            case let .discardAndRetry(reason):
                rejectionBox.withLock { $0 = StreamRejection(reason: reason, discard: true) }
                completionHandler(.cancel)
            case let .sizeMismatch(got):
                failure = ResumableDownloadError.sizeMismatch(expected: spec.expectedSize, got: got)
                completionHandler(.cancel)
            case let .httpError(code):
                let retryAfter = http.value(forHTTPHeaderField: "Retry-After").flatMap { TimeInterval($0.trimmingCharacters(in: .whitespaces)) }
                failure = ResumableDownloadError.httpStatus(code, retryAfter: retryAfter)
                completionHandler(.cancel)
            }
        } catch {
            failure = error
            completionHandler(.cancel)
        }
    }

    /// Open the partial for this response. An append is accepted only when the file is still exactly as long as the
    /// offset the request asked for: any other writer (a draining cancelled task, a second launch) makes the verdict's
    /// offset check meaningless, so it is a re-plan without discarding. Returns false when it rejected.
    private func open(truncate: Bool, etag: String?) throws -> Bool {
        let fm = FileManager.default
        try fm.createDirectory(at: spec.partialURL.deletingLastPathComponent(), withIntermediateDirectories: true)
        // The sidecar first: a partial with no sidecar reads as an orphan to the sweep.
        var next = record ?? PartialRecord(
            url: spec.url.absoluteString, revision: spec.revision, expectedSize: spec.expectedSize
        )
        if !fm.fileExists(atPath: spec.partialURL.path) {
            try ResumablePartials.writeRecord(next, at: spec.recordURL)
            fm.createFile(atPath: spec.partialURL.path, contents: nil)
        }
        let handle = try FileHandle(forWritingTo: spec.partialURL)
        if truncate {
            try handle.truncate(atOffset: 0)
            written = 0
        } else {
            let onDisk = try Int(handle.seekToEnd())
            var planned = 0
            if case let .resume(offset, _) = plan { planned = offset }
            guard onDisk == planned else {
                try? handle.close()
                rejectionBox.withLock { $0 = StreamRejection(reason: "partial is \(onDisk) bytes, the request was planned at \(planned)", discard: false) }
                return false
            }
            written = onDisk
        }
        self.handle = handle
        // Bytes are about to land after bytes from another request: remember that.
        next.spliced = truncate ? false : (next.spliced ?? false) || written > 0
        next.etag = etag ?? (truncate ? nil : next.etag)
        next.linkedEtag = linkedEtag ?? (truncate ? nil : next.linkedEtag)
        next.updated = Date()
        try ResumablePartials.writeRecord(next, at: spec.recordURL)
        record = next
        progress(written, false)
        return true
    }

    func urlSession(_: URLSession, dataTask task: URLSessionDataTask, didReceive data: Data) {
        guard let handle, failure == nil else { return }
        // A body longer than the pinned file is not that file: stop before it grows the partial past its size.
        if written + data.count > spec.expectedSize {
            rejectionBox.withLock { $0 = StreamRejection(reason: "body runs past the pinned \(spec.expectedSize) bytes", discard: true) }
            task.cancel()
            return
        }
        do {
            try handle.write(contentsOf: data)
            written += data.count
            stats.add(data.count)
            progress(written, false)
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
}
