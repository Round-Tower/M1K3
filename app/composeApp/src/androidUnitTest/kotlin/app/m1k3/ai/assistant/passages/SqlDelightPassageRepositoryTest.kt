package app.m1k3.ai.assistant.passages

import app.m1k3.ai.assistant.test.TestDatabaseFactory
import app.m1k3.ai.domain.passages.Passage
import app.m1k3.ai.domain.passages.Source
import app.m1k3.ai.domain.passages.SourceKind
import app.m1k3.ai.domain.passages.services.LinearScanVectorIndex
import app.m1k3.ai.domain.passages.services.PassageEmbedder
import app.m1k3.ai.domain.passages.services.VectorIndex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Integration tests for SqlDelightPassageRepository against an in-memory
 * JDBC SQLite database via TestDatabaseFactory.
 *
 * TDD: Phase 2 — storage impl for personal-knowledge passages.
 */
class SqlDelightPassageRepositoryTest {
    private lateinit var repository: SqlDelightPassageRepository

    @BeforeTest
    fun setUp() {
        val db = TestDatabaseFactory.createInMemoryDatabase()
        repository = SqlDelightPassageRepository(db, ioDispatcher = Dispatchers.Unconfined)
    }

    @AfterTest
    fun tearDown() { /* in-memory DB gc'd with driver */ }

    private fun source(
        id: String = "src-1",
        kind: SourceKind = SourceKind.TEXT,
        chunkCount: Int = 0,
        importedAt: Long = 1_700_000_000_000L,
    ) = Source(
        id = id,
        uri = "note:$id",
        kind = kind,
        title = "Source $id",
        byteSize = 128,
        chunkCount = chunkCount,
        importedAt = importedAt,
    )

    private fun passage(
        id: String,
        sourceId: String,
        sequence: Int,
        content: String,
        total: Int,
    ) = Passage(
        id = id,
        sourceId = sourceId,
        sequence = sequence,
        content = content,
        tokenCount = content.length / 4,
        totalPassagesInSource = total,
    )

    @Test
    fun `saveSource persists source and its passages atomically`() =
        runTest {
            val src = source(id = "src-a", chunkCount = 2)
            val passages =
                listOf(
                    passage("src-a_p0", "src-a", 0, "alpha beta gamma", 2),
                    passage("src-a_p1", "src-a", 1, "delta epsilon", 2),
                )

            val result = repository.saveSource(src, passages)

            assertTrue(result.isSuccess)
            assertEquals(src, repository.getSource("src-a"))
            assertEquals(passages, repository.getPassages("src-a"))
        }

    @Test
    fun `getSource returns null for missing id`() =
        runTest {
            assertNull(repository.getSource("nope"))
        }

    @Test
    fun `getAllSources orders by importedAt descending`() =
        runTest {
            repository.saveSource(source(id = "old", importedAt = 1_000L), emptyList())
            repository.saveSource(source(id = "new", importedAt = 3_000L), emptyList())
            repository.saveSource(source(id = "mid", importedAt = 2_000L), emptyList())

            val ids = repository.getAllSources().map(Source::id)

            assertEquals(listOf("new", "mid", "old"), ids)
        }

    @Test
    fun `deleteSource cascades to passages`() =
        runTest {
            val src = source(id = "src-d", chunkCount = 1)
            val p = passage("src-d_p0", "src-d", 0, "body", 1)
            repository.saveSource(src, listOf(p))

            val delete = repository.deleteSource("src-d")

            assertTrue(delete.isSuccess)
            assertNull(repository.getSource("src-d"))
            assertTrue(repository.getPassages("src-d").isEmpty())
        }

    @Test
    fun `deleteSource is idempotent for unknown id`() =
        runTest {
            val result = repository.deleteSource("never-existed")
            assertTrue(result.isSuccess)
        }

    @Test
    fun `getPassages for unknown source returns empty list`() =
        runTest {
            assertTrue(repository.getPassages("ghost").isEmpty())
        }

    @Test
    fun `getPassages orders by sequence ascending`() =
        runTest {
            val src = source(id = "src-ord", chunkCount = 3)
            val out =
                listOf(
                    passage("p2", "src-ord", 2, "third", 3),
                    passage("p0", "src-ord", 0, "first", 3),
                    passage("p1", "src-ord", 1, "second", 3),
                )
            repository.saveSource(src, out)

            val fetched = repository.getPassages("src-ord")

            assertEquals(listOf(0, 1, 2), fetched.map(Passage::sequence))
        }

    @Test
    fun `searchPassages returns keyword matches up to limit`() =
        runTest {
            repository.saveSource(
                source(id = "src-s", chunkCount = 3),
                listOf(
                    passage("s0", "src-s", 0, "Kotlin is a language", 3),
                    passage("s1", "src-s", 1, "Java is also a language", 3),
                    passage("s2", "src-s", 2, "cats are cool", 3),
                ),
            )

            val kotlin = repository.searchPassages("Kotlin", 5)
            val language = repository.searchPassages("language", 1)
            val nothing = repository.searchPassages("nonexistent", 5)

            assertEquals(1, kotlin.size)
            assertEquals("s0", kotlin.first().id)
            assertEquals(1, language.size, "Limit must cap results")
            assertTrue(nothing.isEmpty())
        }

    @Test
    fun `searchPassages short-circuits on blank query and non-positive limit`() =
        runTest {
            repository.saveSource(
                source(id = "src-sc", chunkCount = 1),
                listOf(passage("sc0", "src-sc", 0, "anything", 1)),
            )

            assertTrue(repository.searchPassages("  ", 3).isEmpty())
            assertTrue(repository.searchPassages("anything", 0).isEmpty())
            assertTrue(repository.searchPassages("anything", -1).isEmpty())
        }

    @Test
    fun `saveSource with no passages persists source-only row`() =
        runTest {
            val src = source(id = "src-empty", chunkCount = 0)

            val result = repository.saveSource(src, emptyList())

            assertTrue(result.isSuccess)
            assertNotNull(repository.getSource("src-empty"))
            assertTrue(repository.getPassages("src-empty").isEmpty())
        }

    // ===== Embedding path =====

    /**
     * Deterministic stub. Maps a fixed set of texts to hand-picked 3-d vectors
     * so cosine ranking is predictable.
     */
    private class StubEmbedder(
        override val modelId: String = "stub-v1",
        private val vectors: Map<String, FloatArray> = emptyMap(),
        private val failOnTexts: Set<String> = emptySet(),
        /** What a QUESTION embeds to, when that differs from the same words as a passage. */
        private val queryVectors: Map<String, FloatArray> = emptyMap(),
    ) : PassageEmbedder {
        override val dimension: Int = 3
        val questions = mutableListOf<String>()

        /** Every passage this was asked to embed, in order. */
        val embedded = mutableListOf<String>()

        /** Run inside each passage embed, before it answers: a test's way to make something happen meanwhile. */
        var meanwhile: suspend (String) -> Unit = {}

        override suspend fun embed(text: String): FloatArray? {
            embedded += text
            meanwhile(text)
            if (text in failOnTexts) return null
            return vectors[text] ?: floatArrayOf(0f, 0f, 0f)
        }

        override suspend fun embedQuery(text: String): FloatArray? {
            questions += text
            return queryVectors[text] ?: embed(text)
        }
    }

    private fun chunk(
        sourceId: String,
        sequence: Int,
        content: String,
        total: Int,
    ) = passage("${sourceId}_$sequence", sourceId, sequence, content, total)

    /** These tests are about ranking and fallback, on a stub's cosines: any cosine above zero passes. */
    private val anyNearness: (String) -> Float = { 0f }

    // ===== Notes saved before the embedder's file was on the phone =====

    @Test
    fun `notes saved with no embedder file get their vectors when it arrives, and are then found by meaning`() =
        runTest {
            val note = "Tomatoes go on the south wall."
            val asked = "which wall are the tomato plants for"
            val vectors = mapOf(note to floatArrayOf(1f, 0f, 0f), asked to floatArrayOf(1f, 0f, 0f))
            for (index in listOf<VectorIndex?>(null, LinearScanVectorIndex())) {
                val db = TestDatabaseFactory.createInMemoryDatabase()
                // The file is not here: every embed gives nothing, as an engine that will not load does.
                val before = SqlDelightPassageRepository(db, StubEmbedder(failOnTexts = setOf(note, asked)), index, Dispatchers.Unconfined, anyNearness)
                before.saveSource(source(id = "garden", chunkCount = 1), listOf(chunk("garden", 0, note, 1)))
                assertTrue(before.searchPassages(asked, 3).isEmpty(), "no vector and no shared phrase: not found yet")

                val after = SqlDelightPassageRepository(db, StubEmbedder(vectors = vectors), index, Dispatchers.Unconfined, anyNearness)
                assertEquals(1, after.embedMissing())
                assertEquals(listOf(note), after.searchPassages(asked, 3).map { it.content }, "index: $index")
                assertEquals(0, after.embedMissing(), "a second run has nothing left to do")
            }
        }

    @Test
    fun `a note that will not embed is left for another day and the rest are still done`() =
        runTest {
            val stuck = "This one will not embed."
            val fine = "The bike is a Trek."
            val db = TestDatabaseFactory.createInMemoryDatabase()
            SqlDelightPassageRepository(db, ioDispatcher = Dispatchers.Unconfined)
                .saveSource(source(id = "notes", chunkCount = 2), listOf(chunk("notes", 0, stuck, 2), chunk("notes", 1, fine, 2)))
            val embedder = StubEmbedder(vectors = mapOf(fine to floatArrayOf(1f, 0f, 0f)), failOnTexts = setOf(stuck))
            val repo = SqlDelightPassageRepository(db, embedder, null, Dispatchers.Unconfined, anyNearness)
            assertEquals(1, repo.embedMissing())
            assertEquals(listOf(stuck, fine), embedder.embedded, "each is tried once in a run, the stuck one included")
            assertEquals(0, repo.embedMissing(), "the next run gives nothing new")
            assertEquals(listOf(stuck, fine, stuck), embedder.embedded, "and tries only the one still missing, once")
        }

    @Test
    fun `a note given its vector after the index was warmed is found without a restart`() =
        runTest {
            val old = "The bike is a Trek."
            val late = "Tomatoes go on the south wall."
            val asked = "which wall are the tomato plants for"
            val db = TestDatabaseFactory.createInMemoryDatabase()
            val vectors = mapOf(old to floatArrayOf(0f, 1f, 0f), late to floatArrayOf(1f, 0f, 0f), asked to floatArrayOf(1f, 0f, 0f))
            // One note has its vector; one was saved while the file was away.
            SqlDelightPassageRepository(db, StubEmbedder(vectors = vectors), null, Dispatchers.Unconfined, anyNearness)
                .saveSource(source(id = "bike", chunkCount = 1), listOf(chunk("bike", 0, old, 1)))
            SqlDelightPassageRepository(db, ioDispatcher = Dispatchers.Unconfined)
                .saveSource(source(id = "garden", chunkCount = 1), listOf(chunk("garden", 0, late, 1)))

            val repo = SqlDelightPassageRepository(db, StubEmbedder(vectors = vectors), LinearScanVectorIndex(), Dispatchers.Unconfined) { 0.5f }
            assertTrue(repo.searchPassages(asked, 3).isEmpty(), "the search warms the index, and the late note is not in it yet")
            assertEquals(1, repo.embedMissing())
            assertEquals(listOf(late), repo.searchPassages(asked, 3).map { it.content }, "added to the warmed index, not only to the table")
        }

    @Test
    fun `a note deleted while the vectors are being given is not put back, and is not counted`() =
        runTest {
            val gone = "The spare key is under the blue pot."
            val kept = "The bike is a Trek."
            val db = TestDatabaseFactory.createInMemoryDatabase()
            SqlDelightPassageRepository(db, ioDispatcher = Dispatchers.Unconfined).apply {
                saveSource(source(id = "shed", chunkCount = 1), listOf(chunk("shed", 0, gone, 1)))
                saveSource(source(id = "bike", chunkCount = 1), listOf(chunk("bike", 0, kept, 1)))
            }
            val index = LinearScanVectorIndex()
            val embedder = StubEmbedder(vectors = mapOf(gone to floatArrayOf(1f, 0f, 0f), kept to floatArrayOf(0f, 1f, 0f), "where is the key" to floatArrayOf(1f, 0f, 0f)))
            val repo = SqlDelightPassageRepository(db, embedder, index, Dispatchers.Unconfined, anyNearness)
            // The person deletes the shed note while its vector is being worked out.
            embedder.meanwhile = { text -> if (text == gone) repo.deleteSource("shed") }

            assertEquals(1, repo.embedMissing(), "only the note that is still there")
            assertEquals(0, index.search(floatArrayOf(1f, 0f, 0f), embedder.modelId, 3).count { it.id == "shed_0" }, "no ghost in the index")
            assertTrue(repo.searchPassages("where is the key", 3).none { it.content == gone })
        }

    @Test
    fun `an index hit whose note is gone does not stop the exact words being looked for`() =
        runTest {
            val note = "The bike is a Trek."
            val db = TestDatabaseFactory.createInMemoryDatabase()
            val index = LinearScanVectorIndex()
            val embedder = StubEmbedder(vectors = mapOf(note to floatArrayOf(0f, 1f, 0f), "a Trek" to floatArrayOf(1f, 0f, 0f)))
            val repo = SqlDelightPassageRepository(db, embedder, index, Dispatchers.Unconfined, anyNearness)
            repo.saveSource(source(id = "bike", chunkCount = 1), listOf(chunk("bike", 0, note, 1)))
            repo.searchPassages("warm the index", 3) // the first search loads the index from the table
            // A stale entry, however it got there: the index names a passage the table no longer has.
            index.add("ghost_0", floatArrayOf(1f, 0f, 0f), embedder.modelId)
            assertEquals(listOf(note), repo.searchPassages("a Trek", 1).map { it.content })
        }

    @Test
    fun `a percent sign in a question is looked for as itself, not as anything at all`() =
        runTest {
            val db = TestDatabaseFactory.createInMemoryDatabase()
            val repo = SqlDelightPassageRepository(db, ioDispatcher = Dispatchers.Unconfined)
            repo.saveSource(source(id = "a", chunkCount = 2), listOf(chunk("a", 0, "The battery was at 40% this morning.", 2), chunk("a", 1, "Tomatoes go on the south wall.", 2)))
            assertEquals(listOf("The battery was at 40% this morning."), repo.searchPassages("40%", 5).map { it.content })
            assertTrue(repo.searchPassages("%", 5).size == 1, "a bare percent sign finds only the note that has one")
            assertTrue(repo.searchPassages("_", 5).isEmpty(), "and an underscore is not 'any one letter'")
        }

    @Test
    fun `vectors from an older embedder are replaced by this one's`() =
        runTest {
            val note = "The bike is a Trek."
            val db = TestDatabaseFactory.createInMemoryDatabase()
            SqlDelightPassageRepository(db, StubEmbedder(modelId = "old-model", vectors = mapOf(note to floatArrayOf(0f, 1f, 0f))), null, Dispatchers.Unconfined, anyNearness)
                .saveSource(source(id = "notes", chunkCount = 1), listOf(chunk("notes", 0, note, 1)))
            val asked = "what do I ride"
            val newer = StubEmbedder(modelId = "new-model", vectors = mapOf(note to floatArrayOf(1f, 0f, 0f)), queryVectors = mapOf(asked to floatArrayOf(1f, 0f, 0f)))
            val repo = SqlDelightPassageRepository(db, newer, null, Dispatchers.Unconfined, anyNearness)
            assertTrue(repo.searchPassages(asked, 3).isEmpty(), "the old model's vector is not this model's, and the question shares no phrase with the note")
            assertEquals(1, repo.embedMissing())
            assertEquals(listOf(note), repo.searchPassages(asked, 3).map { it.content }, "found by the new vector: the words alone would not find it")
            assertEquals(0, repo.embedMissing())
        }

    // ===== The relevance floor =====

    @Test
    fun `a question is embedded as a question, never as a passage`() =
        runTest {
            val note = "Tomatoes go on the south wall."
            val embedder =
                StubEmbedder(
                    vectors = mapOf(note to floatArrayOf(1f, 0f, 0f), "where do the tomatoes go" to floatArrayOf(0f, 1f, 0f)),
                    queryVectors = mapOf("where do the tomatoes go" to floatArrayOf(1f, 0f, 0f)),
                )
            for (index in listOf<VectorIndex?>(null, LinearScanVectorIndex())) {
                val repo = SqlDelightPassageRepository(TestDatabaseFactory.createInMemoryDatabase(), embedder, index, Dispatchers.Unconfined, anyNearness)
                repo.saveSource(source(id = "garden", chunkCount = 1), listOf(chunk("garden", 0, note, 1)))
                assertEquals(listOf(note), repo.searchPassages("where do the tomatoes go", 3).map { it.content })
            }
            assertEquals(listOf("where do the tomatoes go", "where do the tomatoes go"), embedder.questions)
        }

    @Test
    fun `a note under the floor is not offered, with or without the index`() =
        runTest {
            val near = "The bike is a Trek."
            val far = "Tomatoes go on the south wall."
            val embedder =
                StubEmbedder(
                    vectors = mapOf(near to floatArrayOf(1f, 0f, 0f), far to floatArrayOf(0.2f, 0.98f, 0f)),
                    queryVectors = mapOf("what bike do I have" to floatArrayOf(1f, 0f, 0f)),
                )
            for (index in listOf<VectorIndex?>(null, LinearScanVectorIndex())) {
                val repo = SqlDelightPassageRepository(TestDatabaseFactory.createInMemoryDatabase(), embedder, index, Dispatchers.Unconfined) { 0.5f }
                repo.saveSource(source(id = "notes", chunkCount = 2), listOf(chunk("notes", 0, near, 2), chunk("notes", 1, far, 2)))
                assertEquals(listOf(near), repo.searchPassages("what bike do I have", 3).map { it.content }, "index: $index")
            }
        }

    @Test
    fun `a question near no note gets nothing, not the least far notes`() =
        runTest {
            val embedder =
                StubEmbedder(
                    vectors = mapOf("Tomatoes go on the south wall." to floatArrayOf(0.2f, 0.98f, 0f)),
                    queryVectors = mapOf("how do I get better sleep" to floatArrayOf(1f, 0f, 0f)),
                )
            for (index in listOf<VectorIndex?>(null, LinearScanVectorIndex())) {
                val repo = SqlDelightPassageRepository(TestDatabaseFactory.createInMemoryDatabase(), embedder, index, Dispatchers.Unconfined) { 0.5f }
                repo.saveSource(source(id = "garden", chunkCount = 1), listOf(chunk("garden", 0, "Tomatoes go on the south wall.", 1)))
                assertTrue(repo.searchPassages("how do I get better sleep", 3).isEmpty(), "index: $index")
            }
        }

    @Test
    fun `an embedder nobody measured offers no passage by nearness`() =
        runTest {
            val note = "Tomatoes go on the south wall."
            val asked = "which wall are the tomato plants for"
            val embedder = StubEmbedder(vectors = mapOf(note to floatArrayOf(1f, 0f, 0f), asked to floatArrayOf(1f, 0f, 0f)))
            // No floor given: the repository asks PassageRelevance, which has never measured "stub-v1".
            val repo = SqlDelightPassageRepository(TestDatabaseFactory.createInMemoryDatabase(), embedder, LinearScanVectorIndex(), Dispatchers.Unconfined)
            repo.saveSource(source(id = "garden", chunkCount = 1), listOf(chunk("garden", 0, note, 1)))
            assertTrue(repo.searchPassages(asked, 3).isEmpty(), "as near as a vector can be, and still not offered")
            // The words themselves still find it: an exact phrase needs no measurement.
            assertEquals(listOf(note), repo.searchPassages("south wall", 3).map { it.content })
            // The same with no index wired (the full scan reads the same floor).
            val scan = SqlDelightPassageRepository(TestDatabaseFactory.createInMemoryDatabase(), embedder, null, Dispatchers.Unconfined)
            scan.saveSource(source(id = "garden", chunkCount = 1), listOf(chunk("garden", 0, note, 1)))
            assertTrue(scan.searchPassages(asked, 3).isEmpty())
            assertEquals(listOf(note), scan.searchPassages("south wall", 3).map { it.content })
        }

    @Test
    fun `save with embedder ranks semantic search by cosine similarity`() =
        runTest {
            val vectors =
                mapOf(
                    "apple banana" to floatArrayOf(1f, 0f, 0f),
                    "grass leaves" to floatArrayOf(0f, 1f, 0f),
                    "fruit bowl" to floatArrayOf(0.9f, 0.1f, 0f),
                )
            val db = TestDatabaseFactory.createInMemoryDatabase()
            val repo =
                SqlDelightPassageRepository(
                    database = db,
                    embedder = StubEmbedder(vectors = vectors),
                    ioDispatcher = Dispatchers.Unconfined,
                    relevanceFloor = anyNearness,
                )

            repo.saveSource(
                source(id = "src-emb", chunkCount = 3),
                listOf(
                    passage("p0", "src-emb", 0, "apple banana", 3),
                    passage("p1", "src-emb", 1, "grass leaves", 3),
                    passage("p2", "src-emb", 2, "fruit bowl", 3),
                ),
            )

            val results = repo.searchPassages("fruit bowl", 3)

            assertEquals(3, results.size, "All passages scored; all returned")
            // "fruit bowl" queries with (0.9, 0.1, 0):
            //   "fruit bowl" itself → cos 1.0
            //   "apple banana"      → cos ≈ 0.994
            //   "grass leaves"      → cos ≈ 0.110
            assertEquals("p2", results[0].id, "Exact match ranks first")
            assertEquals("p0", results[1].id, "Closer neighbour second")
            assertEquals("p1", results[2].id, "Distant vector last")
        }

    @Test
    fun `search falls back to keyword when embedder returns null for query`() =
        runTest {
            val db = TestDatabaseFactory.createInMemoryDatabase()
            val repo =
                SqlDelightPassageRepository(
                    database = db,
                    embedder = StubEmbedder(failOnTexts = setOf("unembed me")),
                    ioDispatcher = Dispatchers.Unconfined,
                    relevanceFloor = anyNearness,
                )

            repo.saveSource(
                source(id = "src-fb", chunkCount = 1),
                listOf(passage("p0", "src-fb", 0, "contains unembed me somewhere", 1)),
            )

            val results = repo.searchPassages("unembed me", 5)

            assertEquals(1, results.size, "Keyword LIKE fallback still matches")
            assertEquals("p0", results[0].id)
        }

    @Test
    fun `search falls back to keyword when no rows have embeddings for the model`() =
        runTest {
            val db = TestDatabaseFactory.createInMemoryDatabase()

            // Save with NO embedder — rows have null embedding.
            val save = SqlDelightPassageRepository(db, ioDispatcher = Dispatchers.Unconfined)
            save.saveSource(
                source(id = "src-keyword", chunkCount = 1),
                listOf(passage("p0", "src-keyword", 0, "hello world", 1)),
            )

            // Now search with an embedder injected — there are zero embedded rows,
            // so semantic path short-circuits and keyword LIKE runs.
            val search =
                SqlDelightPassageRepository(
                    database = db,
                    embedder = StubEmbedder(vectors = mapOf("hello" to floatArrayOf(1f, 0f, 0f))),
                    ioDispatcher = Dispatchers.Unconfined,
                    relevanceFloor = anyNearness,
                )

            val results = search.searchPassages("hello", 5)

            assertEquals(1, results.size)
            assertEquals("p0", results[0].id)
        }

    @Test
    fun `search skips rows saved with a different embedding model`() =
        runTest {
            val db = TestDatabaseFactory.createInMemoryDatabase()
            val oldModel =
                SqlDelightPassageRepository(
                    database = db,
                    embedder =
                        StubEmbedder(
                            modelId = "old-model",
                            vectors = mapOf("legacy" to floatArrayOf(1f, 0f, 0f)),
                        ),
                    ioDispatcher = Dispatchers.Unconfined,
                    relevanceFloor = anyNearness,
                )
            oldModel.saveSource(
                source(id = "src-old", chunkCount = 1),
                listOf(passage("p0", "src-old", 0, "legacy", 1)),
            )

            // Re-open repo with a DIFFERENT model id. Semantic path must ignore
            // the mismatched embedding and degrade to keyword.
            val newModel =
                SqlDelightPassageRepository(
                    database = db,
                    embedder =
                        StubEmbedder(
                            modelId = "new-model",
                            vectors = mapOf("legacy" to floatArrayOf(1f, 0f, 0f)),
                        ),
                    ioDispatcher = Dispatchers.Unconfined,
                    relevanceFloor = anyNearness,
                )

            val results = newModel.searchPassages("legacy", 5)

            // Keyword LIKE still finds the string, so we get one hit — just not ranked by cosine.
            assertEquals(1, results.size)
            assertEquals("p0", results[0].id)
        }

    // ========================================================================
    // VectorIndex-backed search path
    // ========================================================================

    @Test
    fun `index-backed search ranks identically to linear scan`() =
        runTest {
            // Same fixture as `save with embedder ranks semantic search`, but
            // with a VectorIndex wired. Ranking must be identical.
            val vectors =
                mapOf(
                    "apple banana" to floatArrayOf(1f, 0f, 0f),
                    "grass leaves" to floatArrayOf(0f, 1f, 0f),
                    "fruit bowl" to floatArrayOf(0.9f, 0.1f, 0f),
                )
            val db = TestDatabaseFactory.createInMemoryDatabase()
            val repo =
                SqlDelightPassageRepository(
                    database = db,
                    embedder = StubEmbedder(vectors = vectors),
                    vectorIndex = LinearScanVectorIndex(),
                    ioDispatcher = Dispatchers.Unconfined,
                    relevanceFloor = anyNearness,
                )

            repo.saveSource(
                source(id = "src-idx", chunkCount = 3),
                listOf(
                    passage("p0", "src-idx", 0, "apple banana", 3),
                    passage("p1", "src-idx", 1, "grass leaves", 3),
                    passage("p2", "src-idx", 2, "fruit bowl", 3),
                ),
            )

            val results = repo.searchPassages("fruit bowl", 3)

            assertEquals(3, results.size)
            assertEquals("p2", results[0].id, "Exact match ranks first")
            assertEquals("p0", results[1].id, "Closer neighbour second")
            assertEquals("p1", results[2].id, "Distant vector last")
        }

    @Test
    fun `index-backed search respects top-K limit`() =
        runTest {
            val vectors =
                (0 until 5).associate { i ->
                    "doc $i" to floatArrayOf(1f - i * 0.1f, i * 0.1f, 0f)
                }
            val db = TestDatabaseFactory.createInMemoryDatabase()
            val repo =
                SqlDelightPassageRepository(
                    database = db,
                    embedder = StubEmbedder(vectors = vectors),
                    vectorIndex = LinearScanVectorIndex(),
                    ioDispatcher = Dispatchers.Unconfined,
                    relevanceFloor = anyNearness,
                )
            repo.saveSource(
                source(id = "src-k", chunkCount = 5),
                (0 until 5).map { i -> passage("p$i", "src-k", i, "doc $i", 5) },
            )

            val results = repo.searchPassages("doc 0", 2)

            assertEquals(2, results.size)
            assertEquals("p0", results[0].id)
        }

    @Test
    fun `index warmup loads existing embeddings on first search`() =
        runTest {
            val db = TestDatabaseFactory.createInMemoryDatabase()
            val vectors =
                mapOf(
                    "hello there" to floatArrayOf(1f, 0f, 0f),
                    "goodbye" to floatArrayOf(0.9f, 0.1f, 0f),
                )

            // Save via repo-A (no index), so rows exist with embeddings but no
            // index was populated at write time.
            val repoA =
                SqlDelightPassageRepository(
                    database = db,
                    embedder = StubEmbedder(vectors = vectors),
                    ioDispatcher = Dispatchers.Unconfined,
                    relevanceFloor = anyNearness,
                )
            repoA.saveSource(
                source(id = "src-warm", chunkCount = 2),
                listOf(
                    passage("p0", "src-warm", 0, "hello there", 2),
                    passage("p1", "src-warm", 1, "goodbye", 2),
                ),
            )

            // Open repo-B with a fresh index. First search must warm the index
            // from existing rows and return correctly-ranked results.
            val index = LinearScanVectorIndex()
            val repoB =
                SqlDelightPassageRepository(
                    database = db,
                    embedder = StubEmbedder(vectors = vectors),
                    vectorIndex = index,
                    ioDispatcher = Dispatchers.Unconfined,
                    relevanceFloor = anyNearness,
                )

            val results = repoB.searchPassages("hello there", 2)

            assertEquals(2, results.size)
            assertEquals("p0", results[0].id)
            assertEquals(2, index.size(), "Index warmup loaded both passages")
        }

    @Test
    fun `deleteSource evicts passages from the vector index`() =
        runTest {
            val vectors = mapOf("alpha" to floatArrayOf(1f, 0f, 0f))
            val db = TestDatabaseFactory.createInMemoryDatabase()
            val index = LinearScanVectorIndex()
            val repo =
                SqlDelightPassageRepository(
                    database = db,
                    embedder = StubEmbedder(vectors = vectors),
                    vectorIndex = index,
                    ioDispatcher = Dispatchers.Unconfined,
                    relevanceFloor = anyNearness,
                )

            repo.saveSource(
                source(id = "src-del", chunkCount = 1),
                listOf(passage("p0", "src-del", 0, "alpha", 1)),
            )
            assertEquals(1, index.size())

            repo.deleteSource("src-del")

            assertEquals(0, index.size(), "Deleted passages evicted from index")
        }
}
