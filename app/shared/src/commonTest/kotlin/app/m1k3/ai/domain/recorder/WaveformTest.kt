package app.m1k3.ai.domain.recorder

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Signed: Kev + claude-fable-5.2, 2026-12-09
 * Prior: none (new file).
 * Context: the recorder's picture (Kev: "a beautiful visualizer"): columns of square cells, the
 * newest on the right while recording, the whole recording once it has stopped.
 * Confidence: 0.8 for the sums. Whether it is beautiful is for Kev's eye on the phone.
 */
class WaveformTest {
    @Test
    fun `while recording the newest level is the rightmost column and earlier ones are silence`() {
        assertEquals(listOf(0f, 0f, 0.2f, 0.9f), Waveform.live(listOf(0.2f, 0.9f), columns = 4))
    }

    @Test
    fun `once there are more levels than columns only the newest are shown`() {
        assertEquals(listOf(0.3f, 0.4f, 0.5f), Waveform.live(listOf(0.1f, 0.2f, 0.3f, 0.4f, 0.5f), columns = 3))
    }

    @Test
    fun `nothing heard yet is a row of silence, never an empty row`() {
        assertEquals(List(5) { 0f }, Waveform.live(emptyList(), columns = 5))
        assertEquals(List(5) { 0f }, Waveform.whole(emptyList(), columns = 5))
    }

    @Test
    fun `the whole recording is squeezed into the columns, each one the average of its share`() {
        // The average, not the loudest moment: with the loudest, a minute of talk is a flat wall
        // (seen on the emulator, 2026-12-09), and the pauses that give speech its shape are lost.
        val levels = listOf(0.2f, 0.8f, 0.2f, 0.4f, 1f, 0f)
        val whole = Waveform.whole(levels, columns = 3)
        assertEquals(3, whole.size)
        assertTrue(whole[0] in 0.49f..0.51f && whole[1] in 0.29f..0.31f && whole[2] in 0.49f..0.51f, whole.toString())
    }

    @Test
    fun `a recording shorter than the row is stretched across it, not bunched at one end`() {
        assertEquals(listOf(0.5f, 0.5f, 1f, 1f), Waveform.whole(listOf(0.5f, 1f), columns = 4))
    }

    @Test
    fun `levels outside zero to one are held inside it`() {
        assertEquals(listOf(0f, 1f), Waveform.live(listOf(-0.5f, 3f), columns = 2))
        assertEquals(listOf(1f), Waveform.whole(listOf(7f), columns = 1))
    }

    @Test
    fun `a column is whole cells, and anything heard at all lights one`() {
        assertEquals(0, Waveform.cells(0f, rows = 8))
        assertEquals(1, Waveform.cells(0.01f, rows = 8))
        assertEquals(8, Waveform.cells(1f, rows = 8))
        assertEquals(8, Waveform.cells(4f, rows = 8))
    }

    @Test
    fun `the cells are spent on the loud half of the scale, where speech is`() {
        // The level is even steps per decibel down to silence, and talk sits in its top third:
        // drawn straight, every column of speech is nearly full and a pause barely shows.
        assertEquals(1, Waveform.cells(0.5f, rows = 8))
        assertEquals(4, Waveform.cells(0.75f, rows = 8))
        assertTrue(Waveform.cells(0.9f, rows = 8) in 6..7)
    }

    @Test
    fun `the wash covers as much of the row as has been transcribed`() {
        assertEquals(0, Waveform.washed(columns = 48, done = 0, of = 4))
        assertEquals(12, Waveform.washed(columns = 48, done = 1, of = 4))
        assertEquals(48, Waveform.washed(columns = 48, done = 4, of = 4))
    }

    @Test
    fun `a wash with nothing to do, or more done than there is, stays inside the row`() {
        assertEquals(0, Waveform.washed(columns = 48, done = 0, of = 0))
        assertEquals(48, Waveform.washed(columns = 48, done = 9, of = 4))
    }

    @Test
    fun `the playhead is the column the sound has reached`() {
        assertEquals(0, Waveform.reached(columns = 10, atMs = 0, ofMs = 5_000))
        assertEquals(5, Waveform.reached(columns = 10, atMs = 2_500, ofMs = 5_000))
        assertEquals(10, Waveform.reached(columns = 10, atMs = 9_000, ofMs = 5_000))
        assertEquals(0, Waveform.reached(columns = 10, atMs = 100, ofMs = 0))
    }

    @Test
    fun `a recording's picture can be drawn from its sound alone`() {
        // Two seconds: the first silent, the second loud.
        val rate = 1_600
        val samples = ShortArray(2 * rate) { if (it < rate) 0 else 12_000 }
        val columns = Waveform.of(samples, rate, columns = 4)
        assertEquals(4, columns.size)
        assertEquals(listOf(0f, 0f), columns.take(2))
        assertTrue(columns.drop(2).all { it > 0.5f }, columns.toString())
    }

    @Test
    fun `no sound draws a row of silence`() {
        assertEquals(List(4) { 0f }, Waveform.of(ShortArray(0), 16_000, columns = 4))
    }

    @Test
    fun `the row has a width a phone can draw as square cells`() {
        assertTrue(Waveform.COLUMNS in 24..96)
        assertTrue(Waveform.ROWS in 4..16)
        assertTrue(Waveform.STAGE_ROWS > Waveform.ROWS, "the stage's picture is the taller one")
    }
}
