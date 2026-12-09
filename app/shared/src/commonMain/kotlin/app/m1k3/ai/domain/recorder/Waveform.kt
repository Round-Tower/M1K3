package app.m1k3.ai.domain.recorder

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

    /** The last [columns] levels, newest on the right; a recording younger than the row begins in silence. */
    fun live(
        levels: List<Float>,
        columns: Int = COLUMNS,
    ): List<Float> {
        val newest = levels.takeLast(columns).map { it.coerceIn(0f, 1f) }
        return List(columns - newest.size) { 0f } + newest
    }

    /** The whole recording across [columns]: each column is the loudest moment of its share of the time. */
    fun whole(
        levels: List<Float>,
        columns: Int = COLUMNS,
    ): List<Float> {
        if (levels.isEmpty()) return List(columns) { 0f }
        return List(columns) { column ->
            val from = (column.toLong() * levels.size / columns).toInt()
            val until = ((column + 1).toLong() * levels.size / columns).toInt().coerceAtLeast(from + 1).coerceAtMost(levels.size)
            var loudest = 0f
            for (i in from.coerceAtMost(levels.size - 1) until until) loudest = maxOf(loudest, levels[i])
            loudest.coerceIn(0f, 1f)
        }
    }

    /** How many of a column's [rows] cells are lit. Anything heard at all lights one. */
    fun cells(
        level: Float,
        rows: Int = ROWS,
    ): Int {
        if (level <= 0f) return 0
        return kotlin.math.round(level.coerceAtMost(1f) * rows).toInt().coerceIn(1, rows)
    }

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
