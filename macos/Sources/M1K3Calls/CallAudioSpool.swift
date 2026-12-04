//
//  CallAudioSpool.swift
//  M1K3Calls
//
//  A call's audio on disk while it is being recorded. Before this, both channels lived in two arrays for the whole
//  call: about 1.4 GB an hour, doubled at stop while the stereo buffer was built, and all of it lost if the app
//  died first (concurrency audit 2026-07-16, findings 11 and 26). The spool keeps one mono `.partial` file per
//  channel, appended to as the capture is flushed, and merges them in fixed-size pieces at the end
//  (`CallAudioWriter.merge`), so memory stays flat however long the call runs.
//
//  Each channel starts at frame zero and the shorter one is padded with silence at the tail: the same alignment
//  the array writer has always had. The spool files end in `.partial`, so `ParkedRecordings` never offers one as
//  a recording.
//
//  The merge needs room for a second copy of the call. When it fails (a full disk), the two channel files are
//  KEPT (renamed `.kept`), never deleted: they are then the only copy. `recoverKept` merges kept pairs later,
//  and also adopts spool files nothing has written to for ten minutes, which is what a crash or a force-quit
//  leaves. A CAF file whose writer never closed still reads to its last write (probed 2026-12-04: 40 appends,
//  copied while open, 1,920,000 of 1,920,000 frames).
//
//  Not Sendable: one owner calls it from one place at a time (`CallCaptureBuffer` holds it under its file lock).
//
//  Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.75 (the file round trip, the kept files and their
//  recovery are test-pinned; a real hour-long call, a real full disk and a real crash are not run).
//  Prior: none (new file).
//

import AVFoundation
import Foundation
import os

final class CallAudioSpool {
    private static let log = Logger(subsystem: "app.m1k3", category: "calls")
    /// The largest piece handed to one file write: a long tail held in memory never becomes one huge buffer.
    private static let pieceFrames = 65536
    static let nearSuffix = ".near.caf"
    static let farSuffix = ".far.caf"
    static let liveExtension = "partial"
    static let keptExtension = "kept"
    /// A spool file nothing has written to for this long has no recorder behind it (a live one is appended to
    /// about once a second).
    static let abandonedAfter: TimeInterval = 600

    private let sampleRate: Double
    private let directory: URL
    private let format: AVAudioFormat
    private let stem: String
    private var nearFile: AVAudioFile?
    private var farFile: AVAudioFile?
    private var finished = false

    /// Frames written so far, per channel.
    private(set) var nearFrames: Int64 = 0
    private(set) var farFrames: Int64 = 0

    private var nearURL: URL {
        Self.url(stem, Self.nearSuffix, Self.liveExtension, in: directory)
    }

    private var farURL: URL {
        Self.url(stem, Self.farSuffix, Self.liveExtension, in: directory)
    }

    /// - Throws: `.formatUnavailable` when the OS cannot build the mono format. No file is created until the first
    ///   append, so a channel that never delivers leaves nothing behind.
    init(sampleRate: Double, in directory: URL = FileManager.default.temporaryDirectory) throws {
        guard let format = AVAudioFormat(
            commonFormat: .pcmFormatFloat32, sampleRate: sampleRate, channels: 1, interleaved: false
        ) else { throw CallAudioWriterError.formatUnavailable }
        self.sampleRate = sampleRate
        self.directory = directory
        self.format = format
        stem = "\(ParkedRecordings.recordingPrefix)\(UUID().uuidString)"
    }

    deinit {
        // A spool dropped without `finish()` (a capture that failed over to memory) leaves no file behind.
        if !finished { removeLiveFiles() }
    }

    /// Append the near (mic) channel's next samples.
    /// - Returns: how many of `samples` were written. Fewer than all means a write failed: the rest are still
    ///   the caller's, and a later append may try them again.
    func append(near samples: [Float]) -> Int {
        let written = append(samples, to: &nearFile, at: nearURL)
        nearFrames += Int64(written)
        return written
    }

    /// Append the far (system audio) channel's next samples. Returns as `append(near:)` does.
    func append(far samples: [Float]) -> Int {
        let written = append(samples, to: &farFile, at: farURL)
        farFrames += Int64(written)
        return written
    }

    /// Close both channels and merge them into the finished stereo recording, in `destination` (the spool's own
    /// directory unless a test says otherwise). A spool is finished once.
    ///
    /// On success the spool files are removed. On ANY failure they are kept, renamed `.kept`: by then they are
    /// the only copy of the call, and `recoverKept` can merge them when there is room.
    /// - Throws: `.emptyCapture` when nothing was appended; `.formatUnavailable` / `.writeFailed` as the writer does.
    func finish(into destination: URL? = nil) throws -> URL {
        finished = true
        let near = nearFile == nil ? nil : nearURL
        let far = farFile == nil ? nil : farURL
        // Closed explicitly, so both are whole on disk before anything reads them.
        nearFile?.close()
        farFile?.close()
        nearFile = nil
        farFile = nil
        guard near != nil || far != nil else { throw CallAudioWriterError.emptyCapture }
        do {
            try Self.requireRoom(forMerging: max(nearFrames, farFrames), in: destination ?? directory)
            let url = try CallAudioWriter.merge(
                nearFile: near, farFile: far, sampleRate: sampleRate, in: destination ?? directory,
                expecting: (nearFrames, farFrames)
            )
            removeLiveFiles()
            return url
        } catch {
            keepLiveFiles(because: error)
            throw error
        }
    }

    // MARK: - Kept and abandoned spools

    /// Merge every kept pair in `directory` (a merge that failed earlier), and every pair of spool files a crash
    /// left behind, into finished recordings. A pair that merges is removed; one that still cannot (no room yet)
    /// stays for the next call. Files with a live recorder behind them are not touched.
    /// - Returns: the recordings recovered.
    static func recoverKept(
        in directory: URL = FileManager.default.temporaryDirectory, now: Date = Date()
    ) -> [URL] {
        let names = (try? FileManager.default.contentsOfDirectory(atPath: directory.path)) ?? []
        var recovered: [URL] = []
        for stem in Set(names.compactMap(stem(ofSpoolFile:))).sorted() {
            adoptIfAbandoned(stem, in: directory, now: now)
            let near = existing(url(stem, nearSuffix, keptExtension, in: directory))
            let far = existing(url(stem, farSuffix, keptExtension, in: directory))
            guard near != nil || far != nil else { continue }
            do {
                let rate = try (near ?? far).map { try AVAudioFile(forReading: $0).processingFormat.sampleRate } ?? 0
                let frames = try [near, far].compactMap { $0 }.map { try AVAudioFile(forReading: $0).length }.max() ?? 0
                try requireRoom(forMerging: frames, in: directory)
                let url = try CallAudioWriter.merge(nearFile: near, farFile: far, sampleRate: rate, in: directory)
                [near, far].compactMap { $0 }.forEach { try? FileManager.default.removeItem(at: $0) }
                log.notice("recovered a kept call spool → \(url.lastPathComponent, privacy: .public)")
                recovered.append(url)
            } catch CallAudioWriterError.emptyCapture {
                // No frames in either file (a crash right after the first file was created). There is
                // nothing to recover, and left alone the pair would fail again at every launch.
                [near, far].compactMap { $0 }.forEach { try? FileManager.default.removeItem(at: $0) }
                log.notice("removed an empty kept call spool \(stem, privacy: .public)")
            } catch {
                log.error("kept call spool \(stem, privacy: .public) still cannot merge: \(error, privacy: .public)")
            }
        }
        return recovered
    }

    /// The recording stem of a spool file name (live or kept), or `nil` for anything else.
    static func stem(ofSpoolFile name: String) -> String? {
        guard name.hasPrefix(ParkedRecordings.recordingPrefix) else { return nil }
        for suffix in [nearSuffix, farSuffix] {
            for ext in [liveExtension, keptExtension] where name.hasSuffix("\(suffix).\(ext)") {
                return String(name.dropLast(suffix.count + ext.count + 1))
            }
        }
        return nil
    }

    /// Live spool files nothing has written to for `abandonedAfter` become kept files. Both of a pair must be
    /// quiet: one channel can fall silent for a long time while the other is still recording.
    private static func adoptIfAbandoned(_ stem: String, in directory: URL, now: Date) {
        let live = [nearSuffix, farSuffix].compactMap { existing(url(stem, $0, liveExtension, in: directory)) }
        guard !live.isEmpty else { return }
        let newest = live.compactMap {
            (try? FileManager.default.attributesOfItem(atPath: $0.path))?[.modificationDate] as? Date
        }.max()
        guard let newest, now.timeIntervalSince(newest) >= abandonedAfter else { return }
        for url in live {
            let kept = url.deletingPathExtension().appendingPathExtension(keptExtension)
            try? FileManager.default.moveItem(at: url, to: kept)
        }
        log.notice("adopted an abandoned call spool \(stem, privacy: .public)")
    }

    // MARK: - Files

    private func append(_ samples: [Float], to file: inout AVAudioFile?, at url: URL) -> Int {
        guard !samples.isEmpty else { return 0 }
        var written = 0
        var lengthBefore: Int64?
        do {
            let open = try file ?? AVAudioFile(forWriting: url, settings: format.settings)
            file = open
            lengthBefore = open.length
            while written < samples.count {
                let count = min(Self.pieceFrames, samples.count - written)
                guard let buffer = AVAudioPCMBuffer(
                    pcmFormat: open.processingFormat, frameCapacity: AVAudioFrameCount(count)
                ), let channel = buffer.floatChannelData else { throw CallAudioWriterError.formatUnavailable }
                buffer.frameLength = AVAudioFrameCount(count)
                samples.withUnsafeBufferPointer { source in
                    if let base = source.baseAddress { channel[0].update(from: base + written, count: count) }
                }
                try open.write(from: buffer)
                written += count
            }
        } catch {
            // A write that throws may still have put part of its piece on disk. Count what the file gained,
            // so the retry starts after it and no frame is written twice.
            if let file, let lengthBefore {
                written = max(written, min(samples.count, Int(file.length - lengthBefore)))
            }
            Self.log.error(
                "call spool write failed after \(written, privacy: .public) frames: \(error, privacy: .public)"
            )
        }
        return written
    }

    /// The merge writes a second copy of the call while the spool files still exist. Refuse it up front when
    /// the volume cannot hold that: a merge that dies halfway helps nobody, and the spool files are kept.
    private static func requireRoom(forMerging frames: Int64, in directory: URL) throws {
        let values = try? directory.resourceValues(forKeys: [.volumeAvailableCapacityForImportantUsageKey])
        let available = values?.volumeAvailableCapacityForImportantUsage
        guard hasRoom(forMerging: frames, available: available) else {
            let needed = bytesNeeded(forMerging: frames)
            let free = available ?? -1
            log.error(
                "no room to merge the call: need \(needed, privacy: .public) bytes, \(free, privacy: .public) free"
            )
            throw CallAudioWriterError.writeFailed
        }
    }

    /// The stereo file is two Float32 samples a frame, plus a margin so the merge does not take the last byte.
    static func bytesNeeded(forMerging frames: Int64) -> Int64 {
        frames * 2 * Int64(MemoryLayout<Float>.size) + 64 * 1024 * 1024
    }

    /// Whether a merge of `frames` fits in `available` bytes. An unknown figure (`nil`) is not a refusal:
    /// the merge is tried, and a failure keeps the files.
    static func hasRoom(forMerging frames: Int64, available: Int64?) -> Bool {
        guard let available else { return true }
        return available >= bytesNeeded(forMerging: frames)
    }

    private func keepLiveFiles(because error: Error) {
        for url in [nearURL, farURL] where FileManager.default.fileExists(atPath: url.path) {
            let kept = url.deletingPathExtension().appendingPathExtension(Self.keptExtension)
            try? FileManager.default.moveItem(at: url, to: kept)
        }
        // A local copy: the log message is an autoclosure, and the formatter strips an explicit `self.` there.
        let name = stem
        Self.log.error(
            "call merge failed; its audio is kept as \(name, privacy: .public).*.kept: \(error, privacy: .public)"
        )
    }

    private func removeLiveFiles() {
        nearFile = nil
        farFile = nil
        try? FileManager.default.removeItem(at: nearURL)
        try? FileManager.default.removeItem(at: farURL)
    }

    private static func url(_ stem: String, _ suffix: String, _ ext: String, in directory: URL) -> URL {
        directory.appendingPathComponent("\(stem)\(suffix).\(ext)")
    }

    private static func existing(_ url: URL) -> URL? {
        FileManager.default.fileExists(atPath: url.path) ? url : nil
    }
}
