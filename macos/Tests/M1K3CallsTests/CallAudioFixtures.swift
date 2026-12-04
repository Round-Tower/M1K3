//
//  CallAudioFixtures.swift
//  M1K3CallsTests
//
//  What the call-recording suites share: a scratch folder, a directory listing, a stereo file read back as two
//  channels, and a ramp that never repeats.
//
//  Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.9 (moved out of CallAudioSpoolTests unchanged when
//  that suite was split in two). Prior: none (new file).
//

import AVFoundation
import Foundation
import Testing

protocol CallAudioFixtures {}

extension CallAudioFixtures {
    func scratch() throws -> URL {
        let dir = FileManager.default.temporaryDirectory
            .appendingPathComponent("callspool-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir
    }

    func listing(_ dir: URL) -> [String] {
        (try? FileManager.default.contentsOfDirectory(atPath: dir.path)) ?? []
    }

    /// Both channels of a stereo recording, whole.
    func channels(of url: URL) throws -> (near: [Float], far: [Float]) {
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
    func ramp(_ range: Range<Int>, scale: Float = 1) -> [Float] {
        range.map { Float($0) * scale / 65536 }
    }
}
