//
//  CallAudioSpoolTests.swift
//  M1K3CallsTests
//
//  A recording used to live in two arrays until stop: about 1.4 GB an hour, and gone if the app died first
//  (concurrency audit 2026-07-16, findings 11 and 26). These pin the disk path that replaces them: the spool and
//  the chunked merge produce the SAME stereo file the array writer does, sample for sample; nothing is left
//  behind; and the capture buffer loses and reorders nothing while appends and flushes run at once.
//
//  Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.8 (file round trips; the live capture is
//  verify-by-launch). Prior: none (new file).
//

import AVFoundation
import Foundation
@testable import M1K3Calls
import Testing

struct CallAudioSpoolTests {
    private func scratch() throws -> URL {
        let dir = FileManager.default.temporaryDirectory
            .appendingPathComponent("callspool-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir
    }

    private func listing(_ dir: URL) -> [String] {
        (try? FileManager.default.contentsOfDirectory(atPath: dir.path)) ?? []
    }

    /// Both channels of a stereo recording, whole.
    private func channels(of url: URL) throws -> (near: [Float], far: [Float]) {
        let file = try AVAudioFile(forReading: url)
        #expect(file.processingFormat.channelCount == 2)
        let buffer = try #require(
            AVAudioPCMBuffer(pcmFormat: file.processingFormat, frameCapacity: AVAudioFrameCount(file.length))
        )
        try file.read(into: buffer)
        let data = try #require(buffer.floatChannelData)
        let count = Int(buffer.frameLength)
        let near = Array(UnsafeBufferPointer(start: data[0], count: count))
        return (near, Array(UnsafeBufferPointer(start: data[1], count: count)))
    }

    /// A ramp that never repeats inside a test, so a dropped, doubled or reordered piece shows.
    private func ramp(_ range: Range<Int>, scale: Float = 1) -> [Float] {
        range.map { Float($0) * scale / 65536 }
    }

    // MARK: - Spool

    @Test("pieces appended over time come back as one recording, the shorter channel padded at the tail")
    func roundTrip() throws {
        let dir = try scratch()
        let spool = try CallAudioSpool(sampleRate: 48000, in: dir)
        #expect(spool.append(near: ramp(0 ..< 1000)) == 1000)
        #expect(spool.append(far: ramp(0 ..< 300, scale: -1)) == 300)
        _ = spool.append(near: ramp(1000 ..< 2500))
        _ = spool.append(far: ramp(300 ..< 1700, scale: -1))
        #expect(spool.nearFrames == 2500)
        #expect(spool.farFrames == 1700)

        let (near, far) = try channels(of: spool.finish())
        #expect(near == ramp(0 ..< 2500))
        #expect(far == ramp(0 ..< 1700, scale: -1) + [Float](repeating: 0, count: 800))
    }

    @Test("the spool's file is the array writer's file, sample for sample")
    func matchesTheArrayWriter() throws {
        let dir = try scratch()
        let near = ramp(0 ..< 5000)
        let far = ramp(0 ..< 7300, scale: -1)
        let spool = try CallAudioSpool(sampleRate: 48000, in: dir)
        for start in stride(from: 0, to: 7300, by: 900) {
            _ = spool.append(near: Array(near[min(start, near.count) ..< min(start + 900, near.count)]))
            _ = spool.append(far: Array(far[start ..< min(start + 900, far.count)]))
        }
        let spooled = try channels(of: spool.finish())
        let written = try channels(of: CallAudioWriter.write(near: near, far: far, sampleRate: 48000, in: dir))
        #expect(spooled.near == written.near)
        #expect(spooled.far == written.far)
    }

    @Test("a spool in flight never looks like a recording, and a finished one leaves only the recording")
    func leavesOnlyTheRecording() throws {
        let dir = try scratch()
        let spool = try CallAudioSpool(sampleRate: 48000, in: dir)
        _ = spool.append(near: ramp(0 ..< 480))
        _ = spool.append(far: ramp(0 ..< 480))
        #expect(listing(dir).count == 2)
        #expect(ParkedRecordings.pending(in: listing(dir)).isEmpty)

        let url = try spool.finish()
        #expect(listing(dir) == [url.lastPathComponent])
        #expect(ParkedRecordings.pending(in: listing(dir)) == [url.lastPathComponent])
    }

    @Test("a far channel that never delivers is silence, not a failure")
    func nearOnly() throws {
        let dir = try scratch()
        let spool = try CallAudioSpool(sampleRate: 48000, in: dir)
        _ = spool.append(near: ramp(1 ..< 961))
        _ = spool.append(far: [])
        #expect(listing(dir).count == 1) // no file for a channel with nothing in it
        let (near, far) = try channels(of: spool.finish())
        #expect(near == ramp(1 ..< 961))
        #expect(far == [Float](repeating: 0, count: 960))
    }

    @Test("nothing appended: a clear throw and no file")
    func emptyThrows() throws {
        let dir = try scratch()
        let spool = try CallAudioSpool(sampleRate: 48000, in: dir)
        #expect(throws: CallAudioWriterError.emptyCapture) { try spool.finish() }
        #expect(listing(dir).isEmpty)
    }

    @Test("a spool dropped without finishing removes its files")
    func droppedSpoolCleansUp() throws {
        let dir = try scratch()
        do {
            let spool = try CallAudioSpool(sampleRate: 48000, in: dir)
            _ = spool.append(near: ramp(0 ..< 480))
            #expect(listing(dir).count == 1)
        }
        #expect(listing(dir).isEmpty)
    }

    // MARK: - Kept and abandoned spools

    @Test("a merge that fails keeps the call's audio, and recovery finishes it later")
    func failedMergeKeepsTheAudio() throws {
        let dir = try scratch()
        let spool = try CallAudioSpool(sampleRate: 48000, in: dir)
        _ = spool.append(near: ramp(0 ..< 2400))
        _ = spool.append(far: ramp(0 ..< 1200, scale: -1))
        // The merge has nowhere to write (a stand-in for a full disk).
        let nowhere = dir.appendingPathComponent("not-here", isDirectory: true)
        #expect(throws: CallAudioWriterError.self) { try spool.finish(into: nowhere) }

        // Both channels are still there, renamed so nothing mistakes them for a live spool or a recording.
        let kept = listing(dir).sorted()
        #expect(kept.count == 2)
        #expect(kept.allSatisfy { $0.hasSuffix(".caf.kept") })
        #expect(ParkedRecordings.pending(in: kept).isEmpty)

        let recovered = CallAudioSpool.recoverKept(in: dir)
        #expect(recovered.count == 1)
        let (near, far) = try channels(of: #require(recovered.first))
        #expect(near == ramp(0 ..< 2400))
        #expect(far == ramp(0 ..< 1200, scale: -1) + [Float](repeating: 0, count: 1200))
        #expect(listing(dir) == recovered.map(\.lastPathComponent)) // the kept pair is gone
        #expect(CallAudioSpool.recoverKept(in: dir).isEmpty) // and is not recovered twice
    }

    @Test("spool files a crash left behind are recovered once nothing has written to them for ten minutes")
    func abandonedSpoolIsRecovered() throws {
        let dir = try scratch()
        // A recording that never stopped: the writer is still open, as it is when the app dies mid-call.
        let spool = try CallAudioSpool(sampleRate: 48000, in: dir)
        _ = spool.append(near: ramp(0 ..< 4800))
        _ = spool.append(far: ramp(0 ..< 4800, scale: -1))

        // Still being written a second ago: a live recording's files are left alone.
        #expect(CallAudioSpool.recoverKept(in: dir).isEmpty)
        #expect(listing(dir).allSatisfy { $0.hasSuffix(".caf.partial") })

        let later = Date().addingTimeInterval(CallAudioSpool.abandonedAfter + 1)
        let recovered = CallAudioSpool.recoverKept(in: dir, now: later)
        let (near, far) = try channels(of: #require(recovered.first))
        #expect(near == ramp(0 ..< 4800))
        #expect(far == ramp(0 ..< 4800, scale: -1))
        withExtendedLifetime(spool) {}
    }

    @Test("spool files and the finished recording are all CAF, whatever their names end in")
    func filesAreCAF() throws {
        let dir = try scratch()
        let spool = try CallAudioSpool(sampleRate: 48000, in: dir)
        _ = spool.append(near: ramp(0 ..< 480))
        let live = try #require(listing(dir).first)
        // CAF has no 4 GB ceiling; AIFF or WAV would cut a long call short.
        #expect(try Data(contentsOf: dir.appendingPathComponent(live)).prefix(4) == Data("caff".utf8))
        #expect(try Data(contentsOf: spool.finish()).prefix(4) == Data("caff".utf8))
    }

    @Test("one quiet channel is not enough: a pair is adopted only when BOTH files have gone quiet")
    func oneQuietChannelIsNotAbandoned() throws {
        let dir = try scratch()
        let spool = try CallAudioSpool(sampleRate: 48000, in: dir)
        _ = spool.append(near: ramp(0 ..< 4800))
        _ = spool.append(far: ramp(0 ..< 4800, scale: -1))
        // The far side fell silent an hour ago; the near side was written a second ago. Still a live call.
        let farFile = try #require(listing(dir).first { $0.hasSuffix(".far.caf.partial") })
        try FileManager.default.setAttributes(
            [.modificationDate: Date().addingTimeInterval(-3600)], ofItemAtPath: dir.appendingPathComponent(farFile).path
        )
        #expect(CallAudioSpool.recoverKept(in: dir).isEmpty)
        #expect(listing(dir).allSatisfy { $0.hasSuffix(".caf.partial") })
        withExtendedLifetime(spool) {}
    }

    @Test("the merge is refused up front when the volume cannot hold a second copy of the call")
    func roomForTheMerge() {
        let hour = Int64(48000 * 3600)
        let needed = CallAudioSpool.bytesNeeded(forMerging: hour)
        #expect(needed > hour * 8) // two Float32 samples a frame, and a margin
        #expect(CallAudioSpool.hasRoom(forMerging: hour, available: needed))
        #expect(!CallAudioSpool.hasRoom(forMerging: hour, available: needed - 1))
        // An unknown figure is not a refusal: the merge is tried, and a failure keeps the files.
        #expect(CallAudioSpool.hasRoom(forMerging: hour, available: nil))
    }

    @Test("only spool file names give up a recording stem")
    func stems() {
        #expect(CallAudioSpool.stem(ofSpoolFile: "m1k3-call-AB.near.caf.partial") == "m1k3-call-AB")
        #expect(CallAudioSpool.stem(ofSpoolFile: "m1k3-call-AB.far.caf.kept") == "m1k3-call-AB")
        #expect(CallAudioSpool.stem(ofSpoolFile: "m1k3-call-AB.caf") == nil)
        #expect(CallAudioSpool.stem(ofSpoolFile: "m1k3-call-AB.caf.partial") == nil) // the merge's own staging file
        #expect(CallAudioSpool.stem(ofSpoolFile: "other.near.caf.kept") == nil)
    }

    // MARK: - Merge

    @Test("merging in small pieces is exact, whichever channel is longer", arguments: [
        [2500, 1700], [1700, 2500], [1000, 1000], [999, 1001], [1, 3001], [3000, 0],
    ])
    func smallPiecesAreExact(counts: [Int]) throws {
        let dir = try scratch()
        let near = ramp(0 ..< counts[0])
        let far = ramp(0 ..< counts[1], scale: -1)
        let nearURL = try mono(near, named: "n.caf", in: dir)
        let farURL = try mono(far, named: "f.caf", in: dir)
        // 1,000 frames at a time, so every case crosses a boundary or lands exactly on one.
        let small = try channels(of: CallAudioWriter.merge(
            nearFile: nearURL, farFile: farURL, sampleRate: 48000, in: dir, chunkFrames: 1000
        ))
        let frames = max(counts[0], counts[1])
        #expect(small.near == near + [Float](repeating: 0, count: frames - counts[0]))
        #expect(small.far == far + [Float](repeating: 0, count: frames - counts[1]))
        let whole = try channels(
            of: CallAudioWriter.merge(nearFile: nearURL, farFile: farURL, sampleRate: 48000, in: dir)
        )
        #expect(small.near == whole.near)
        #expect(small.far == whole.far)
    }

    @Test("a merge with no frames throws and leaves no partial")
    func emptyMergeThrows() throws {
        let dir = try scratch()
        #expect(throws: CallAudioWriterError.emptyCapture) {
            try CallAudioWriter.merge(nearFile: nil, farFile: nil, sampleRate: 48000, in: dir)
        }
        #expect(listing(dir).isEmpty)
    }

    /// A mono file like the spool's. Zero samples makes a valid file with no frames.
    private func mono(_ samples: [Float], named name: String, in dir: URL) throws -> URL {
        let url = dir.appendingPathComponent(name)
        let format = try #require(
            AVAudioFormat(commonFormat: .pcmFormatFloat32, sampleRate: 48000, channels: 1, interleaved: false)
        )
        let file = try AVAudioFile(forWriting: url, settings: format.settings)
        guard !samples.isEmpty else { return url }
        let buffer = try #require(
            AVAudioPCMBuffer(pcmFormat: file.processingFormat, frameCapacity: AVAudioFrameCount(samples.count))
        )
        buffer.frameLength = AVAudioFrameCount(samples.count)
        let channel = try #require(buffer.floatChannelData)
        for (index, sample) in samples.enumerated() {
            channel[0][index] = sample
        }
        try file.write(from: buffer)
        return url
    }

    // MARK: - Capture buffer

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
}
