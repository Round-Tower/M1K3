//
//  LiteRTFileCheck.swift
//  M1K3LiteRT
//
//  Retired 2026-12-18. This was LiteRT's own bundle check: byte count and sha256 against the catalogue, with a
//  `<file>.verified` marker beside the bundle so the 3.5 GB hash ran once. The bundle is now checked by the
//  downloader every MLX brain uses, against `LiteRTCatalogue.bundlePin` handed in per call: one verifier, one
//  policy (ADR 0002: a mismatch is deleted and refused), and a receipt kept beside the repo folder, never in it
//  (`WeightIntegrityScan.receiptURL`). What remains is the clean-up of the old marker: a visible file in the model
//  folder with no Hub `.metadata`, which Hub's offline walk reads as a broken download, and which nothing reads now.
//
//  Signed: Kev + claude-opus-5-5, 2026-12-17, Confidence 0.85. Prior: Unknown (new file).
//  Review: Kev + claude-opus-5-5, 2026-12-17 — the marker keeps the full-precision mtime and the file
//  number (the security review: a whole second let a same-size swap ride it). Same threat model as the MLX
//  receipt: same-user writes to the store are out of scope. Confidence 0.8.
//  Review: Kev + claude-opus-5-5, 2026-12-18 — retired (Kev's call): `verify`, its `Failure` and the marker writer
//  are gone; `removeLegacyMarker(in:file:)` deletes a marker an earlier build left. The receipt keeps size and
//  full-precision mtime but not the file number, which is fine under the same threat model. Its tests moved to
//  M1K3MLXTests (the bundle pin through the shared check) and LiteRTLegacyMarkerTests. Confidence 0.85.

import Foundation

enum LiteRTFileCheck {
    /// Delete the `<file>.verified` marker the retired check left beside a bundle in `folder`, if there is one.
    /// Nothing else in the folder is touched, and a folder that doesn't exist yet (a first install) is fine.
    /// Returns whether a marker was removed. A marker that can't be removed is left: nothing reads it.
    @discardableResult
    static func removeLegacyMarker(in folder: URL, file: String) -> Bool {
        let marker = folder.appendingPathComponent(file).appendingPathExtension("verified")
        guard FileManager.default.fileExists(atPath: marker.path) else { return false }
        return (try? FileManager.default.removeItem(at: marker)) != nil
    }
}
