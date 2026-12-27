//
//  KnowledgeStoreTests.swift
//  M1K3KnowledgeTests
//
//  End-to-end of the knowledge-core mechanism against an in-memory store and a
//  deterministic hashing embedder: ingest → embed → FTS / vector / hybrid
//  search returns it. Swapping the embedder for the real MLX one (Phase 1b)
//  changes the vectors, not this contract.
//
//  Signed: Kev + claude-opus-4-8, 2026-06-06, Confidence 0.85, Prior: Unknown

import Foundation
@testable import M1K3Knowledge
import Testing

// The deterministic embedder used to live here as a private fixture; it's now a
// first-class fallback in the library (`HashingEmbeddingService`), reused below.

// MARK: - Fixture

private struct Fixture {
    let store: KnowledgeStore
    let embedder = HashingEmbeddingService()
    let docID = UUID()

    /// Three chunks with distinct vocabularies so search has something to rank.
    static let chunkTexts = [
        "The hydraulic seal on the conveyor failed under load.",
        "Quarterly revenue grew after the new pricing model shipped.",
        "Operators should wear gloves near the press at all times.",
    ]

    init() throws {
        store = try KnowledgeStore()
    }

    func ingest() async throws {
        let item = KnowledgeItem(id: docID, kind: .document, title: "Plant Notes", sourceRef: "sha:abc")
        let chunks = Self.chunkTexts.enumerated().map { idx, text in
            KnowledgeChunk(itemID: docID, ordinal: idx, content: text)
        }
        let embeddings = try await embedder.embedBatch(Self.chunkTexts)
        try store.index(item: item, chunks: chunks, embeddings: embeddings)
    }
}

// MARK: - Tests

struct KnowledgeStoreTests {
    @Test("ingest persists the item and its chunks")
    func ingestCounts() async throws {
        let f = try Fixture()
        try await f.ingest()
        #expect(try f.store.itemCount() == 1)
        #expect(try f.store.chunkCount() == 3)
    }

    @Test("FTS finds the chunk containing a query word")
    func ftsFindsWord() async throws {
        let f = try Fixture()
        try await f.ingest()
        let hits = try f.store.searchFTS(query: "hydraulic")
        #expect(hits.count == 1)
        #expect(hits.first?.content.contains("hydraulic") == true)
        #expect(hits.first?.itemTitle == "Plant Notes")
    }

    @Test("FTS sanitisation neutralises operator characters")
    func ftsSanitises() async throws {
        let f = try Fixture()
        try await f.ingest()
        // Bare FTS5 would choke on the colon / asterisk; sanitiser quotes tokens.
        let hits = try f.store.searchFTS(query: "gloves: press*")
        #expect(hits.contains { $0.content.contains("gloves") })
    }

    @Test("vector search ranks the chunk sharing query words highest")
    func vectorRanks() async throws {
        let f = try Fixture()
        try await f.ingest()
        let q = try await f.embedder.embed("hydraulic seal load")
        let hits = try f.store.searchVector(queryVector: q)
        #expect(hits.first?.content.contains("hydraulic") == true)
        // similarity is populated and ordered descending
        #expect(hits.first?.similarity != nil)
        if hits.count >= 2 {
            #expect((hits[0].similarity ?? 0) >= (hits[1].similarity ?? 0))
        }
    }

    @Test("hybrid search fuses FTS + vector and returns the relevant chunk first")
    func hybridFuses() async throws {
        let f = try Fixture()
        try await f.ingest()
        let q = try await f.embedder.embed("revenue pricing")
        let hits = try f.store.searchHybrid(query: "revenue pricing", queryVector: q)
        #expect(!hits.isEmpty)
        #expect(hits.first?.content.contains("revenue") == true)
    }

    @Test("hybrid hits carry the vector similarity for relevance gating")
    func hybridCarriesSimilarity() async throws {
        let f = try Fixture()
        try await f.ingest()
        let q = try await f.embedder.embed("hydraulic seal load")
        let hits = try f.store.searchHybrid(query: "hydraulic seal", queryVector: q)
        // The top hit scored in BOTH signals; RRF keeps the FTS instance, so
        // the similarity must be backfilled from the vector ranking.
        let top = try #require(hits.first)
        #expect(top.similarity != nil)
        #expect(top.rrfScore != nil)
    }

    @Test("text-only index (no embeddings) still serves FTS")
    func textOnly() throws {
        let store = try KnowledgeStore()
        let id = UUID()
        let item = KnowledgeItem(id: id, kind: .note, title: "Note")
        let chunk = KnowledgeChunk(itemID: id, ordinal: 0, content: "remember the milk")
        try store.index(item: item, chunks: [chunk], embeddings: nil)
        #expect(try store.searchFTS(query: "milk").count == 1)
        #expect(try store.searchVector(queryVector: [0, 0, 0]).isEmpty)
    }

    @Test("sourceRef dedupe locates a previously indexed item")
    func sourceRefDedupe() async throws {
        let f = try Fixture()
        try await f.ingest()
        #expect(try f.store.itemID(forSourceRef: "sha:abc") == f.docID)
        #expect(try f.store.itemID(forSourceRef: "sha:missing") == nil)
    }

    @Test("delete removes the item, its chunks, and its search rows")
    func deleteCascades() async throws {
        let f = try Fixture()
        try await f.ingest()
        #expect(try f.store.deleteItem(id: f.docID) == true)
        #expect(try f.store.itemCount() == 0)
        #expect(try f.store.chunkCount() == 0)
        #expect(try f.store.searchFTS(query: "hydraulic").isEmpty)
        #expect(try f.store.searchVector(queryVector: [1, 1, 1]).isEmpty)
        // deleting again is a no-op
        #expect(try f.store.deleteItem(id: f.docID) == false)
    }

    @Test("embedding count must match chunk count")
    func embeddingMismatchThrows() throws {
        let store = try KnowledgeStore()
        let id = UUID()
        let item = KnowledgeItem(id: id, kind: .note, title: "X")
        let chunks = [KnowledgeChunk(itemID: id, ordinal: 0, content: "a")]
        #expect(throws: KnowledgeStoreError.embeddingCountMismatch(chunks: 1, embeddings: 2)) {
            try store.index(item: item, chunks: chunks, embeddings: [[1], [2]])
        }
    }

    @Test("setEmbedding backfills, making a text-only chunk vector-searchable")
    func backfillEmbedding() async throws {
        let store = try KnowledgeStore()
        let embedder = HashingEmbeddingService()
        let id = UUID()
        let chunk = KnowledgeChunk(itemID: id, ordinal: 0, content: "conveyor belt motor")
        try store.index(
            item: KnowledgeItem(id: id, kind: .document, title: "M"),
            chunks: [chunk],
            embeddings: nil
        )
        #expect(try store.searchVector(queryVector: [1]).isEmpty)
        let vec = try await embedder.embed("conveyor belt motor")
        try store.setEmbedding(chunkID: chunk.id, itemID: id, vector: vec)
        let hits = try store.searchVector(queryVector: vec)
        #expect(hits.first?.chunkID == chunk.id)
    }

    // MARK: - FTS relaxation (live repro 2026-07-02: a stored memory was listed

    // but invisible to a natural multi-term search — FTS5's implicit AND demands
    // every token in one chunk, so long queries starve retrieval to zero)

    @Test("over-constrained multi-term query falls back to best-coverage ranking")
    func overConstrainedQueryRelaxes() async throws {
        let f = try Fixture()
        try await f.ingest()
        // "milestone" appears in no chunk → strict AND is zero; the relaxed
        // fallback must still surface the chunk covering most query terms.
        let hits = try f.store.searchFTS(query: "hydraulic seal milestone conveyor failed")
        #expect(hits.isEmpty == false)
        #expect(hits.first?.content.contains("hydraulic") == true)
    }

    @Test("relaxation never fires when the strict AND query has hits")
    func strictAndPrecisionPreserved() async throws {
        let f = try Fixture()
        try await f.ingest()
        // Both terms live in chunk 1 → strict AND matches exactly one chunk; the
        // OR fallback (which would also match the pricing/gloves chunks on
        // neither term) must not run.
        let hits = try f.store.searchFTS(query: "hydraulic conveyor")
        #expect(hits.count == 1)
        #expect(hits.first?.content.contains("hydraulic") == true)
    }

    @Test("query with no matching terms stays empty even after relaxation")
    func garbageQueryStaysEmpty() async throws {
        let f = try Fixture()
        try await f.ingest()
        #expect(try f.store.searchFTS(query: "xyzzy plugh zork").isEmpty)
    }

    // MARK: - Hybrid similarity backfill (live repro 2026-07-02, round 2: the

    // Golden Gate memory reached the fused set via FTS but missed the vector
    // top-K, so searchHybrid returned it with similarity == nil — and the
    // grounding gate drops nil-similarity hits unjudged, even though the
    // chunk's embedding was one DB read away)

    @Test("an FTS-lane hit outside the vector top-K gets its similarity stamped from the stored embedding")
    func hybridBackfillsSimilarityFromStore() async throws {
        let store = try KnowledgeStore()
        let embedder = HashingEmbeddingService()

        // 12 fillers share the decoy vocabulary, so they own the vector top-10
        // (limit 5 → limit*2 candidates); the target chunk's vocabulary is
        // disjoint, so it can only arrive via the FTS lane.
        let fillerID = UUID()
        let fillerTexts = (0 ..< 12).map { "orchard apple harvest ladder crate number \($0)" }
        let fillerChunks = fillerTexts.enumerated().map { idx, text in
            KnowledgeChunk(itemID: fillerID, ordinal: idx, content: text)
        }
        try store.index(
            item: KnowledgeItem(id: fillerID, kind: .document, title: "Orchard"),
            chunks: fillerChunks,
            embeddings: await embedder.embedBatch(fillerTexts)
        )
        let targetID = UUID()
        let targetText = "zephyrblade calibration ritual for the brass gyroscope"
        let target = KnowledgeChunk(itemID: targetID, ordinal: 0, content: targetText)
        try store.index(
            item: KnowledgeItem(id: targetID, kind: .memory, title: "Zephyrblade"),
            chunks: [target],
            embeddings: await embedder.embedBatch([targetText])
        )

        let queryVector = try await embedder.embed("orchard apple harvest ladder crate")
        let hits = try store.searchHybrid(query: "zephyrblade", queryVector: queryVector, limit: 5)

        let hit = try #require(hits.first { $0.chunkID == target.id })
        let similarity = try #require(hit.similarity, "FTS-lane hit must be judged on its stored embedding, not returned unscored")
        // The stamp must be the TRUE cosine against the stored embedding.
        let expected = try VectorMath.cosineSimilarity(queryVector, await embedder.embed(targetText))
        #expect(abs(similarity - expected) < 0.0001)
    }

    @Test("vector search hydrates >500 winners across SQLite bind batches and filters kinds")
    func vectorSearchBatchesAndZeroLimit() throws {
        let store = try KnowledgeStore()
        let itemID = UUID()
        let hiddenID = UUID()
        let chunks = (0 ..< 520).map { idx in
            KnowledgeChunk(itemID: itemID, ordinal: idx, content: "chunk \(idx)")
        }
        let vectors = (0 ..< 520).map { idx -> [Float] in
            [1.0 - Float(idx) * 0.001, Float(idx) * 0.001]
        }
        try store.index(
            item: KnowledgeItem(id: itemID, kind: .document, title: "Large"),
            chunks: chunks,
            embeddings: vectors
        )
        try store.index(
            item: KnowledgeItem(id: hiddenID, kind: .quarantined, title: "Hidden"),
            chunks: [KnowledgeChunk(itemID: hiddenID, ordinal: 0, content: "secret")],
            embeddings: [[1.0, 0.0]]
        )

        #expect(try store.searchVector(queryVector: [1, 0], limit: 0).isEmpty)
        let hits = try store.searchVector(queryVector: [1, 0], limit: 515)
        #expect(hits.count == 515)
        #expect(hits.allSatisfy { $0.kind == .document })
        #expect(hits.first?.content == "chunk 0")
        #expect((hits[0].similarity ?? 0) >= (hits[514].similarity ?? 0))

        // Explicit empty kinds set matches FTS behaviour: nothing returned.
        #expect(try store.searchVector(queryVector: [1, 0], limit: 10, kinds: []).isEmpty)
    }

    // MATCH-string construction is pinned in FTSQueryTests (shared policy).
}
