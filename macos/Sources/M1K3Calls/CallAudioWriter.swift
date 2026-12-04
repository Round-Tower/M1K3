//
//  CallAudioWriter.swift
//  M1K3Calls
//
//  Write captured near/far mono channels to a validated stereo `.caf` — atomically.
//  The previous inline writer handed AVAudioFile an INTERLEAVED buffer that didn't
//  match the file's processingFormat, so every write produced ZERO frames: a
//  recording that "happened" but held no audio (the symptom behind "I recorded a
//  call and nothing appeared"). It also created the destination file BEFORE writing,
//  leaving an orphaned 0-frame `.caf` whenever a write failed.
//
//  This fills a NON-interleaved buffer in the file's own processingFormat (the .caf
//  on disk is still interleaved — AVAudioFile converts on write), writes to a
//  `.partial` sibling, confirms real frames, then atomically renames into place. A
//  `defer` removes the partial on every failure path, so the only file that ever
//  appears is a real recording. Channels are filled directly here — no interleaver.
//
//  Signed: Kev + claude-opus-4-8, 2026-06-21, Confidence 0.85, Prior: Unknown
//  Review: claude-opus-5-5, 2026-11-19 — localisation Phase 0: the error text resolves from M1K3Calls' catalog
//  (`bundle: .module`). English unchanged.
//  Review: Kev + claude-fable-5.2, 2026-12-04 (concurrency audit, findings 11 and 26) — `merge(nearFile:farFile:)`:
//  the same stereo file from two mono channel files, a fixed number of frames at a time, for `CallAudioSpool`.
//  Validation and the rename are one shared gate (`surface`). `write(near:far:)` is unchanged. Confidence 0.85:
//  sample-exact against the array writer in tests. Pre-push review fold, same day: files are closed before they
//  are validated, the gate requires every written frame on disk (not just one), a spool shorter than its count
//  is logged, and a read that returns nothing before the end throws instead of padding silence mid-channel.
//  Review: Kev + claude-fable-5.2, 2026-12-04 (second pre-push review) — that throw is taken back: an empty read
//  before the stated end can only be the tail of an unclosed file from a crash, and throwing made such a call
//  unrecoverable. It ends the channel instead. The array writer closes its file before validation, as the merge
//  does. Confidence 0.85.
//

// NOT @preconcurrency (dropped 2026-07-16, proven dead by full-SIL compile on all
// three SDKs) — see StereoCallRecorder for the rationale.
import AVFoundation
import Foundation
import os

public enum CallAudioWriterError: Error, Sendable, LocalizedError {
    /// Nothing was captured (both channels empty) — no file is written.
    case emptyCapture
    /// The OS couldn't build the audio format/buffer for the write.
    case formatUnavailable
    /// The file wrote but held zero frames, or couldn't be finalised — the
    /// partial is removed so no orphan is left behind.
    case writeFailed

    public var errorDescription: String? {
        switch self {
        case .emptyCapture:
            String(localized: "No audio was captured.", bundle: .module)
        case .formatUnavailable:
            String(localized: "The audio format isn’t available.", bundle: .module)
        case .writeFailed:
            String(localized: "The recording couldn’t be saved.", bundle: .module)
        }
    }
}

public enum CallAudioWriter {
    /// Write two mono channels (near → ch0/left/"Speaker 1", far → ch1/right/
    /// "Speaker 2") to a validated stereo `.caf`. The shorter side is silence-padded
    /// so the two stay time-aligned; the StereoChannelDiarizer reads channel ==
    /// speaker straight off this file. With one channel empty it's a silence-paired
    /// (effectively mono) recording.
    /// - Throws: `.emptyCapture` when there are no samples; `.formatUnavailable` /
    ///   `.writeFailed` on an OS write fault (no orphan file is ever left behind).
    /// - Returns: the URL of the finished recording inside `directory`.
    @discardableResult
    public static func write(
        near: [Float],
        far: [Float],
        sampleRate: Double,
        in directory: URL = FileManager.default.temporaryDirectory
    ) throws -> URL {
        let frames = max(near.count, far.count)
        guard frames > 0 else { throw CallAudioWriterError.emptyCapture }

        // Standard (non-interleaved) Float32 stereo. The buffer we write MUST be in
        // the file's own processingFormat — handing AVAudioFile an interleaved buffer
        // it doesn't expect writes ZERO frames (the original silent-empty-file bug).
        guard let fileFormat = AVAudioFormat(
            commonFormat: .pcmFormatFloat32,
            sampleRate: sampleRate, channels: 2, interleaved: false
        ) else { throw CallAudioWriterError.formatUnavailable }

        let partial = directory.appendingPathComponent("m1k3-call-\(UUID().uuidString).caf.partial")
        // The only file that survives is the renamed final one — a successful
        // moveItem leaves nothing at `partial`, so this is a no-op on success and a
        // guaranteed cleanup on every throw/early-return below.
        defer { try? FileManager.default.removeItem(at: partial) }

        do {
            // AVAudioFile flushes + closes on deinit, so scope the write so the file
            // is finalised before we validate + move it.
            let file = try AVAudioFile(forWriting: partial, settings: fileFormat.settings)
            guard let buffer = AVAudioPCMBuffer(
                pcmFormat: file.processingFormat,
                frameCapacity: AVAudioFrameCount(frames)
            ), let channels = buffer.floatChannelData else {
                throw CallAudioWriterError.formatUnavailable
            }
            buffer.frameLength = AVAudioFrameCount(frames)
            for frame in 0 ..< frames {
                channels[0][frame] = frame < near.count ? near[frame] : 0
                channels[1][frame] = frame < far.count ? far[frame] : 0
            }
            try file.write(from: buffer)
            file.close()
        } catch let error as CallAudioWriterError {
            throw error // propagate the precise cause (.formatUnavailable) honestly
        } catch {
            throw CallAudioWriterError.writeFailed
        }

        return try surface(partial, in: directory, frames: Int64(frames))
    }

    /// Merge two mono channel files (a `CallAudioSpool`'s) into the same validated stereo `.caf` that
    /// `write(near:far:)` produces, a fixed number of frames at a time, so a long call never has to fit in memory.
    /// Each channel starts at frame zero; the shorter is silence-padded at the tail. A `nil` URL is a channel that
    /// never delivered.
    /// - Throws: `.emptyCapture` when neither file holds a frame; `.formatUnavailable` / `.writeFailed` on an OS
    ///   fault (no orphan file is left behind). The source files are the caller's to remove.
    @discardableResult
    public static func merge(
        nearFile: URL?,
        farFile: URL?,
        sampleRate: Double,
        in directory: URL = FileManager.default.temporaryDirectory,
        chunkFrames: AVAudioFrameCount = 65536,
        expecting counted: (near: Int64, far: Int64)? = nil
    ) throws -> URL {
        let near = try nearFile.map(reader)
        let far = try farFile.map(reader)
        if let counted, (near?.length ?? 0, far?.length ?? 0) != (counted.near, counted.far) {
            // The spool counted more frames than its files hold: some never reached the disk. Say so, then
            // merge what is there (refusing would only keep the same short files).
            let onDisk = "near \(near?.length ?? 0)/\(counted.near), far \(far?.length ?? 0)/\(counted.far)"
            log.error("call spool is short: \(onDisk, privacy: .public) frames")
        }
        let frames = max(near?.length ?? 0, far?.length ?? 0)
        guard frames > 0 else { throw CallAudioWriterError.emptyCapture }
        guard chunkFrames > 0, let fileFormat = AVAudioFormat(
            commonFormat: .pcmFormatFloat32,
            sampleRate: sampleRate, channels: 2, interleaved: false
        ) else { throw CallAudioWriterError.formatUnavailable }

        let partial = directory.appendingPathComponent("m1k3-call-\(UUID().uuidString).caf.partial")
        defer { try? FileManager.default.removeItem(at: partial) }

        do {
            let file = try AVAudioFile(forWriting: partial, settings: fileFormat.settings)
            guard let stereo = AVAudioPCMBuffer(pcmFormat: file.processingFormat, frameCapacity: chunkFrames),
                  let out = stereo.floatChannelData
            else { throw CallAudioWriterError.formatUnavailable }
            var written: Int64 = 0
            while written < frames {
                let count = AVAudioFrameCount(min(Int64(chunkFrames), frames - written))
                stereo.frameLength = count
                try fill(out[0], frames: count, from: near)
                try fill(out[1], frames: count, from: far)
                try file.write(from: stereo)
                written += Int64(count)
            }
            file.close()
        } catch let error as CallAudioWriterError {
            throw error
        } catch {
            throw CallAudioWriterError.writeFailed
        }
        return try surface(partial, in: directory, frames: frames)
    }

    private static let log = Logger(subsystem: "app.m1k3", category: "calls")

    /// Validate a written `.partial` and rename it into place: the one gate every recording passes.
    private static func surface(_ partial: URL, in directory: URL, frames: Int64) throws -> URL {
        // Guard the silent zero-frame write (and the crash-mid-write orphan) — only a
        // file with real frames is allowed to surface as a recording. And all of them: a file shorter than
        // what was written lost audio on its way to the disk, and must not pass for the whole call.
        let onDisk = validFrameCount(at: partial)
        guard onDisk > 0, onDisk == frames else {
            log.error("recording failed validation: \(onDisk, privacy: .public) of \(frames, privacy: .public) frames")
            throw CallAudioWriterError.writeFailed
        }

        let finalURL = directory.appendingPathComponent("m1k3-call-\(UUID().uuidString).caf")
        do {
            try FileManager.default.moveItem(at: partial, to: finalURL)
        } catch {
            throw CallAudioWriterError.writeFailed
        }
        return finalURL
    }

    private static func reader(_ url: URL) throws -> AVAudioFile {
        do {
            return try AVAudioFile(forReading: url)
        } catch {
            throw CallAudioWriterError.writeFailed
        }
    }

    /// The next `frames` of one channel: read from its file while it has any, silence after.
    private static func fill(
        _ out: UnsafeMutablePointer<Float>, frames: AVAudioFrameCount, from file: AVAudioFile?
    ) throws {
        var filled: AVAudioFrameCount = 0
        // A read may return fewer frames than asked: keep reading until this piece is full or the file ends, so
        // silence only ever goes at the tail.
        while let file, filled < frames, file.framePosition < file.length {
            let want = AVAudioFrameCount(min(Int64(frames - filled), file.length - file.framePosition))
            guard let mono = AVAudioPCMBuffer(pcmFormat: file.processingFormat, frameCapacity: want),
                  let source = mono.floatChannelData
            else { throw CallAudioWriterError.formatUnavailable }
            try file.read(into: mono, frameCount: want)
            // Nothing read before the stated end: the file is shorter than it says, which only an unclosed
            // file from a crash can be, and only at its tail. That is the end of this channel: the rest is
            // silence (its position has not moved, so every later read is empty too and nothing shifts).
            // Throwing would leave a crashed call unrecoverable for ever.
            guard mono.frameLength > 0 else { break }
            (out + Int(filled)).update(from: source[0], count: Int(mono.frameLength))
            filled += mono.frameLength
        }
        if filled < frames {
            (out + Int(filled)).update(repeating: 0, count: Int(frames - filled))
        }
    }

    /// Frame count of a written file, or 0 if it can't be opened — the validation
    /// hook that refuses to return a zero-frame recording as success.
    private static func validFrameCount(at url: URL) -> Int64 {
        guard let file = try? AVAudioFile(forReading: url) else { return 0 }
        return file.length
    }
}
