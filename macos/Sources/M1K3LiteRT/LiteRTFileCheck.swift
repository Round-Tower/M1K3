//
//  LiteRTFileCheck.swift
//  M1K3LiteRT
//
//  A LiteRT bundle is one multi-GB file that upstream replaces in place, so it is checked by
//  byte count and sha256 against the catalogue before an engine ever opens it (ADR 0002's rule
//  for what we load: a mismatch refuses, it never heals). Hashing 3.5 GB takes seconds, so a
//  verified file gets a marker beside it naming the digest, its size and its modification
//  time; a marker that no longer matches the file is ignored and the file is hashed again.
//
//  Signed: Kev + claude-opus-5-5, 2026-12-17, Confidence 0.85. Prior: Unknown (new file).
//  Review: Kev + claude-opus-5-5, 2026-12-17 — the marker keeps the full-precision mtime and the file
//  number (the security review: a whole second let a same-size swap ride it). Same threat model as the MLX
//  receipt: same-user writes to the store are out of scope. Confidence 0.8.

import CryptoKit
import Foundation

public enum LiteRTFileCheck {
    public enum Failure: Error, Equatable, CustomStringConvertible {
        case missing(String)
        case wrongSize(file: String, expected: Int, actual: Int)
        case wrongDigest(file: String, expected: String, actual: String)

        public var description: String {
            switch self {
            case let .missing(file): "LiteRT bundle missing: \(file)"
            case let .wrongSize(file, expected, actual): "LiteRT bundle \(file) is \(actual) bytes, pinned \(expected)"
            case let .wrongDigest(file, expected, actual): "LiteRT bundle \(file) hashes \(actual), pinned \(expected)"
            }
        }
    }

    /// The marker's text for a file of this size, modification time and file number that hashed to
    /// `sha256`. The time keeps its full precision, as the MLX path's receipt does (a whole second let a
    /// same-size swap inside that second ride the old marker), and a replaced file gets a new number.
    static func markerText(sha256: String, bytes: Int, modified: Date, fileNumber: Int) -> String {
        "\(sha256) \(bytes) \(modified.timeIntervalSince1970.bitPattern) \(fileNumber)"
    }

    public static func verify(file: URL, model: LiteRTModel) throws {
        try verify(file: file, sha256: model.sha256, bytes: model.bytes)
    }

    public static func verify(file: URL, sha256: String, bytes: Int) throws {
        let attributes: [FileAttributeKey: Any]
        do {
            attributes = try FileManager.default.attributesOfItem(atPath: file.path)
        } catch {
            throw Failure.missing(file.lastPathComponent)
        }
        let size = (attributes[.size] as? NSNumber)?.intValue ?? -1
        guard size == bytes else {
            throw Failure.wrongSize(file: file.lastPathComponent, expected: bytes, actual: size)
        }
        let modified = attributes[.modificationDate] as? Date ?? .distantPast
        let fileNumber = (attributes[.systemFileNumber] as? NSNumber)?.intValue ?? -1
        let marker = file.appendingPathExtension("verified")
        let expectedMarker = markerText(sha256: sha256, bytes: bytes, modified: modified, fileNumber: fileNumber)
        if let text = try? String(contentsOf: marker, encoding: .utf8), text == expectedMarker { return }

        let digest = try sha256Hex(of: file)
        guard digest == sha256 else {
            throw Failure.wrongDigest(file: file.lastPathComponent, expected: sha256, actual: digest)
        }
        try? expectedMarker.write(to: marker, atomically: true, encoding: .utf8)
    }

    static func sha256Hex(of file: URL) throws -> String {
        let handle = try FileHandle(forReadingFrom: file)
        defer { try? handle.close() }
        var hasher = SHA256()
        while let chunk = try handle.read(upToCount: 8 << 20), !chunk.isEmpty {
            hasher.update(data: chunk)
        }
        return hasher.finalize().map { String(format: "%02x", $0) }.joined()
    }
}
