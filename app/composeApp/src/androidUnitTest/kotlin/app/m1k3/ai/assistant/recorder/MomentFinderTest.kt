package app.m1k3.ai.assistant.recorder

import app.m1k3.ai.assistant.passages.SqlDelightPassageRepository
import app.m1k3.ai.assistant.test.TestDatabaseFactory
import app.m1k3.ai.domain.passages.SourceKind
import app.m1k3.ai.domain.passages.services.PassageChunker
import app.m1k3.ai.domain.passages.usecases.ImportTextUseCase
import app.m1k3.ai.domain.recorder.Moment
import app.m1k3.ai.domain.recorder.RecordingMoments
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The finder over the real documents store and the real shelf: only the search is a stand-in.
 * Signed: Kev + claude-opus-5-6, 2026-12-31. Prior: none (new file). Confidence 0.85.
 */
class MomentFinderTest {
    private val passages = SqlDelightPassageRepository(TestDatabaseFactory.createInMemoryDatabase())
    private var ids = 0
    private val import = ImportTextUseCase(PassageChunker(minChunkTokens = 1, maxChunkTokens = 40), passages, idProvider = { "source-${++ids}" }, clock = { 1L })
    private val dir: File = createTempDirectory("moments").toFile()
    private val shelf = FileRecordingShelf(dir)
    private val title = "Voice note, 9 Dec, 21:05"
    private val filler = List(60) { "and" + it }.joinToString(" ") + "."
    private val said = "$filler Ring Dermot about the invoice before Friday. $filler"

    private suspend fun recorded(startedAt: Long = 5_000) {
        LibraryTranscripts(passages, import).file(startedAt, title, "$title. $said").getOrThrow()
        shelf.keepTimes(startedAt, RecordingMoments.words(said).indices.map { it * 400 })
        shelf.file(startedAt).writeBytes(ByteArray(64_044))
    }

    private fun finder(finds: String = "invoice") = MomentFinder(passages, shelf) { passages.searchPassages(finds, 3) }

    @Test
    fun `an answer is taken back to the second it was said, deep in a recording cut into passages`() =
        runTest {
            recorded()
            assertTrue(passages.getPassages("source-1").size > 2, "it is cut into passages")
            assertEquals(Moment(5_000, title, 60 * 400L - RecordingMoments.LEAD_MS), finder().find("What about the invoice?", "Ring Dermot before Friday."))
        }

    @Test
    fun `a note with the same words is not a recording`() =
        runTest {
            import.execute(title = "Bills", content = "Ring Dermot about the invoice before Friday.", kind = SourceKind.TEXT, uri = "note:1").getOrThrow()
            assertNull(finder().find("What about the invoice?", "Ring Dermot before Friday."))
        }

    @Test
    fun `a recording whose sound is gone offers nothing to hear`() =
        runTest {
            recorded()
            shelf.file(5_000).delete()
            assertNull(finder().find("What about the invoice?", "Ring Dermot before Friday."))
        }

    @Test
    fun `a search that fails is no chip, and one that is stopped is stopped`() =
        runTest {
            assertNull(MomentFinder(passages, shelf) { error("no database") }.find("q", "a"))
            assertFailsWith<CancellationException> { MomentFinder(passages, shelf) { throw CancellationException("left") }.find("q", "a") }
        }
}
