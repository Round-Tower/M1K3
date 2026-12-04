//
//  CallCaptureBufferTests.swift
//  M1K3CallsTests
//
//  The buffer between the audio taps and the spool: appends and flushes run at once and lose or reorder nothing;
//  a write the disk only partly takes resumes at exactly the first unwritten sample of each channel; a spool that
//  cannot open still saves the call from memory.
//
//  Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.8 (the partial write is a fake spool; a real full
//  disk is not run). Prior: none (new file; the first tests moved here from CallAudioSpoolTests).
//

import AVFoundation
import Foundation
@testable import M1K3Calls
import Testing

struct CallCaptureBufferTests: CallAudioFixtures {
    @Test("flushes between appends lose nothing and keep the order")
    func flushesKeepOrder() throws {
        let dir = try scratch()
        let capture = CallCaptureBuffer(sampleRate: 48000, in: dir)
        for start in stride(from: 0, to: 4800, by: 480) {
            capture.appendNear(ramp(start ..< start + 480))
            capture.appendFar(ramp(start ..< start + 240, scale: -1))
            if start % 960 == 0 { #expect(capture.flush()) }
        }
        #expect(capture.stagedCount > 0) // the last pieces are still in memory: finish must take them
        let url = try #require(try capture.finish())
        let (near, far) = try channels(of: url)
        #expect(near == ramp(0 ..< 4800))
        let farExpected = stride(from: 0, to: 4800, by: 480).flatMap { ramp($0 ..< $0 + 240, scale: -1) }
        #expect(far == farExpected + [Float](repeating: 0, count: 2400))
        #expect(listing(dir) == [url.lastPathComponent])
    }

    @Test("a flush moves the audio out of memory")
    func flushEmptiesTheStage() throws {
        let capture = try CallCaptureBuffer(sampleRate: 48000, in: scratch())
        capture.appendNear(ramp(0 ..< 48000))
        capture.appendFar(ramp(0 ..< 48000))
        #expect(capture.stagedCount == 96000)
        #expect(capture.flush())
        #expect(capture.stagedCount == 0)
    }

    @Test("appends from two threads while a third flushes: every sample lands once, in its channel's order")
    func concurrentAppendsAndFlushes() async throws {
        let dir = try scratch()
        let capture = CallCaptureBuffer(sampleRate: 48000, in: dir)
        let pieces = 200
        let size = 96
        await withTaskGroup(of: Void.self) { group in
            group.addTask { for piece in 0 ..< pieces {
                capture.appendNear((0 ..< size).map { Float(piece * size + $0) / 65536 })
            } }
            group.addTask { for piece in 0 ..< pieces {
                capture.appendFar((0 ..< size).map { -Float(piece * size + $0) / 65536 })
            } }
            group.addTask { for _ in 0 ..< 50 {
                capture.flush(); await Task.yield()
            } }
        }
        let (near, far) = try channels(of: #require(try capture.finish()))
        #expect(near == ramp(0 ..< pieces * size))
        #expect(far == ramp(0 ..< pieces * size, scale: -1))
    }

    @Test("nothing captured: no recording and no file")
    func emptyCaptureIsNil() throws {
        let dir = try scratch()
        let capture = CallCaptureBuffer(sampleRate: 48000, in: dir)
        #expect(capture.flush())
        #expect(try capture.finish() == nil)
        #expect(listing(dir).isEmpty)
    }

    /// A spool that takes only so many frames per write, then refuses: a disk that fills mid-write.
    private final class GrudgingSpool: CallSpooling {
        var near: [Float] = []
        var far: [Float] = []
        var allowance: Int
        init(allowance: Int) {
            self.allowance = allowance
        }

        var nearFrames: Int64 {
            Int64(near.count)
        }

        var farFrames: Int64 {
            Int64(far.count)
        }

        private func take(_ samples: [Float], into channel: inout [Float]) -> Int {
            let count = min(allowance, samples.count)
            allowance -= count
            channel.append(contentsOf: samples[..<count])
            return count
        }

        func append(near samples: [Float]) -> Int {
            take(samples, into: &near)
        }

        func append(far samples: [Float]) -> Int {
            take(samples, into: &far)
        }

        func finish(into _: URL?) throws -> URL {
            URL(fileURLWithPath: "/dev/null")
        }
    }

    /// The disk takes part of a write and refuses the rest. The retry must start at the first unwritten
    /// sample of EACH channel: a frame written twice, or dropped, shifts one speaker against the other.
    @Test("a write that is only partly taken resumes exactly where it stopped, on both channels")
    func partWrittenFlushResumesExactly() throws {
        let spool = GrudgingSpool(allowance: 300)
        let capture = try CallCaptureBuffer(sampleRate: 48000, in: scratch(), spool: spool)
        capture.appendNear(ramp(0 ..< 480))
        capture.appendFar(ramp(0 ..< 480, scale: -1))
        #expect(capture.flush())
        // Near took 300 and refused the rest; far was never tried.
        #expect(spool.near == ramp(0 ..< 300))
        #expect(spool.far.isEmpty)
        #expect(capture.stagedCount == 180 + 480)

        // More audio arrives while the disk is full. It queues behind what is waiting.
        capture.appendNear(ramp(480 ..< 960))
        capture.appendFar(ramp(480 ..< 960, scale: -1))
        for _ in 0 ..< CallCaptureBuffer.retryEvery {
            #expect(capture.flush())
        }
        #expect(spool.near.count == 300, "a flush inside the pause touched the spool")

        spool.allowance = 700 // room for the rest of near (660) and a little of far (40)
        #expect(capture.flush())
        #expect(spool.near == ramp(0 ..< 960))
        #expect(spool.far == ramp(0 ..< 40, scale: -1))

        spool.allowance = .max
        for _ in 0 ... CallCaptureBuffer.retryEvery {
            #expect(capture.flush())
        }
        #expect(spool.near == ramp(0 ..< 960))
        #expect(spool.far == ramp(0 ..< 960, scale: -1))
        #expect(capture.stagedCount == 0)
    }

    @Test("a failed flush is retried after a pause, and the audio it held lands in order")
    func failedFlushRetries() throws {
        let dir = try scratch()
        let late = dir.appendingPathComponent("appears-later", isDirectory: true)
        let capture = CallCaptureBuffer(sampleRate: 48000, in: dir, spoolDirectory: late)
        capture.appendNear(ramp(0 ..< 480))
        #expect(capture.flush()) // fails: nowhere to write
        try FileManager.default.createDirectory(at: late, withIntermediateDirectories: true)
        capture.appendNear(ramp(480 ..< 960))
        // The pause: these flushes do not touch the disk, so nothing moves yet.
        for _ in 0 ..< CallCaptureBuffer.retryEvery {
            #expect(capture.flush())
        }
        #expect(capture.stagedCount == 960)
        #expect(capture.flush()) // the retry
        #expect(capture.stagedCount == 0)
        capture.appendNear(ramp(960 ..< 1440))
        let (near, _) = try channels(of: #require(try capture.finish()))
        #expect(near == ramp(0 ..< 1440))
    }

    @Test("finish is once: a second call returns nothing, and a late flush stops")
    func finishIsOnce() throws {
        let capture = try CallCaptureBuffer(sampleRate: 48000, in: scratch())
        capture.appendNear(ramp(0 ..< 480))
        #expect(try capture.finish() != nil)
        #expect(try capture.finish() == nil)
        #expect(!capture.flush())
    }

    @Test("a spool that cannot open still saves the call, from memory")
    func spoolUnavailableFallsBack() throws {
        let dir = try scratch()
        let missing = dir.appendingPathComponent("not-here", isDirectory: true)
        let capture = CallCaptureBuffer(sampleRate: 48000, in: dir, spoolDirectory: missing)
        capture.appendNear(ramp(0 ..< 960))
        capture.appendFar(ramp(0 ..< 480, scale: -1))
        // The first write is where a missing directory shows: the flush fails and the audio stays in memory.
        // It still answers "keep calling": a failed write is retried, not given up on.
        #expect(capture.flush())
        #expect(capture.stagedCount == 1440)
        let (near, far) = try channels(of: #require(try capture.finish()))
        #expect(near == ramp(0 ..< 960))
        #expect(far == ramp(0 ..< 480, scale: -1) + [Float](repeating: 0, count: 480))
    }

    // MARK: - What a stop can truthfully say

    /// A spool that holds frames but cannot merge them: a disk with no room for the second copy.
    private final class UnmergeableSpool: CallSpooling {
        var nearFrames: Int64 = 0
        var farFrames: Int64 = 0
        func append(near samples: [Float]) -> Int {
            nearFrames += Int64(samples.count)
            return samples.count
        }

        func append(far samples: [Float]) -> Int {
            farFrames += Int64(samples.count)
            return samples.count
        }

        func finish(into _: URL?) throws -> URL {
            throw CallAudioWriterError.writeFailed
        }
    }

    @Test("a merge that fails is reported as kept: the channel files are still there to finish")
    func failedMergeIsKept() throws {
        let capture = try CallCaptureBuffer(sampleRate: 48000, in: scratch(), spool: UnmergeableSpool())
        capture.appendNear(ramp(0 ..< 480))
        #expect(capture.failure == nil)
        #expect(throws: CallAudioWriterError.self) { try capture.finish() }
        #expect(capture.failure == .keptForRecovery)
    }

    /// The call never reached a spool, and the memory copy cannot be written either. Nothing is kept, so the
    /// shell must not promise to finish it later.
    @Test("a call that was only ever in memory and cannot be written is reported as lost")
    func unwritableMemoryCallIsLost() throws {
        let nowhere = try scratch().appendingPathComponent("not-here", isDirectory: true)
        let capture = CallCaptureBuffer(sampleRate: 48000, in: nowhere, spool: nil)
        capture.appendNear(ramp(0 ..< 480))
        #expect(throws: CallAudioWriterError.self) { try capture.finish() }
        #expect(capture.failure == .lost)
    }

    @Test("a recording saved without its last samples says how many it is missing")
    func droppedTailIsReported() throws {
        let spool = GrudgingSpool(allowance: 300)
        let capture = try CallCaptureBuffer(sampleRate: 48000, in: scratch(), spool: spool)
        capture.appendNear(ramp(0 ..< 480))
        capture.appendFar(ramp(0 ..< 480, scale: -1))
        #expect(capture.droppedTailSamples == 0)
        _ = try capture.finish() // near took 300; 180 of near and all 480 of far never reached the disk
        #expect(capture.failure == nil)
        #expect(capture.droppedTailSamples == 180 + 480)
    }

    @Test("a whole call drops nothing and reports no failure")
    func wholeCallReportsNothing() throws {
        let capture = try CallCaptureBuffer(sampleRate: 48000, in: scratch())
        capture.appendNear(ramp(0 ..< 480))
        _ = try #require(try capture.finish())
        #expect(capture.failure == nil)
        #expect(capture.droppedTailSamples == 0)
    }
}
