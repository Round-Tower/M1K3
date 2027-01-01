package app.m1k3.ai.assistant.recorder

import app.m1k3.ai.domain.ai.Loudness
import app.m1k3.ai.domain.ai.Wav
import app.m1k3.ai.domain.recorder.RecorderCopy
import app.m1k3.ai.domain.recorder.RecordingFiles
import app.m1k3.ai.domain.recorder.RecordingMoments
import app.m1k3.ai.domain.recorder.RecordingSegments
import app.m1k3.ai.domain.recorder.Transcripts
import app.m1k3.ai.domain.recorder.Waveform
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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

    /** The recording could not be written to the phone: no room, or the disk gave out. */
    data object Unsaved : Take
}

/** The microphone. One recording at a time. */
interface Microphone {
    /**
     * Records until [stopped] answers true or the cap, telling [onLevel] how loud it is (0..1)
     * and how long it has run. The stop is the caller's to hold and is asked for, not sent: a
     * stop that lands before the microphone has even opened is still there when it looks
     * (pre-push reviews, 2026-12-09: a flag inside the microphone was reset as it started, and
     * a quick Back after Record left it running with the screen gone).
     */
    suspend fun record(
        stopped: () -> Boolean,
        onLevel: (level: Float, elapsedMs: Long) -> Unit,
    ): Take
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

    /** Whether that recording's sound is here. A look and no more: [recordings] mends and draws, and is the recorder's alone. */
    fun has(startedAt: Long): Boolean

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

    /**
     * When each word of the pieces so far began, in milliseconds from the recording's start
     * ([app.m1k3.ai.domain.recorder.RecordingMoments.UNKNOWN] where not known); empty when none are kept. They outlive
     * [dropPieces]: they are how a sentence is found in the sound later.
     */
    fun times(startedAt: Long): List<Int>

    /** Puts [times] in the place of what was kept. */
    fun keepTimes(
        startedAt: Long,
        times: List<Int>,
    )

    fun dropPieces(startedAt: Long)

    fun delete(startedAt: Long)
}

/** A transcript as the library holds it. */
data class Filed(
    val title: String,
    val content: String,
)

/** The documents library, as much of it as transcripts need. */
interface TranscriptLibrary {
    /** Every transcript filed, by the moment its recording began. */
    suspend fun all(): Map<Long, Filed>

    /** Files [content] whole, or fails: never a transcript with words missing. */
    suspend fun file(
        startedAt: Long,
        title: String,
        content: String,
    ): Result<Unit>

    /** Removes what was filed for that recording. Throws when it could not: the caller must not then delete the sound. */
    suspend fun remove(startedAt: Long)
}

/** What one window of a recording says. [starts] has a time for each of its words, in milliseconds from the window's start; null when whoever listened has none. */
data class Piece(
    val text: String,
    val starts: List<Int>? = null,
)

/** The brain's ear. */
interface Listener {
    /** Whether the app's brain, as it is now, can listen at all. */
    fun canListen(): Boolean

    /**
     * Whether it can be believed with the recorder out of sight: nothing on another screen can cut its work short, as
     * the chat's Stop and a brain switch do a brain's.
     */
    fun worksUnseen(): Boolean = false

    /** What the person is told when it cannot. */
    fun cannotSays(): String = RecorderCopy.NEEDS_LISTENER

    /**
     * What is said in [wav]. A null success means the brain was changed while it listened, so
     * what came back may be cut short and is thrown away.
     */
    suspend fun transcribe(
        wav: ByteArray,
        /** Whether the person is at the recorder, asked at the moment it matters: they can leave during the work. */
        watched: () -> Boolean = { true },
    ): Result<Piece?>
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
    /** A recording has just ended and is being put away: what happens to it next is not yet decided. */
    val settling: Boolean = false,
    val elapsedMs: Long = 0,
    /** Every level heard in the recording under way. */
    val levels: List<Float> = emptyList(),
    /** The recording being written down, and how far it has got. */
    val transcribing: Long? = null,
    /** Whether that needs the recorder kept open. */
    val keepOpen: Boolean = false,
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
 * - A brain writes down only while its screen is in front ([arrived], [left]); M1K3's ears carry on
 *   out of sight ([Listener.worksUnseen], ADR 0016). With a brain, leaving stops the
 *   window under way and throws that window away; the windows already finished are on the shelf,
 *   and "Write it down" carries on from them. A recording that ends with nobody at the screen is
 *   kept, and written down when they are back.
 * - A recording carries on out of sight only while the phone shows its card ([keptGoing]), and
 *   never behind another of M1K3's own screens ([closed]). This matters because the chat's Stop and a
 *   brain switch cut an answer short and still call it a success: they live on other screens, so
 *   a window is only believed while this one is open. A window the brain was changed under is
 *   thrown away as well ([Listener.transcribe]).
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
 *
 * Review: Kev + claude-fable-5.2, 2026-12-09 (the pre-push quality and security reads) — the
 * first cut broke its own rule: a recording stopped by leaving was written down with nobody
 * there, because only a writing already under way was cancelled. Presence is now a thing the
 * recorder knows. Also: the stop is held here and asked for by the microphone; "being written
 * down" is said before the sound is read, so the screen cannot offer Delete or Record in the
 * gap; a transcript that will not go leaves its sound in place; the ten-minute notice is no
 * longer wiped by the writing that follows it. Confidence 0.65.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-09 (late) — Kev, with the recorder on his Pixel: "It
 * does cancel when recording and M1K3 moved to the background". Leaving used to stop every
 * recording. Now a recording carries on out of sight while the phone keeps its card up
 * ([keptGoing], [letGo]); closing the recorder inside M1K3 still stops it ([closed]); and a
 * recording that ended with nobody there is written down when they are back ([owed]), not left
 * for them to find in the list. Writing down is unchanged: only with the screen in front. Kev,
 * asked whether carrying on was what he meant: "Yes pal, background recording is what I meant".
 * From the pre-push read of this change: writing cut short by leaving is owed too, so a second
 * leaving does not lose it, and a write asked for with nobody there reads nothing.
 * Confidence 0.6: tested against fakes; the card and the microphone behind it are Android's,
 * and are tried on the emulator only.
 *
 * Review: Kev + claude-opus-5-6, 2026-12-31 — what is said when nothing can listen is the listener's ([Listener.cannotSays]),
 * since there may be ears to get (ADR 0016). Confidence unchanged.
 *
 * Review: Kev + claude-opus-5-6, 2026-12-31 (later) — M1K3's ears write down out of sight ([Listener.worksUnseen]; Kev: "let's do
 * those follow ups"). A brain still waits for the person, because its answer can be cut short from another screen. Confidence
 * 0.7: tested against fakes; the screen-off half is Android's (RecorderService).
 * Review: Kev + claude-opus-5-6, 2026-12-31 (pre-push review) — the listener is told whether the person is watching at the moment
 * it matters; an ask that fails after they came back is asked again; a piece thrown away unseen is owed. Confidence 0.75.
 * Review: Kev + claude-opus-5-6, 2026-12-31 (asking recordings) — when each word was said is kept beside the recording
 * ([RecordingShelf.times]), so an answer can be taken back to the sound. Confidence 0.75.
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
    /**
     * Whether the phone is keeping the microphone open with the recorder out of sight (on Android,
     * the recorder's foreground service with its card up). Asked at the moment the person leaves.
     */
    private val keptGoing: () -> Boolean = { false },
) {
    private val _state = MutableStateFlow(RecorderUiState())
    val state: StateFlow<RecorderUiState> = _state.asStateFlow()

    private var recordingJob: Job? = null
    private var writingJob: Job? = null

    /** Asked for by the microphone as it records. */
    @Volatile
    private var stopWanted = false

    /** Whether the recorder's screen is in front: the only time a brain writes anything down ([mayWrite]). */
    @Volatile
    private var present = false
    private var departures = 0

    /**
     * A recording still to be written down when the person is back, and the notice it ended
     * with: one that ended with nobody at the screen, or one whose writing their leaving cut short. Only ever touched on the recorder's own scope's thread.
     */
    private var owed: Pair<Long, String?>? = null

    /** One reading of the shelf and the library at a time: a stale list never lands on a fresh one. */
    private val reading = Mutex()

    private suspend fun <T> onShelf(work: () -> T): T = if (io != null) withContext(io) { work() } else work()

    private fun say(notice: String?) = _state.update { it.copy(notice = notice) }

    fun dismissNotice() = say(null)

    /** The recorder's screen is in front. */
    fun arrived() {
        present = true
        load()
        // What ended while they were away is written down now, as Stop would have done had they stayed.
        owed?.let { (startedAt, saying) -> startWriting(startedAt, saying) }
    }

    /** Reads the shelf and the library. Safe to call again. */
    fun load() {
        scope.launch { refresh() }
    }

    private suspend fun refresh() {
        try {
            reading.withLock {
                val filed = library.all()
                val rows =
                    onShelf { shelf.recordings() }.map { kept ->
                        RecordingRow(
                            startedAt = kept.startedAt,
                            title = RecordingFiles.title(whenText(kept.startedAt)),
                            durationMs = kept.durationMs,
                            transcript = filed[kept.startedAt]?.let { RecorderCopy.spoken(it.content, it.title) },
                            columns = kept.columns,
                        )
                    }
                _state.update { it.copy(rows = rows, loaded = true) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // A fault in the files or the database is not the app's end: the list stays as it was.
            _state.update { it.copy(loaded = true) }
        }
    }

    fun record() {
        if (recordingJob?.isActive == true || writingJob?.isActive == true) return
        stopWanted = false
        _state.update { it.copy(recording = true, elapsedMs = 0, levels = emptyList(), notice = null) }
        recordingJob =
            scope.launch {
                val take =
                    try {
                        microphone.record({ stopWanted }) { level, elapsedMs ->
                            _state.update { it.copy(levels = it.levels + level.coerceIn(0f, 1f), elapsedMs = elapsedMs) }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        Take.Unsaved
                    } finally {
                        _state.update { it.copy(recording = false, settling = true) }
                    }
                try {
                when (take) {
                    Take.Refused -> say(RecorderCopy.MIC_BUSY)
                    Take.TooShort -> say(RecorderCopy.TOO_SHORT)
                    Take.Unsaved -> say(RecorderCopy.NO_ROOM)
                    is Take.Kept -> {
                        val columns = Waveform.whole(_state.value.levels)
                        _state.update { it.copy(levels = emptyList()) }
                        // The picture is a nicety: a recording without one is still a recording.
                        try {
                            onShelf { shelf.keepColumns(take.startedAt, columns) }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            // Drawn from the sound when the shelf is next read.
                        }
                        refresh()
                        val stoppedItself = if (take.full) RecorderCopy.FULL else null
                        // Written down only with the person there (ADR 0013, decision 6): a recording that
                        // ended because they left waits for them.
                        if (mayWrite()) {
                            startWriting(take.startedAt, saying = stoppedItself)
                        } else {
                            owed = take.startedAt to stoppedItself
                            say(stoppedItself)
                        }
                    }
                }
                } finally {
                    _state.update { it.copy(settling = false) }
                }
            }
    }

    /** With the person there, always; out of sight, only by a listener that can be believed then. */
    private fun mayWrite(): Boolean = present || (listener.canListen() && listener.worksUnseen())

    /** Stops the recording under way, and keeps it. */
    fun stop() {
        stopWanted = true
    }

    /** Has the brain write down the recording begun at [startedAt], carrying on from any windows already done. */
    fun transcribe(startedAt: Long) = startWriting(startedAt, saying = null)

    /** [saying] is a notice that must outlast the start of the writing (the ten-minute stop). */
    private fun startWriting(
        startedAt: Long,
        saying: String?,
    ) {
        if (writingJob?.isActive == true || _state.value.recording) return
        // Asked for with nobody at the screen: nothing is read and nothing is heard.
        if (!mayWrite()) return say(RecorderCopy.STOPPED)
        if (owed?.first == startedAt) owed = null
        if (!listener.canListen()) return say(listOfNotNull(saying, listener.cannotSays()).joinToString(" "))
        // Said before the sound is read: the screen must not offer Delete or Record in the gap.
        _state.update { it.copy(transcribing = startedAt, keepOpen = !listener.worksUnseen(), done = 0, of = 0, notice = saying) }
        lateinit var job: Job
        job =
            scope.launch(start = CoroutineStart.LAZY) {
                try {
                    write(startedAt)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // A fault in the files or the database while writing down: said, never the app's end
                    // (this scope outlives the screen, and nothing above it would catch).
                    say(RecorderCopy.FAILED)
                } finally {
                    // Only its own progress: a go that was cancelled may still be finishing when the next begins.
                    if (writingJob === job) _state.update { it.copy(transcribing = null, done = 0, of = 0) }
                }
            }
        writingJob = job
        job.start()
    }

    private suspend fun write(startedAt: Long) {
        val samples = onShelf { shelf.samples(startedAt) } ?: return say(RecorderCopy.FAILED)
        val spans = RecordingSegments.cut(samples, RecordingFiles.SAMPLE_RATE)
        // Only as many as there are windows: a shelf that somehow holds more is not believed past them.
        val pieces = onShelf { shelf.pieces(startedAt) }.take(spans.size).toMutableList()
        val times = onShelf { shelf.times(startedAt) }.toMutableList().also { squareTimes(it, pieces) }
        _state.update { it.copy(done = pieces.size, of = spans.size) }
        for (index in pieces.size until spans.size) {
            if (!mayWrite()) return waitForThem(startedAt)
            val window = samples.copyOfRange(spans[index].from, spans[index].until)
            var starts: List<Int>? = null
            val piece =
                if (Loudness.tooQuiet(window)) {
                    ""
                } else {
                    val wav = Wav.pcm16(window, RecordingFiles.SAMPLE_RATE)
                    _state.update { it.copy(keepOpen = !listener.worksUnseen()) }
                    val heard = hear(wav)
                    if (heard.isFailure) return if (present) say(RecorderCopy.FAILED) else waitForThem(startedAt)
                    val said = heard.getOrNull() ?: return if (present) say(RecorderCopy.STOPPED) else waitForThem(startedAt)
                    starts = said.starts
                    Transcripts.clean(said.text)
                }
            // The times first: a piece with none is squared up when it is read again, one with too many could not be.
            val count = RecordingMoments.words(piece).size
            val from = (spans[index].from * 1_000L / RecordingFiles.SAMPLE_RATE).toInt()
            times += starts?.takeIf { it.size == count }?.map { if (it == RecordingMoments.UNKNOWN) it else it + from } ?: List(count) { RecordingMoments.UNKNOWN }
            onShelf { shelf.keepTimes(startedAt, times) }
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

    /** One time a word: a go that was cut off between keeping the times and the piece left more of one than the other. */
    private fun squareTimes(
        times: MutableList<Int>,
        pieces: List<String>,
    ) {
        val words = pieces.sumOf { RecordingMoments.words(it).size }
        while (times.size > words) times.removeAt(times.lastIndex)
        while (times.size < words) times += RecordingMoments.UNKNOWN
    }

    /**
     * One window. An ask that failed while they were away had no brain to fall back on; if they are here again by the
     * time it fails, it is asked again as it would have been had they stayed.
     */
    private suspend fun hear(wav: ByteArray): Result<Piece?> {
        while (true) {
            val here = present
            val leavings = departures
            val heard = listener.transcribe(wav) { present }
            val wasAway = !here || departures != leavings
            if (heard.isSuccess || !present || !wasAway) return heard
        }
    }

    /**
     * The recorder has gone out of sight (Home, another app, the screen off). A recording under
     * way carries on if the phone is keeping the microphone open for it ([keptGoing]: the card is
     * up, with its Stop); otherwise it stops and is kept. Either way a window a brain is writing down
     * is abandoned (the finished ones are on the shelf) until the person is back; M1K3's ears carry on.
     */
    fun left() {
        present = false
        departures++
        if (!keptGoing()) stopWanted = true
        pauseWriting()
    }

    /**
     * The person closed the recorder themselves (Leave, Back) with M1K3 still in front: a recording
     * under way stops and is kept. It does not carry on behind another of M1K3's screens.
     */
    fun closed() {
        present = false
        departures++
        stopWanted = true
        pauseWriting()
    }

    /** What kept the recording going out of sight has gone: with nobody at the screen, it stops and is kept. */
    fun letGo() {
        if (!present) stopWanted = true
    }

    /** Writing that cannot go on out of sight carries on, from the windows already done, when they are back. */
    private fun waitForThem(startedAt: Long) {
        owed = startedAt to null
        say(RecorderCopy.STOPPED)
    }

    /** Writing cut short by leaving is owed: it carries on, from the windows already done, when they are back. */
    private fun pauseWriting() {
        if (mayWrite()) return
        if (writingJob?.isActive == true) {
            _state.value.transcribing?.let { owed = it to null }
            writingJob?.cancel()
            say(RecorderCopy.STOPPED)
        }
    }

    /**
     * What was written down goes first, then the sound: never a transcript left with no recording
     * to check it against. If the transcript will not go, the sound stays too.
     */
    fun delete(startedAt: Long) {
        if (_state.value.transcribing == startedAt) return say(RecorderCopy.WRITING_FIRST)
        if (owed?.first == startedAt) owed = null
        scope.launch {
            try {
                library.remove(startedAt)
                onShelf { shelf.delete(startedAt) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                say(RecorderCopy.NOT_DELETED)
            }
            refresh()
        }
    }
}
