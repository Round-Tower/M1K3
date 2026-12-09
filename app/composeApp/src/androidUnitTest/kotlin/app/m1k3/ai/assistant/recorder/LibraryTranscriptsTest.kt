package app.m1k3.ai.assistant.recorder

import app.m1k3.ai.assistant.passages.SqlDelightPassageRepository
import app.m1k3.ai.assistant.test.TestDatabaseFactory
import app.m1k3.ai.domain.passages.SourceKind
import app.m1k3.ai.domain.passages.services.PassageChunker
import app.m1k3.ai.domain.passages.usecases.ImportTextUseCase
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Signed: Kev + claude-fable-5.2, 2026-12-09
 * Prior: none (new file).
 * Context: what was said in a recording is filed in the documents library, under the recording's
 * own address, where M1K3's retrieval reads.
 * Confidence: 0.8: the real repository over an in-memory database; no embedder.
 */
class LibraryTranscriptsTest {
    private val passages = SqlDelightPassageRepository(TestDatabaseFactory.createInMemoryDatabase())
    private var ids = 0
    private var clock = 1_000L
    private val import = ImportTextUseCase(PassageChunker(), passages, idProvider = { "source-${++ids}" }, clock = { clock++ })
    private val library = LibraryTranscripts(passages, import)

    @Test
    fun `nothing is filed until something is`() =
        runTest {
            assertNull(library.transcript(5_000))
        }

    @Test
    fun `a transcript is filed as a document of its own kind, under the recording's address, and reads back`() =
        runTest {
            assertTrue(library.file(5_000, "Voice note, 9 Dec, 21:05", "Voice note, 9 Dec, 21:05.\n\nMove the raised bed.").isSuccess)

            val source = passages.getAllSources().single()
            assertEquals(SourceKind.TRANSCRIPT, source.kind)
            assertEquals("recording:5000", source.uri)
            assertEquals("Voice note, 9 Dec, 21:05", source.title)
            assertTrue(library.transcript(5_000).orEmpty().contains("Move the raised bed."))
            assertNull(library.transcript(6_000))
        }

    @Test
    fun `it is found by what was said, as any document is`() =
        runTest {
            library.file(5_000, "Voice note, 9 Dec, 21:05", "Voice note, 9 Dec, 21:05.\n\nMove the raised bed to the south wall.")
            assertTrue(passages.searchPassages("raised bed").any { it.content.contains("south wall") })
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
            assertTrue(library.transcript(5_000).orEmpty().contains("second"))
        }
}
