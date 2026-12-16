package app.m1k3.ai.domain.recorder

import app.m1k3.ai.domain.ai.Loudness

/**
 * The recorder's picture: a row of columns, each a stack of square cells, mirrored about the
 * middle line when drawn. While recording, the newest moment is the rightmost column ([live]).
 * Once stopped, the whole recording is squeezed into the same row ([whole]), and that one
 * picture then carries the transcription's progress ([washed]) and the playhead ([reached]).
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-09
 * Prior: none (new file). The level itself is [app.m1k3.ai.domain.ai.Loudness.level], as Look's
 * listening bar uses.
 * Context: Kev, 2026-12-09: "would love a recorder with a beautiful visualizer". Square cells
 * because M1K3's face and its titles are made of pixels.
 * Confidence: 0.7 for the sums (tested). The look is unjudged until Kev sees it on the phone.
 */
object Waveform {
    /** Columns across the row. */
    const val COLUMNS = 48

    /** Cells a column can light on each side of the middle line. */
    const val ROWS = 9

    /** The same on the recorder's stage, where the picture is the whole middle of the screen. */
    const val STAGE_ROWS = 14

    /** The last [columns] levels, newest on the right; a recording younger than the row begins in silence. */
    fun live(
        levels: List<Float>,
        columns: Int = COLUMNS,
    ): List<Float> {
        val newest = levels.takeLast(columns).map { it.coerceIn(0f, 1f) }
        return List(columns - newest.size) { 0f } + newest
    }

    /** The whole recording across [columns]: each column is the average loudness of its share of the time. */
    fun whole(
        levels: List<Float>,
        columns: Int = COLUMNS,
    ): List<Float> {
        if (levels.isEmpty()) return List(columns) { 0f }
        return List(columns) { column ->
            val from = (column.toLong() * levels.size / columns).toInt()
            val until = ((column + 1).toLong() * levels.size / columns).toInt().coerceAtLeast(from + 1).coerceAtMost(levels.size)
            val first = from.coerceAtMost(levels.size - 1)
            var sum = 0f
            for (i in first until until) sum += levels[i].coerceIn(0f, 1f)
            sum / (until - first)
        }
    }

    /**
     * The whole recording's picture from its sound alone, for one that has none saved (a recording
     * mended after a crash): loudness read at the pace the microphone reports it, then squeezed.
     */
    fun of(
        samples: ShortArray,
        sampleRate: Int,
        columns: Int = COLUMNS,
    ): List<Float> {
        val step = (sampleRate / READINGS_A_SECOND).coerceAtLeast(1)
        val levels = (0 until samples.size / step).map { Loudness.level(samples, it * step, step) }
        return whole(levels, columns)
    }

    private const val READINGS_A_SECOND = 16

    /**
     * How many of a column's [rows] cells are lit. Anything heard at all lights one; the rest are
     * spent on the loud half of the scale ([QUIET] up), because that is where speech sits and a
     * column drawn straight from the level is nearly full for every word.
     */
    fun cells(
        level: Float,
        rows: Int = ROWS,
    ): Int {
        if (level <= 0f) return 0
        val shaped = (level.coerceAtMost(1f) - QUIET) / (1f - QUIET)
        return kotlin.math.round(shaped * rows).toInt().coerceIn(1, rows)
    }

    /** The level under which a sound gets one cell and no more: half the scale, thirty decibels under full. */
    private const val QUIET = 0.5f

    /** How many columns, from the left, the transcription has covered: [done] pieces [of] them all. */
    fun washed(
        columns: Int,
        done: Int,
        of: Int,
    ): Int = if (of <= 0) 0 else (columns.toLong() * done.coerceIn(0, of) / of).toInt()

    /** The column playback has reached, [atMs] into a recording [ofMs] long. */
    fun reached(
        columns: Int,
        atMs: Long,
        ofMs: Long,
    ): Int = if (ofMs <= 0) 0 else (columns * atMs.coerceIn(0, ofMs) / ofMs).toInt()
}
