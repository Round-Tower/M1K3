//
//  DocumentIngester.swift
//  M1K3Knowledge
//
//  Orchestrates the document path: pages → DocumentChunker → (optional embed via
//  EmbeddingService) → KnowledgeStore as a `.document` KnowledgeItem. The single
//  entry point Phase 4 ingest needs, sitting on top of the pure chunker + the
//  store. Embedder is optional: pass one (HashingEmbeddingService now, MLX later)
//  for vector/hybrid search, or omit it for FTS-only ingest with embeddings
//  backfilled afterwards.
//
//  Dedupe: if `sourceRef` is already indexed, ingest is a no-op and returns the
//  existing item id (the prior knowledge-server's sha256-dedupe pattern, generalised).
//
//  Signed: Kev + claude-opus-4-8, 2026-06-06, Confidence 0.85, Prior: Unknown
//  Review: Kev + claude-opus-5.5, 2026-11-03 — the first App Store review: a scanned PDF indexed as its
//  title alone, then answered "no readable text". `ingestPDF` reads scanned pages with `recognizer`
//  (Vision by default) and reports progress; a file with no text anywhere throws `noReadableText`
//  instead of indexing an empty item; and an earlier EMPTY import of the same sourceRef is replaced, not
//  deduped (otherwise the scan could never be re-read). Confidence 0.8.
//  Review (same day, pre-push review): the replace is for `.document` items only; empty text throws its own
//  `emptyText` (memory and MCP callers reach it too); every scanned page failing throws `scanUnreadable`,
//  which blames the reader, not the file.
//  Review: claude-opus-5-5, 2026-11-20 — user-visible English reaches the string catalog; English unchanged. Confidence 0.8.
//  Review: Kev + claude-fable-5.2, 2026-12-04 (concurrency audit, findings 22 and 31) — `ingest(fileURL:)` reads
//  the file off the caller's actor (`@concurrent`) and answers a re-dropped PDF from the index before reading it.
//  Confidence 0.85.

import CryptoKit
import Foundation

public struct DocumentIngester: Sendable {
    private let store: KnowledgeStore
    private let embedder: (any EmbeddingService)?
    private let recognizer: (any PageTextRecognizing)?

    /// `recognizer` reads scanned PDF pages; nil keeps PDFKit's text layer only.
    public init(
        store: KnowledgeStore,
        embedder: (any EmbeddingService)? = nil,
        recognizer: (any PageTextRecognizing)? = VisionPageTextRecognizer()
    ) {
        self.store = store
        self.embedder = embedder
        self.recognizer = recognizer
    }

    public struct IngestResult: Sendable, Equatable {
        public let itemID: UUID
        public let chunkCount: Int
        /// True when a matching `sourceRef` was already indexed (no new work).
        public let wasDeduped: Bool
        /// Scanned PDF pages read from their images, and any past the cap.
        public var scans: PDFTextExtractor.ScanReport = .none
    }

    /// Ingest extracted pages as a knowledge item. Returns the item id and
    /// chunk count. `kind`/`source` default to the classic document shape;
    /// the memory write path passes `.memory` + who wrote it (kind is
    /// provenance, not size — short facts chunk to a single chunk naturally).
    @discardableResult
    public func ingest(
        title: String,
        pages: [DocumentPage],
        sourceRef: String? = nil,
        kind: KnowledgeKind = .document,
        source: KnowledgeSource? = nil
    ) async throws -> IngestResult {
        if let sourceRef, let existing = try indexedWithText(sourceRef: sourceRef, kind: kind) {
            return existing
        }

        let documentChunks = DocumentChunker.chunk(pages: pages)
        let itemID = UUID()
        let item = KnowledgeItem(
            id: itemID, kind: kind, title: title, sourceRef: sourceRef, source: source
        )
        let knowledgeChunks = documentChunks.map { chunk in
            KnowledgeChunk(
                itemID: itemID,
                ordinal: chunk.chunkIndex,
                heading: chunk.heading,
                content: chunk.content
            )
        }

        let embeddings: [[Float]]?
        if let embedder, !knowledgeChunks.isEmpty {
            // B5 layer 3: chunks embed WITH their document title (EmbeddingText)
            // so title-carried context reaches the vector. Reindex composes
            // identically — one composition point, both write paths.
            embeddings = try await embedder.embedBatch(
                knowledgeChunks.map { EmbeddingText.forChunk(title: title, content: $0.content) }
            )
        } else {
            embeddings = nil
        }

        try store.index(item: item, chunks: knowledgeChunks, embeddings: embeddings)
        return IngestResult(itemID: itemID, chunkCount: knowledgeChunks.count, wasDeduped: false)
    }

    /// The earlier import of `sourceRef` as a dedupe result. An earlier DOCUMENT import that indexed nothing
    /// (a scan before scans were read) is deleted so the file is read again; any other kind dedupes as before,
    /// so a memory's or a conversation's rows keyed by its id are never touched.
    private func indexedWithText(sourceRef: String, kind: KnowledgeKind) throws -> IngestResult? {
        guard let existing = try store.itemID(forSourceRef: sourceRef) else { return nil }
        let existingCount = try store.chunks(forItem: existing).count
        if existingCount == 0, kind == .document, try store.item(id: existing)?.kind == .document {
            _ = try store.deleteItem(id: existing)
            return nil
        }
        return IngestResult(itemID: existing, chunkCount: existingCount, wasDeduped: true)
    }

    public enum IngestError: Error, Sendable, Equatable, LocalizedError {
        /// The payload is markup (SVG/XML/HTML), not prose — indexing it
        /// pollutes FTS with tag noise (the "Artboard" finding).
        case markupNotProse
        /// No text anywhere, even after reading scanned pages: nothing is indexed.
        case noReadableText
        /// Every scanned page failed to read (the reader, not the file): nothing is indexed.
        case scanUnreadable
        /// Empty text handed to a text ingest: nothing is indexed.
        case emptyText

        public var errorDescription: String? {
            switch self {
            case .markupNotProse:
                String(
                    localized: "This looks like raw markup (SVG/XML/HTML), not readable text — convert it to prose or PDF first.",
                    bundle: .module
                )
            case .noReadableText:
                String(
                    localized: "M1K3 couldn’t find any text in it. If it’s a scan or a photo, the writing may be handwritten or too faint to read.",
                    bundle: .module
                )
            case .scanUnreadable:
                String(localized: "M1K3 couldn’t read its scanned pages on this device. Try again in a moment.", bundle: .module)
            case .emptyText:
                String(localized: "It’s empty.", bundle: .module)
            }
        }
    }

    private static func hasText(_ text: String) -> Bool {
        !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    /// Ingest a single block of raw text as a one-page item.
    @discardableResult
    public func ingest(
        title: String,
        text: String,
        sourceRef: String? = nil,
        kind: KnowledgeKind = .document,
        source: KnowledgeSource? = nil
    ) async throws -> IngestResult {
        guard Self.hasText(text) else { throw IngestError.emptyText }
        guard !MarkupGuard.looksLikeMarkup(text) else { throw IngestError.markupNotProse }
        return try await ingest(
            title: title,
            pages: [DocumentPage(pageNumber: 1, text: text)],
            sourceRef: sourceRef,
            kind: kind,
            source: source
        )
    }

    /// Ingest PDF bytes: extract pages (reading scanned ones), then chunk + embed + store. `progress`
    /// fires before each scanned page is read, so a long scan can say where it is.
    @discardableResult
    public func ingestPDF(
        title: String,
        data: Data,
        sourceRef: String? = nil,
        progress: (@Sendable (PDFTextExtractor.ScanProgress) -> Void)? = nil
    ) async throws -> IngestResult {
        // Dedupe before reading: a scan already indexed with text needs no second Vision pass.
        if let sourceRef, let existing = try indexedWithText(sourceRef: sourceRef, kind: .document) {
            return existing
        }
        let extracted = try await PDFTextExtractor.extract(data: data, recognizer: recognizer, progress: progress)
        guard extracted.pages.contains(where: { Self.hasText($0.text) }) else {
            let scans = extracted.scans
            throw scans.failed > 0 && scans.read == 0 ? IngestError.scanUnreadable : IngestError.noReadableText
        }
        var result = try await ingest(title: title, pages: extracted.pages, sourceRef: sourceRef)
        result.scans = extracted.scans
        return result
    }

    /// Ingest a file the user picked or dropped: a `.pdf` by its bytes, anything else as UTF-8 text.
    /// The read happens HERE, off the caller's actor, so a main-actor shell never blocks on a large
    /// file or a slow volume (both shells used to read the whole file on the main thread before their
    /// busy state could draw a frame). Security-scoped access stays the caller's, held across the
    /// await: the grant is process-wide.
    ///
    /// `@concurrent` pins the whole of this function off the caller's actor (the dedupe's store read
    /// included), whatever the package's default isolation becomes: under `NonisolatedNonsendingByDefault`
    /// a plain nonisolated async function would run on the caller's actor, which here is the main one.
    @concurrent
    @discardableResult
    public func ingest(
        fileURL: URL,
        title: String,
        sourceRef: String? = nil,
        progress: (@Sendable (PDFTextExtractor.ScanProgress) -> Void)? = nil
    ) async throws -> IngestResult {
        guard fileURL.pathExtension.lowercased() == "pdf" else {
            let text = try await Self.offCallerActor { try String(contentsOf: fileURL, encoding: .utf8) }
            return try await ingest(title: title, text: text, sourceRef: sourceRef)
        }
        // The same dedupe `ingestPDF` runs before its scan, one step earlier: an indexed file costs no read.
        if let sourceRef, let existing = try indexedWithText(sourceRef: sourceRef, kind: .document) {
            return existing
        }
        // Mapped where the volume allows it: a 300 MB scan is paged in as PDFKit reads it, not copied whole.
        let data = try await Self.offCallerActor { try Data(contentsOf: fileURL, options: .mappedIfSafe) }
        return try await ingestPDF(title: title, data: data, sourceRef: sourceRef, progress: progress)
    }

    /// A `sourceRef` for a picked file that changes when its contents do: a revised lease saved over the old one is a
    /// new document, never the old text under the new file's name. The path alone cannot tell (2026-12-31).
    @concurrent
    public static func contentRef(for fileURL: URL) async throws -> String {
        let digest = try await offCallerActor { try SHA256.hash(data: Data(contentsOf: fileURL, options: .mappedIfSafe)) }
        return "sha256:" + digest.map { String(format: "%02x", $0) }.joined()
    }

    /// Runs a blocking read off the caller's actor: the seam the test drives from the main actor.
    @concurrent
    static func offCallerActor<T: Sendable>(_ read: @Sendable () throws -> T) async throws -> T {
        try read()
    }
}
