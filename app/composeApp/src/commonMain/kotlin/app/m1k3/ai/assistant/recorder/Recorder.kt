package app.m1k3.ai.assistant.recorder

import app.m1k3.ai.domain.ai.Loudness
import app.m1k3.ai.domain.ai.Wav
import app.m1k3.ai.domain.recorder.RecorderCopy
import app.m1k3.ai.domain.recorder.RecordingFiles
import app.m1k3.ai.domain.recorder.RecordingSegments
import app.m1k3.ai.domain.recorder.Transcripts
import app.m1k3.ai.domain.recorder.Waveform
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** How one go at recording ended. */
sealed interface Take {
    /** Kept on the shelf; [full] when it stopped itself at the cap. */
    data class Kept(
        val startedAt: Long,
        val full: Boolean = false,
    ) : Take

    data object TooShort : Take

    /** The microphone would not open. */
    data object Refused : Take
}

/** The microphone. One recording at a time. */
interface Microphone {
    /** Records until [stop] or the cap, telling [onLevel] how loud it is (0..1) and how long it has run. */
    suspend fun record(onLevel: (level: Float, elapsedMs: Long) -> Unit): Take

    fun stop()
}

/** A recording as the shelf holds it. */
data class Shelved(
    val startedAt: Long,
    val durationMs: Long,
    /** Its picture, drawn when it was recorded; empty for one recovered after a crash. */
    val columns: List<Float> = emptyList(),
)

/** Where recordings are kept: files, newest first. */
interface RecordingShelf {
    fun recordings(): List<Shelved>

    fun samples(startedAt: Long): ShortArray?

    fun keepColumns(
        startedAt: Long,
        columns: List<Float>,
    )

    /** The pieces written down so far, in order: one a window, empty for a silent one. */
    fun pieces(startedAt: Long): List<String>

    fun keepPiece(
        startedAt: Long,
        piece: String,
    )

    fun dropPieces(startedAt: Long)

    fun delete(startedAt: Long)
}

/** The documents library, as much of it as transcripts need. */
interface TranscriptLibrary {
    /** What was written down from the recording begun at [startedAt]; null when nothing has been filed. */
    suspend fun transcript(startedAt: Long): String?

    suspend fun file(
        startedAt: Long,
        title: String,
        content: String,
    ): Result<Unit>

    suspend fun remove(startedAt: Long)
}

/** The brain's ear. */
interface Listener {
    enum class Ready { YES, CANNOT_LISTEN, NOT_LOADED }

    fun ready(): Ready

    /**
     * What is said in [wav]. A null success means the brain was changed while it listened, so
     * what came back may be cut short and is thrown away.
     */
    suspend fun transcribe(wav: ByteArray): Result<String?>
}

data class RecordingRow(
    val startedAt: Long,
    val title: String,
    val durationMs: Long,
    val transcript: String?,
    val columns: List<Float>,
)

data class RecorderUiState(
    val loaded: Boolean = false,
    val recording: Boolean = false,
    val elapsedMs: Long = 0,
    /** Every level heard in the recording under way. */
    val levels: List<Float> = emptyList(),
    /** The recording being written down, and how far it has got. */
    val transcribing: Long? = null,
    val done: Int = 0,
    val of: Int = 0,
    val rows: List<RecordingRow> = emptyList(),
    val notice: String? = null,
)

/**
 * The recorder: records, keeps, and has the brain write down what was said, a window at a time.
 * One for the whole app (it outlives the screen's rotation), and the screen tells it when the
 * person has left ([left]).
 *
 * What it will not do, each from the design's challenge on 2026-12-09:
 * - It never loads or switches a brain. It asks the app's brain as it is, and a brain that is not
 *   loaded or cannot listen leaves the recording kept and unwritten.
 * - It writes down only while its screen is in front. Leaving stops the window under way and
 *   throws that window away; the windows already finished are on the shelf, and "Write it down"
 *   carries on from them. So the chat's Stop and a brain switch, which live on other screens,
 *   never land on a window that will be believed. A window the brain was changed under is thrown
 *   away as well ([Listener.transcribe]).
 * - A silent window is never sent: asked about silence, the brain makes something up.
 * - What was said goes into the documents library once, whole, when the last window is done.
 *   Never into Memories (ADR 0012: only what the person asks to be remembered, in their words).
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-09
 * Prior: none (new file).
 * Context: Kev, 2026-12-09: "would love a recorder with a beautiful visualizer, transcription, and
 * everything pushed into memory".
 * Confidence: 0.6. Tested against fakes for every rule above. Not run on a phone, and not with a
 * real voice.
 */
class Recorder(
    private val microphone: Microphone,
    private val shelf: RecordingShelf,
    private val library: TranscriptLibrary,
    private val listener: Listener,
    /** A moment as the phone writes a short date and time: "9 Dec, 21:05". */
    private val whenText: (Long) -> String,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher? = null,
) {
    private val _state = MutableStateFlow(RecorderUiState())
    val state: StateFlow<RecorderUiState> = _state.asStateFlow()

    private var recordingJob: Job? = null
    private var writingJob: Job? = null

    private suspend fun <T> onShelf(work: () -> T): T = if (io != null) withContext(io) { work() } else work()

    private fun say(notice: String?) = _state.update { it.copy(notice = notice) }

    fun dismissNotice() = say(null)

    /** Reads the shelf and the library. Safe to call again. */
    fun load() {
        scope.launch { refresh() }
    }

    private suspend fun refresh() {
        try {
            val rows =
                onShelf { shelf.recordings() }.map { kept ->
                    val title = RecordingFiles.title(whenText(kept.startedAt))
                    RecordingRow(
                        startedAt = kept.startedAt,
                        title = title,
                        durationMs = kept.durationMs,
                        transcript = library.transcript(kept.startedAt)?.let { RecorderCopy.spoken(it, title) },
                        columns = kept.columns,
                    )
                }
            _state.update { it.copy(rows = rows, loaded = true) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // A fault in the files or the database is not the app's end: the list stays as it was.
            _state.update { it.copy(loaded = true) }
        }
    }

    fun record() {
        if (recordingJob?.isActive == true) return
        _state.update { it.copy(recording = true, elapsedMs = 0, levels = emptyList(), notice = null) }
        recordingJob =
            scope.launch {
                val take =
                    try {
                        microphone.record { level, elapsedMs ->
                            _state.update { it.copy(levels = it.levels + level.coerceIn(0f, 1f), elapsedMs = elapsedMs) }
                        }
                    } finally {
                        _state.update { it.copy(recording = false) }
                    }
                when (take) {
                    Take.Refused -> say(RecorderCopy.MIC_BUSY)
                    Take.TooShort -> say(RecorderCopy.TOO_SHORT)
                    is Take.Kept -> {
                        val columns = Waveform.whole(_state.value.levels)
                        // The picture is a nicety: a recording without one is still a recording.
                        try {
                            onShelf { shelf.keepColumns(take.startedAt, columns) }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            // Drawn flat in the list; the sound is what matters.
                        }
                        refresh()
                        if (take.full) say(RecorderCopy.FULL)
                        transcribe(take.startedAt)
                    }
                }
            }
    }

    /** Stops the recording under way, and keeps it. */
    fun stop() = microphone.stop()

    /** Has the brain write down the recording begun at [startedAt], carrying on from any windows already done. */
    fun transcribe(startedAt: Long) {
        if (writingJob?.isActive == true) return
        when (listener.ready()) {
            Listener.Ready.CANNOT_LISTEN -> return say(RecorderCopy.NEEDS_LISTENER)
            Listener.Ready.NOT_LOADED -> return say(RecorderCopy.NOT_READY)
            Listener.Ready.YES -> Unit
        }
        writingJob =
            scope.launch {
                try {
                    write(startedAt)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // A fault in the files or the database while writing down: said, never the app's end
                    // (this scope outlives the screen, and nothing above it would catch).
                    say(RecorderCopy.FAILED)
                } finally {
                    _state.update { it.copy(transcribing = null, done = 0, of = 0) }
                }
            }
    }

    private suspend fun write(startedAt: Long) {
        val samples = onShelf { shelf.samples(startedAt) } ?: return say(RecorderCopy.FAILED)
        val spans = RecordingSegments.cut(samples, RecordingFiles.SAMPLE_RATE)
        // Only as many as there are windows: a shelf that somehow holds more is not believed past them.
        val pieces = onShelf { shelf.pieces(startedAt) }.take(spans.size).toMutableList()
        _state.update { it.copy(transcribing = startedAt, done = pieces.size, of = spans.size, notice = null) }
        for (index in pieces.size until spans.size) {
            val window = samples.copyOfRange(spans[index].from, spans[index].until)
            val piece =
                if (Loudness.tooQuiet(window)) {
                    ""
                } else {
                    val heard = listener.transcribe(Wav.pcm16(window, RecordingFiles.SAMPLE_RATE))
                    if (heard.isFailure) return say(RecorderCopy.FAILED)
                    Transcripts.clean(heard.getOrNull() ?: return say(RecorderCopy.STOPPED))
                }
            onShelf { shelf.keepPiece(startedAt, piece) }
            pieces += piece
            _state.update { it.copy(done = pieces.size) }
        }
        val transcript = Transcripts.join(pieces)
        if (transcript.isEmpty()) return say(RecorderCopy.NO_SPEECH)
        val title = RecordingFiles.title(whenText(startedAt))
        // Filed once, whole. Anything filed for this recording before goes first: never two.
        library.remove(startedAt)
        library
            .file(startedAt, title, RecorderCopy.filed(title, transcript))
            .onSuccess { onShelf { shelf.dropPieces(startedAt) } }
            .onFailure { say(RecorderCopy.NOT_FILED) }
        refresh()
    }

    /**
     * The person has left the recorder's screen: a recording under way stops and is kept, and a
     * window being written down is abandoned (the finished ones are on the shelf).
     */
    fun left() {
        microphone.stop()
        if (writingJob?.isActive == true) {
            writingJob?.cancel()
            say(RecorderCopy.STOPPED)
        }
    }

    /** What was written down goes first, then the sound: never a transcript left with no recording to check it against. */
    fun delete(startedAt: Long) {
        if (_state.value.transcribing == startedAt) return
        scope.launch {
            try {
                library.remove(startedAt)
                onShelf { shelf.delete(startedAt) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Whatever went: the list below shows what is left.
            }
            refresh()
        }
    }
}
