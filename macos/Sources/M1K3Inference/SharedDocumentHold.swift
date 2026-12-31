//
//  SharedDocumentHold.swift
//  M1K3Inference
//
//  A PDF shared to M1K3 waits its turn to be read (`ChatScreen.documentQueue`), while the two places it can arrive
//  in are emptied as soon as the share is staged. So it is held in a folder of its own until the read is over. Out of
//  the App Group on purpose: left there, a PDF that crashes the reader would be claimed again at every launch for a
//  day. The price is that a kill mid-read loses the share. Only a copy that is ours is moved; any other file is
//  copied, so a person's own PDF is never the one deleted.
//
//  Signed: Kev + claude-opus-5-6, 2026-12-31, Confidence 0.85 (temp-folder tested). Prior: none (new file).
//

import Foundation

public struct SharedDocumentHold: Sendable {
    /// Where every run's copies live, and this run's own folder in it: a sweep can spare what this run is reading.
    let root: URL
    let run: URL

    public init(root: URL = FileManager.default.temporaryDirectory.appending(path: "SharedDocuments"), run: UUID = UUID()) {
        self.root = root
        self.run = root.appending(path: run.uuidString)
    }

    /// The held copy, or nil when it couldn't be made (a full disk): the caller then keeps the original until it is read.
    public func hold(_ url: URL, isOurs: Bool) -> URL? {
        let folder = run.appending(path: UUID().uuidString)
        let held = folder.appending(path: url.lastPathComponent)
        do {
            try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
            if isOurs {
                try FileManager.default.moveItem(at: url, to: held)
            } else {
                try FileManager.default.copyItem(at: url, to: held)
            }
            return held
        } catch {
            try? FileManager.default.removeItem(at: folder)
            return nil
        }
    }

    /// Deletes a held copy once it is read. Anything not held here is left alone.
    public func release(_ url: URL) {
        let folder = url.deletingLastPathComponent()
        guard folder.deletingLastPathComponent().standardizedFileURL.path == run.standardizedFileURL.path else { return }
        try? FileManager.default.removeItem(at: folder)
    }

    /// Copies an earlier run never got to delete (it was killed mid-read).
    public func sweepEarlierRuns() {
        let runs = (try? FileManager.default.contentsOfDirectory(atPath: root.path)) ?? []
        for name in runs where name != run.lastPathComponent {
            try? FileManager.default.removeItem(at: root.appending(path: name))
        }
    }
}
