//
//  SQLiteVectorSearch.swift
//  M1K3Knowledge
//
//  Shared two-phase GRDB vector KNN helpers for KnowledgeStore and MemoryStore:
//  Phase 1 streams `(id, embedding)` rows via SQLite cursor and scores blobs
//  zero-copy; Phase 2 batch-hydrates full rows only for winning IDs.
//
//  Prior: Unknown

import Foundation
import GRDB

public enum SQLiteVectorSearch {
    /// IDs bound per SQL `IN (...)` statement, well under SQLite's variable limit.
    public static let maxBoundIDs = 500

    public static func batches(of values: [String]) -> [[String]] {
        guard !values.isEmpty else { return [] }
        return stride(from: 0, to: values.count, by: maxBoundIDs).map {
            Array(values[$0 ..< min($0 + maxBoundIDs, values.count)])
        }
    }

    public static func holes(_ count: Int) -> String {
        guard count > 0 else { return "" }
        return Array(repeating: "?", count: count).joined(separator: ", ")
    }

    /// Streams `(idColumn, embeddingColumn)` rows from `sql` and returns up to
    /// `limit` winning `(id, similarity)` pairs ordered descending by similarity.
    public static func topIDs(
        _ db: Database,
        sql: String,
        arguments: StatementArguments = StatementArguments(),
        idColumn: String,
        embeddingColumn: String = "embedding",
        queryVector: [Float],
        limit: Int
    ) throws -> [(id: String, similarity: Float)] {
        guard limit > 0 else { return [] }
        let prepared = VectorMath.PreparedQuery(queryVector)
        let cursor = try Row.fetchCursor(db, sql: sql, arguments: arguments)
        var scored: [(id: String, similarity: Float)] = []
        while let row = try cursor.next() {
            guard let id: String = row[idColumn],
                  let blob: Data = row[embeddingColumn]
            else { continue }
            let sim = VectorMath.cosineSimilarity(prepared, rawBlob: blob)
            guard sim.isFinite else { continue }
            scored.append((id, sim))
        }
        guard !scored.isEmpty else { return [] }
        scored.sort { $0.similarity > $1.similarity }
        return Array(scored.prefix(limit))
    }

    /// Fetch rows matching `ids` across SQLite-safe parameter batches.
    public static func fetchRowsByID(
        _ db: Database,
        ids: [String],
        query: (_ placeholders: String) -> String
    ) throws -> [Row] {
        var rows: [Row] = []
        for batch in batches(of: ids) {
            let fetched = try Row.fetchAll(
                db,
                sql: query(holes(batch.count)),
                arguments: StatementArguments(batch)
            )
            rows.append(contentsOf: fetched)
        }
        return rows
    }
}
