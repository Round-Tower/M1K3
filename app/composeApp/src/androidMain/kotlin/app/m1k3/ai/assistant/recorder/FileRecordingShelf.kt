package app.m1k3.ai.assistant.recorder

import app.m1k3.ai.domain.ai.Wav
import app.m1k3.ai.domain.recorder.RecordingFiles
import app.m1k3.ai.domain.recorder.Waveform
import java.io.File
import java.io.RandomAccessFile

/**
 * The recorder's shelf: a folder of WAV files, each named by the moment it began
 * ([RecordingFiles]), with two small files beside a recording when it has them: its picture
 * (`.cols`) and the windows written down so far (`.txt`, a line each).
 *
 * The folder is given by whoever builds this: the app passes one inside its files that are never
 * backed up, so a recording does not leave the phone in a backup. The sound is not encrypted by
 * M1K3 (the documents database is); it has the protection the phone gives every app's files.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-09
 * Prior: none (new file).
 * Context: Kev, 2026-12-09: "would love a recorder with a beautiful visualizer, transcription, and
 * everything pushed into memory". No table: the files are the list (the design's challenge found
 * nothing against that, and it needs no migration).
 * Confidence: 0.75: tested on real files; not on a phone's storage.
 * Review: Kev + claude-opus-5-6, 2026-12-31 (asking recordings) — a third small file, `.times`: when each word was said.
 */
class FileRecordingShelf(
    private val dir: File,
) : RecordingShelf {
    /** The recording the microphone is writing at this moment: its file is left alone by [recordings]. */
    @Volatile
    var writing: Long? = null

    fun file(startedAt: Long) = File(dir, RecordingFiles.name(startedAt))

    fun unfinished(startedAt: Long) = File(dir, RecordingFiles.unfinished(startedAt))

    private fun columnsFile(startedAt: Long) = File(dir, "$startedAt.cols")

    private fun piecesFile(startedAt: Long) = File(dir, "$startedAt.txt")

    override fun recordings(): List<Shelved> {
        val names = dir.list() ?: return emptyList()
        names.mapNotNull(RecordingFiles::unfinishedStartedAt).filter { it != writing }.forEach(::mend)
        return (dir.list() ?: return emptyList())
            .mapNotNull(RecordingFiles::startedAt)
            .sortedDescending()
            .map { Shelved(it, RecordingFiles.durationMs(file(it).length()), columns(it)) }
    }

    /**
     * A recording the app died while making: its header still says no sound follows, so a player
     * refuses it. The header is written for the sound that is there and the file takes its
     * finished name; a scrap too short to keep is cleared away.
     */
    private fun mend(startedAt: Long) {
        val part = unfinished(startedAt)
        val soundBytes = ((part.length() - Wav.HEADER_BYTES).coerceAtLeast(0) / 2 * 2).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        if (!RecordingFiles.worthKeeping(RecordingFiles.durationMs(Wav.HEADER_BYTES + soundBytes.toLong()))) {
            part.delete()
            return
        }
        try {
            RandomAccessFile(part, "rw").use {
                it.setLength(Wav.HEADER_BYTES + soundBytes.toLong())
                it.seek(0)
                it.write(Wav.header(soundBytes, RecordingFiles.SAMPLE_RATE))
            }
            part.renameTo(file(startedAt))
        } catch (_: java.io.IOException) {
            // It stays under its unfinished name, and the next reading of the shelf tries again.
        }
    }

    override fun samples(startedAt: Long): ShortArray? = file(startedAt).takeIf { it.isFile }?.let { runCatching { Wav.samples(it.readBytes()) }.getOrNull() }

    /** The recording's picture: the one saved beside it, or one drawn from its sound now and saved for next time. */
    private fun columns(startedAt: Long): List<Float> {
        val saved = columnsFile(startedAt).takeIf { it.isFile }?.let { kept -> runCatching { kept.readBytes().map { (it.toInt() and 0xFF) / 255f } }.getOrNull() }
        if (saved != null) return saved
        val drawn = samples(startedAt)?.let { Waveform.of(it, RecordingFiles.SAMPLE_RATE) } ?: return emptyList()
        try {
            keepColumns(startedAt, drawn)
        } catch (_: java.io.IOException) {
            // Drawn again next time.
        }
        return drawn
    }

    override fun keepColumns(
        startedAt: Long,
        columns: List<Float>,
    ) {
        dir.mkdirs()
        columnsFile(startedAt).writeBytes(ByteArray(columns.size) { (columns[it].coerceIn(0f, 1f) * 255).toInt().toByte() })
    }

    override fun pieces(startedAt: Long): List<String> {
        val kept = piecesFile(startedAt).takeIf { it.isFile } ?: return emptyList()
        return try {
            val text = kept.readText()
            // A line each, every one ended: the last split is what follows the final line end, nothing.
            val whole = text.split("\n").dropLast(1)
            // A line cut off as it was being written is not a piece, and must not stay in the file
            // for the next piece to be glued onto.
            if (text.isNotEmpty() && !text.endsWith("\n")) kept.writeText(whole.joinToString("") { it + "\n" })
            whole
        } catch (_: java.io.IOException) {
            emptyList()
        }
    }

    override fun keepPiece(
        startedAt: Long,
        piece: String,
    ) {
        dir.mkdirs()
        piecesFile(startedAt).appendText(piece.replace('\n', ' ').replace('\r', ' ') + "\n")
    }

    override fun dropPieces(startedAt: Long) {
        piecesFile(startedAt).delete()
    }

    override fun has(startedAt: Long): Boolean = file(startedAt).isFile

    private fun timesFile(startedAt: Long) = File(dir, "$startedAt.times")

    override fun times(startedAt: Long): List<Int> =
        try {
            timesFile(startedAt).takeIf { it.isFile }?.readText()?.split(' ')?.mapNotNull { it.trim().toIntOrNull() }.orEmpty()
        } catch (_: java.io.IOException) {
            emptyList()
        }

    override fun keepTimes(
        startedAt: Long,
        times: List<Int>,
    ) {
        dir.mkdirs()
        // Whole or not at all: half a list would put every later word in the wrong place.
        val fresh = File(dir, "$startedAt.times.part")
        fresh.writeText(times.joinToString(" "))
        fresh.renameTo(timesFile(startedAt))
    }

    override fun delete(startedAt: Long) {
        timesFile(startedAt).delete()
        File(dir, "$startedAt.times.part").delete()
        file(startedAt).delete()
        unfinished(startedAt).delete()
        columnsFile(startedAt).delete()
        piecesFile(startedAt).delete()
    }
}
