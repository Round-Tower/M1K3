package app.m1k3.ai.domain.chat

/**
 * The hello arriving through dither instead of being typed. A front crosses the line in reading order at the
 * rhythm the typed hello had ([Greeting.pauses]: a letter is quick, a comma is a breath, the end of a sentence
 * is a beat), and behind it each letter condenses out of an ordered dither over the width of a few letters.
 * Where the front waits, the letters behind it finish arriving, so a breath is taken on whole words.
 *
 * Pure: the time since the screen opened in, and how many letters have arrived (and how many of those are
 * whole) out. [along] turns a count of letters into a distance along a line that may wrap. The drawing, a
 * shader over the line, is `GreetingLine`'s.
 *
 * The idea is dithercn.dev's "dissolve text" (a Bayer threshold reveal); none of its code is here.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-17. Prior: none (new file); the rhythm is [Greeting]'s.
 * Context: Kev, 2026-12-17, on three ways for the hello to arrive through dither, filmed on the emulator:
 * "Up to you pal! Looks good". The sweep was my pick: it keeps the sound of somebody saying it.
 * Confidence: 0.75 for the rules (tested); 0.5 that four letters is the right width for the edge on a phone.
 */
object HelloSweep {
    /** How many letters wide the dithered edge behind the front is. */
    const val EDGE_LETTERS = 4f

    /** The longest the front takes to cross one letter: the typed hello's time for a letter. */
    const val CROSS_MS = 32L

    /** How long the letters behind a waiting front take to finish arriving: the edge's width at a letter's pace. */
    const val SETTLE_MS = 128L

    /** How far the hello has come: letters the [front] has crossed, and how many from the start are [settled] (whole). */
    data class Moment(
        val front: Float,
        val settled: Float,
    )

    /** Where the hello is [elapsedMs] after the screen opened. Neither number ever goes back. */
    fun at(
        elapsedMs: Long,
        line: String,
    ): Moment {
        if (line.isEmpty()) return Moment(0f, 0f)
        val pauses = Greeting.pauses(line)
        var clock = Greeting.LEAD_MS
        var front = 0f
        var settled = 0f
        for (letter in line.indices) {
            if (elapsedMs <= clock) break
            val last = letter == line.lastIndex
            // The wait after the last letter is the settling: there is nothing more to say.
            val pause = if (last) CROSS_MS + SETTLE_MS else pauses[letter]
            val cross = minOf(pause, CROSS_MS)
            val into = elapsedMs - clock
            front = if (cross <= 0L || into >= cross) letter + 1f else letter + into.toFloat() / cross
            // While the front waits here, what is behind it finishes: the edge closes up at a letter's pace.
            val waited = (minOf(into, pause) - cross).coerceAtLeast(0L)
            if (waited > 0L) {
                val closed = letter + 1f - EDGE_LETTERS * (1f - minOf(1f, waited.toFloat() / SETTLE_MS))
                settled = maxOf(settled, closed)
            }
            clock += pause
        }
        // Whatever the front left more than an edge behind is whole in any case.
        return Moment(front = front, settled = maxOf(settled, front - EDGE_LETTERS, 0f))
    }

    /** How long the whole of [line] takes: the typed hello's time, the last letter's crossing, and one settling. */
    fun totalMs(line: String): Long = if (line.isEmpty()) 0L else Greeting.typingMs(line) + CROSS_MS + SETTLE_MS

    /** Whether all of [line] is there and whole. */
    fun landed(
        elapsedMs: Long,
        line: String,
    ): Boolean = elapsedMs >= totalMs(line)

    /** One letter as it is laid out: the line it is on (from 0) and where it starts and ends across that line. */
    data class Letter(
        val line: Int,
        val left: Float,
        val right: Float,
    )

    /** One row of the laid-out hello: where it starts across the screen, and how far [along] the line that is. */
    data class Row(
        val left: Float,
        val start: Float,
    )

    /** The rows of a laid-out hello, in order, laid end to end to make one line. */
    fun rows(laidOut: List<Letter>): List<Row> {
        val rows = ArrayList<Row>()
        var start = 0f
        var index = 0
        while (index < laidOut.size) {
            val row = laidOut[index].line
            var left = laidOut[index].left
            var right = laidOut[index].right
            while (index < laidOut.size && laidOut[index].line == row) {
                left = minOf(left, laidOut[index].left)
                right = maxOf(right, laidOut[index].right)
                index++
            }
            rows += Row(left = left, start = start)
            start += right - left
        }
        return rows
    }

    /**
     * How far along the line [letters] letters in is, its rows laid end to end: part way across the letter it
     * is in, nothing before the start, the whole length at the end. One number, so that the dithered edge
     * behind the front carries on round a row break instead of jumping at it.
     */
    fun along(
        letters: Float,
        laidOut: List<Letter>,
    ): Float {
        if (laidOut.isEmpty() || letters <= 0f) return 0f
        val rows = rows(laidOut)

        // A letter's row, counted in the order the rows come: a layout's own row numbers need not start at 0.
        fun rowOf(letter: Letter): Row =
            rows[
                laidOut
                    .asSequence()
                    .map { it.line }
                    .distinct()
                    .indexOf(letter.line),
            ]
        val index = letters.toInt().coerceAtMost(laidOut.lastIndex)
        val letter = laidOut[index]
        val across = if (letters >= laidOut.size) letter.right else letter.left + (letter.right - letter.left) * (letters - index)
        val row = rowOf(letter)
        return row.start + (across - row.left)
    }

    /** The dithered edge's width on this line: [EDGE_LETTERS] letters of its own average width. */
    fun edgeWidth(laidOut: List<Letter>): Float =
        if (laidOut.isEmpty()) 0f else EDGE_LETTERS * laidOut.sumOf { (it.right - it.left).toDouble() }.toFloat() / laidOut.size
}
