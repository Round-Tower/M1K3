//
//  CallCaptureBuffer.swift
//  M1K3Calls
//
//  The hand-off between the capture callbacks and the disk, for one recording. The mic tap and the system-audio
//  tap append converted samples under a short lock; `flush()` moves what has gathered to the spool, and is called
//  about once a second from a task that is never an audio thread. So the arrays the callbacks grow stay about a
//  second long: no megabyte reallocation under the lock the other capture thread is waiting on, and no file I/O
//  on either audio thread (concurrency audit 2026-07-16, finding 26).
//
//  A flush that fails (a full disk) keeps the samples in memory, in order, and stops spooling; `finish()` tries
//  once more. Memory then grows as it did before the spool existed. If nothing ever reached the spool, the call is
//  still whole in memory and the array writer saves it. If some did and the last write still fails, the recording
//  is what reached the disk and the tail is lost (logged): the one case this cannot save.
//
//  One object per recording: a late flush from a finished recording's task holds that recording's buffer, never
//  the next one's.
//
//  Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.75 (order and loss are test-pinned with concurrent
//  appends and flushes; the live capture path is verify-by-launch). Prior: none (new file).
//

import Foundation
import os

final class CallCaptureBuffer: @unchecked Sendable {
    private static let log = Logger(subsystem: "app.m1k3", category: "calls")

    private let sampleRate: Double
    private let directory: URL
    /// Guards the staged arrays. Taken on the audio threads: held for an append or a swap, never across I/O.
    private let lock = NSLock()
    private var near: [Float] = []
    private var far: [Float] = []
    /// Guards the spool and everything that touches a file. Never taken on an audio thread.
    private let fileLock = NSLock()
    private var spool: CallAudioSpool?
    private var spooling = true
    private var finished = false

    /// - Parameter spoolDirectory: where the per-channel spool files live; the finished recording lands in
    ///   `directory`. They differ only in tests.
    init(sampleRate: Double, in directory: URL = FileManager.default.temporaryDirectory, spoolDirectory: URL? = nil) {
        self.sampleRate = sampleRate
        self.directory = directory
        do {
            spool = try CallAudioSpool(sampleRate: sampleRate, in: spoolDirectory ?? directory)
        } catch {
            spool = nil
            Self.log.error("call spool unavailable; recording in memory: \(error, privacy: .public)")
        }
    }

    func appendNear(_ samples: [Float]) {
        lock.withLock { near.append(contentsOf: samples) }
    }

    func appendFar(_ samples: [Float]) {
        lock.withLock { far.append(contentsOf: samples) }
    }

    /// Samples staged in memory and not yet on disk, both channels.
    var stagedCount: Int {
        lock.withLock { near.count + far.count }
    }

    /// Move what has been staged to the spool.
    /// - Returns: whether to keep flushing. `false` once the recording is finished, has no spool, or a write failed.
    @discardableResult
    func flush() -> Bool {
        fileLock.withLock { flushLocked() }
    }

    /// The final flush and the merge.
    /// - Returns: the finished recording, or `nil` when nothing was captured. A second call returns `nil`.
    func finish() throws -> URL? {
        try fileLock.withLock {
            guard !finished else { return nil }
            finished = true
            // One more try even after a failed flush: the disk may have room again.
            spooling = true
            let flushed = flushLocked(final: true)
            if let spool, spool.nearFrames > 0 || spool.farFrames > 0 {
                if !flushed {
                    // What reached the disk is the recording; the tail still in memory cannot join it.
                    Self.log.error("call spool write failed at stop; \(self.stagedCount, privacy: .public) samples not saved")
                }
                return try spool.finish()
            }
            // Nothing ever reached the spool (it could not open, or every write failed): the call is still whole
            // in memory, so the array writer saves it.
            let (nearAll, farAll) = takeStaged()
            guard !nearAll.isEmpty || !farAll.isEmpty else { return nil }
            return try CallAudioWriter.write(near: nearAll, far: farAll, sampleRate: sampleRate, in: directory)
        }
    }

    private func flushLocked(final: Bool = false) -> Bool {
        guard final || !finished, spooling, let spool else { return false }
        let (nearTaken, farTaken) = takeStaged()
        do {
            try spool.append(near: nearTaken)
        } catch {
            putBack(near: nearTaken, far: farTaken)
            return stopSpooling(error)
        }
        do {
            try spool.append(far: farTaken)
        } catch {
            putBack(near: [], far: farTaken)
            return stopSpooling(error)
        }
        return true
    }

    private func takeStaged() -> ([Float], [Float]) {
        // Fresh arrays are sized outside the lock, so the swap inside it allocates nothing.
        var nearNext: [Float] = []
        var farNext: [Float] = []
        let hint = lock.withLock { (near.count, far.count) }
        nearNext.reserveCapacity(hint.0)
        farNext.reserveCapacity(hint.1)
        lock.withLock {
            swap(&near, &nearNext)
            swap(&far, &farNext)
        }
        return (nearNext, farNext)
    }

    /// Samples a failed write did not take go back in FRONT of whatever arrived since, so order holds.
    private func putBack(near nearTaken: [Float], far farTaken: [Float]) {
        lock.withLock {
            if !nearTaken.isEmpty { near.insert(contentsOf: nearTaken, at: 0) }
            if !farTaken.isEmpty { far.insert(contentsOf: farTaken, at: 0) }
        }
    }

    private func stopSpooling(_ error: Error) -> Bool {
        spooling = false
        Self.log.error("call spool write failed; holding audio in memory until stop: \(error, privacy: .public)")
        return false
    }
}
