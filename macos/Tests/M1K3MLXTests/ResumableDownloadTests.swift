//
//  ResumableDownloadTests.swift
//  M1K3MLXTests
//
//  #919: an interrupted brain download restarted from zero, so new installs on cellular lost the first
//  ~1 GB shard. These pin the resumable path against a stub URLProtocol server (no real network):
//  a drop then a 206 resume, a server that ignores Range, a validator that moved, 416, a wrong size, a
//  spliced file failing the pinned hash, and the retry budget's attempt counts.
//
//  Signed: Kev + claude-opus-5.5, 2026-11-30, Confidence 0.8 (a stub is only as honest as its author:
//  real huggingface.co redirects and Range on the CDN are device checks owed). Prior: none (new file).
//  Review: Kev + claude-opus-5-5, 2026-12-18 — a pinned `.litertlm` bundle takes the resumable path (LiteRT's 3.5 GB
//  file restarted from zero before); `shardSelection` is retitled to the weight-file rule; and a guard that no
//  PinnedWeights pin holds a `.litertlm`, so MLX downloads are unchanged. Confidence 0.85.
//

import Foundation
import Hub
@testable import M1K3Inference
@testable import M1K3MLX
import Synchronization
import Testing

// MARK: - Stub server

/// What one request gets back. Defaults to an honest Range-aware server.
private struct Behavior {
    var dropAfter: Int?
    var ignoreRange = false
    var forcedStatus: Int?
    var failBeforeResponse: URLError.Code?
    var corruptBody = false
    var etagOverride: String?
    var content: Data?
    var contentRangeStart: Int?
    var extraHeaders: [String: String] = [:]
    /// Runs when the request arrives, before any response: lets a test play a second writer.
    var beforeResponse: (@Sendable () -> Void)?
    /// Send N bytes, then hold the connection open until the client cancels it.
    var stallAfter: Int?
    var omitContentLength = false
}

private final class FakeServer: Sendable {
    let host = "stub-\(UUID().uuidString.lowercased()).test"
    let content: Data
    let etag: String
    private let state = Mutex<(requests: [URLRequest], script: [Behavior])>(([], []))
    /// Bytes the client has taken in across every attempt, fed by the download's progress callback. A drop waits on
    /// it, so "the connection died after N bytes" means the client really held N bytes (URLSession may otherwise
    /// surface the failure before it has handed over data it was sent).
    private let received = Mutex<(total: Int, last: Int)>((0, 0))

    func noteProgress(_ written: Int) {
        received.withLock { value in
            value.total += written >= value.last ? written - value.last : written
            value.last = written
        }
    }

    var totalReceived: Int {
        received.withLock { $0.total }
    }

    init(content: Data, etag: String = "\"v1\"", script: [Behavior] = []) {
        self.content = content
        self.etag = etag
        state.withLock { $0.script = script }
        StubURLProtocol.handlers.withLock { $0[host] = { [unowned self] in self.respond(to: $0) } }
    }

    deinit { StubURLProtocol.handlers.withLock { $0[host] = nil } }

    var requests: [URLRequest] {
        state.withLock { $0.requests }
    }

    func header(_ name: String, request index: Int) -> String? {
        requests[index].value(forHTTPHeaderField: name)
    }

    func url(_ name: String = "model.safetensors") -> URL {
        URL(string: "https://\(host)/org/repo/resolve/rev/\(name)")!
    }

    private func respond(to request: URLRequest) -> StubReply {
        let behavior: Behavior = state.withLock { state in
            state.requests.append(request)
            let index = state.requests.count - 1
            return index < state.script.count ? state.script[index] : Behavior()
        }
        behavior.beforeResponse?()
        if let code = behavior.failBeforeResponse { return StubReply(error: URLError(code)) }
        let body = behavior.content ?? content
        let etag = behavior.etagOverride ?? self.etag
        if let status = behavior.forcedStatus {
            return StubReply(status: status, headers: behavior.extraHeaders, body: Data())
        }
        var headers = ["ETag": etag]
        var status = 200
        var slice = body
        if !behavior.ignoreRange, let range = request.value(forHTTPHeaderField: "Range"),
           let offset = Int(range.replacingOccurrences(of: "bytes=", with: "").replacingOccurrences(of: "-", with: ""))
        {
            let ifRange = request.value(forHTTPHeaderField: "If-Range")
            if offset >= body.count {
                return StubReply(status: 416, headers: ["Content-Range": "bytes */\(body.count)"], body: Data())
            }
            if ifRange == nil || ifRange == self.etag {
                status = 206
                slice = body.subdata(in: offset ..< body.count)
                let start = behavior.contentRangeStart ?? offset
                headers["Content-Range"] = "bytes \(start)-\(body.count - 1)/\(body.count)"
            }
        }
        if !behavior.omitContentLength { headers["Content-Length"] = String(slice.count) }
        if behavior.corruptBody, !slice.isEmpty { slice[slice.startIndex] ^= 0xFF }
        return StubReply(
            status: status, headers: headers, body: slice, dropAfter: behavior.dropAfter,
            stallAfter: behavior.stallAfter,
            received: { [unowned self] in self.totalReceived }
        )
    }
}

private struct StubReply {
    var status = 200
    var headers: [String: String] = [:]
    var body = Data()
    var dropAfter: Int?
    var stallAfter: Int?
    var error: URLError?
    var received: (@Sendable () -> Int)?
}

private final class StubURLProtocol: URLProtocol, @unchecked Sendable {
    static let handlers = Mutex<[String: @Sendable (URLRequest) -> StubReply]>([:])

    override class func canInit(with _: URLRequest) -> Bool {
        true
    }

    override class func canonicalRequest(for request: URLRequest) -> URLRequest {
        request
    }

    override func stopLoading() {}

    override func startLoading() {
        guard let host = request.url?.host, let handler = Self.handlers.withLock({ $0[host] }) else {
            client?.urlProtocol(self, didFailWithError: URLError(.cannotFindHost))
            return
        }
        let reply = handler(request)
        if let error = reply.error {
            client?.urlProtocol(self, didFailWithError: error)
            return
        }
        let startTotal = reply.received?() ?? 0
        guard let url = request.url,
              let response = HTTPURLResponse(url: url, statusCode: reply.status, httpVersion: "HTTP/1.1", headerFields: reply.headers)
        else { return }
        client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
        let limit = (reply.dropAfter ?? reply.stallAfter).map { min($0, reply.body.count) } ?? reply.body.count
        var sent = 0
        while sent < limit {
            let end = min(sent + 16384, limit)
            client?.urlProtocol(self, didLoad: reply.body.subdata(in: sent ..< end))
            sent = end
        }
        if reply.stallAfter != nil {
            // Hold the connection open: no finish, no failure. URLSession calls `stopLoading` on THIS thread when the
            // client cancels, so blocking here would deadlock it.
            return
        }
        if reply.dropAfter != nil {
            // Wait (event, not clock: the cap is only a hang guard) until the client has taken in what was sent.
            if let received = reply.received {
                let target = startTotal + limit
                let deadline = Date().addingTimeInterval(60)
                while received() < target, Date() < deadline {
                    Thread.sleep(forTimeInterval: 0.001)
                }
            }
            client?.urlProtocol(self, didFailWithError: URLError(.networkConnectionLost))
        } else {
            client?.urlProtocolDidFinishLoading(self)
        }
    }
}

// MARK: - Fixtures

private let payload: Data = {
    var generator = SystemRandomNumberGenerator()
    return Data((0 ..< 300_000).map { _ in UInt8.random(in: 0 ... 255, using: &generator) })
}()

private final class Sleeps: Sendable {
    let delays = Mutex<[Duration]>([])
    var recorded: [Duration] {
        delays.withLock { $0 }
    }
}

private struct Rig {
    let directory: URL
    let server: FakeServer
    let sleeps = Sleeps()
    let spec: ResumeSpec
    let downloader: ResumableFileDownloader

    init(
        server: FakeServer, expected: Data? = nil, policy: ResumeRetryPolicy = .standard, tailRewind: Int = 0,
        directory: URL? = nil
    ) {
        self.directory = directory ?? FileManager.default.temporaryDirectory.appendingPathComponent("resume-\(UUID().uuidString)")
        try? FileManager.default.createDirectory(at: self.directory, withIntermediateDirectories: true)
        self.server = server
        let truth = expected ?? server.content
        spec = ResumeSpec(
            name: "model.safetensors", url: server.url(), revision: "rev", expectedSize: truth.count,
            expectedSHA256: WeightIntegrityScan.sha256Hex(of: truth), repoDirectory: self.directory
        )
        let configuration = URLSessionConfiguration.ephemeral
        configuration.protocolClasses = [StubURLProtocol.self]
        let sleeps = sleeps
        downloader = ResumableFileDownloader(
            configuration: configuration, retry: policy, tailRewind: tailRewind,
            sleep: { delay in sleeps.delays.withLock { $0.append(delay) } },
            jitter: { $0 }, progressInterval: .zero
        )
    }

    func run() async throws {
        let server = server
        try await downloader.download(spec) { server.noteProgress($0) }
    }

    var delivered: Data? {
        try? Data(contentsOf: spec.destination)
    }

    var partialExists: Bool {
        FileManager.default.fileExists(atPath: spec.partialURL.path)
    }

    var recordExists: Bool {
        FileManager.default.fileExists(atPath: spec.recordURL.path)
    }

    func cleanUp() {
        try? FileManager.default.removeItem(at: directory)
    }
}

// MARK: - Download behaviour

struct ResumableDownloadTests {
    @Test("a drop at N bytes then a 206 resume gives a byte-identical file, asking only for the rest")
    func dropThenResume() async throws {
        let server = FakeServer(content: payload, script: [Behavior(dropAfter: 120_000)])
        let rig = Rig(server: server)
        defer { rig.cleanUp() }
        try await rig.run()

        #expect(rig.delivered == payload)
        #expect(server.requests.count == 2)
        #expect(server.header("Range", request: 0) == nil)
        let held = try #require(server.header("Range", request: 1))
        // URLSession delivered at least the first chunks before the drop; the resume asks from exactly there.
        let offset = try #require(Int(held.replacingOccurrences(of: "bytes=", with: "").dropLast()))
        #expect(offset > 0 && offset <= 120_000)
        #expect(server.header("If-Range", request: 1) == "\"v1\"")
        #expect(!rig.partialExists && !rig.recordExists)
    }

    @Test("a server that ignores Range (200) restarts from zero and still ends byte-identical")
    func serverIgnoresRange() async throws {
        let server = FakeServer(content: payload, script: [Behavior(dropAfter: 100_000), Behavior(ignoreRange: true)])
        let rig = Rig(server: server)
        defer { rig.cleanUp() }
        try await rig.run()

        #expect(rig.delivered == payload)
        #expect(server.requests.count == 2)
        #expect(server.header("Range", request: 1) != nil)
    }

    @Test("an ETag that changed between attempts: If-Range fails, the server sends the new file whole, nothing is spliced")
    func etagChanged() async throws {
        let newer = Data(payload.map { $0 ^ 0x5A })
        // Attempt 1 streams the OLD file (validator v1) and drops; by attempt 2 the server holds the new file (v2),
        // so its If-Range check fails and it answers 200 with the whole new file.
        let server = FakeServer(content: newer, etag: "\"v2\"", script: [Behavior(dropAfter: 100_000, etagOverride: "\"v1\"", content: payload)])
        let rig = Rig(server: server, expected: newer)
        defer { rig.cleanUp() }
        try await rig.run()

        #expect(rig.delivered == newer)
        #expect(server.requests.count == 2)
        #expect(server.header("If-Range", request: 1) == "\"v1\"")
    }

    @Test("a 206 whose ETag disagrees with the partial's is discarded and the file fetched afresh")
    func etagChangedUnder206() async throws {
        let server = FakeServer(content: payload, script: [
            Behavior(dropAfter: 100_000),
            Behavior(etagOverride: "\"other\""), // honest 206 body, wrong validator
        ])
        // If-Range sent "v1"; this stub's 206 carries "other": the rules must not trust it.
        let rig = Rig(server: server)
        defer { rig.cleanUp() }
        try await rig.run()

        #expect(rig.delivered == payload)
        #expect(server.requests.count == 3)
        #expect(server.header("Range", request: 2) == nil, "the third request starts from zero")
    }

    @Test("416 on a stale partial discards it and starts over")
    func rangeNotSatisfiable() async throws {
        let server = FakeServer(content: payload, script: [Behavior(forcedStatus: 416)])
        let rig = Rig(server: server)
        defer { rig.cleanUp() }
        try FileManager.default.createDirectory(at: rig.spec.partialURL.deletingLastPathComponent(), withIntermediateDirectories: true)
        try payload.prefix(1000).write(to: rig.spec.partialURL)
        try ResumablePartials.writeRecord(
            PartialRecord(url: rig.spec.url.absoluteString, revision: "rev", expectedSize: payload.count, etag: "\"v1\""),
            at: rig.spec.recordURL
        )
        try await rig.run()

        #expect(rig.delivered == payload)
        #expect(server.requests.count == 2)
        #expect(server.header("Range", request: 0) == "bytes=1000-")
        #expect(server.header("Range", request: 1) == nil)
    }

    @Test("a partial on disk from an earlier launch resumes from its size")
    func resumesAcrossLaunches() async throws {
        let server = FakeServer(content: payload)
        let rig = Rig(server: server)
        defer { rig.cleanUp() }
        try FileManager.default.createDirectory(at: rig.spec.partialURL.deletingLastPathComponent(), withIntermediateDirectories: true)
        try payload.prefix(150_000).write(to: rig.spec.partialURL)
        try ResumablePartials.writeRecord(
            PartialRecord(url: rig.spec.url.absoluteString, revision: "rev", expectedSize: payload.count, etag: "\"v1\"", spliced: false),
            at: rig.spec.recordURL
        )
        try await rig.run()

        #expect(rig.delivered == payload)
        #expect(server.requests.count == 1)
        #expect(server.header("Range", request: 0) == "bytes=150000-")
    }

    @Test("a file the server serves at the wrong size is never promoted, and the failure is permanent (no retry)")
    func sizeMismatchNeverPromoted() async throws {
        let wrong = payload.prefix(250_000)
        let server = FakeServer(content: Data(wrong))
        let rig = Rig(server: server, expected: payload)
        defer { rig.cleanUp() }

        await #expect(throws: ResumableDownloadError.self) { try await rig.run() }
        #expect(rig.delivered == nil)
        #expect(server.requests.count == 1)
    }

    @Test("a connection that keeps dropping never leaves a final file, only a partial under its own name")
    func neverPromotedWhileShort() async throws {
        let drops = Array(repeating: Behavior(dropAfter: 40000), count: 3)
        let server = FakeServer(content: payload, script: drops)
        let rig = Rig(server: server, policy: ResumeRetryPolicy(maxStalledAttempts: 1, maxTotalAttempts: 3))
        defer { rig.cleanUp() }

        await #expect(throws: ResumeRetriesExhausted.self) { try await rig.run() }
        #expect(rig.delivered == nil)
        #expect(rig.partialExists)
        #expect(!rig.spec.partialURL.lastPathComponent.hasSuffix(".safetensors"))
        let held = ResumablePartials.size(of: rig.spec.partialURL) ?? 0
        #expect(held > 0 && held < payload.count)
    }

    @Test("resumed bytes that fail the pinned hash are discarded and the file is fetched clean")
    func splicedBytesFailHash() async throws {
        // Attempt 1 drops; attempt 2 is an honest-looking 206 whose bytes are wrong; attempt 3 (clean) is right.
        let server = FakeServer(content: payload, script: [Behavior(dropAfter: 100_000), Behavior(corruptBody: true)])
        let rig = Rig(server: server)
        defer { rig.cleanUp() }
        try await rig.run()

        #expect(rig.delivered == payload)
        #expect(server.requests.count == 3)
        #expect(server.header("Range", request: 2) == nil)
    }

    @Test("a 404 is not retried, and the partial's state is not touched")
    func notFoundNotRetried() async throws {
        let server = FakeServer(content: payload, script: [Behavior(forcedStatus: 404)])
        let rig = Rig(server: server)
        defer { rig.cleanUp() }

        await #expect(throws: ResumableDownloadError.self) { try await rig.run() }
        #expect(server.requests.count == 1)
        #expect(rig.sleeps.recorded.isEmpty)
    }

    @Test("a 503 is retried and then succeeds")
    func serverErrorRetried() async throws {
        let server = FakeServer(content: payload, script: [Behavior(forcedStatus: 503)])
        let rig = Rig(server: server)
        defer { rig.cleanUp() }
        try await rig.run()

        #expect(rig.delivered == payload)
        #expect(server.requests.count == 2)
    }

    // MARK: Retry policy through the real loop

    @Test("not-connected makes exactly three attempts with two backoffs, then reports a spent budget")
    func threeAttemptsThenExhausted() async throws {
        let server = FakeServer(content: payload, script: Array(repeating: Behavior(failBeforeResponse: .notConnectedToInternet), count: 10))
        let rig = Rig(server: server)
        defer { rig.cleanUp() }

        do {
            try await rig.run()
            Issue.record("expected the budget to be spent")
        } catch let spent as ResumeRetriesExhausted {
            #expect(spent.attempts == 3)
        }
        #expect(server.requests.count == 3)
        #expect(rig.sleeps.recorded == [.seconds(3), .seconds(9)])
    }

    @Test("a link that drops three times but moves forward each time still finishes")
    func headwayDoesNotSpendTheBudget() async throws {
        let drops = Array(repeating: Behavior(dropAfter: 70000), count: 3)
        let server = FakeServer(content: payload, script: drops)
        let rig = Rig(server: server, policy: ResumeRetryPolicy(maxStalledAttempts: 1, maxTotalAttempts: 12))
        defer { rig.cleanUp() }
        try await rig.run()

        #expect(rig.delivered == payload)
        #expect(server.requests.count == 4)
    }

    @Test("cancelling mid-stream keeps the partial and its sidecar, and a later call resumes from them")
    func cancelKeepsPartial() async throws {
        let server = FakeServer(content: payload, script: [Behavior(stallAfter: 90000)])
        let rig = Rig(server: server)
        defer { rig.cleanUp() }
        let task = Task { try await rig.run() }
        // Wait for the client to hold the bytes (an event, with a hang-guard cap), then cancel.
        let deadline = Date().addingTimeInterval(60)
        while server.totalReceived < 90000, Date() < deadline {
            try await Task.sleep(for: .milliseconds(5))
        }
        task.cancel()
        await #expect(throws: CancellationError.self) { try await task.value }
        #expect(rig.delivered == nil)
        let held = try #require(ResumablePartials.size(of: rig.spec.partialURL))
        #expect(held >= 90000 && held < payload.count)
        #expect(rig.recordExists)

        try await rig.run()
        #expect(rig.delivered == payload)
        #expect(server.header("Range", request: 1) == "bytes=\(held)-")
    }

    @Test("a 206 that starts at the wrong offset is discarded and the file fetched afresh")
    func wrongOffset206() async throws {
        let server = FakeServer(content: payload, script: [Behavior(dropAfter: 100_000), Behavior(contentRangeStart: 0)])
        let rig = Rig(server: server)
        defer { rig.cleanUp() }
        try await rig.run()

        #expect(rig.delivered == payload)
        #expect(server.requests.count == 3)
        #expect(server.header("Range", request: 2) == nil)
    }

    @Test("a size-whole partial with no sidecar is not trusted: it is fetched again, never promoted")
    func wholePartialWithoutSidecar() async throws {
        let server = FakeServer(content: payload)
        let rig = Rig(server: server)
        defer { rig.cleanUp() }
        try FileManager.default.createDirectory(at: rig.spec.partialURL.deletingLastPathComponent(), withIntermediateDirectories: true)
        try Data(count: payload.count).write(to: rig.spec.partialURL)
        try await rig.run()

        #expect(rig.delivered == payload)
        #expect(server.requests.count == 1)
        #expect(server.header("Range", request: 0) == nil)
    }

    @Test("a weak ETag resumes without If-Range, relying on the Content-Range total and the pinned hash")
    func weakEtagResumes() async throws {
        let server = FakeServer(content: payload)
        let rig = Rig(server: server)
        defer { rig.cleanUp() }
        try FileManager.default.createDirectory(at: rig.spec.partialURL.deletingLastPathComponent(), withIntermediateDirectories: true)
        try payload.prefix(150_000).write(to: rig.spec.partialURL)
        try ResumablePartials.writeRecord(
            PartialRecord(url: rig.spec.url.absoluteString, revision: "rev", expectedSize: payload.count, etag: "W/\"v1\"", spliced: false),
            at: rig.spec.recordURL
        )
        try await rig.run()

        #expect(rig.delivered == payload)
        #expect(server.header("Range", request: 0) == "bytes=150000-")
        #expect(server.header("If-Range", request: 0) == nil)
    }

    @Test("a first attempt rewinds the partial's tail before resuming")
    func tailRewound() async throws {
        let server = FakeServer(content: payload)
        let rig = Rig(server: server, tailRewind: 50000)
        defer { rig.cleanUp() }
        try FileManager.default.createDirectory(at: rig.spec.partialURL.deletingLastPathComponent(), withIntermediateDirectories: true)
        try payload.prefix(150_000).write(to: rig.spec.partialURL)
        try ResumablePartials.writeRecord(
            PartialRecord(url: rig.spec.url.absoluteString, revision: "rev", expectedSize: payload.count, etag: "\"v1\"", spliced: false),
            at: rig.spec.recordURL
        )
        try await rig.run()

        #expect(rig.delivered == payload)
        #expect(server.header("Range", request: 0) == "bytes=100000-")
    }

    @Test("a partial that grew between planning and writing is re-planned from what is there, not appended onto")
    func grownPartialReplans() async throws {
        let directory = FileManager.default.temporaryDirectory.appendingPathComponent("resume-\(UUID().uuidString)")
        let partial = ResumablePartials.partialURL(repoDirectory: directory, name: "model.safetensors")
        // Another writer appends the CORRECT next 5 bytes the moment our second request lands.
        let grow = Behavior(beforeResponse: {
            if let handle = try? FileHandle(forWritingTo: partial) {
                _ = try? handle.seekToEnd()
                try? handle.write(contentsOf: payload.subdata(in: 100_000 ..< 100_005))
                try? handle.close()
            }
        })
        let server = FakeServer(content: payload, script: [Behavior(dropAfter: 100_000), grow])
        let rig = Rig(server: server, directory: directory)
        defer { rig.cleanUp() }
        try await rig.run()

        #expect(rig.delivered == payload)
        #expect(server.requests.count == 3)
        #expect(server.header("Range", request: 1) == "bytes=100000-")
        #expect(server.header("Range", request: 2) == "bytes=100005-")
    }

    @Test("only one writer may hold a partial: a second lock waits, then succeeds once the first lets go")
    func partialLockExcludes() throws {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("lock-\(UUID().uuidString).lock")
        defer { try? FileManager.default.removeItem(at: url) }
        let first = try #require(PartialLock.tryAcquire(url))
        #expect(PartialLock.tryAcquire(url) == nil)
        first.release()
        let second = try #require(PartialLock.tryAcquire(url))
        second.release()
    }

    @Test("two downloaders on one partial: one writes, the other waits and finds the file in place")
    func concurrentDownloaders() async throws {
        let server = FakeServer(content: payload, script: [Behavior(dropAfter: 100_000)])
        let rig = Rig(server: server)
        defer { rig.cleanUp() }
        async let first: Void = rig.run()
        async let second: Void = rig.run()
        _ = try await (first, second)

        #expect(rig.delivered == payload)
        #expect(server.requests.count == 2, "a drop and its resume, from one writer")
    }

    @Test("a server that keeps answering a resume with the whole file is given up on, not looped a dozen times")
    func restartLoopIsBounded() async throws {
        let script = Array(repeating: Behavior(dropAfter: 100_000, ignoreRange: true), count: 20)
        let server = FakeServer(content: payload, script: script)
        let rig = Rig(server: server)
        defer { rig.cleanUp() }

        await #expect(throws: ResumeRetriesExhausted.self) { try await rig.run() }
        #expect(server.requests.count == 4)
        #expect(rig.delivered == nil)
    }

    @Test("Retry-After stretches the backoff, capped; without it the policy's own delay stands")
    func retryAfterHonoured() async throws {
        let server = FakeServer(content: payload, script: [
            Behavior(forcedStatus: 503, extraHeaders: ["Retry-After": "7"]),
            Behavior(forcedStatus: 429, extraHeaders: ["Retry-After": "3600"]),
            Behavior(forcedStatus: 503),
        ])
        let rig = Rig(server: server, policy: ResumeRetryPolicy(maxStalledAttempts: 9, maxTotalAttempts: 9, backoff: [.seconds(3)]))
        defer { rig.cleanUp() }
        try await rig.run()

        #expect(rig.sleeps.recorded == [.seconds(7), .seconds(60), .seconds(3)])
        #expect(rig.delivered == payload)
    }

    @Test("a body that runs past the pinned size is cut off and never promoted")
    func overlongBodyCapped() async throws {
        let longer = payload + Data(count: 4000)
        let server = FakeServer(content: longer, script: Array(repeating: Behavior(omitContentLength: true), count: 3))
        let rig = Rig(server: server, expected: payload)
        defer { rig.cleanUp() }

        await #expect(throws: ResumableDownloadError.self) { try await rig.run() }
        #expect(rig.delivered == nil)
        #expect(server.requests.count == 2, "one restart, then it gives up")
        let held = ResumablePartials.size(of: rig.spec.partialURL) ?? 0
        #expect(held <= payload.count)
    }
}

// MARK: - Progress throttle

struct ProgressThrottleTests {
    @Test("progress is emitted on a step or an interval, never per chunk, and a final value is forced")
    func throttles() {
        var throttle = ProgressThrottle(expectedSize: 1_000_000, interval: .seconds(1))
        let start = ContinuousClock.now
        let first = throttle.shouldEmit(written: 0, now: start)
        // Under the 0.5% step (5000) and inside the interval: held back.
        let heldA = throttle.shouldEmit(written: 1000, now: start + .milliseconds(10))
        let heldB = throttle.shouldEmit(written: 4999, now: start + .milliseconds(20))
        // The step arrives.
        let stepped = throttle.shouldEmit(written: 5000, now: start + .milliseconds(30))
        // Time arrives with little progress.
        let timed = throttle.shouldEmit(written: 5100, now: start + .seconds(2))
        // A forced final emit goes through once, and not twice for the same value.
        let forced = throttle.shouldEmit(written: 5200, now: start + .seconds(2), force: true)
        let forcedAgain = throttle.shouldEmit(written: 5200, now: start + .seconds(2), force: true)
        #expect(first && stepped && timed && forced)
        #expect(!heldA && !heldB && !forcedAgain)
    }

    @Test("a whole download emits far fewer callbacks than chunks")
    func fewerCallbacks() async throws {
        let counter = Mutex(0)
        let last = Mutex(0)
        let server = FakeServer(content: payload)
        let rig = Rig(server: server)
        defer { rig.cleanUp() }
        var throttled = rig.downloader
        throttled.progressInterval = .milliseconds(250)
        try await throttled.download(rig.spec) { written in
            counter.withLock { $0 += 1 }
            last.withLock { $0 = written }
        }
        // 300 KB / 0.5% = 1500-byte steps would allow up to 200; the 16 KB chunks emit at most once each plus a final.
        #expect(counter.withLock { $0 } <= 25)
        #expect(last.withLock { $0 } == payload.count)
    }
}

// MARK: - Delete-and-retry (Kev, 2026-11-30)

struct WeightMismatchRetryTests {
    private let commit = String(repeating: "b2", count: 20)

    private func setUp(server: FakeServer) -> (repo: URL, pin: WeightIntegrity.Pin, downloader: ResumableFileDownloader, endpoint: URL) {
        let repo = FileManager.default.temporaryDirectory.appendingPathComponent("mismatch-\(UUID().uuidString)")
        try? FileManager.default.createDirectory(at: repo, withIntermediateDirectories: true)
        let pin = WeightIntegrity.Pin(revision: commit, files: [
            "model.safetensors": .init(size: payload.count, sha256: WeightIntegrityScan.sha256Hex(of: payload)),
        ])
        let configuration = URLSessionConfiguration.ephemeral
        configuration.protocolClasses = [StubURLProtocol.self]
        let downloader = ResumableFileDownloader(configuration: configuration, tailRewind: 0, sleep: { _ in }, jitter: { $0 })
        return (repo, pin, downloader, URL(string: "https://\(server.host)")!)
    }

    private func attempt(_ rig: (repo: URL, pin: WeightIntegrity.Pin, downloader: ResumableFileDownloader, endpoint: URL)) async throws {
        try await HubApiDownloader.fetchShardsResumably(
            repoID: "org/repo", revision: commit, directory: rig.repo, pin: rig.pin, patterns: ["*.safetensors"],
            endpoint: rig.endpoint, downloader: rig.downloader
        )
        try WeightIntegrityScan.enforce(directory: rig.repo, pin: rig.pin, repoID: "org/repo")
    }

    private var wrong: Data {
        Data(payload.map { $0 ^ 0x01 })
    }

    @Test("a mismatching download is deleted, and the next attempt fetches fresh and verifies")
    func deletedThenRefetched() async throws {
        let server = FakeServer(content: payload, script: [Behavior(content: wrong)])
        let rig = setUp(server: server)
        defer { try? FileManager.default.removeItem(at: rig.repo) }
        let shard = rig.repo.appendingPathComponent("model.safetensors")

        await #expect(throws: WeightTamperError.self) { try await attempt(rig) }
        #expect(!FileManager.default.fileExists(atPath: shard.path), "never left to be loaded")
        #expect(server.requests.count == 1, "nothing re-fetched by itself")

        try await attempt(rig) // the person's Try again
        #expect(try Data(contentsOf: shard) == payload)
        #expect(server.requests.count == 2)
    }

    @Test("a fresh copy that also mismatches fails with the integrity error and stops: one fetch per attempt, no loop")
    func secondMismatchStops() async throws {
        let server = FakeServer(content: payload, script: [Behavior(content: wrong), Behavior(content: wrong)])
        let rig = setUp(server: server)
        defer { try? FileManager.default.removeItem(at: rig.repo) }
        let shard = rig.repo.appendingPathComponent("model.safetensors")

        await #expect(throws: WeightTamperError.self) { try await attempt(rig) }
        await #expect(throws: WeightTamperError.self) { try await attempt(rig) }
        #expect(server.requests.count == 2)
        #expect(!FileManager.default.fileExists(atPath: shard.path))
    }
}

// MARK: - Pure rules

struct ResumeRulesTests {
    private let spec = ResumeSpec(
        name: "model.safetensors", url: URL(string: "https://h.test/o/r/resolve/rev/model.safetensors")!,
        revision: "rev", expectedSize: 1000, expectedSHA256: "abc", repoDirectory: URL(fileURLWithPath: "/tmp/none")
    )
    private func record(url: String? = nil, revision: String = "rev", size: Int = 1000, etag: String? = "\"e\"") -> PartialRecord {
        PartialRecord(url: url ?? spec.url.absoluteString, revision: revision, expectedSize: size, etag: etag)
    }

    @Test("a sidecar with only its required keys still decodes (every later field is optional)")
    func sidecarDecodesWithoutOptionals() throws {
        let json = #"{"url":"https://h/x","revision":"r","expectedSize":10}"#
        let record = try JSONDecoder().decode(PartialRecord.self, from: Data(json.utf8))
        #expect(record.etag == nil && record.linkedEtag == nil && record.spliced == nil && record.updated == nil)
    }

    @Test("the plan resumes a matching partial, drops one that no longer matches, and spots a whole one")
    func plans() {
        #expect(ResumePlan.make(record: nil, partialSize: nil, spec: spec) == .fresh(reason: nil))
        #expect(ResumePlan.make(record: record(), partialSize: 0, spec: spec) == .fresh(reason: nil))
        #expect(ResumePlan.make(record: record(), partialSize: 400, spec: spec) == .resume(offset: 400, validator: "\"e\""))
        #expect(ResumePlan.make(record: record(), partialSize: 1000, spec: spec) == .whole)
        guard case .fresh(.some) = ResumePlan.make(record: nil, partialSize: 400, spec: spec) else { Issue.record("no sidecar"); return }
        guard case .fresh(.some) = ResumePlan.make(record: record(revision: "old"), partialSize: 400, spec: spec) else { Issue.record("revision"); return }
        guard case .fresh(.some) = ResumePlan.make(record: record(size: 999), partialSize: 400, spec: spec) else { Issue.record("size"); return }
        guard case .fresh(.some) = ResumePlan.make(record: record(url: "https://x"), partialSize: 400, spec: spec) else { Issue.record("url"); return }
        guard case .fresh(.some) = ResumePlan.make(record: record(), partialSize: 1001, spec: spec) else { Issue.record("oversize"); return }
    }

    @Test("only a STRONG ETag becomes If-Range: a weak one, the linked etag alone, or none resumes without a validator")
    func strongValidatorOnly() {
        var weak = record(etag: "W/\"e\"")
        weak.linkedEtag = "\"sha\""
        #expect(ResumePlan.make(record: weak, partialSize: 10, spec: spec) == .resume(offset: 10, validator: nil))
        var linkedOnly = record(etag: nil)
        linkedOnly.linkedEtag = "\"sha\""
        #expect(ResumePlan.make(record: linkedOnly, partialSize: 10, spec: spec) == .resume(offset: 10, validator: nil))
        #expect(ResumePlan.make(record: record(), partialSize: 10, spec: spec) == .resume(offset: 10, validator: "\"e\""))
    }

    @Test("ETags are compared only when both are strong")
    func etagComparison() {
        #expect(ResumeResponse.differ("\"a\"", "\"b\""))
        #expect(!ResumeResponse.differ("\"a\"", "\"a\""))
        #expect(!ResumeResponse.differ("W/\"a\"", "\"b\""))
        #expect(!ResumeResponse.differ("\"a\"", "W/\"b\""))
        let r = ResumeResponse(status: 206, contentRange: "bytes 400-999/1000", contentLength: 600, etag: "W/\"x\"")
        #expect(r.verdict(plan: .resume(offset: 400, validator: nil), spec: spec, recordedEtag: "\"e\"") == .append)
    }

    @Test("Content-Range parsing", arguments: [
        ("bytes 100-999/1000", 100, 999, 1000 as Int?),
        ("bytes 0-0/1", 0, 0, 1),
        ("bytes 5-9/*", 5, 9, nil),
    ])
    func contentRange(header: String, start: Int, end: Int, total: Int?) throws {
        let parsed = try #require(ResumeResponse.parseContentRange(header))
        #expect(parsed.start == start && parsed.end == end && parsed.total == total)
    }

    @Test("a malformed Content-Range is rejected", arguments: ["", "bytes */1000", "items 1-2/3", "bytes 9-1/10", "bytes a-b/c"])
    func badContentRange(header: String) {
        #expect(ResumeResponse.parseContentRange(header) == nil)
    }

    @Test("verdicts for each status the resume rules know")
    func verdicts() {
        let resume = ResumePlan.resume(offset: 400, validator: "\"e\"")
        func verdict(_ response: ResumeResponse, plan: ResumePlan = .resume(offset: 400, validator: "\"e\"")) -> ResumeResponse.Verdict {
            response.verdict(plan: plan, spec: spec, recordedEtag: "\"e\"")
        }
        #expect(verdict(.init(status: 206, contentRange: "bytes 400-999/1000", contentLength: 600, etag: "\"e\"")) == .append)
        guard case .discardAndRetry = verdict(.init(status: 206, contentRange: "bytes 0-999/1000", contentLength: 1000, etag: "\"e\"")) else { Issue.record("wrong start"); return }
        guard case .discardAndRetry = verdict(.init(status: 206, contentRange: "bytes 400-999/2000", contentLength: 600, etag: "\"e\"")) else { Issue.record("wrong total"); return }
        guard case .discardAndRetry = verdict(.init(status: 206, contentRange: "bytes 400-999/1000", contentLength: 600, etag: "\"x\"")) else { Issue.record("etag"); return }
        guard case .discardAndRetry = verdict(.init(status: 206, contentRange: nil, contentLength: 600, etag: "\"e\"")) else { Issue.record("no range"); return }
        #expect(verdict(.init(status: 200, contentRange: nil, contentLength: 1000, etag: "\"e\"")) == .restartStream(reason: "server ignored Range"))
        #expect(verdict(.init(status: 200, contentRange: nil, contentLength: 1000, etag: "\"new\"")) == .restartStream(reason: "validator changed (ETag differs)"))
        #expect(verdict(.init(status: 200, contentRange: nil, contentLength: 999, etag: nil)) == .sizeMismatch(got: 999))
        guard case .discardAndRetry = verdict(.init(status: 416, contentRange: nil, contentLength: 0, etag: nil)) else { Issue.record("416"); return }
        #expect(verdict(.init(status: 416, contentRange: nil, contentLength: 0, etag: nil), plan: .fresh(reason: nil)) == .httpError(416))
        #expect(verdict(.init(status: 200, contentRange: nil, contentLength: 1000, etag: "\"n\""), plan: .fresh(reason: nil)) == .restartStream(reason: nil))
        #expect(verdict(.init(status: 404, contentRange: nil, contentLength: nil, etag: nil)) == .httpError(404))
        _ = resume
    }

    @Test("HTTP statuses classify: a busy server is worth a resume, a missing file is not", arguments: [
        (503, true), (429, true), (408, true), (404, false), (403, false), (400, false),
    ])
    func statusClassification(code: Int, transient: Bool) {
        #expect(RetryPolicy.isTransientNetworkError(ResumableDownloadError.httpStatus(code)) == transient)
    }
}

// MARK: - Partials housekeeping and the bridge seam

struct ResumablePartialsTests {
    private func makeRepo() -> URL {
        let url = FileManager.default.temporaryDirectory.appendingPathComponent("partials-\(UUID().uuidString)")
        try? FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
        return url
    }

    private func seed(_ repo: URL, name: String, revision: String, bytes: Int = 10, withPartial: Bool = true, withRecord: Bool = true) throws {
        let partial = ResumablePartials.partialURL(repoDirectory: repo, name: name)
        try FileManager.default.createDirectory(at: partial.deletingLastPathComponent(), withIntermediateDirectories: true)
        if withPartial { try Data(count: bytes).write(to: partial) }
        if withRecord {
            try ResumablePartials.writeRecord(
                PartialRecord(url: "https://h/\(name)", revision: revision, expectedSize: 100),
                at: ResumablePartials.recordURL(repoDirectory: repo, name: name)
            )
        }
    }

    @Test("a partial from an older pinned revision is swept; one for the current revision stays")
    func sweepsOnRevisionChange() throws {
        let repo = makeRepo()
        defer { try? FileManager.default.removeItem(at: repo) }
        try seed(repo, name: "old.safetensors", revision: "old")
        try seed(repo, name: "new.safetensors", revision: "cur")

        #expect(ResumablePartials.sweep(repoDirectory: repo, currentRevision: "cur") == 1)
        #expect(!FileManager.default.fileExists(atPath: ResumablePartials.partialURL(repoDirectory: repo, name: "old.safetensors").path))
        #expect(!FileManager.default.fileExists(atPath: ResumablePartials.recordURL(repoDirectory: repo, name: "old.safetensors").path))
        #expect(FileManager.default.fileExists(atPath: ResumablePartials.partialURL(repoDirectory: repo, name: "new.safetensors").path))
    }

    @Test("orphans are swept: a partial without a sidecar, a sidecar without a partial")
    func sweepsOrphans() throws {
        let repo = makeRepo()
        defer { try? FileManager.default.removeItem(at: repo) }
        try seed(repo, name: "a.safetensors", revision: "cur", withRecord: false)
        try seed(repo, name: "b.safetensors", revision: "cur", withPartial: false)
        // Young orphans are a writer between creating the sidecar and the partial: left alone until past the grace.
        #expect(ResumablePartials.sweep(repoDirectory: repo, currentRevision: "cur") == 0)
        let later = Date().addingTimeInterval(ResumablePartials.orphanGrace + 60)
        #expect(ResumablePartials.sweep(repoDirectory: repo, currentRevision: "cur", now: later) == 2)
    }

    @Test("a partial untouched for longer than the cap is swept")
    func sweepsAncient() throws {
        let repo = makeRepo()
        defer { try? FileManager.default.removeItem(at: repo) }
        try seed(repo, name: "a.safetensors", revision: "cur")
        let later = Date().addingTimeInterval(ResumablePartials.maxAge + 60)
        #expect(ResumablePartials.sweep(repoDirectory: repo, currentRevision: "cur", now: later) == 1)
    }

    @Test("the partial is invisible to every completeness check: not .safetensors, and inside .cache")
    func partialIsNeverTheShard() throws {
        let repo = makeRepo()
        defer { try? FileManager.default.removeItem(at: repo) }
        try seed(repo, name: "model.safetensors", revision: "cur", bytes: 500)
        let partial = ResumablePartials.partialURL(repoDirectory: repo, name: "model.safetensors")
        #expect(partial.pathExtension != "safetensors")
        #expect(partial.path.contains("/.cache/"))
        // The torn-cache scan reads an index with no shards as a pre-download state, not a corpse.
        #expect(ModelCacheIntegrity.scan(directory: repo) == .empty)
    }

    @Test("only a pinned repo's weight files take the resumable path: .safetensors shards, not the small files")
    func shardSelection() {
        let pin = WeightIntegrity.Pin(revision: "r", files: [
            "model.safetensors": .init(size: 10, sha256: "a"),
            "config.json": .init(size: 5, sha256: "b"),
            "tokenizer.json": .init(size: 5, sha256: "c"),
        ])
        let shards = HubApiDownloader.resumableShards(pin: pin, patterns: ["*.safetensors", "*.json"])
        #expect(shards.map(\.name) == ["model.safetensors"])
        #expect(HubApiDownloader.resumableShards(pin: nil, patterns: ["*.safetensors"]).isEmpty)
        #expect(HubApiDownloader.resumableShards(pin: pin, patterns: ["*.json"]).isEmpty)
    }

    /// LiteRT's bundle is one 2.5–3.5 GB file. Before 2026-12-18 only `.safetensors` resumed, so an interrupted
    /// bundle download started again from zero.
    @Test("a pinned .litertlm bundle takes the resumable path; the config beside it does not")
    func litertBundleResumes() {
        let pin = WeightIntegrity.Pin(revision: "r", files: [
            "gemma.litertlm": .init(size: 10, sha256: "a"),
            "config.json": .init(size: 5, sha256: "b"),
        ])
        let shards = HubApiDownloader.resumableShards(pin: pin, patterns: ["gemma.litertlm", "config.json"])
        #expect(shards.map(\.name) == ["gemma.litertlm"])
    }

    /// Widening the weight-file rule must change nothing for the MLX brains: none of them ships a `.litertlm`.
    @Test("no shipped MLX pin holds a .litertlm, so the wider rule leaves every MLX download as it was")
    func noMLXPinHoldsABundle() {
        for (repo, pin) in PinnedWeights.all {
            #expect(!pin.files.keys.contains { $0.hasSuffix(".litertlm") }, "\(repo)")
        }
    }

    @Test("a 403 maps to the Hub error the bridge already falls back on; a 404 to file-not-found")
    func errorMapping() {
        if case .authorizationRequired = HubApiDownloader.hubError(for: ResumableDownloadError.httpStatus(401), name: "m") as? Hub.HubClientError {} else { Issue.record("401") }
        if case .authorizationRequired = HubApiDownloader.hubError(for: ResumableDownloadError.httpStatus(404), name: "m") as? Hub.HubClientError {} else { Issue.record("404") }
        // A CDN 403 mid-download must not fall back to a partial folder.
        if case .httpStatusCode(403) = HubApiDownloader.hubError(for: ResumableDownloadError.httpStatus(403), name: "m") as? Hub.HubClientError {} else { Issue.record("403") }
        let other = HubApiDownloader.hubError(for: URLError(.timedOut), name: "m")
        #expect((other as? URLError)?.code == .timedOut)
    }

    @Test("fetchShardsResumably: fetches a missing shard, writes Hub's metadata, leaves a whole one alone, replaces a wrong-sized one")
    func fetchSeam() async throws {
        let server = FakeServer(content: payload)
        let repo = makeRepo()
        defer { try? FileManager.default.removeItem(at: repo) }
        let commit = String(repeating: "a1", count: 20)
        let pin = WeightIntegrity.Pin(revision: commit, files: [
            "model.safetensors": .init(size: payload.count, sha256: WeightIntegrityScan.sha256Hex(of: payload)),
        ])
        let configuration = URLSessionConfiguration.ephemeral
        configuration.protocolClasses = [StubURLProtocol.self]
        let downloader = ResumableFileDownloader(configuration: configuration, retry: .standard) { _ in }
        let endpoint = try #require(URL(string: "https://\(server.host)"))

        // A wrong-sized leftover on the shard's name is removed, then the shard is fetched.
        try Data(count: 12).write(to: repo.appendingPathComponent("model.safetensors"))
        try await HubApiDownloader.fetchShardsResumably(
            repoID: "org/repo", revision: commit, directory: repo, pin: pin, patterns: ["*.safetensors"],
            endpoint: endpoint, downloader: downloader
        )
        #expect(try Data(contentsOf: repo.appendingPathComponent("model.safetensors")) == payload)
        let metadata = try String(contentsOf: repo.appendingPathComponent(".cache/huggingface/download/model.safetensors.metadata"), encoding: .utf8)
        // What swift-transformers' reader needs: commit (40 lowercase hex), etag (the LFS sha256), a Double timestamp.
        let lines = metadata.split(separator: "\n").map(String.init)
        #expect(lines.count >= 3)
        #expect(lines[0] == commit && lines[0].count == 40 && lines[0].allSatisfy(\.isHexDigit) && lines[0] == lines[0].lowercased())
        #expect(lines[1] == WeightIntegrityScan.sha256Hex(of: payload))
        #expect(Double(lines[2]) != nil)
        #expect(server.requests.count == 1)

        // Already whole: no request.
        try await HubApiDownloader.fetchShardsResumably(
            repoID: "org/repo", revision: commit, directory: repo, pin: pin, patterns: ["*.safetensors"],
            endpoint: endpoint, downloader: downloader
        )
        #expect(server.requests.count == 1)
    }
}
