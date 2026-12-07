package app.m1k3.ai.assistant.memory

import app.m1k3.ai.assistant.database.MaDatabase
import app.m1k3.ai.domain.memory.KeptMemory
import app.m1k3.ai.domain.memory.MemoryBook
import kotlin.random.Random
import kotlin.time.Clock

/**
 * The memories the person asked for, in the phone's own (SQLCipher) database, one book per
 * project. The person's is "default"; an eval run has a project of its own, so what a run seeds
 * and clears is never theirs.
 *
 * It writes to the `MemoryMetadata` table that was built for memories made from embeddings and
 * never filled: no migration is needed, and the Memories screen already read it. The columns
 * that path wanted are given plain values: a kept memory is one whole line ([KeptMemory]), with
 * no chunk, no vector and no message behind it. `message_id` names no message (a memory typed on
 * the Memories screen has none); the table's foreign keys are declared and not enforced on the
 * phone, which this relies on.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-07, Confidence 0.8 (SqlMemoryBookTest).
 * Prior: none (new file).
 * Open: if foreign keys are ever switched on, this needs a table of its own (a migration).
 */
class SqlMemoryBook(
    private val database: MaDatabase,
    private val projectId: String,
    private val now: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) : MemoryBook {
    private val queries get() = database.memoryMetadataQueries

    override fun all(): List<KeptMemory> =
        queries.getKeptForProject(projectId).executeAsList().map { KeptMemory(id = it.id, text = it.content, savedAt = it.created_at) }

    override fun keep(text: String): MemoryBook.Kept? {
        val clean = KeptMemory.clean(text) ?: return null
        // The look for a twin and the insert are one step: two taps on Add must not both find none.
        return database.transactionWithResult {
            all().firstOrNull { KeptMemory.same(it.text, clean) }?.let { return@transactionWithResult MemoryBook.Kept(it, alreadyKept = true) }
            val at = now()
            val memory = KeptMemory(id = "kept_${at}_${Random.nextLong().toULong().toString(16)}", text = clean, savedAt = at)
            queries.insertMemory(
                id = memory.id,
                message_id = NO_MESSAGE,
                project_id = projectId,
                content = memory.text,
                importance = 1.0,
                created_at = memory.savedAt,
                chunk_index = 0,
                chunk_total = 1,
                chunk_tokens = null,
                embedding_id = "",
                embedding_model = NO_EMBEDDING,
                access_count = 0,
                last_accessed_at = null,
                decay_factor = 1.0,
                is_pinned = 0,
            )
            MemoryBook.Kept(memory, alreadyKept = false)
        }
    }

    override fun forget(id: String) {
        queries.deleteMemoryInProject(id, projectId)
    }

    /** Empties this project's book. For an eval run's own project; nothing in the app calls it for the person's. */
    fun forgetAll() {
        queries.deleteMemoriesForProject(projectId)
    }

    private companion object {
        /** A kept memory came from the person's say-so, not from a stored message. */
        const val NO_MESSAGE = "kept"

        /** No vector stands behind a kept memory. */
        const val NO_EMBEDDING = "none"
    }
}
