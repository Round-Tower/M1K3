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
//  back into an in-memory recording. What a write did not take waits in a backlog on the FILE side: it never
//  goes back into the arrays the audio threads append to, because copying a long backlog under their lock
//  would make a tap drop buffers, and a dropped buffer shifts one speaker against the other.
//
//  `finish()` always tries once more. If nothing ever reached the spool, the call is still whole in memory and
//  the array writer saves it. If some did and the last write still fails, the recording is what reached the disk
//  and the tail is lost (logged with its size): the one case this cannot save.
//
//  One object per recording: a late flush from a finished recording's task holds that recording's buffer, never
//  the next one's.
//
//  Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.75 (order and loss are test-pinned with concurrent
//  appends and flushes; the live capture path is verify-by-launch). Prior: none (new file).
//

import Foundation
import os

/// What the capture buffer needs from a spool. `CallAudioSpool` is the real one; tests use a spool that
/// refuses part of a write.
protocol CallSpooling: AnyObject {
    var nearFrames: Int64 { get }
    var farFrames: Int64 { get }
    /// - Returns: how many of `samples` were written; fewer than all means a write failed.
    func append(near samples: [Float]) -> Int
    func append(far samples: [Float]) -> Int
    func finish(into destination: URL?) throws -> URL
}

extension CallAudioSpool: CallSpooling {}

/// Why a stop that captured audio returned no recording.
public enum CallSaveFailure: Sendable, Equatable {
    /// The merge failed, and both channel files are kept on disk: recovery can still finish the call.
    case keptForRecovery
    /// The call was only ever in memory and could not be written. Nothing is left to recover.
    case lost
}

final class CallCaptureBuffer: @unchecked Sendable {
    private static let log = Logger(subsystem: "app.m1k3", category: "calls")
    /// After a failed write, how many flushes pass before the next try (about 15 s at one flush a second).
    static let retryEvery = 15

    private let sampleRate: Double
    private let directory: URL
    /// Guards the staged arrays. Taken on the audio threads: held for an append or a swap, never across I/O
    /// and never across a copy that grows with the call.
    private let lock = NSLock()
    private var near: [Float] = []
    private var far: [Float] = []
    /// Guards the spool, the backlog and everything that touches a file. Never taken on an audio thread.
    private let fileLock = NSLock()
    private var spool: CallSpooling?
    /// Taken from the staged arrays and not yet on disk, oldest first. Empty unless a write has failed.
    private var nearBacklog: [Float] = []
    private var farBacklog: [Float] = []
    private var flushesToSkip = 0
    private var finished = false
    private var saveFailure: CallSaveFailure?
    private var droppedTail = 0

    /// After a `finish()` that threw: whether the audio is still on disk or gone. `nil` otherwise.
    var failure: CallSaveFailure? {
        fileLock.withLock { saveFailure }
    }

    /// After a `finish()` that returned a recording: samples that never reached the disk, so the recording
    /// ends early (or lacks part of one channel). Zero for a whole call.
    var droppedTailSamples: Int {
        fileLock.withLock { droppedTail }
    }

    /// - Parameter spoolDirectory: where the per-channel spool files live; the finished recording lands in
    ///   `directory`. They differ only in tests.
    convenience init(
        sampleRate: Double, in directory: URL = FileManager.default.temporaryDirectory, spoolDirectory: URL? = nil
    ) {
        var spool: CallSpooling?
        do {
            spool = try CallAudioSpool(sampleRate: sampleRate, in: spoolDirectory ?? directory)
        } catch {
            Self.log.error("call spool unavailable; recording in memory: \(error, privacy: .public)")
        }
        self.init(sampleRate: sampleRate, in: directory, spool: spool)
    }

    init(sampleRate: Double, in directory: URL, spool: CallSpooling?) {
        self.sampleRate = sampleRate
        self.directory = directory
        self.spool = spool
    }

    func appendNear(_ samples: [Float]) {
        lock.withLock { near.append(contentsOf: samples) }
    }

    func appendFar(_ samples: [Float]) {
        lock.withLock { far.append(contentsOf: samples) }
    }

    /// Samples in memory and not yet on disk, both channels: what is staged and what a failed write left.
    var stagedCount: Int {
        fileLock.withLock { unsavedCount }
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
                let unsaved = unsavedCount
                let spooled = "near=\(spool.nearFrames) far=\(spool.farFrames)"
                Self.log.notice(
                    "stopped: \(spooled, privacy: .public) frames spooled, \(unsaved, privacy: .public) samples unsaved"
                )
                if !flushed {
                    // What reached the disk is the recording; the tail still in memory cannot join it.
                    Self.log.error("call spool write failed at stop; \(unsaved, privacy: .public) samples not saved")
                    droppedTail = unsaved
                }
                do {
                    return try spool.finish(into: directory)
                } catch {
                    saveFailure = .keptForRecovery // the spool keeps its channel files when a merge fails
                    throw error
                }
            }
            // Nothing ever reached the spool (it could not open, or every write failed): the call is still whole
            // in memory (the backlog, then anything staged since), so the array writer saves it.
            takeStagedIntoBacklog(reservingReplacement: false)
            let held = "near=\(nearBacklog.count) far=\(farBacklog.count)"
            Self.log.notice("stopped: \(held, privacy: .public) samples, all in memory")
            guard !nearBacklog.isEmpty || !farBacklog.isEmpty else { return nil }
            defer {
                nearBacklog = []
                farBacklog = []
            }
            do {
                return try CallAudioWriter.write(
                    near: nearBacklog, far: farBacklog, sampleRate: sampleRate, in: directory
                )
            } catch {
                saveFailure = .lost // nothing reached the disk, and the memory copy goes with this buffer
                throw error
            }
        }
    }

    /// Called with `fileLock` held.
    private var unsavedCount: Int {
        nearBacklog.count + farBacklog.count + lock.withLock { near.count + far.count }
    }

    /// Hand everything not yet on disk to the spool, oldest first. What a write does not take stays in the
    /// backlog, so the next try starts at exactly the first unwritten sample of each channel.
    /// Called with `fileLock` held.
    /// - Returns: whether everything was written.
    private func writeStaged(reservingReplacement: Bool) -> Bool {
        guard let spool else { return false }
        takeStagedIntoBacklog(reservingReplacement: reservingReplacement)
        let nearWritten = spool.append(near: nearBacklog)
        nearBacklog.removeFirst(nearWritten)
        // A near failure leaves far untried: the disk that refused one will refuse the other.
        guard nearBacklog.isEmpty else { return false }
        let farWritten = spool.append(far: farBacklog)
        farBacklog.removeFirst(farWritten)
        return farBacklog.isEmpty
    }

    /// Called with `fileLock` held.
    private func takeStagedIntoBacklog(reservingReplacement: Bool) {
        var nearNext: [Float] = []
        var farNext: [Float] = []
        if reservingReplacement {
            // Fresh arrays are sized outside the audio lock, so the swap inside it allocates nothing and the
            // next second of appends does not regrow from empty on an audio thread. Capped at two seconds:
            // the arrays only ever hold the time between two flushes.
            let cap = Int(sampleRate * 2)
            let hint = lock.withLock { (near.count, far.count) }
            nearNext.reserveCapacity(min(hint.0, cap))
            farNext.reserveCapacity(min(hint.1, cap))
        }
        lock.withLock {
            swap(&near, &nearNext)
            swap(&far, &farNext)
        }
        // With no backlog (every flush that succeeds), the taken array simply becomes it: no copy.
        if nearBacklog.isEmpty { nearBacklog = nearNext } else { nearBacklog.append(contentsOf: nearNext) }
        if farBacklog.isEmpty { farBacklog = farNext } else { farBacklog.append(contentsOf: farNext) }
    }
}
