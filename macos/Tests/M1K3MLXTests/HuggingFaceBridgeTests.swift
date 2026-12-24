//
//  HuggingFaceBridgeTests.swift
//  M1K3MLXTests
//
//  Pins the bridge's cache-layout contract: the 3.x Downloader must resolve
//  models to the SAME directories the 2.x line used, or every user re-downloads
//  gigabytes of weights on upgrade. The network download + tokenizer load are
//  verify-by-launch (documented in HuggingFaceBridge.swift); the layout and the
//  protocol conformances are the regression surface here.
//
//  Signed: Kev + claude-fable-5, 2026-06-10, Confidence 0.8, Prior: Unknown
//  Review: Kev + claude-opus-5-5, 2026-10-19 — the fast path and the post-download check are judged by the pinned
//  files the download's patterns fetch: the embedder's pinned README.md never arrives, so every launch asked the Hub.
//  Review: same day (pre-push review fold) — a cut that drops a weight shard never stands for the pin.
//  Review: Kev + claude-opus-5.5, 2026-11-18 — a pinned repo downloads exactly its pinned files by name, never a
//  subfolder's copy; unpinned keeps the globs.
//  Review: Kev + claude-opus-5-5, 2026-12-18 — the per-call pin: a pin handed to the download that verifies on disk
//  returns the folder before any Hub call (offline Hub, no `.metadata`, so only the skip can pass); a pin with no
//  weight file is its own cut; one flipped byte refuses it and deletes the file and its record; an MLX load of a LiteRT
//  tokenizer repo keeps the loader's globs. Confidence 0.85.
//  Review: Kev + claude-opus-5-5, 2026-12-18 — a `.litertlm` bundle counts as a weight for the cut: a cut that drops it
//  never stands, and the bundle alone is its own cut. Confidence 0.85.
//  Review: Kev + claude-opus-5-5, 2026-12-18 — LiteRTFileCheck retired: a bundle through the shared seam returns its
//  folder with only the bundle in it (the receipt is outside), and `MLXPathShared.localFolder` is the store folder
//  LiteRT clears the old marker from. Confidence 0.85.
//  Review: Kev + Claude Code, 2026-12-24 — the seam's own refusals: a missing pinned file by name, a cancel as a cancel,
//  and the stray-temp sweep kept inside a test's folder. Confidence 0.9.
//

import Foundation
import Hub
import M1K3Inference
@testable import M1K3MLX
import MLXLMCommon
import Testing

struct HuggingFaceBridgeTests {
    @Test("LLM downloader resolves to the Application Support layout — purge-safe since 2026-07-31")
    func llmStoreLayout() {
        let location = HubApiDownloader.llmDefault.hub
            .localRepoLocation(Hub.Repo(id: "mlx-community/gemma-3n-E4B-it-lm-4bit"))
        // The old "no re-download on upgrade" concern this test used to pin
        // against the Caches layout is now carried by ModelStoreLocation's
        // migration (fixture-pinned in ModelStoreLocationTests); what must
        // never regress HERE is weights landing back in purge-eligible Caches.
        #expect(location.path.contains("Application Support/models/mlx-community/gemma-3n-E4B-it-lm-4bit"))
        #expect(!location.path.contains("Caches/"))
    }

    @Test("embedder downloader resolves to the 2.x Documents/huggingface layout")
    func embedderCacheLayout() {
        let location = HubApiDownloader.embedderDefault.hub
            .localRepoLocation(Hub.Repo(id: "BAAI/bge-small-en-v1.5"))
        // 2.x HubApi() default: <documents>/huggingface/models/<org>/<name>
        #expect(location.path.contains("huggingface/models/BAAI/bge-small-en-v1.5"))
    }

    @Test("bridge types satisfy the 3.x loading seams")
    func conformances() {
        let downloader: any MLXLMCommon.Downloader = HubApiDownloader.llmDefault
        let loader: any MLXLMCommon.TokenizerLoader = TransformersTokenizerLoader()
        #expect(downloader is HubApiDownloader)
        #expect(loader is TransformersTokenizerLoader)
    }

    // MARK: - isFallbackWorthy (#72 item 2: broaden the offline-fallback catch)

    /// True offline (`NSURLErrorNotConnectedToInternet`) must keep falling
    /// back — this is the ORIGINAL narrow check, preserved.
    @Test("true offline is fallback-worthy")
    func trueOfflineIsFallbackWorthy() {
        let error = NSError(domain: NSURLErrorDomain, code: NSURLErrorNotConnectedToInternet)
        #expect(HubApiDownloader.isFallbackWorthy(error))
    }

    /// The gap #72 closes: connected-but-unhealthy looked nothing like
    /// offline to the old check, so a timeout or DNS blip fell through to the
    /// raw-failure rethrow instead of the verified local copy.
    @Test("transient network errors (timeout, DNS failure) are fallback-worthy")
    func transientNetworkErrorsAreFallbackWorthy() {
        #expect(HubApiDownloader.isFallbackWorthy(NSError(domain: NSURLErrorDomain, code: NSURLErrorTimedOut)))
        #expect(HubApiDownloader.isFallbackWorthy(NSError(domain: NSURLErrorDomain, code: NSURLErrorDNSLookupFailed)))
        #expect(HubApiDownloader.isFallbackWorthy(NSError(domain: NSURLErrorDomain, code: NSURLErrorCannotConnectToHost)))
    }

    /// A Hub 5xx isn't an NSURLError at all — it's the Hub's OWN error type —
    /// so the old NSURLErrorDomain-only check could never have matched it.
    @Test("Hub 5xx responses are fallback-worthy")
    func hub5xxIsFallbackWorthy() {
        #expect(HubApiDownloader.isFallbackWorthy(Hub.HubClientError.httpStatusCode(500)))
        #expect(HubApiDownloader.isFallbackWorthy(Hub.HubClientError.httpStatusCode(503)))
        #expect(HubApiDownloader.isFallbackWorthy(Hub.HubClientError.httpStatusCode(599)))
    }

    /// A Hub 4xx is a CLIENT error (bad request, not found) — retrying or
    /// falling back to a stale cache hides a real problem rather than a
    /// transient one, so this must stay OUT of the fallback-worthy set.
    @Test("Hub 4xx responses are NOT fallback-worthy")
    func hub4xxIsNotFallbackWorthy() {
        #expect(!HubApiDownloader.isFallbackWorthy(Hub.HubClientError.httpStatusCode(404)))
        #expect(!HubApiDownloader.isFallbackWorthy(Hub.HubClientError.httpStatusCode(429)))
    }

    /// `authorizationRequired` already has its OWN dedicated catch clause in
    /// `download` (repo-doesn't-exist) — it must not also match here, or the
    /// two branches would race for the same error.
    @Test("Hub authorizationRequired is NOT fallback-worthy — it has its own catch clause")
    func hubAuthRequiredIsNotFallbackWorthy() {
        #expect(!HubApiDownloader.isFallbackWorthy(Hub.HubClientError.authorizationRequired))
    }

    /// An unrelated error domain (a decode failure, say) must not be swept
    /// into the fallback path either.
    @Test("an unrelated error is NOT fallback-worthy")
    func unrelatedErrorIsNotFallbackWorthy() {
        #expect(!HubApiDownloader.isFallbackWorthy(NSError(domain: "some.other.domain", code: 1)))
    }

    // MARK: - shouldSkipNetworkFetch (#72 item 1: the useLatest pre-network decision)

    /// A temp directory standing in for a model cache — same shape as
    /// `WeightIntegrityScanTests.Sandbox`, duplicated locally rather than
    /// shared across test targets (test-only, and each file already owns its
    /// fixture helpers independently in this suite).
    private struct FixtureDirectory: ~Copyable {
        let url: URL
        init() throws {
            url = URL(fileURLWithPath: NSTemporaryDirectory())
                .appendingPathComponent("hf-bridge-fixture-\(UUID().uuidString)")
            try FileManager.default.createDirectory(at: url, withIntermediateDirectories: true)
        }

        func write(_ contents: String, to name: String) throws {
            try Data(contents.utf8).write(to: url.appendingPathComponent(name))
        }

        deinit { try? FileManager.default.removeItem(at: url) }
    }

    /// What mlx-swift-lm's `resolve` passes for a model load (`modelDownloadPatterns`).
    private static let loaderPatterns = ["*.safetensors", "*.json", "*.jinja"]

    private static func fixturePin(contents: [String: String]) -> WeightIntegrity.Pin {
        var files: [String: WeightIntegrity.PinnedFile] = [:]
        for (name, body) in contents {
            let bytes = Data(body.utf8)
            files[name] = .init(size: bytes.count, sha256: WeightIntegrityScan.sha256Hex(of: bytes))
        }
        return .init(revision: "abc", files: files)
    }

    @Test("useLatest=false with a fully verified local copy skips the network")
    func skipsNetworkWhenVerifiedAndUseLatestFalse() throws {
        let fixture = try FixtureDirectory()
        try fixture.write("weights", to: "model.safetensors")
        let pin = Self.fixturePin(contents: ["model.safetensors": "weights"])

        #expect(HubApiDownloader.shouldSkipNetworkFetch(
            useLatest: false, directory: fixture.url, pin: pin, patterns: Self.loaderPatterns, repoID: "org/repo"
        ))
    }

    @Test("useLatest=true never skips the network, even when the local copy verifies")
    func neverSkipsWhenUseLatestTrue() throws {
        let fixture = try FixtureDirectory()
        try fixture.write("weights", to: "model.safetensors")
        let pin = Self.fixturePin(contents: ["model.safetensors": "weights"])

        #expect(!HubApiDownloader.shouldSkipNetworkFetch(
            useLatest: true, directory: fixture.url, pin: pin, patterns: Self.loaderPatterns, repoID: "org/repo"
        ))
    }

    @Test("an unpinned repo never skips the network — no completeness oracle to trust")
    func neverSkipsWhenUnpinned() throws {
        let fixture = try FixtureDirectory()
        try fixture.write("anything", to: "model.safetensors")

        #expect(!HubApiDownloader.shouldSkipNetworkFetch(
            useLatest: false, directory: fixture.url, pin: nil, patterns: Self.loaderPatterns, repoID: "org/unpinned"
        ))
    }

    @Test("a partial (in-flight) download never skips the network")
    func neverSkipsWhenIncomplete() throws {
        let fixture = try FixtureDirectory()
        try fixture.write("weights", to: "model.safetensors")
        // config.json never arrived.
        let pin = Self.fixturePin(contents: ["model.safetensors": "weights", "config.json": "{}"])

        #expect(!HubApiDownloader.shouldSkipNetworkFetch(
            useLatest: false, directory: fixture.url, pin: pin, patterns: Self.loaderPatterns, repoID: "org/repo"
        ))
    }

    // MARK: - 2026-10-19: a pinned file the loader never fetches

    /// The embedder's pin lists README.md (pinned from an `hf download` snapshot, #547), and the loader fetches only
    /// `*.safetensors` / `*.json` / `*.jinja`. The file never arrives, so the copy never read "fully present": every
    /// launch asked the Hub, and hashed 1.27 GB twice. Judged by the files the download fetches, it skips, and the
    /// receipt lands so the next launch costs a stat.
    @Test("a pinned file the loader never downloads (README.md) does not block the offline fast path")
    func unfetchedPinnedFileDoesNotBlockTheFastPath() throws {
        let fixture = try FixtureDirectory()
        try fixture.write("weights", to: "model.safetensors")
        try fixture.write("{}", to: "config.json")
        let pin = Self.fixturePin(
            contents: ["model.safetensors": "weights", "config.json": "{}", "README.md": "readme"]
        )

        #expect(HubApiDownloader.shouldSkipNetworkFetch(
            useLatest: false, directory: fixture.url, pin: pin, patterns: Self.loaderPatterns, repoID: "org/repo"
        ))
        #expect(WeightIntegrityScan.receiptExists(forModelAt: fixture.url))
    }

    @Test("beside an unfetched README, a tampered weight still refuses the fast path")
    func tamperedWeightBesideUnfetchedFileStillRefuses() throws {
        let fixture = try FixtureDirectory()
        try fixture.write("poisoned", to: "model.safetensors")
        try fixture.write("{}", to: "config.json")
        let pin = Self.fixturePin(
            contents: ["model.safetensors": "weights", "config.json": "{}", "README.md": "readme"]
        )

        #expect(!HubApiDownloader.shouldSkipNetworkFetch(
            useLatest: false, directory: fixture.url, pin: pin, patterns: Self.loaderPatterns, repoID: "org/repo"
        ))
    }

    /// An empty cut has nothing to attest: a vacuous `.verified` would write an empty receipt and reclaim the
    /// quarantine, so it neither skips the network nor narrows what a download is judged against.
    @Test("patterns that match no pinned file never skip the network, and judge the download by the full pin")
    func emptyCutNeverSkips() throws {
        let fixture = try FixtureDirectory()
        try fixture.write("readme", to: "README.md")
        let pin = Self.fixturePin(contents: ["README.md": "readme"])

        #expect(!HubApiDownloader.shouldSkipNetworkFetch(
            useLatest: false, directory: fixture.url, pin: pin, patterns: Self.loaderPatterns, repoID: "org/repo"
        ))
        #expect(!WeightIntegrityScan.receiptExists(forModelAt: fixture.url))
        #expect(HubApiDownloader.enforcedPin(pin, patterns: Self.loaderPatterns) == pin)
        #expect(HubApiDownloader.enforcedPin(nil, patterns: Self.loaderPatterns) == nil)
    }

    /// A tokenizer-only pattern list keeps the JSONs and drops the shard: verifying that cut would write a receipt
    /// and reclaim the quarantine with no weight checked. The full pin judges instead (pre-push security fold).
    @Test("a cut that drops a weight shard neither skips the network nor narrows the judgement")
    func cutWithoutTheShardsNeverStands() throws {
        let fixture = try FixtureDirectory()
        try fixture.write("weights", to: "model.safetensors")
        try fixture.write("{}", to: "config.json")
        let pin = Self.fixturePin(contents: ["model.safetensors": "weights", "config.json": "{}"])
        let tokenizerOnly = ["*.json", "*.jinja"]

        #expect(HubApiDownloader.fetchedCut(pin, patterns: tokenizerOnly) == nil)
        #expect(!HubApiDownloader.shouldSkipNetworkFetch(
            useLatest: false, directory: fixture.url, pin: pin, patterns: tokenizerOnly, repoID: "org/repo"
        ))
        #expect(!WeightIntegrityScan.receiptExists(forModelAt: fixture.url))
        #expect(HubApiDownloader.enforcedPin(pin, patterns: tokenizerOnly) == pin)
    }

    /// Phone, 2026-11-18: `nace-ai/Qwen3.5-4B-MLX` ships a duplicate pack under `Q4/`, and HubApi's `*.safetensors`
    /// matches across `/`, so the update fetched 5.8 GB for a 3 GB brain (the bar sat at 100% for the second half: the
    /// size estimate reads the top level only). A pinned repo now downloads exactly its pinned files, by name.
    @Test("a pinned repo downloads exactly its pinned files, by name: never a subfolder's copy")
    func pinnedSnapshotFetchesPinnedNames() {
        let pin = Self.fixturePin(contents: ["model.safetensors": "weights", "config.json": "{}", "README.md": "r"])
        let names = HubApiDownloader.snapshotPatterns(Self.loaderPatterns, pin: pin)
        #expect(names == ["config.json", "model.safetensors"], "the fetched cut, by name (README.md is not fetched)")
        for duplicate in ["Q4/model.safetensors", "Q4/config.json"] {
            #expect(!names.contains { RepoSizeEstimate.matches(repoPath: duplicate, pattern: $0) }, "\(duplicate)")
            #expect(Self.loaderPatterns.contains { RepoSizeEstimate.matches(repoPath: duplicate, pattern: $0) },
                    "the bare globs DO match it: the bug this pins")
        }
    }

    @Test("an unpinned repo, or a cut that would drop a shard, keeps the loader's globs")
    func unpinnedSnapshotKeepsGlobs() {
        #expect(HubApiDownloader.snapshotPatterns(Self.loaderPatterns, pin: nil) == Self.loaderPatterns)
        let pin = Self.fixturePin(contents: ["model.safetensors": "weights", "config.json": "{}"])
        #expect(HubApiDownloader.snapshotPatterns(["*.json", "*.jinja"], pin: pin) == ["*.json", "*.jinja"])
    }

    @Test("a download is judged by the pinned files its patterns fetch")
    func enforcedPinIsTheFetchedCut() {
        let pin = Self.fixturePin(contents: ["model.safetensors": "weights", "README.md": "readme"])
        let enforced = HubApiDownloader.enforcedPin(pin, patterns: Self.loaderPatterns)
        #expect(enforced?.files.keys.sorted() == ["model.safetensors"])
        #expect(enforced?.revision == pin.revision)
    }

    // MARK: - 2026-12-18: a pin handed in per call (LiteRT's tokenizer files and bundle)

    /// The four files LiteRT's tokenizer reader opens, as small stand-ins.
    private static let tokenizerFiles = [
        "tokenizer.json": "{\"model\":{}}",
        "tokenizer_config.json": "{\"tokenizer_class\":\"GemmaTokenizer\"}",
        "chat_template.jinja": "{{ bos_token }}",
        "config.json": "{\"model_type\":\"gemma4\"}",
    ]

    /// A downloader over `hub` that stays inside the fixture: `download` sweeps stray CFNetwork temp files first, and
    /// under unsandboxed `swift test` the default folder is the developer's own $TMPDIR; and past the skip it asks
    /// huggingface.co for the repo tree (the size estimate) whatever Hub's offline mode says. Both reviews, 2026-12-18.
    private static func fixtureDownloader(_ hub: HubApi, base: URL) -> HubApiDownloader {
        HubApiDownloader(
            hub: hub, tempDirectory: base.appendingPathComponent("tmp", isDirectory: true), treeEntries: { _, _ in nil }
        )
    }

    /// The tokenizer files with `chat_template.jinja` gone, each left with a Hub record at the fixture pin's commit: a
    /// folder Hub's offline walk hands back whole, and `enforce` reads as a download in flight.
    private static func writeTokenizerFolderMissingTheTemplate(hub: HubApi) throws -> URL {
        var present = tokenizerFiles
        present["chat_template.jinja"] = nil
        let folder = try writeRepo(present, repo: "m1k3-test/litert", hub: hub)
        let metadata = folder.appendingPathComponent(".cache/huggingface/download")
        try FileManager.default.createDirectory(at: metadata, withIntermediateDirectories: true)
        for name in present.keys {
            try Data("abc\netag\n0\n".utf8).write(to: metadata.appendingPathComponent("\(name).metadata"))
        }
        return folder
    }

    /// ADR 0013's "a pinned file still missing after a download is refused by name" is one line in the seam
    /// (`requireVerified`). Past the skip, Hub's offline walk returns any folder whose present files have records, and
    /// `enforce` lets `.incomplete` through, so without that line LiteRT would load a tokenizer with no template.
    @Test("the LiteRT seam refuses by name a folder the downloader returns with a pinned file missing")
    func sharedDownloadRefusesAMissingPinnedFile() async throws {
        let fixture = try FixtureDirectory()
        let hub = HubApi(downloadBase: fixture.url, cache: nil, useOfflineMode: true)
        _ = try Self.writeTokenizerFolderMissingTheTemplate(hub: hub)

        await #expect(throws: PinnedFilesIncomplete(repoID: "m1k3-test/litert", files: ["chat_template.jinja"])) {
            try await MLXPathShared.download(
                repo: "m1k3-test/litert", pin: Self.fixturePin(contents: Self.tokenizerFiles),
                using: Self.fixtureDownloader(hub, base: fixture.url)
            )
        }
    }

    /// Hub's snapshot returns the folder early, without throwing, when the task is cancelled between files
    /// (`if Task.isCancelled { return repoDestination }`). The missing files that leaves are a cancel, not an
    /// integrity refusal: the eval would log a deliberate stop as "pinned files are missing".
    @Test("a LiteRT download cancelled mid-way surfaces as a cancel, never as missing pinned files")
    func cancelledSharedDownloadIsACancel() async throws {
        let fixture = try FixtureDirectory()
        let hub = HubApi(downloadBase: fixture.url, cache: nil, useOfflineMode: true)
        _ = try Self.writeTokenizerFolderMissingTheTemplate(hub: hub)
        let downloader = Self.fixtureDownloader(hub, base: fixture.url)
        let pin = Self.fixturePin(contents: Self.tokenizerFiles)

        let outcome = await Task {
            withUnsafeCurrentTask { $0?.cancel() }
            return try await MLXPathShared.download(repo: "m1k3-test/litert", pin: pin, using: downloader)
        }.result

        #expect(throws: CancellationError.self) { try outcome.get() }
        if case let .failure(error) = outcome {
            #expect(DownloadFailureCopy.kind(of: error) == .cancelled)
        }
    }

    /// `files` written into `repo`'s folder under `hub`, with no Hub `.metadata`.
    private static func writeRepo(_ files: [String: String], repo: String, hub: HubApi) throws -> URL {
        let folder = hub.localRepoLocation(Hub.Repo(id: repo))
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        for (name, body) in files {
            try Data(body.utf8).write(to: folder.appendingPathComponent(name))
        }
        return folder
    }

    /// `download` clears CFNetwork temp files over an hour old before anything else (2026-10-30), so a test that runs
    /// the real body hands the downloader a temp folder of its own.
    @Test("the stray-temp sweep clears the downloader's own temp folder, and only what is over an hour old")
    func straySweepStaysInItsTempFolder() async throws {
        let fixture = try FixtureDirectory()
        let fm = FileManager.default
        let temp = fixture.url.appendingPathComponent("tmp", isDirectory: true)
        try fm.createDirectory(at: temp, withIntermediateDirectories: true)
        let stray = temp.appendingPathComponent("CFNetworkDownload_stray.tmp")
        let live = temp.appendingPathComponent("CFNetworkDownload_live.tmp")
        try Data("old".utf8).write(to: stray)
        try Data("new".utf8).write(to: live)
        try fm.setAttributes([.modificationDate: Date().addingTimeInterval(-2 * 3600)], ofItemAtPath: stray.path)
        let hub = HubApi(downloadBase: fixture.url, cache: nil, useOfflineMode: true)
        _ = try Self.writeRepo(Self.tokenizerFiles, repo: "m1k3-test/litert", hub: hub)
        let pin = Self.fixturePin(contents: Self.tokenizerFiles)

        _ = try await HubApiDownloader(hub: hub, tempDirectory: temp).download(
            id: "m1k3-test/litert", revision: nil, matching: pin.files.keys.sorted(), useLatest: false, pin: pin,
            progressHandler: { _ in }
        )

        #expect(!fm.fileExists(atPath: stray.path))
        #expect(fm.fileExists(atPath: live.path))
    }

    /// Every LiteRT load received 48,559 bytes and sent 19,362 (the audition's nettop): the downloader skipped the
    /// network only for repos in PinnedWeights. A pin handed in per call that already verifies on disk returns the
    /// folder before any Hub call. Hub here is offline and the files carry no Hub `.metadata`, so its offline walk
    /// would throw for each of them: the only way this returns is the skip.
    @Test("a per-call pin that verifies on disk returns the folder before any Hub call")
    func perCallPinSkipsTheHub() async throws {
        let fixture = try FixtureDirectory()
        let hub = HubApi(downloadBase: fixture.url, cache: nil, useOfflineMode: true)
        let folder = try Self.writeRepo(Self.tokenizerFiles, repo: "m1k3-test/litert", hub: hub)
        let pin = Self.fixturePin(contents: Self.tokenizerFiles)

        let url = try await Self.fixtureDownloader(hub, base: fixture.url).download(
            id: "m1k3-test/litert", revision: nil, matching: pin.files.keys.sorted(), useLatest: false, pin: pin,
            progressHandler: { _ in }
        )

        #expect(url.standardizedFileURL == folder.standardizedFileURL)
        #expect(WeightIntegrityScan.receiptExists(forModelAt: folder))
    }

    /// The seam LiteRT loads through: the pin's own names, the per-call pin, then every pinned file required.
    @Test("MLXPathShared hands its pin to the downloader and returns a folder that verifies whole")
    func sharedDownloadPassesThePin() async throws {
        let fixture = try FixtureDirectory()
        let hub = HubApi(downloadBase: fixture.url, cache: nil, useOfflineMode: true)
        let folder = try Self.writeRepo(Self.tokenizerFiles, repo: "m1k3-test/litert", hub: hub)

        let url = try await MLXPathShared.download(
            repo: "m1k3-test/litert", pin: Self.fixturePin(contents: Self.tokenizerFiles),
            using: Self.fixtureDownloader(hub, base: fixture.url)
        )

        #expect(url.standardizedFileURL == folder.standardizedFileURL)
    }

    /// LiteRTFileCheck re-checked the bundle after the download and wrote `<file>.verified` inside the folder (retired
    /// 2026-12-18). The shared seam's pin is now the only check, and its receipt sits outside the folder.
    @Test("a LiteRT bundle through the shared seam returns its folder with nothing of ours beside it")
    func bundleThroughTheSharedSeam() async throws {
        let fixture = try FixtureDirectory()
        let hub = HubApi(downloadBase: fixture.url, cache: nil, useOfflineMode: true)
        let folder = hub.localRepoLocation(Hub.Repo(id: "m1k3-test/bundle"))
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        try Data("bundle".utf8).write(to: folder.appendingPathComponent("x.litertlm"))

        let url = try await MLXPathShared.download(
            repo: "m1k3-test/bundle", pin: Self.fixturePin(contents: ["x.litertlm": "bundle"]),
            using: Self.fixtureDownloader(hub, base: fixture.url)
        )

        #expect(url.standardizedFileURL == folder.standardizedFileURL)
        #expect(try FileManager.default.contentsOfDirectory(atPath: folder.path) == ["x.litertlm"])
        #expect(WeightIntegrityScan.receiptExists(forModelAt: folder))
    }

    /// Where LiteRT clears the retired marker before its bundle download: the folder that download fills.
    @Test("MLXPathShared.localFolder is the LLM store's models/<org>/<repo>, the folder the shared download fills")
    func localFolderIsTheStore() throws {
        let repo = "litert-community/gemma-4-E2B-it-litert-lm"
        let base = try #require(ModelStoreLocation.llmBase())
        let folder = MLXPathShared.localFolder(repo: repo)
        #expect(folder.standardizedFileURL.path == base.appending(path: "models/\(repo)").standardizedFileURL.path)
        #expect(folder == HubApiDownloader.llmDefault.hub.localRepoLocation(Hub.Repo(id: repo)))
    }

    /// A `.litertlm` bundle is a weight file: a cut that drops it has no weight evidence, so it can't stand for
    /// the pin.
    @Test("a cut that drops a .litertlm bundle never stands; the bundle alone is its own cut")
    func bundleIsAWeightForTheCut() {
        let pin = Self.fixturePin(contents: ["x.litertlm": "bundle", "README.md": "readme"])
        #expect(HubApiDownloader.fetchedCut(pin, patterns: ["README.md"]) == nil)
        let cut = HubApiDownloader.fetchedCut(pin, patterns: ["x.litertlm"])
        #expect(cut?.files.keys.sorted() == ["x.litertlm"])
        #expect(cut?.revision == pin.revision)
    }

    @Test("a pin with no weight file stands whole: it is its own cut and its own judge")
    func weightlessPinIsItsOwnCut() {
        let pin = Self.fixturePin(contents: Self.tokenizerFiles)
        let names = pin.files.keys.sorted()
        #expect(HubApiDownloader.fetchedCut(pin, patterns: names) == pin)
        #expect(HubApiDownloader.enforcedPin(pin, patterns: names) == pin)
        #expect(HubApiDownloader.snapshotPatterns(names, pin: pin) == names)
    }

    @Test("a verified tokenizer pin skips the network; one flipped byte refuses it and deletes the file and its record")
    func weightlessPinSkipsUntilTampered() throws {
        let fixture = try FixtureDirectory()
        for (name, body) in Self.tokenizerFiles {
            try fixture.write(body, to: name)
        }
        let metadata = fixture.url.appendingPathComponent(".cache/huggingface/download")
        try FileManager.default.createDirectory(at: metadata, withIntermediateDirectories: true)
        for name in Self.tokenizerFiles.keys {
            try Data("abc\netag\n0\n".utf8).write(to: metadata.appendingPathComponent("\(name).metadata"))
        }
        let pin = Self.fixturePin(contents: Self.tokenizerFiles)
        let names = pin.files.keys.sorted()
        #expect(HubApiDownloader.shouldSkipNetworkFetch(
            useLatest: false, directory: fixture.url, pin: pin, patterns: names, repoID: "m1k3-test/litert"
        ))

        // Same size, one byte different: the receipt's mtime moves, so it is hashed again and refused.
        try fixture.write("{{ bos_tokem }}", to: "chat_template.jinja")
        #expect(!HubApiDownloader.shouldSkipNetworkFetch(
            useLatest: false, directory: fixture.url, pin: pin, patterns: names, repoID: "m1k3-test/litert"
        ))
        let fm = FileManager.default
        #expect(!fm.fileExists(atPath: fixture.url.appendingPathComponent("chat_template.jinja").path))
        #expect(!fm.fileExists(atPath: metadata.appendingPathComponent("chat_template.jinja.metadata").path))
        #expect(fm.fileExists(atPath: fixture.url.appendingPathComponent("tokenizer.json").path))
    }

    /// The tokenizer repos are MLX eval brains too (run_chateval's `lil=mlx-community/gemma-4-e2b-it-4bit`). They are
    /// not in PinnedWeights, so an MLX load of them keeps the loader's globs and still fetches the weights.
    @Test("an MLX load of a LiteRT tokenizer repo keeps the loader's globs")
    func mlxLoadOfATokenizerRepoKeepsTheGlobs() {
        for repo in ["mlx-community/gemma-4-e4b-it-4bit", "mlx-community/gemma-4-e2b-it-4bit"] {
            #expect(
                HubApiDownloader.snapshotPatterns(Self.loaderPatterns, pin: PinnedWeights.pin(for: repo))
                    == Self.loaderPatterns, "\(repo)"
            )
        }
    }
}
