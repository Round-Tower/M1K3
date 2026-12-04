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
//  A flush that fails (a full disk, a passing I/O error) keeps what was not written in memory, in order, and
//  tries again after a pause (`retryEvery` flushes), so one bad second does not turn the rest of a long call
//  back into an in-memory recording. `finish()` always tries once more. If nothing ever reached the spool, the
//  call is still whole in memory and the array writer saves it. If some did and the last write still fails, the
//  recording is what reached the disk and the tail is lost (logged with its size): the one case this cannot save.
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
    /// After a failed write, how many flushes pass before the next try (about 15 s at one flush a second).
    static let retryEvery = 15

    private let sampleRate: Double
    private let directory: URL
    /// Guards the staged arrays. Taken on the audio threads: held for an append or a swap, never across I/O.
    private let lock = NSLock()
    private var near: [Float] = []
    private var far: [Float] = []
    /// Guards the spool and everything that touches a file. Never taken on an audio thread.
    private let fileLock = NSLock()
    private var spool: CallAudioSpool?
    private var flushesToSkip = 0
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
    /// - Returns: whether to keep calling. `false` only once the recording is finished or has no spool; a
    ///   failed write returns `true` and is retried after `retryEvery` calls.
    @discardableResult
    func flush() -> Bool {
        fileLock.withLock {
            guard !finished, spool != nil else { return false }
            if flushesToSkip > 0 {
                flushesToSkip -= 1
                return true
            }
            if !writeStaged(reservingReplacement: true) { flushesToSkip = Self.retryEvery }
            return true
        }
    }

    /// The final flush and the merge.
    /// - Returns: the finished recording, or `nil` when nothing was captured. A second call returns `nil`.
    /// - Throws: the writer's error when the recording could not be saved. After a failed MERGE the audio is
    ///   kept on disk for `CallAudioSpool.recoverKept`.
    func finish() throws -> URL? {
        try fileLock.withLock {
            guard !finished else { return nil }
            finished = true
            // One more try even after a failed flush: the disk may have room again. No replacement arrays are
            // reserved here: nothing appends after this, and a call held in memory must not be allocated twice.
            let flushed = writeStaged(reservingReplacement: false)
            if let spool, spool.nearFrames > 0 || spool.farFrames > 0 {
                let unsaved = stagedCount
                let spooled = "near=\(spool.nearFrames) far=\(spool.farFrames)"
                Self.log.notice(
                    "stopped: \(spooled, privacy: .public) frames spooled, \(unsaved, privacy: .public) samples unsaved"
                )
                if !flushed {
                    // What reached the disk is the recording; the tail still in memory cannot join it.
                    Self.log.error("call spool write failed at stop; \(unsaved, privacy: .public) samples not saved")
                }
                return try spool.finish(into: directory)
            }
            // Nothing ever reached the spool (it could not open, or every write failed): the call is still whole
            // in memory, so the array writer saves it.
            let (nearAll, farAll) = takeStaged(reservingReplacement: false)
            let held = "near=\(nearAll.count) far=\(farAll.count)"
            Self.log.notice("stopped: \(held, privacy: .public) samples, all in memory")
            guard !nearAll.isEmpty || !farAll.isEmpty else { return nil }
            return try CallAudioWriter.write(near: nearAll, far: farAll, sampleRate: sampleRate, in: directory)
        }
    }

    /// Hand the staged samples to the spool. What a write did not take goes back in front, in order.
    /// - Returns: whether everything staged was written.
    private func writeStaged(reservingReplacement: Bool) -> Bool {
        guard let spool else { return false }
        let (nearTaken, farTaken) = takeStaged(reservingReplacement: reservingReplacement)
        let nearWritten = spool.append(near: nearTaken)
        // A near failure leaves far untried: the disk that refused one will refuse the other.
        let farWritten = nearWritten == nearTaken.count ? spool.append(far: farTaken) : 0
        guard nearWritten < nearTaken.count || farWritten < farTaken.count else { return true }
        lock.withLock {
            if nearWritten < nearTaken.count { near.insert(contentsOf: nearTaken[nearWritten...], at: 0) }
            if farWritten < farTaken.count { far.insert(contentsOf: farTaken[farWritten...], at: 0) }
        }
        return false
    }

    private func takeStaged(reservingReplacement: Bool) -> ([Float], [Float]) {
        var nearNext: [Float] = []
        var farNext: [Float] = []
        if reservingReplacement {
            // Fresh arrays are sized outside the lock, so the swap inside it allocates nothing and the next
            // second of appends does not regrow from empty on an audio thread.
            let hint = lock.withLock { (near.count, far.count) }
            nearNext.reserveCapacity(hint.0)
            farNext.reserveCapacity(hint.1)
        }
        lock.withLock {
            swap(&near, &nearNext)
            swap(&far, &farNext)
        }
        return (nearNext, farNext)
    }
}
