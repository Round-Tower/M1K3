package app.m1k3.ai.assistant.recorder

import app.m1k3.ai.domain.ai.Wav
import app.m1k3.ai.domain.recorder.RecordingFiles
import app.m1k3.ai.domain.recorder.Waveform
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.io.File
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Signed: Kev + claude-fable-5.2, 2026-12-09
 * Prior: none (new file).
 * Context: the recorder's files. From the challenge of its design: a crash mid-recording left a
 * WAV whose header said it held nothing, and all the windows written down were lost if the
 * writing was interrupted.
 * Confidence: 0.8: real files in a temporary folder.
 * Review: Kev + claude-opus-5-6, 2026-12-31 (asking recordings) — the words' times.
 */
class FileRecordingShelfTest {
    private lateinit var dir: File
    private lateinit var shelf: FileRecordingShelf
    private val rate = RecordingFiles.SAMPLE_RATE

    @Before
    fun setUp() {
        dir = File.createTempFile("recordings", "").apply { delete() }
        shelf = FileRecordingShelf(dir)
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    private fun wav(
        startedAt: Long,
        seconds: Int,
    ) = shelf.file(startedAt).apply {
        parentFile?.mkdirs()
        writeBytes(Wav.pcm16(ShortArray(seconds * rate) { 100 }, rate))
    }

    @Test
    fun `an empty shelf lists nothing, and makes its folder only when something is kept`() {
        assertTrue(shelf.recordings().isEmpty())
        assertFalse(dir.exists())
    }

    @Test
    fun `recordings are listed newest first, each with its length`() {
        wav(1_000, seconds = 2)
        wav(3_000, seconds = 5)
        File(dir, "notes.txt").writeText("not a recording")

        val listed = shelf.recordings()
        assertEquals(listOf(3_000L, 1_000L), listed.map { it.startedAt })
        assertEquals(listOf(5_000L, 2_000L), listed.map { it.durationMs })
    }

    @Test
    fun `its sound comes back as it went in`() {
        val samples = shortArrayOf(1, -2, 3)
        shelf.file(7).apply { parentFile?.mkdirs() }.writeBytes(Wav.pcm16(samples, rate))
        assertContentEquals(samples, shelf.samples(7))
        assertNull(shelf.samples(8))
    }

    @Test
    fun `a recording's picture is kept beside it`() {
        wav(1_000, seconds = 2)
        shelf.keepColumns(1_000, listOf(0f, 0.5f, 1f))
        val columns = shelf.recordings().single().columns
        assertEquals(3, columns.size)
        assertEquals(0f, columns[0])
        assertTrue(columns[1] in 0.49f..0.51f)
        assertEquals(1f, columns[2])
    }

    @Test
    fun `a recording with no picture saved has one drawn from its sound, once`() {
        shelf.file(1_000).apply { parentFile?.mkdirs() }.writeBytes(Wav.pcm16(ShortArray(2 * rate) { 12_000 }, rate))

        val drawn = shelf.recordings().single().columns
        assertEquals(Waveform.COLUMNS, drawn.size)
        assertTrue(drawn.all { it > 0.5f })
        // Kept beside the recording: the sound is not read again for it.
        assertTrue(File(dir, "1000.cols").isFile)
    }

    @Test
    fun `a recording cut off by a crash is mended and listed`() {
        // Written as the microphone writes: a header that says nothing follows, then the sound.
        val sound = Wav.pcm16(ShortArray(3 * rate) { 100 }, rate)
        shelf.unfinished(5_000).apply { parentFile?.mkdirs() }.writeBytes(Wav.header(0, rate) + sound.copyOfRange(Wav.HEADER_BYTES, sound.size))

        val listed = shelf.recordings().single()

        assertEquals(5_000L, listed.startedAt)
        assertEquals(3_000L, listed.durationMs)
        // The header now says how much sound there is, so a player will take the file.
        assertContentEquals(Wav.header(3 * rate * 2, rate), shelf.file(5_000).readBytes().copyOfRange(0, Wav.HEADER_BYTES))
        assertFalse(shelf.unfinished(5_000).exists())
    }

    @Test
    fun `a scrap too short to keep is cleared away, not listed`() {
        shelf.unfinished(5_000).apply { parentFile?.mkdirs() }.writeBytes(Wav.header(0, rate) + ByteArray(200))
        assertTrue(shelf.recordings().isEmpty())
        assertFalse(shelf.unfinished(5_000).exists())
    }

    @Test
    fun `the recording being made right now is left alone`() {
        shelf.unfinished(5_000).apply { parentFile?.mkdirs() }.writeBytes(Wav.header(0, rate) + ByteArray(3 * rate * 2))
        shelf.writing = 5_000

        assertTrue(shelf.recordings().isEmpty())
        assertTrue(shelf.unfinished(5_000).exists())
    }

    @Test
    fun `pieces written down are kept in order, a silent one as an empty line`() {
        shelf.keepPiece(1_000, "One two.")
        shelf.keepPiece(1_000, "")
        shelf.keepPiece(1_000, "Three.")
        assertEquals(listOf("One two.", "", "Three."), shelf.pieces(1_000))
        // They are on disk, not in memory: another shelf over the same folder reads them.
        assertEquals(listOf("One two.", "", "Three."), FileRecordingShelf(dir).pieces(1_000))
    }

    @Test
    fun `a line cut off as it was being written is not a piece, and the next piece is not glued onto it`() {
        shelf.keepPiece(1_000, "One.")
        File(dir, "1000.txt").appendText("Tw")

        assertEquals(listOf("One."), shelf.pieces(1_000))
        shelf.keepPiece(1_000, "Two, in full.")
        assertEquals(listOf("One.", "Two, in full."), shelf.pieces(1_000))
    }

    @Test
    fun `a piece cannot break the file it is kept in`() {
        shelf.keepPiece(1_000, "two\nlines")
        assertEquals(listOf("two lines"), shelf.pieces(1_000))
    }

    @Test
    fun `dropping the pieces leaves the sound`() {
        wav(1_000, seconds = 2)
        shelf.keepPiece(1_000, "One.")
        shelf.dropPieces(1_000)
        assertTrue(shelf.pieces(1_000).isEmpty())
        assertEquals(1, shelf.recordings().size)
    }

    @Test
    fun `deleting a recording takes its sound, its picture and its pieces`() {
        wav(1_000, seconds = 2)
        shelf.keepColumns(1_000, listOf(1f))
        shelf.keepPiece(1_000, "One.")

        shelf.delete(1_000)

        assertTrue(dir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun `when each word was said is kept beside the recording and goes with it`() {
        assertEquals(emptyList(), shelf.times(1_000))
        shelf.keepTimes(1_000, listOf(0, 480, -1, 1_250))
        assertEquals(listOf(0, 480, -1, 1_250), shelf.times(1_000))
        shelf.keepTimes(1_000, listOf(5))
        assertEquals(listOf(5), shelf.times(1_000), "the new list, not both")
        assertTrue(shelf.recordings().isEmpty(), "it is not a recording")
        shelf.delete(1_000)
        assertEquals(emptyList(), shelf.times(1_000))
    }
}
