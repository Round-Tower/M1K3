package app.m1k3.ai.assistant.recorder

import app.m1k3.ai.assistant.passages.SqlDelightPassageRepository
import app.m1k3.ai.assistant.test.TestDatabaseFactory
import app.m1k3.ai.domain.passages.SourceKind
import app.m1k3.ai.domain.passages.services.PassageChunker
import app.m1k3.ai.domain.passages.services.TranscriptChunker
import app.m1k3.ai.domain.passages.usecases.ImportTextUseCase
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Signed: Kev + claude-fable-5.2, 2026-12-09
 * Prior: none (new file).
 * Context: what was said in a recording is filed in the documents library, under the recording's
 * own address, where M1K3's retrieval reads.
 * Confidence: 0.8: the real repository over an in-memory database; no embedder.
 * Review: Kev + claude-opus-5-6, 2026-12-31 (asking recordings) — an old transcript is cut again.
 */
class LibraryTranscriptsTest {
    private val passages = SqlDelightPassageRepository(TestDatabaseFactory.createInMemoryDatabase())
    private var ids = 0
    private var clock = 1_000L

    /** As the app builds it for transcripts: a chunker that keeps every passage, however short. */
    private val import = ImportTextUseCase(PassageChunker(minChunkTokens = 1), passages, idProvider = { "source-${++ids}" }, clock = { clock++ })
    private val library = LibraryTranscripts(passages, import)
    private val title = "Voice note, 9 Dec, 21:05"

    @Test
    fun `nothing is filed until something is`() =
        runTest {
            assertTrue(library.all().isEmpty())
        }

    @Test
    fun `a transcript is filed as a document of its own kind, under the recording's address, and reads back`() =
        runTest {
            assertTrue(library.file(5_000, title, "$title. Move the raised bed.").isSuccess)

            val source = passages.getAllSources().single()
            assertEquals(SourceKind.TRANSCRIPT, source.kind)
            assertEquals("recording:5000", source.uri)
            assertEquals(title, source.title)
            assertEquals(mapOf(5_000L to Filed(title, "$title. Move the raised bed.")), library.all())
        }

    @Test
    fun `it is found by what was said, as any document is`() =
        runTest {
            library.file(5_000, title, "$title. Move the raised bed to the south wall.")
            assertTrue(passages.searchPassages("raised bed").any { it.content.contains("south wall") })
        }

    @Test
    fun `a long transcript reads back whole, to its last short words, with the day at its head`() =
        runTest {
            // The pre-push read's must-fix: over about three hundred words the library cut the text
            // into passages and dropped any under twenty tokens: the title, and a short tail.
            val said = (1..640).joinToString(" ") { "word$it" } + " the end."
            val content = "$title. $said"

            assertTrue(library.file(5_000, title, content).isSuccess)

            val back = library.all().getValue(5_000).content
            assertEquals(content.split(" "), back.split(" "))
            assertTrue(passages.getPassages(passages.getAllSources().single().id).size > 1, "long enough to have been cut")
            assertTrue(passages.getPassages(passages.getAllSources().single().id).minBy { it.sequence }.content.startsWith(title))
        }

    @Test
    fun `an importer that drops words is caught, and nothing short is left filed`() =
        runTest {
            // The library's usual chunker, which drops a passage under twenty tokens beside a longer one.
            val lossy = LibraryTranscripts(passages, ImportTextUseCase(PassageChunker(), passages, idProvider = { "lossy-${++ids}" }, clock = { clock++ }))
            val said = (1..600).joinToString(" ") { "word$it" } + " the end."

            val filed = lossy.file(5_000, title, "$title.\n\n$said")

            assertTrue(filed.isFailure)
            assertTrue(passages.getAllSources().isEmpty())
        }

    @Test
    fun `removing takes every document filed under that recording, and no other`() =
        runTest {
            library.file(5_000, "Voice note, first go", "One.")
            library.file(5_000, "Voice note, second go", "Two.")
            library.file(6_000, "Voice note, another", "Three.")

            library.remove(5_000)

            assertEquals(listOf("recording:6000"), passages.getAllSources().map { it.uri })
            assertTrue(passages.searchPassages("One").isEmpty())
        }

    @Test
    fun `filed twice, the newer reads back`() =
        runTest {
            library.file(5_000, "Voice note", "The first go.")
            library.file(5_000, "Voice note", "The second go.")
            assertEquals("The second go.", library.all().getValue(5_000).content)
        }

    @Test
    fun `a pasted note is never taken for a transcript, whatever its address looks like`() =
        runTest {
            ImportTextUseCase(PassageChunker(), passages, idProvider = { "note-1" }, clock = { clock++ })
                .execute("A note", "Typed by hand.", SourceKind.TEXT, "recording:7000")
            assertTrue(library.all().isEmpty())
        }

    @Test
    fun `a transcript filed in one long piece is cut by the sentence, once, and loses no word`() =
        runTest {
            val said = List(30) { "Sentence number $it is about something else." }.joinToString(" ")
            library.file(5_000, title, "$title. $said")
            library.file(6_000, "Voice note, 10 Dec, 08:00", "Voice note, 10 Dec, 08:00. Short.")
            assertEquals(1, passages.getAllSources().single { it.uri == "recording:5000" }.chunkCount)
            val now = LibraryTranscripts(passages, ImportTextUseCase(TranscriptChunker(), passages, idProvider = { "again-${++ids}" }, clock = { clock++ }))

            assertEquals(1, now.recut())

            assertEquals(2, passages.getAllSources().size, "never two of one recording")
            assertTrue(passages.getAllSources().single { it.uri == "recording:5000" }.chunkCount > 3)
            assertEquals(Filed(title, "$title. $said"), now.all().getValue(5_000))
            assertEquals(0, now.recut(), "and not again")
        }
}
