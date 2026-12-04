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
//  a recording. Salvaging them after a crash is not built: they sit in the temporary directory until the system
//  sweeps it.
//
//  Not Sendable: one owner calls it from one place at a time (`CallCaptureBuffer` holds it under its file lock).
//
//  Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.75 (the file round trip is test-pinned; a real
//  hour-long call is not run). Prior: none (new file).
//

import AVFoundation
import Foundation

public final class CallAudioSpool {
    private let sampleRate: Double
    private let directory: URL
    private let format: AVAudioFormat
    private let nearURL: URL
    private let farURL: URL
    private var nearFile: AVAudioFile?
    private var farFile: AVAudioFile?
    private var finished = false

    /// Frames appended so far, per channel.
    public private(set) var nearFrames: Int64 = 0
    public private(set) var farFrames: Int64 = 0

    /// - Throws: `.formatUnavailable` when the OS cannot build the mono format. No file is created until the first
    ///   append, so a channel that never delivers leaves nothing behind.
    public init(sampleRate: Double, in directory: URL = FileManager.default.temporaryDirectory) throws {
        guard let format = AVAudioFormat(
            commonFormat: .pcmFormatFloat32, sampleRate: sampleRate, channels: 1, interleaved: false
        ) else { throw CallAudioWriterError.formatUnavailable }
        self.sampleRate = sampleRate
        self.directory = directory
        self.format = format
        let id = UUID().uuidString
        nearURL = directory.appendingPathComponent("\(ParkedRecordings.recordingPrefix)\(id).near.caf.partial")
        farURL = directory.appendingPathComponent("\(ParkedRecordings.recordingPrefix)\(id).far.caf.partial")
    }

    deinit {
        // A spool dropped without `finish()` (a capture that failed over to memory) leaves no file behind.
        if !finished { removeSpoolFiles() }
    }

    /// Append the near (mic) channel's next samples. An empty array is a no-op.
    public func append(near samples: [Float]) throws {
        nearFrames += try append(samples, to: &nearFile, at: nearURL)
    }

    /// Append the far (system audio) channel's next samples. An empty array is a no-op.
    public func append(far samples: [Float]) throws {
        farFrames += try append(samples, to: &farFile, at: farURL)
    }

    /// Close both channels and merge them into the finished stereo recording. The spool files are removed whether
    /// the merge succeeds or throws; a spool is finished once.
    /// - Throws: `.emptyCapture` when nothing was appended; `.formatUnavailable` / `.writeFailed` as the writer does.
    public func finish() throws -> URL {
        finished = true
        // AVAudioFile flushes and closes when released: release both before anything reads them.
        let near = nearFile == nil ? nil : nearURL
        let far = farFile == nil ? nil : farURL
        nearFile = nil
        farFile = nil
        defer { removeSpoolFiles() }
        return try CallAudioWriter.merge(nearFile: near, farFile: far, sampleRate: sampleRate, in: directory)
    }

    private func append(_ samples: [Float], to file: inout AVAudioFile?, at url: URL) throws -> Int64 {
        guard !samples.isEmpty else { return 0 }
        do {
            let open = try file ?? AVAudioFile(forWriting: url, settings: format.settings)
            file = open
            guard let buffer = AVAudioPCMBuffer(
                pcmFormat: open.processingFormat, frameCapacity: AVAudioFrameCount(samples.count)
            ), let channel = buffer.floatChannelData else { throw CallAudioWriterError.formatUnavailable }
            buffer.frameLength = AVAudioFrameCount(samples.count)
            samples.withUnsafeBufferPointer { source in
                if let base = source.baseAddress { channel[0].update(from: base, count: samples.count) }
            }
            try open.write(from: buffer)
            return Int64(samples.count)
        } catch let error as CallAudioWriterError {
            throw error
        } catch {
            throw CallAudioWriterError.writeFailed
        }
    }

    private func removeSpoolFiles() {
        nearFile = nil
        farFile = nil
        try? FileManager.default.removeItem(at: nearURL)
        try? FileManager.default.removeItem(at: farURL)
    }
}
