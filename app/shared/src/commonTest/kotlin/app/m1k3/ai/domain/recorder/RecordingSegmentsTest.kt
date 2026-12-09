package app.m1k3.ai.domain.recorder

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Signed: Kev + claude-fable-5.2, 2026-12-09
 * Prior: none (new file).
 * Context: Kev, 2026-12-09: "would love a recorder with a beautiful visualizer, transcription, and
 * everything pushed into memory". A recording is transcribed a window at a time.
 * Confidence: 0.8 for the arithmetic; the window length itself is a choice (see RecordingSegments).
 */
class RecordingSegmentsTest {
    private val rate = 1_000 // a thousand samples a second keeps the sums readable

    private fun loud(seconds: Int) = ShortArray(seconds * rate) { 8_000 }

    private fun cut(samples: ShortArray) = RecordingSegments.cut(samples, rate)

    @Test
    fun `nothing recorded is nothing to transcribe`() {
        assertEquals(emptyList(), cut(ShortArray(0)))
    }

    @Test
    fun `a short recording is one piece`() {
        assertEquals(listOf(RecordingSegments.Span(0, 10 * rate)), cut(loud(10)))
    }

    @Test
    fun `a recording a little over the window stays whole, so no scrap of a second is sent alone`() {
        val seconds = RecordingSegments.WINDOW_SECONDS + RecordingSegments.STRETCH_SECONDS
        assertEquals(1, cut(loud(seconds)).size)
        assertEquals(2, cut(loud(seconds + 1)).size)
    }

    @Test
    fun `the pieces cover the whole recording, in order, with nothing twice`() {
        val samples = loud(95)
        val spans = cut(samples)
        assertEquals(0, spans.first().from)
        assertEquals(samples.size, spans.last().until)
        spans.zipWithNext().forEach { (a, b) -> assertEquals(a.until, b.from) }
        assertTrue(spans.all { it.size > 0 })
    }

    @Test
    fun `no piece is longer than the window plus its stretch`() {
        val longest = (RecordingSegments.WINDOW_SECONDS + RecordingSegments.STRETCH_SECONDS) * rate
        assertTrue(cut(loud(200)).all { it.size <= longest })
    }

    @Test
    fun `a cut lands in a pause near the end of its window, not in the middle of a word`() {
        val samples = loud(70)
        // A 300 ms pause, 28.5 s in: inside the last three seconds of the first window.
        for (i in 28_500 until 28_800) samples[i] = 0
        val first = cut(samples).first()
        assertTrue(first.until in 28_500..28_800, "cut at ${first.until}")
    }

    @Test
    fun `a pause too early in the window is not used, as the piece would be needlessly short`() {
        val samples = loud(70)
        for (i in 10_000 until 10_300) samples[i] = 0
        val first = cut(samples).first()
        assertTrue(first.until >= (RecordingSegments.WINDOW_SECONDS - RecordingSegments.SEARCH_SECONDS) * rate, "cut at ${first.until}")
    }

    @Test
    fun `with no pause to find, the cut is as late as the window allows`() {
        val first = cut(loud(70)).first()
        val window = RecordingSegments.WINDOW_SECONDS * rate
        assertTrue(first.until in (window - rate / 5)..window, "cut at ${first.until}")
    }

    @Test
    fun `the quietest pause wins over a merely quieter moment`() {
        val samples = loud(70)
        for (i in 27_500 until 27_800) samples[i] = 2_000 // quieter
        for (i in 29_000 until 29_300) samples[i] = 0 // silent
        assertTrue(cut(samples).first().until in 29_000..29_300)
    }
}
