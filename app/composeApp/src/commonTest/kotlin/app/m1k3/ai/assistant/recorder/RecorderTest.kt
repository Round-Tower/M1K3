package app.m1k3.ai.assistant.recorder

import app.m1k3.ai.domain.ai.Wav
import app.m1k3.ai.domain.recorder.RecorderCopy
import app.m1k3.ai.domain.recorder.RecordingFiles
import app.m1k3.ai.domain.recorder.RecordingSegments
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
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
 */
@OptIn(ExperimentalCoroutinesApi::class)
class RecorderTest {
    private val rate = RecordingFiles.SAMPLE_RATE
    private val scope = TestScope(StandardTestDispatcher())

    private fun speech(seconds: Int) = ShortArray(seconds * rate) { 8_000 }

    private class FakeMicrophone : Microphone {
        var take: Take = Take.Kept(1_000)
        var levels = listOf(0.2f, 0.9f)
        val stopped = CompletableDeferred<Unit>()
        var holdUntilStopped = false
        var stops = 0

        override suspend fun record(onLevel: (level: Float, elapsedMs: Long) -> Unit): Take {
            levels.forEachIndexed { i, level -> onLevel(level, (i + 1) * 60L) }
            if (holdUntilStopped) stopped.await()
            return take
        }

        override fun stop() {
            stops += 1
            stopped.complete(Unit)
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

        override fun delete(startedAt: Long) {
            events += "sound gone"
            sound.remove(startedAt)
        }
    }

    private class FakeLibrary(
        private val events: MutableList<String>,
    ) : TranscriptLibrary {
        val filed = mutableMapOf<Long, Pair<String, String>>()
        var fileFails = false
        var files = 0

        override suspend fun transcript(startedAt: Long) = filed[startedAt]?.second

        override suspend fun file(
            startedAt: Long,
            title: String,
            content: String,
        ): Result<Unit> {
            if (fileFails) return Result.failure(IllegalStateException("database"))
            files += 1
            filed[startedAt] = title to content
            return Result.success(Unit)
        }

        override suspend fun remove(startedAt: Long) {
            events += "transcript gone"
            filed.remove(startedAt)
        }
    }

    private class FakeListener : Listener {
        var ready = Listener.Ready.YES
        val heard = mutableListOf<Int>()

        /** What each call answers, in order; past the end, "words N". */
        var answers = ArrayDeque<Result<String?>>()
        var hold: CompletableDeferred<Unit>? = null

        /** The call (counted from one) from which [hold] applies; every call by default. */
        var holdFrom = 1

        override fun ready() = ready

        override suspend fun transcribe(wav: ByteArray): Result<String?> {
            heard += (wav.size - Wav.HEADER_BYTES) / 2
            if (heard.size >= holdFrom) hold?.await()
            return answers.removeFirstOrNull() ?: Result.success("words ${heard.size}.")
        }
    }

    private val microphone = FakeMicrophone()
    private val shelf = FakeShelf()
    private val library = FakeLibrary(shelf.events)
    private val listener = FakeListener()

    private fun recorder() = Recorder(microphone, shelf, library, listener, whenText = { "9 Dec, 21:05" }, scope = scope)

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
        assertEquals("Voice note, 9 Dec, 21:05", state.rows.single().title)
        // The library carries the title line; the screen shows what was said.
        assertEquals("words 1.", state.rows.single().transcript)
        assertEquals("Voice note, 9 Dec, 21:05.\n\nwords 1.", library.filed.getValue(1_000).second)
        assertEquals("Voice note, 9 Dec, 21:05", library.filed.getValue(1_000).first)
        assertTrue(shelf.columns.getValue(1_000).any { it > 0f })
        assertNull(state.notice)
    }

    @Test
    fun `while it records the screen has every level heard and the time`() {
        microphone.holdUntilStopped = true
        val recorder = recorder()
        kept()
        recorder.record()
        scope.runCurrent()

        assertTrue(recorder.state.value.recording)
        assertEquals(listOf(0.2f, 0.9f), recorder.state.value.levels)
        assertEquals(120L, recorder.state.value.elapsedMs)

        recorder.stop()
        scope.advanceUntilIdle()
        assertFalse(recorder.state.value.recording)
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
    fun `a long recording is written down a window at a time, in order, and filed once`() {
        kept(seconds = 70)
        val recorder = recorder()
        recorder.transcribe(1_000)
        scope.advanceUntilIdle()

        assertEquals(RecordingSegments.cut(speech(70), rate).map { it.size }, listener.heard)
        assertEquals(3, listener.heard.size)
        assertEquals("Voice note, 9 Dec, 21:05.\n\nwords 1. words 2. words 3.", library.filed.getValue(1_000).second)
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
        assertEquals("Voice note, 9 Dec, 21:05.\n\nwords 1. words 2.", library.filed.getValue(1_000).second)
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
        listener.ready = Listener.Ready.CANNOT_LISTEN
        val recorder = recorder()
        recordAndWait(recorder)

        assertEquals(RecorderCopy.NEEDS_LISTENER, recorder.state.value.notice)
        assertNull(
            recorder.state.value.rows
                .single()
                .transcript,
        )
        assertEquals(0, listener.heard.size)
    }

    @Test
    fun `a brain that is not loaded yet is not loaded by the recorder`() {
        listener.ready = Listener.Ready.NOT_LOADED
        kept()
        val recorder = recorder()
        recorder.transcribe(1_000)
        scope.advanceUntilIdle()

        assertEquals(RecorderCopy.NOT_READY, recorder.state.value.notice)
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
        assertEquals("Voice note, 9 Dec, 21:05.\n\nOne. words 3. words 4.", library.filed.getValue(1_000).second)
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
    }

    @Test
    fun `leaving the screen stops a recording under way, and it is kept`() {
        microphone.holdUntilStopped = true
        val recorder = recorder()
        kept()
        recorder.record()
        scope.runCurrent()

        recorder.left()
        scope.runCurrent()

        assertTrue(microphone.stops >= 1)
        assertFalse(recorder.state.value.recording)
        assertEquals(1, recorder.state.value.rows.size)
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
        assertTrue(
            recorder.state.value.rows
                .isEmpty(),
        )
    }

    @Test
    fun `a recording being written down is not deleted from under the brain`() {
        kept()
        listener.hold = CompletableDeferred()
        val recorder = recorder()
        recorder.transcribe(1_000)
        scope.runCurrent()

        recorder.delete(1_000)
        scope.runCurrent()

        assertTrue(shelf.sound.containsKey(1_000))
        listener.hold?.complete(Unit)
        scope.advanceUntilIdle()
    }

    @Test
    fun `a full recording says it stopped itself, and is still written down`() {
        microphone.take = Take.Kept(1_000, full = true)
        val recorder = recorder()
        recordAndWait(recorder)

        assertEquals(1, library.filed.size)
    }
}
