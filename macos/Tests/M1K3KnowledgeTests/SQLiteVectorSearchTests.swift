//
//  SQLiteVectorSearchTests.swift
//  M1K3KnowledgeTests
//
//  Direct contract tests for shared two-phase GRDB vector KNN helpers:
//  parameter batching, placeholder rendering, zero-copy cursor scoring,
//  and batch hydration over SQLite's bind-variable batch boundary.
//
//  Prior: Unknown

import Foundation
import GRDB
@testable import M1K3Knowledge
import Testing

struct SQLiteVectorSearchTests {
    @Test("batches and holes split IDs under SQLite's variable limit")
    func batchesAndHoles() {
        #expect(SQLiteVectorSearch.batches(of: []).isEmpty)
        #expect(SQLiteVectorSearch.holes(0).isEmpty)
        #expect(SQLiteVectorSearch.holes(3) == "?, ?, ?")

        let ids = (0 ..< 1005).map(String.init)
        let batches = SQLiteVectorSearch.batches(of: ids)
        #expect(batches.map(\.count) == [500, 500, 5])
        #expect(batches.flatMap { $0 } == ids)
    }

    @Test("topIDs scores blobs via cursor and fetchRowsByID hydrates across >500 IDs")
    func topIDsAndBatchFetch() throws {
        let queue = try DatabaseQueue()
        try queue.write { db in
            try db.execute(sql: "CREATE TABLE items (id TEXT PRIMARY KEY, label TEXT NOT NULL, vec BLOB NOT NULL)")
            for idx in 0 ..< 510 {
                let id = String(format: "%04d", idx)
                let vec: [Float] = [1.0 - Float(idx) * 0.001, Float(idx) * 0.001]
                try db.execute(
                    sql: "INSERT INTO items (id, label, vec) VALUES (?, ?, ?)",
                    arguments: [id, "item-\(idx)", VectorMath.serialize(vec)]
                )
            }
        }

        let (winners, labels) = try queue.read { db in
            let zero = try SQLiteVectorSearch.topIDs(
                db, sql: "SELECT id, vec FROM items", idColumn: "id", embeddingColumn: "vec",
                queryVector: [1, 0], limit: 0
            )
            #expect(zero.isEmpty)

            let top = try SQLiteVectorSearch.topIDs(
                db, sql: "SELECT id, vec FROM items", idColumn: "id", embeddingColumn: "vec",
                queryVector: [1, 0], limit: 505
            )
            let rows = try SQLiteVectorSearch.fetchRowsByID(db, ids: top.map(\.id)) { placeholders in
                "SELECT id, label FROM items WHERE id IN (\(placeholders))"
            }
            let byID = Dictionary(uniqueKeysWithValues: rows.map { ($0["id"] as String, $0["label"] as String) })
            return (top, top.compactMap { byID[$0.id] })
        }

        #expect(winners.count == 505)
        #expect(labels.count == 505)
        #expect(winners[0].id == "0000")
        #expect(labels[0] == "item-0")
        #expect(winners[0].similarity >= winners[504].similarity)
    }
}
