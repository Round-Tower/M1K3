package app.m1k3.ai.assistant.recorder

import app.m1k3.ai.domain.ai.Wav
import app.m1k3.ai.domain.recorder.RecorderCopy
import app.m1k3.ai.domain.recorder.RecordingFiles
import app.m1k3.ai.domain.recorder.RecordingSegments
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Signed: Kev + claude-fable-5.2, 2026-12-09
 * Prior: none (new file).
 * Context: the recorder's rules, each against fakes. Most come from the challenge of its design
 * that day: never a silent window sent, never a window believed after the brain changed, the
 * finished windows kept when the person leaves, one transcript filed and never two.
 * Confidence: 0.75. The fakes are simpler than a microphone and a brain.
 *
 * Review: Kev + claude-fable-5.2, 2026-12-09 (pre-push reads) — the first set missed that a
 * recording stopped by leaving was then written down with nobody there, that the ten-minute
 * notice was wiped at once, and that "being written down" was said too late for the screen to
 * hold Delete back. Each has a test now, and the shelf's reads run on their own dispatcher in
 * the test that needs the gap to exist.
 *
 * Review: Kev + claude-opus-5-6, 2026-12-31 — M1K3's ears write out of sight (ADR 0016), and the card that watches the
 * recorder never sees a moment that reads as finished before it is. Confidence unchanged.
 * Review: Kev + claude-opus-5-6, 2026-12-31 (pre-push review) — coming back before a failure, and a piece thrown away unseen.
 * Review: Kev + claude-opus-5-6, 2026-12-31 (asking recordings) — the words' times.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RecorderTest {
    private val rate = RecordingFiles.SAMPLE_RATE
    private val scope = TestScope(StandardTestDispatcher())

    private fun speech(seconds: Int) = ShortArray(seconds * rate) { 8_000 }

    private class FakeMicrophone : Microphone {
        var take: Take = Take.Kept(1_000)
        var levels = listOf(0.2f, 0.9f)

        /** Keeps recording until it is asked to stop, as a real one does. */
        var untilStopped = false
        var sawStop = false
        var throws = false

        override suspend fun record(
            stopped: () -> Boolean,
            onLevel: (level: Float, elapsedMs: Long) -> Unit,
        ): Take {
            if (throws) throw java.io.IOException("disk")
            levels.forEachIndexed { i, level -> onLevel(level, (i + 1) * 60L) }
            if (untilStopped) {
                while (!stopped()) kotlinx.coroutines.delay(50)
                sawStop = true
            }
            return take
        }
    }

    private class FakeShelf : RecordingShelf {
        val sound = mutableMapOf<Long, ShortArray>()
        val columns = mutableMapOf<Long, List<Float>>()
        val pieces = mutableMapOf<Long, MutableList<String>>()
        val events = mutableListOf<String>()
        var keepPieceFails = false

        override fun recordings() =
            sound.keys.sortedDescending().map {
                Shelved(it, sound.getValue(it).size * 1000L / 16_000, columns[it].orEmpty())
            }

        override fun has(startedAt: Long) = startedAt in sound

        override fun samples(startedAt: Long) = sound[startedAt]

        override fun keepColumns(
            startedAt: Long,
            columns: List<Float>,
        ) {
            this.columns[startedAt] = columns
        }

        override fun pieces(startedAt: Long) = pieces[startedAt].orEmpty().toList()

        override fun keepPiece(
            startedAt: Long,
            piece: String,
        ) {
            if (keepPieceFails) throw java.io.IOException("disk full")
            pieces.getOrPut(startedAt) { mutableListOf() } += piece
        }

        override fun dropPieces(startedAt: Long) {
            pieces.remove(startedAt)
        }

        val times = mutableMapOf<Long, List<Int>>()

        override fun times(startedAt: Long) = times[startedAt].orEmpty()

        override fun keepTimes(
            startedAt: Long,
            times: List<Int>,
        ) {
            this.times[startedAt] = times
        }

        override fun delete(startedAt: Long) {
            events += "sound gone"
            sound.remove(startedAt)
        }
    }

    private class FakeLibrary(
        private val events: MutableList<String>,
    ) : TranscriptLibrary {
        val filed = mutableMapOf<Long, Filed>()
        var fileFails = false
        var removeFails = false
        var files = 0

        override suspend fun all() = filed.toMap()

        override suspend fun file(
            startedAt: Long,
            title: String,
            content: String,
        ): Result<Unit> {
            if (fileFails) return Result.failure(IllegalStateException("database"))
            files += 1
            filed[startedAt] = Filed(title, content)
            return Result.success(Unit)
        }

        override suspend fun remove(startedAt: Long) {
            if (removeFails) error("database")
            events += "transcript gone"
            filed.remove(startedAt)
        }
    }

    private class FakeListener : Listener {
        var canListen = true
        var starts: ((String) -> List<Int>)? = null
        var unseen = false
        val unseenAsks = mutableListOf<Int>()
        val heard = mutableListOf<Int>()

        /** What each call answers, in order; past the end, "words N". */
        var answers = ArrayDeque<Result<String?>>()
        var hold: CompletableDeferred<Unit>? = null

        /** The call (counted from one) from which [hold] applies; every call by default. */
        var holdFrom = 1

        override fun canListen() = canListen

        override fun worksUnseen() = unseen

        override suspend fun transcribe(
            wav: ByteArray,
            watched: () -> Boolean,
        ): Result<Piece?> {
            if (!watched()) unseenAsks += heard.size + 1
            heard += (wav.size - Wav.HEADER_BYTES) / 2
            if (heard.size >= holdFrom) hold?.await()
            val said = answers.removeFirstOrNull() ?: Result.success("words ${heard.size}.")
            return said.map { text -> text?.let { Piece(it, starts?.invoke(it)) } }
        }
    }

    private val microphone = FakeMicrophone()
    private val shelf = FakeShelf()
    private val library = FakeLibrary(shelf.events)
    private val listener = FakeListener()

    private val title = "Voice note, 9 Dec, 21:05"

    /** Whether the phone is keeping the microphone open out of sight (its card is up). */
    private var held = false

    /** A recorder whose screen is open, as it is whenever anything is pressed. */
    private fun recorder(io: kotlinx.coroutines.CoroutineDispatcher? = null) =
        Recorder(microphone, shelf, library, listener, whenText = { "9 Dec, 21:05" }, scope = scope, io = io, keptGoing = { held }).also {
            it.arrived()
            scope.advanceUntilIdle()
        }

    /** A recording already on the shelf, as the microphone would have left it. */
    private fun kept(
        startedAt: Long = 1_000,
        seconds: Int = 10,
    ) {
        shelf.sound[startedAt] = speech(seconds)
    }

    private fun recordAndWait(recorder: Recorder) {
        kept()
        recorder.record()
        scope.advanceUntilIdle()
    }

    @Test
    fun `a recording is kept, drawn, written down and filed in the documents`() {
        val recorder = recorder()
        recordAndWait(recorder)

        val state = recorder.state.value
        assertFalse(state.recording)
        assertNull(state.transcribing)
        assertEquals(1, state.rows.size)
        assertEquals(title, state.rows.single().title)
        // The library carries the title with the words; the screen shows what was said.
        assertEquals("words 1.", state.rows.single().transcript)
        assertEquals(Filed(title, "$title. words 1."), library.filed.getValue(1_000))
        assertTrue(shelf.columns.getValue(1_000).any { it > 0f })
        assertNull(state.notice)
        assertTrue(state.levels.isEmpty(), "the levels are the picture's once it is drawn, not the screen's to keep")
    }

    @Test
    fun `while it records the screen has every level heard and the time, and Stop ends it`() {
        microphone.untilStopped = true
        val recorder = recorder()
        kept()
        recorder.record()
        scope.runCurrent()

        assertTrue(recorder.state.value.recording)
        assertEquals(listOf(0.2f, 0.9f), recorder.state.value.levels)
        assertEquals(120L, recorder.state.value.elapsedMs)

        recorder.stop()
        scope.advanceUntilIdle()
        assertTrue(microphone.sawStop)
        assertFalse(recorder.state.value.recording)
    }

    @Test
    fun `a stop that comes before the microphone has opened is still there when it looks`() {
        // The security read's case: Record, then Back at once. The stop is the recorder's to hold.
        microphone.untilStopped = true
        val recorder = recorder()
        kept()
        recorder.record()
        recorder.left()
        scope.advanceUntilIdle()

        assertTrue(microphone.sawStop)
        assertFalse(recorder.state.value.recording)
    }

    @Test
    fun `a stop left over from last time does not end the next recording`() {
        microphone.untilStopped = true
        val recorder = recorder()
        recorder.stop()
        kept()
        recorder.record()
        scope.runCurrent()

        assertTrue(recorder.state.value.recording)
        recorder.stop()
        scope.advanceUntilIdle()
    }

    @Test
    fun `a recording too short to keep says so and files nothing`() {
        microphone.take = Take.TooShort
        val recorder = recorder()
        recorder.record()
        scope.advanceUntilIdle()

        assertEquals(RecorderCopy.TOO_SHORT, recorder.state.value.notice)
        assertEquals(0, listener.heard.size)
    }

    @Test
    fun `a microphone that will not open says so`() {
        microphone.take = Take.Refused
        val recorder = recorder()
        recorder.record()
        scope.advanceUntilIdle()

        assertEquals(RecorderCopy.MIC_BUSY, recorder.state.value.notice)
    }

    @Test
    fun `a recording that could not be saved says that, not that it was too short`() {
        microphone.take = Take.Unsaved
        val recorder = recorder()
        recorder.record()
        scope.advanceUntilIdle()
        assertEquals(RecorderCopy.NO_ROOM, recorder.state.value.notice)

        // A microphone that throws is the same story, and goes no further than the screen.
        microphone.throws = true
        recorder.record()
        scope.advanceUntilIdle()
        assertEquals(RecorderCopy.NO_ROOM, recorder.state.value.notice)
        assertFalse(recorder.state.value.recording)
    }

    @Test
    fun `a long recording is written down a window at a time, in order, and filed once`() {
        kept(seconds = 70)
        val recorder = recorder()
        recorder.transcribe(1_000)
        scope.advanceUntilIdle()

        assertEquals(RecordingSegments.cut(speech(70), rate).map { it.size }, listener.heard)
        assertEquals(3, listener.heard.size)
        assertEquals("$title. words 1. words 2. words 3.", library.filed.getValue(1_000).content)
        assertEquals(1, library.files)
        assertTrue(shelf.pieces(1_000).isEmpty(), "once filed, the finished pieces are cleared")
    }

    @Test
    fun `a silent window is never sent to the brain, and leaves no gap`() {
        val sound = speech(70)
        // The whole second window is silence: asked about silence, the brain invents a line.
        val spans = RecordingSegments.cut(sound, rate)
        for (i in spans[1].from until spans[1].until) sound[i] = 0
        shelf.sound[1_000] = sound
        val recorder = recorder()
        recorder.transcribe(1_000)
        scope.advanceUntilIdle()

        assertEquals(2, listener.heard.size)
        assertEquals("$title. words 1. words 2.", library.filed.getValue(1_000).content)
    }

    @Test
    fun `a recording with nothing said in it is kept, and nothing is filed`() {
        shelf.sound[1_000] = ShortArray(10 * rate)
        val recorder = recorder()
        recorder.transcribe(1_000)
        scope.advanceUntilIdle()

        assertEquals(RecorderCopy.NO_SPEECH, recorder.state.value.notice)
        assertTrue(library.filed.isEmpty())
        assertEquals(0, listener.heard.size)
    }

    @Test
    fun `a brain that cannot listen leaves the recording kept and unwritten, and is never asked`() {
        listener.canListen = false
        val recorder = recorder()
        recordAndWait(recorder)

        assertEquals(RecorderCopy.NEEDS_LISTENER, recorder.state.value.notice)
        assertNull(recorder.state.value.rows.single().transcript)
        assertNull(recorder.state.value.transcribing)
        assertEquals(0, listener.heard.size)
    }

    @Test
    fun `when a window fails the finished ones are kept, and writing down carries on from them`() {
        kept(seconds = 70)
        listener.answers = ArrayDeque(listOf(Result.success("One."), Result.failure(IllegalStateException("out of memory"))))
        val recorder = recorder()
        recorder.transcribe(1_000)
        scope.advanceUntilIdle()

        assertEquals(RecorderCopy.FAILED, recorder.state.value.notice)
        assertEquals(listOf("One."), shelf.pieces(1_000))
        assertTrue(library.filed.isEmpty())

        recorder.transcribe(1_000)
        scope.advanceUntilIdle()

        // Two more asks, not three: the first window is not heard again.
        assertEquals(4, listener.heard.size)
        assertEquals("$title. One. words 3. words 4.", library.filed.getValue(1_000).content)
    }

    @Test
    fun `a window the brain was changed under is thrown away, not filed as if it were whole`() {
        kept(seconds = 70)
        listener.answers = ArrayDeque(listOf(Result.success("One."), Result.success(null)))
        val recorder = recorder()
        recorder.transcribe(1_000)
        scope.advanceUntilIdle()

        assertEquals(RecorderCopy.STOPPED, recorder.state.value.notice)
        assertEquals(listOf("One."), shelf.pieces(1_000))
        assertTrue(library.filed.isEmpty())
    }

    @Test
    fun `leaving the screen abandons the window under way and keeps the finished ones`() {
        kept(seconds = 70)
        val recorder = recorder()
        listener.answers = ArrayDeque(listOf(Result.success("One.")))
        // The second window is being heard when the person leaves.
        listener.hold = CompletableDeferred()
        listener.holdFrom = 2
        recorder.transcribe(1_000)
        scope.advanceUntilIdle()
        assertEquals(1_000L, recorder.state.value.transcribing)
        assertEquals(2, listener.heard.size)

        recorder.left()
        scope.advanceUntilIdle()

        assertNull(recorder.state.value.transcribing)
        assertEquals(listOf("One."), shelf.pieces(1_000))
        assertTrue(library.filed.isEmpty())
        assertEquals(RecorderCopy.STOPPED, recorder.state.value.notice)
        assertEquals(2, listener.heard.size, "nothing more is asked of the brain once the person has gone")
    }

    @Test
    fun `writing that leaving cut short carries on when the person is back`() {
        kept(seconds = 70)
        val recorder = recorder()
        listener.answers = ArrayDeque(listOf(Result.success("One.")))
        listener.hold = CompletableDeferred()
        listener.holdFrom = 2
        recorder.transcribe(1_000)
        scope.advanceUntilIdle()
        recorder.left()
        scope.advanceUntilIdle()
        assertTrue(library.filed.isEmpty())

        listener.hold = null
        recorder.arrived()
        scope.advanceUntilIdle()

        assertEquals(1, library.filed.size)
        assertTrue(library.filed.getValue(1_000).content.contains("One."), "the finished window was kept, not heard again")
        assertNull(recorder.state.value.notice)
    }

    @Test
    fun `what is owed is not lost by a second leaving before it is written`() {
        microphone.untilStopped = true
        val recorder = recorder()
        kept()
        recorder.record()
        scope.runCurrent()
        recorder.left()
        scope.advanceUntilIdle()

        // Back for a moment, and gone again while the first window is being heard.
        listener.hold = CompletableDeferred()
        recorder.arrived()
        scope.advanceUntilIdle()
        recorder.left()
        scope.advanceUntilIdle()
        assertTrue(library.filed.isEmpty())

        listener.hold = null
        recorder.arrived()
        scope.advanceUntilIdle()
        assertEquals(1, library.filed.size)
    }

    @Test
    fun `what is owed to a brain that cannot listen is kept, and says so`() {
        microphone.untilStopped = true
        val recorder = recorder()
        kept()
        recorder.record()
        scope.runCurrent()
        recorder.left()
        scope.advanceUntilIdle()

        listener.canListen = false
        recorder.arrived()
        scope.advanceUntilIdle()

        assertEquals(0, listener.heard.size)
        assertEquals(RecorderCopy.NEEDS_LISTENER, recorder.state.value.notice)
        assertEquals(1, recorder.state.value.rows.size)
    }

    @Test
    fun `a recording that ends because the person left is kept, and waits for them to be written down`() {
        // The pre-push read's must-fix: this one was written down in the background, where the
        // chat's Stop could cut a window short and have it filed as whole.
        microphone.untilStopped = true
        val recorder = recorder()
        kept()
        recorder.record()
        scope.runCurrent()

        recorder.left()
        scope.advanceUntilIdle()

        assertFalse(recorder.state.value.recording)
        assertEquals(1, recorder.state.value.rows.size)
        assertEquals(0, listener.heard.size)
        assertNull(recorder.state.value.transcribing)
        assertTrue(library.filed.isEmpty())

        // Back on the screen, it is written down: that is what Stop would have done had they stayed.
        recorder.arrived()
        scope.advanceUntilIdle()
        assertEquals(1, library.filed.size)
    }

    // Kev, 2026-12-09, with the recorder on his Pixel: "It does cancel when recording and M1K3
    // moved to the background".
    @Test
    fun `a recording carries on out of sight while the phone keeps its card up`() {
        microphone.untilStopped = true
        held = true
        val recorder = recorder()
        kept()
        recorder.record()
        scope.runCurrent()

        recorder.left()
        scope.advanceTimeBy(5_000)

        assertTrue(recorder.state.value.recording)
        assertFalse(microphone.sawStop)

        // Stop on the card ends it, with nobody at the screen: kept, and not written down yet.
        recorder.stop()
        scope.advanceUntilIdle()
        assertFalse(recorder.state.value.recording)
        assertEquals(0, listener.heard.size)

        recorder.arrived()
        scope.advanceUntilIdle()
        assertEquals(1, library.filed.size)
    }

    @Test
    fun `back at the screen with the recording still going, it is still going`() {
        microphone.untilStopped = true
        held = true
        val recorder = recorder()
        kept()
        recorder.record()
        scope.runCurrent()
        recorder.left()
        scope.advanceTimeBy(1_000)

        recorder.arrived()
        scope.advanceTimeBy(1_000)
        assertTrue(recorder.state.value.recording)

        recorder.stop()
        scope.advanceUntilIdle()
        assertEquals(1, library.filed.size)
    }

    @Test
    fun `when the card goes with nobody at the screen, the recording stops and is kept`() {
        microphone.untilStopped = true
        held = true
        val recorder = recorder()
        kept()
        recorder.record()
        scope.runCurrent()
        recorder.left()
        scope.advanceTimeBy(1_000)

        held = false
        recorder.letGo()
        scope.advanceUntilIdle()

        assertFalse(recorder.state.value.recording)
        assertEquals(1, recorder.state.value.rows.size)
    }

    @Test
    fun `the card going while the person is at the screen stops nothing`() {
        microphone.untilStopped = true
        val recorder = recorder()
        kept()
        recorder.record()
        scope.runCurrent()

        recorder.letGo()
        scope.advanceTimeBy(1_000)
        assertTrue(recorder.state.value.recording)
        recorder.stop()
        scope.advanceUntilIdle()
    }

    @Test
    fun `closing the recorder ends a recording and keeps it, card or no card`() {
        microphone.untilStopped = true
        held = true
        val recorder = recorder()
        kept()
        recorder.record()
        scope.runCurrent()

        recorder.closed()
        scope.advanceUntilIdle()

        assertFalse(recorder.state.value.recording)
        assertTrue(microphone.sawStop)
        assertEquals(0, listener.heard.size)
    }

    @Test
    fun `a full recording that ended out of sight still says so when it is written down on return`() {
        microphone.take = Take.Kept(1_000, full = true)
        microphone.untilStopped = true
        held = true
        val recorder = recorder()
        kept()
        recorder.record()
        scope.runCurrent()
        recorder.left()
        recorder.stop()
        scope.advanceUntilIdle()
        assertEquals(RecorderCopy.FULL, recorder.state.value.notice)

        recorder.arrived()
        scope.advanceUntilIdle()
        assertEquals(1, library.filed.size)
        assertEquals(RecorderCopy.FULL, recorder.state.value.notice)
    }

    @Test
    fun `a recording deleted before the person is back is not written down on their return`() {
        microphone.untilStopped = true
        val recorder = recorder()
        kept()
        recorder.record()
        scope.runCurrent()
        recorder.left()
        scope.advanceUntilIdle()

        recorder.delete(1_000)
        scope.advanceUntilIdle()
        recorder.arrived()
        scope.advanceUntilIdle()

        assertEquals(0, listener.heard.size)
        assertTrue(library.filed.isEmpty())
    }

    @Test
    fun `nothing is written down while the screen is away, even when asked`() {
        kept(seconds = 70)
        val recorder = recorder()
        recorder.left()
        recorder.transcribe(1_000)
        scope.advanceUntilIdle()

        assertEquals(0, listener.heard.size)
        assertEquals(RecorderCopy.STOPPED, recorder.state.value.notice)
    }

    // M1K3's ears (ADR 0016): nothing on another screen can cut them short, so they need nobody watching.
    @Test
    fun `ears carry on writing when the person leaves, and file it whole`() {
        listener.unseen = true
        listener.hold = CompletableDeferred()
        kept(seconds = 70)
        val recorder = recorder()
        recorder.transcribe(1_000)
        scope.runCurrent()
        assertFalse(recorder.state.value.keepOpen)
        recorder.left()
        listener.hold!!.complete(Unit)
        scope.advanceUntilIdle()
        assertEquals("$title. words 1. words 2. words 3.", library.filed.getValue(1_000).content)
        assertEquals(listOf(2, 3), listener.unseenAsks, "asked as unseen once they had gone")
        assertNull(recorder.state.value.transcribing)
        assertNull(recorder.state.value.notice)
    }

    @Test
    fun `a recording that ends out of sight is written down there and then by the ears`() {
        listener.unseen = true
        held = true
        microphone.untilStopped = true
        val recorder = recorder()
        kept()
        recorder.record()
        scope.runCurrent()
        recorder.left()
        recorder.stop()
        scope.advanceUntilIdle()
        assertEquals("$title. words 1.", library.filed.getValue(1_000).content)
        assertEquals(listOf(1), listener.unseenAsks)
    }

    @Test
    fun `an ask that fails after they went and came back is asked again as if they had stayed`() {
        listener.unseen = true
        listener.hold = CompletableDeferred()
        listener.answers = ArrayDeque(listOf(Result.failure(IllegalStateException("gone"))))
        kept()
        val recorder = recorder()
        recorder.transcribe(1_000)
        scope.runCurrent()
        recorder.left()
        recorder.arrived()
        listener.hold!!.complete(Unit)
        scope.advanceUntilIdle()
        assertEquals("$title. words 2.", library.filed.getValue(1_000).content)
        assertNull(recorder.state.value.notice)
    }

    @Test
    fun `a piece thrown away out of sight is still owed`() {
        listener.unseen = true
        listener.hold = CompletableDeferred()
        listener.answers = ArrayDeque(listOf(Result.success(null)))
        kept()
        val recorder = recorder()
        recorder.transcribe(1_000)
        scope.runCurrent()
        recorder.left()
        listener.hold!!.complete(Unit)
        scope.advanceUntilIdle()
        assertTrue(library.filed.isEmpty())
        recorder.arrived()
        scope.advanceUntilIdle()
        assertEquals("$title. words 2.", library.filed.getValue(1_000).content)
    }

    // The recorder's card watches these: a moment that reads as "nothing left to do" would take it down too soon.
    @Test
    fun `from the end of a recording to the end of its writing there is no idle moment`() {
        listener.unseen = true
        val recorder = recorder()
        kept()
        val seen = mutableListOf<Boolean>()
        val watching = scope.launch(kotlinx.coroutines.test.UnconfinedTestDispatcher(scope.testScheduler)) { recorder.state.collect { seen += it.recording || it.settling || it.transcribing != null } }
        recorder.record()
        scope.advanceUntilIdle()
        watching.cancel()
        assertEquals(listOf(false, true, false), seen.fold(emptyList<Boolean>()) { all, now -> if (all.lastOrNull() == now) all else all + now })
    }

    @Test
    fun `ears that fail out of sight leave the rest for when the person is back`() {
        listener.unseen = true
        listener.hold = CompletableDeferred()
        listener.answers = ArrayDeque(listOf(Result.success("first."), Result.failure(IllegalStateException("gone"))))
        kept(seconds = 50)
        val recorder = recorder()
        recorder.transcribe(1_000)
        scope.runCurrent()
        recorder.left()
        listener.hold!!.complete(Unit)
        scope.advanceUntilIdle()
        assertTrue(library.filed.isEmpty())
        assertEquals(RecorderCopy.STOPPED, recorder.state.value.notice)
        recorder.arrived()
        scope.advanceUntilIdle()
        assertEquals("$title. first. words 3.", library.filed.getValue(1_000).content)
    }

    @Test
    fun `when each word was said is kept from the recording's start, and outlives the pieces`() {
        listener.starts = { text -> text.split(" ").indices.map { it * 100 } }
        kept(seconds = 50)
        val recorder = recorder()
        recorder.transcribe(1_000)
        scope.advanceUntilIdle()
        val times = shelf.times.getValue(1_000)
        assertEquals(4, times.size, "two windows of two words")
        assertEquals(listOf(0, 100), times.take(2))
        assertTrue(times[2] in 27_000..30_000 && times[3] == times[2] + 100, "the second window's are moved along: $times")
        assertTrue(shelf.pieces(1_000).isEmpty())
    }

    @Test
    fun `words with no times, or the wrong number of them, are kept as not known, and later ones keep their place`() {
        var asked = 0
        listener.starts = { text -> if (asked++ == 0) listOf(7) else text.split(" ").indices.map { it * 100 } }
        shelf.pieces[1_000] = mutableListOf()
        kept(seconds = 50)
        val recorder = recorder()
        recorder.transcribe(1_000)
        scope.advanceUntilIdle()
        assertEquals(listOf(-1, -1), shelf.times.getValue(1_000).take(2))
        assertTrue(shelf.times.getValue(1_000)[2] > 27_000)
    }

    @Test
    fun `being written down is said at once, before the sound has even been read`() {
        // With the shelf on its own dispatcher there is a real gap while 19 MB is read: the screen
        // must already be holding Delete and Record back in it.
        kept()
        val recorder = recorder(io = StandardTestDispatcher(scope.testScheduler))
        recorder.transcribe(1_000)

        assertEquals(1_000L, recorder.state.value.transcribing)

        recorder.delete(1_000)
        recorder.record()
        scope.advanceUntilIdle()

        assertTrue(shelf.sound.containsKey(1_000), "not deleted from under the brain")
        assertEquals(1, library.filed.size)
        assertEquals(RecorderCopy.WRITING_FIRST, recorder.state.value.notice)
    }

    @Test
    fun `one recording is written down at a time`() {
        kept(seconds = 10)
        kept(startedAt = 2_000, seconds = 10)
        listener.hold = CompletableDeferred()
        val recorder = recorder()
        recorder.transcribe(1_000)
        scope.runCurrent()
        recorder.transcribe(2_000)
        recorder.transcribe(1_000)
        scope.runCurrent()

        assertEquals(1, listener.heard.size)
        listener.hold?.complete(Unit)
        scope.advanceUntilIdle()
        assertEquals(setOf(1_000L), library.filed.keys)
    }

    @Test
    fun `writing a recording down again replaces what was filed, never adds a second`() {
        kept()
        val recorder = recorder()
        recorder.transcribe(1_000)
        scope.advanceUntilIdle()
        recorder.transcribe(1_000)
        scope.advanceUntilIdle()

        assertEquals(1, library.filed.size)
        assertEquals(2, library.files)
    }

    @Test
    fun `a transcript that cannot be filed keeps its pieces for another try`() {
        kept()
        library.fileFails = true
        val recorder = recorder()
        recorder.transcribe(1_000)
        scope.advanceUntilIdle()

        assertEquals(RecorderCopy.NOT_FILED, recorder.state.value.notice)
        assertEquals(listOf("words 1."), shelf.pieces(1_000))
    }

    @Test
    fun `a fault in the files while writing down is said, and goes no further`() {
        kept()
        shelf.keepPieceFails = true
        val recorder = recorder()
        recorder.transcribe(1_000)
        scope.advanceUntilIdle()

        assertEquals(RecorderCopy.FAILED, recorder.state.value.notice)
        assertNull(recorder.state.value.transcribing)
        assertTrue(library.filed.isEmpty())
    }

    @Test
    fun `deleting takes what was written down first, then the sound`() {
        val recorder = recorder()
        recordAndWait(recorder)
        shelf.events.clear()

        recorder.delete(1_000)
        scope.advanceUntilIdle()

        assertEquals(listOf("transcript gone", "sound gone"), shelf.events)
        assertTrue(recorder.state.value.rows.isEmpty())
    }

    @Test
    fun `when the transcript will not go, the sound stays too, and it says so`() {
        val recorder = recorder()
        recordAndWait(recorder)
        library.removeFails = true

        recorder.delete(1_000)
        scope.advanceUntilIdle()

        assertTrue(shelf.sound.containsKey(1_000))
        assertEquals(1, library.filed.size)
        assertEquals(RecorderCopy.NOT_DELETED, recorder.state.value.notice)
    }

    @Test
    fun `a full recording says it stopped itself, and still says so once it is written down`() {
        microphone.take = Take.Kept(1_000, full = true)
        val recorder = recorder()
        recordAndWait(recorder)

        assertEquals(1, library.filed.size)
        assertEquals(RecorderCopy.FULL, recorder.state.value.notice)
    }

    @Test
    fun `a go that was abandoned does not wipe the progress of the one after it`() {
        kept(seconds = 70)
        val recorder = recorder()
        listener.hold = CompletableDeferred()
        recorder.transcribe(1_000)
        scope.runCurrent()
        recorder.left()
        // Back at once, before the abandoned go has finished unwinding.
        recorder.arrived()
        listener.hold = CompletableDeferred()
        recorder.transcribe(1_000)
        scope.runCurrent()

        assertEquals(1_000L, recorder.state.value.transcribing)
        listener.hold?.complete(Unit)
        scope.advanceUntilIdle()
        assertEquals(1, library.filed.size)
    }
}
