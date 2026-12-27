//
//  ChatHistoryStore.swift
//  M1K3Chat
//
//  Multi-conversation chat persistence: GRDB, blob-per-conversation (the
//  GRDBCallPersistence idiom — ChatSession already saves the whole message
//  array once per completed turn, conversations are small, and the UI never
//  queries individual messages). Plaintext columns are exactly what the
//  history drawer lists without decoding payloads: title + timestamps.
//
//  Signed: Kev + claude-fable-5, 2026-06-11, Confidence 0.9 (round-trips,
//  upsert, ordering, file persistence all test-pinned).
//  Prior: GRDBCallPersistence idiom (Kev + claude-opus-4-8).
//  Review: Kev + claude-fable-5, 2026-07-16, Confidence 0.85 (concurrency deep
//  pass, finding 25/30) — added `saveAsync` to the ChatHistoryPersisting seam
//  for the per-turn hot path (ChatSession is @MainActor). GRDBChatHistoryStore
//  implements it with a native `dbQueue.write { }` so the O(conversation) encode
//  + write run on the DB's writer queue, off the MainActor; a protocol default
//  hops the sync `save` off-caller for the non-GRDB conformers. `save` and
//  `saveAsync` share one private `upsert` body so their SQL can't drift.
//  Review: Kev + claude-opus-5.5, 2026-10-12 — `list()` reads titles through `TitleSanitizer.listed`: a pre-fix
//  "<think>Thinking Process" title lists as untitled (and is retitled at the next exchange); no row is rewritten,
//  so there is no migration. Confidence 0.9.
//  Review: Kev + claude-opus-5-5, 2026-10-13 — `deleteAllFeedback()`: the user's Clear ratings now that the phone
//  shows them (no default, like recordFeedback). Confidence 0.9 (PhoneAnswerActionsTests).
//
//  Review: Kev + claude-opus-5-5, 2026-10-17 — the watermark doc: it also covers turns skipped because memory
//  capture was off, and ChatSession never moves it backwards. Docs only.

import Foundation
import GRDB

/// What the history drawer shows per conversation — no message payloads.
public struct ConversationSummary: Identifiable, Sendable, Equatable {
    public let id: UUID
    /// nil until auto-titled; the UI shows "New chat".
    public let title: String?
    public let createdAt: Date
    public let updatedAt: Date

    public init(id: UUID, title: String?, createdAt: Date, updatedAt: Date) {
        self.id = id
        self.title = title
        self.createdAt = createdAt
        self.updatedAt = updatedAt
    }
}

/// The seam ChatSession persists through — in-memory fakes keep session tests
/// store-free; GRDBChatHistoryStore is the production conformer.
public protocol ChatHistoryPersisting: Sendable {
    /// Summaries ordered by recency (updatedAt DESC).
    func list() throws -> [ConversationSummary]
    /// nil when the conversation doesn't exist (≠ an existing empty one).
    func loadMessages(id: UUID) throws -> [ChatMessage]?
    /// Upsert: a new id creates the row (createdAt = updatedAt); an existing
    /// id replaces the payload and advances updatedAt, preserving createdAt.
    /// Synchronous — kept for the one-time launch migration (`TranscriptMigrator`
    /// inside `AppEnvironment`'s SYNCHRONOUS init) and the direct store tests.
    func save(id: UUID, messages: [ChatMessage], updatedAt: Date) throws
    /// Off-the-caller-actor upsert for the per-turn hot path (ChatSession is
    /// `@MainActor` — the O(conversation) encode + write must not land on it).
    /// Default hops the synchronous `save` onto a utility task; a store with a
    /// native async writer (GRDBChatHistoryStore → GRDB's `dbQueue.write { }`)
    /// overrides this so it suspends on the DB's own queue instead of parking a
    /// cooperative-pool thread. Same upsert semantics as `save`.
    func saveAsync(id: UUID, messages: [ChatMessage], updatedAt: Date) async throws
    /// No-op for unknown ids — titling races conversation deletion.
    func setTitle(id: UUID, title: String) throws
    @discardableResult
    func delete(id: UUID) throws -> Bool
    /// How many leading transcript messages the memory distiller has already
    /// processed, or skipped on purpose because memory capture was off
    /// (0 = never distilled; unknown id reads 0). NO protocol
    /// default on purpose: a silent no-op conformer would invisibly break
    /// double-distill protection.
    func distilledWatermark(id: UUID) throws -> Int
    /// Advance the watermark after a successful distillation, or past turns
    /// exchanged with capture off. ChatSession never moves it backwards. No-op for
    /// unknown ids (the setTitle precedent — distillation races deletion).
    func setDistilledWatermark(id: UUID, count: Int) throws
    /// Record (or replace) the feedback on one answer. NO protocol default —
    /// a silent no-op conformer would invisibly drop the curation data this
    /// exists to capture (the distilledWatermark precedent).
    func recordFeedback(_ feedback: AnswerFeedback) throws
    /// The verdicts for a conversation's rated answers, so the UI can show the
    /// filled thumb on reload. messageID → verdict.
    func feedbackVerdicts(conversationID: UUID) throws -> [UUID: FeedbackVerdict]
    /// The saved notes for a conversation's rated answers, so re-opening the
    /// comment field PREFILLS the existing note (never silently wiping it).
    /// messageID → comment (only rows that have one).
    func feedbackComments(conversationID: UUID) throws -> [UUID: String]
    /// Every feedback row, newest first — the export/inspection read.
    func allFeedback() throws -> [AnswerFeedback]
    /// Delete every feedback row: the user's Clear ratings (iOS Settings). NO default, for the
    /// recordFeedback reason: a silent no-op conformer would claim a delete it never did.
    func deleteAllFeedback() throws
}

public extension ChatHistoryPersisting {
    /// Default `saveAsync`: run the synchronous `save` on a detached utility task
    /// so it never executes on the caller's actor (the MainActor, for ChatSession).
    /// Awaited by the caller, so ordering and post-write invariants are preserved.
    /// GRDBChatHistoryStore overrides this with a native async DB write; this
    /// default keeps every other conformer (the in-memory test fakes, any future
    /// non-GRDB store) honestly off-main without each re-implementing the hop.
    func saveAsync(id: UUID, messages: [ChatMessage], updatedAt: Date) async throws {
        try await Task.detached(priority: .utility) {
            try self.save(id: id, messages: messages, updatedAt: updatedAt)
        }.value
    }
}

/// `@unchecked Sendable`: `dbWriter` is set once in init; GRDB's
/// `DatabasePool` (file-backed WAL) and `DatabaseQueue` (in-memory) are
/// internally thread-safe across readers and writers by the library's contract.
public final class GRDBChatHistoryStore: ChatHistoryPersisting, @unchecked Sendable {
    private let dbWriter: any DatabaseWriter

    /// - Parameter path: file path (opened via WAL `DatabasePool` for non-blocking
    ///   concurrent reads), or nil for an in-memory `DatabaseQueue` (tests).
    public init(path: String? = nil) throws {
        dbWriter = try path.map { try DatabasePool(path: $0) } ?? DatabaseQueue()
        try migrate()
    }

    private func migrate() throws {
        var migrator = DatabaseMigrator()
        migrator.registerMigration("v1") { db in
            try db.create(table: "conversations") { table in
                table.column("id", .text).primaryKey()
                table.column("title", .text) // NULL until auto-titled
                table.column("created_at", .double).notNull()
                table.column("updated_at", .double).notNull().indexed()
                table.column("payload", .blob).notNull() // JSONEncoder([ChatMessage])
            }
        }
        // Memory-distillation watermark: leading messages already distilled.
        // Per-conversation state lives here (not knowledge_meta) so it dies
        // with its row on delete. DEFAULT 0 = legacy conversations distill
        // their history once at first exit (bootstraps memory).
        migrator.registerMigration("v2-distilled") { db in
            try db.alter(table: "conversations") { table in
                table.add(column: "distilled_count", .integer).notNull().defaults(to: 0)
            }
        }
        // Per-answer feedback (good/bad + optional comment) — a SEPARATE table,
        // not the conversation blob, so it's queryable + exportable as curation
        // data. Keyed by the assistant message's UUID (one verdict per answer).
        // Self-contained: it carries the Q/A/tools/brain snapshot so a row
        // survives its conversation's deletion (no FK cascade on purpose).
        migrator.registerMigration("v3-feedback") { db in
            try db.create(table: "message_feedback") { table in
                table.column("message_id", .text).primaryKey()
                table.column("conversation_id", .text).notNull().indexed()
                table.column("verdict", .integer).notNull() // +1 good / -1 bad
                table.column("comment", .text) // NULL when none
                table.column("question", .text).notNull()
                table.column("answer", .text).notNull()
                table.column("tools_used", .text).notNull() // JSON [String]
                table.column("brain", .text).notNull()
                table.column("created_at", .double).notNull()
            }
        }
        try migrator.migrate(dbWriter)
    }

    public func list() throws -> [ConversationSummary] {
        try dbWriter.read { db in
            let rows = try Row.fetchAll(
                db, sql: "SELECT id, title, created_at, updated_at FROM conversations ORDER BY updated_at DESC"
            )
            return rows.compactMap { row in
                guard let id = UUID(uuidString: row["id"]) else { return nil }
                return ConversationSummary(
                    id: id,
                    // A title leaked from reasoning before the 2026-10-11 fix lists as untitled (TitleSanitizer.listed).
                    title: TitleSanitizer.listed(row["title"]),
                    createdAt: Date(timeIntervalSince1970: row["created_at"]),
                    updatedAt: Date(timeIntervalSince1970: row["updated_at"])
                )
            }
        }
    }

    public func loadMessages(id: UUID) throws -> [ChatMessage]? {
        try dbWriter.read { db in
            guard let row = try Row.fetchOne(
                db, sql: "SELECT payload FROM conversations WHERE id = ?", arguments: [id.uuidString]
            ) else { return nil }
            let payload: Data = row["payload"]
            return try JSONDecoder().decode([ChatMessage].self, from: payload)
        }
    }

    /// The single upsert body BOTH `save` (sync) and `saveAsync` (native async)
    /// run inside their `dbQueue.write`, so the SQL + arguments can't drift
    /// between the two paths (a future column added to one but not the other).
    /// The JSON encode lives HERE, inside the write closure, so `saveAsync`'s runs
    /// on GRDB's writer queue — off the calling MainActor (the point of 25/30).
    private static func upsert(
        _ db: Database, id: UUID, messages: [ChatMessage], updatedAt: Date
    ) throws {
        let payload = try JSONEncoder().encode(messages)
        try db.execute(
            sql: """
            INSERT INTO conversations (id, title, created_at, updated_at, payload)
            VALUES (?, NULL, ?, ?, ?)
            ON CONFLICT(id) DO UPDATE SET payload = excluded.payload, updated_at = excluded.updated_at
            """,
            arguments: [
                id.uuidString,
                updatedAt.timeIntervalSince1970,
                updatedAt.timeIntervalSince1970,
                payload,
            ]
        )
    }

    public func save(id: UUID, messages: [ChatMessage], updatedAt: Date) throws {
        try dbWriter.write { db in
            try Self.upsert(db, id: id, messages: messages, updatedAt: updatedAt)
        }
    }

    /// Native async override of `saveAsync`: GRDB's `dbWriter.write { }` suspends
    /// the caller on the DB's own writer queue (no parked cooperative-pool thread,
    /// unlike the protocol default), and the shared `upsert` — including the
    /// O(conversation) JSON encode — runs INSIDE the write closure, so it too
    /// executes off the calling MainActor. With file-backed `DatabasePool`,
    /// WAL snapshot readers (`list`) never stall behind an in-flight write.
    public func saveAsync(id: UUID, messages: [ChatMessage], updatedAt: Date) async throws {
        try await dbWriter.write { db in
            try Self.upsert(db, id: id, messages: messages, updatedAt: updatedAt)
        }
    }

    public func setTitle(id: UUID, title: String) throws {
        try dbWriter.write { db in
            try db.execute(
                sql: "UPDATE conversations SET title = ? WHERE id = ?",
                arguments: [title, id.uuidString]
            )
        }
    }

    @discardableResult
    public func delete(id: UUID) throws -> Bool {
        try dbWriter.write { db in
            try db.execute(sql: "DELETE FROM conversations WHERE id = ?", arguments: [id.uuidString])
            return db.changesCount > 0
        }
    }

    public func distilledWatermark(id: UUID) throws -> Int {
        try dbWriter.read { db in
            try Int.fetchOne(
                db,
                sql: "SELECT distilled_count FROM conversations WHERE id = ?",
                arguments: [id.uuidString]
            ) ?? 0
        }
    }

    public func setDistilledWatermark(id: UUID, count: Int) throws {
        try dbWriter.write { db in
            try db.execute(
                sql: "UPDATE conversations SET distilled_count = ? WHERE id = ?",
                arguments: [count, id.uuidString]
            )
        }
    }

    public func recordFeedback(_ feedback: AnswerFeedback) throws {
        let toolsJSON = String(
            decoding: (try? JSONEncoder().encode(feedback.toolsUsed)) ?? Data("[]".utf8), as: UTF8.self
        )
        try dbWriter.write { db in
            try db.execute(
                sql: """
                INSERT INTO message_feedback
                    (message_id, conversation_id, verdict, comment, question, answer, tools_used, brain, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(message_id) DO UPDATE SET
                    verdict = excluded.verdict, comment = excluded.comment,
                    question = excluded.question, answer = excluded.answer,
                    tools_used = excluded.tools_used, brain = excluded.brain,
                    created_at = excluded.created_at
                """,
                arguments: [
                    feedback.messageID.uuidString,
                    feedback.conversationID.uuidString,
                    feedback.verdict.rawValue,
                    feedback.comment,
                    feedback.question,
                    feedback.answer,
                    toolsJSON,
                    feedback.brain,
                    feedback.createdAt.timeIntervalSince1970,
                ]
            )
        }
    }

    public func feedbackVerdicts(conversationID: UUID) throws -> [UUID: FeedbackVerdict] {
        try dbWriter.read { db in
            let rows = try Row.fetchAll(
                db,
                sql: "SELECT message_id, verdict FROM message_feedback WHERE conversation_id = ?",
                arguments: [conversationID.uuidString]
            )
            var result: [UUID: FeedbackVerdict] = [:]
            for row in rows {
                guard let id = UUID(uuidString: row["message_id"]),
                      let verdict = FeedbackVerdict(rawValue: row["verdict"])
                else { continue }
                result[id] = verdict
            }
            return result
        }
    }

    public func feedbackComments(conversationID: UUID) throws -> [UUID: String] {
        try dbWriter.read { db in
            let rows = try Row.fetchAll(
                db,
                sql: "SELECT message_id, comment FROM message_feedback WHERE conversation_id = ? AND comment IS NOT NULL",
                arguments: [conversationID.uuidString]
            )
            var result: [UUID: String] = [:]
            for row in rows {
                guard let id = UUID(uuidString: row["message_id"]),
                      let comment = row["comment"] as String? else { continue }
                result[id] = comment
            }
            return result
        }
    }

    public func deleteAllFeedback() throws {
        try dbWriter.write { db in try db.execute(sql: "DELETE FROM message_feedback") }
    }

    public func allFeedback() throws -> [AnswerFeedback] {
        try dbWriter.read { db in
            let rows = try Row.fetchAll(
                db, sql: "SELECT * FROM message_feedback ORDER BY created_at DESC"
            )
            return rows.compactMap { row -> AnswerFeedback? in
                guard let messageID = UUID(uuidString: row["message_id"]),
                      let conversationID = UUID(uuidString: row["conversation_id"]),
                      let verdict = FeedbackVerdict(rawValue: row["verdict"])
                else { return nil }
                let toolsData = Data((row["tools_used"] as String? ?? "[]").utf8)
                let tools = (try? JSONDecoder().decode([String].self, from: toolsData)) ?? []
                return AnswerFeedback(
                    messageID: messageID,
                    conversationID: conversationID,
                    verdict: verdict,
                    comment: row["comment"],
                    question: row["question"],
                    answer: row["answer"],
                    toolsUsed: tools,
                    brain: row["brain"],
                    createdAt: Date(timeIntervalSince1970: row["created_at"])
                )
            }
        }
    }
}
