//
//  CallAudioSpoolTests.swift
//  M1K3CallsTests
//
//  A recording used to live in two arrays until stop: about 1.4 GB an hour, and gone if the app died first
//  (concurrency audit 2026-07-16, findings 11 and 26). These pin the disk path that replaces them: the spool and
//  the chunked merge produce the SAME stereo file the array writer does, sample for sample; nothing is left
//  behind. The capture buffer's own tests are in CallCaptureBufferTests.
//
//  Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.8 (file round trips; the live capture is
//  verify-by-launch). Prior: none (new file).
//

import AVFoundation
import Foundation
@testable import M1K3Calls
import Testing

struct CallAudioSpoolTests: CallAudioFixtures {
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
            [.modificationDate: Date().addingTimeInterval(-3600)],
            ofItemAtPath: dir.appendingPathComponent(farFile).path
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

    @Test("a kept pair with no frames in it is removed, not retried at every launch")
    func emptyKeptPairIsRemoved() throws {
        let dir = try scratch()
        let format = try #require(
            AVAudioFormat(commonFormat: .pcmFormatFloat32, sampleRate: 48000, channels: 1, interleaved: false)
        )
        // A file that was created and never written to: a crash right after the first open.
        let empty = dir.appendingPathComponent("m1k3-call-EMPTY.near.caf.kept")
        try AVAudioFile(forWriting: empty, settings: format.settings).close()
        #expect(CallAudioSpool.recoverKept(in: dir).isEmpty)
        #expect(listing(dir).isEmpty)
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
}
