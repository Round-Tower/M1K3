//
//  SharedDocumentHoldTests.swift
//  M1K3InferenceTests
//
//  Signed: Kev + claude-opus-5-6, 2026-12-31, Confidence 0.85 (real files in a temp folder). Prior: none (new file).
//

import Foundation
@testable import M1K3Inference
import Testing

struct SharedDocumentHoldTests {
    private let scratch = FileManager.default.temporaryDirectory.appending(path: "HoldTests-\(UUID().uuidString)")

    private func pdf(_ name: String = "lease.pdf") throws -> URL {
        try FileManager.default.createDirectory(at: scratch, withIntermediateDirectories: true)
        let url = scratch.appending(path: name)
        try Data("%PDF".utf8).write(to: url)
        return url
    }

    private func exists(_ url: URL) -> Bool {
        FileManager.default.fileExists(atPath: url.path)
    }

    @Test("our own copy is moved, keeps its name, and goes when it has been read")
    func ours() throws {
        defer { try? FileManager.default.removeItem(at: scratch) }
        let hold = SharedDocumentHold(root: scratch.appending(path: "held"))
        let source = try pdf()
        let held = try #require(hold.hold(source, isOurs: true))
        #expect(held.lastPathComponent == "lease.pdf")
        #expect(exists(held) && !exists(source))
        hold.release(held)
        #expect(!exists(held))
    }

    @Test("a file that isn't our copy is copied: the person's own PDF is still there after the read")
    func theirs() throws {
        defer { try? FileManager.default.removeItem(at: scratch) }
        let hold = SharedDocumentHold(root: scratch.appending(path: "held"))
        let source = try pdf()
        let held = try #require(hold.hold(source, isOurs: false))
        hold.release(held)
        hold.release(source)
        #expect(exists(source) && !exists(held))
    }

    @Test("two PDFs with one name are held apart: reading one never deletes the other")
    func sameName() throws {
        defer { try? FileManager.default.removeItem(at: scratch) }
        let hold = SharedDocumentHold(root: scratch.appending(path: "held"))
        let first = try #require(hold.hold(pdf(), isOurs: true))
        let second = try #require(hold.hold(pdf(), isOurs: true))
        hold.release(first)
        #expect(!exists(first) && exists(second))
    }

    @Test("when it can't be held, the original is untouched and the caller is told")
    func cannotHold() throws {
        defer { try? FileManager.default.removeItem(at: scratch) }
        let source = try pdf()
        // A file where the folder should go: nothing can be made under it.
        let hold = try SharedDocumentHold(root: pdf("blocked"))
        #expect(hold.hold(source, isOurs: true) == nil)
        #expect(exists(source))
    }

    @Test("a launch clears what a killed run left behind, and spares what this run is reading")
    func sweep() throws {
        defer { try? FileManager.default.removeItem(at: scratch) }
        let root = scratch.appending(path: "held")
        let left = try #require(SharedDocumentHold(root: root).hold(pdf(), isOurs: true))
        let now = SharedDocumentHold(root: root)
        let reading = try #require(now.hold(pdf(), isOurs: true))
        now.sweepEarlierRuns()
        #expect(!exists(left) && exists(reading))
    }
}
