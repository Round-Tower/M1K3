package app.m1k3.ai.domain.avatar

import kotlin.random.Random

/**
 * Conway's Game of Life on a grid that wraps at every edge: the pixel field
 * behind M1K3's face. Immutable; [step] returns the next generation.
 *
 * Kev, 2026-12-04: "CRT Pixel Conway's Game as our window background?
 * Animated? ... we could also animate it on thinking, and speech."
 *
 * It is M1K3's layer (pixel, greyscale, CRT: macos/docs/DESIGN_DOCTRINE.md,
 * principle 1), it costs a few hundred additions a tick where the 3D face
 * costs a renderer, and it starts from the face itself ([opening]).
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-04, Confidence 0.8 for the rules
 * (pure and tested), 0.5 for the tempo and brightness numbers, which are a
 * first guess to be judged on a phone. Prior: none (new file).
 *
 * Review: Kev + claude-fable-5.2, 2026-12-04 (later, from the code review) —
 * rest now feeds on a slow beat as well: the settled check sees still and
 * period-2 fields only, so a lone glider or a pulsar could be all that moved
 * for ever. Confidence unchanged.
 */
class LifeField private constructor(
    val cols: Int,
    val rows: Int,
    private val cells: BooleanArray,
) {
    val population: Int get() = cells.count { it }

    /** Whether the cell is alive. Coordinates outside the grid wrap round. */
    fun isAlive(
        col: Int,
        row: Int,
    ): Boolean = cells[index(col, row)]

    /** The next generation: a live cell with 2 or 3 neighbours lives on, a dead one with exactly 3 is born. */
    fun step(): LifeField {
        val next = BooleanArray(cells.size)
        for (row in 0 until rows) {
            for (col in 0 until cols) {
                var neighbours = 0
                for (dr in -1..1) {
                    for (dc in -1..1) {
                        if ((dr != 0 || dc != 0) && cells[index(col + dc, row + dr)]) neighbours += 1
                    }
                }
                val alive = cells[row * cols + col]
                next[row * cols + col] = neighbours == 3 || (alive && neighbours == 2)
            }
        }
        return LifeField(cols, rows, next)
    }

    /** This field with [pattern] switched on at an offset. Wraps; never switches a cell off. */
    fun stamped(
        pattern: Collection<FaceCell>,
        atCol: Int = 0,
        atRow: Int = 0,
    ): LifeField {
        val next = cells.copyOf()
        for (cell in pattern) next[index(atCol + cell.col, atRow + cell.row)] = true
        return LifeField(cols, rows, next)
    }

    private fun index(
        col: Int,
        row: Int,
    ): Int = row.mod(rows) * cols + col.mod(cols)

    override fun equals(other: Any?): Boolean =
        other is LifeField && other.cols == cols && other.rows == rows && other.cells.contentEquals(cells)

    override fun hashCode(): Int = 31 * (31 * cols + rows) + cells.contentHashCode()

    companion object {
        fun empty(
            cols: Int,
            rows: Int,
        ): LifeField {
            require(cols > 0 && rows > 0) { "a field needs at least one cell" }
            return LifeField(cols, rows, BooleanArray(cols * rows))
        }

        /**
         * Where every run starts: M1K3's own face in the middle, and a few
         * long-lived seeds around it so the field is still going long after
         * the face has dissolved. The same field every time.
         */
        fun opening(
            cols: Int,
            rows: Int,
        ): LifeField {
            val random = Random(OPENING_SEED)
            var field =
                empty(cols, rows).stamped(
                    PixelFace.litCells(0.0),
                    atCol = (cols - PixelFace.COLS) / 2,
                    atRow = (rows - PixelFace.ROWS) / 2,
                )
            repeat(OPENING_SEEDS) {
                field = field.stamped(LifePatterns.rPentomino, random.nextInt(cols), random.nextInt(rows))
            }
            return field
        }

        private const val OPENING_SEED = 1983
        private const val OPENING_SEEDS = 4
    }
}

/** Small patterns to feed a field with, as offsets from their top-left corner. */
object LifePatterns {
    /** Five cells that walk one cell down and right every four generations. */
    val glider: List<FaceCell> =
        listOf(FaceCell(1, 0), FaceCell(2, 1), FaceCell(0, 2), FaceCell(1, 2), FaceCell(2, 2))

    /** Five cells that take over a thousand generations to settle on an open plane. */
    val rPentomino: List<FaceCell> =
        listOf(FaceCell(1, 0), FaceCell(2, 0), FaceCell(0, 1), FaceCell(1, 1), FaceCell(1, 2))
}

/**
 * What M1K3 is doing, as the field shows it: how fast generations pass, how
 * bright the cells are, and how often fresh cells are fed in.
 */
enum class LifeMood(
    val generationsPerSecond: Float,
    /** The alpha of a live cell. Kept low: the field sits behind text. */
    val brightness: Float,
    /** Feed a new pattern in every this many generations, as well as whenever the field has settled. */
    val feedEvery: Int,
) {
    // At rest the settled check does most of the feeding. The slow beat (two
    // minutes) is for what that check cannot see: a field left with only a
    // period-3 pulsar, or one glider circling the wrapped grid for ever.
    REST(generationsPerSecond = 2f, brightness = 0.07f, feedEvery = 240),
    SPEAKING(generationsPerSecond = 5f, brightness = 0.11f, feedEvery = 24),
    THINKING(generationsPerSecond = 9f, brightness = 0.14f, feedEvery = 8),
}

/**
 * A field over time: the current generation, the one before it (for the
 * phosphor afterglow of cells that just went dark), and enough memory to
 * notice the field has settled or died, so it can be fed and never stops.
 */
data class LifeRun(
    val field: LifeField,
    val previous: LifeField? = null,
    val generation: Int = 0,
    private val unchangedFor: Int = 0,
) {
    /** Whether the cell was alive last generation and is not now. */
    fun justDied(
        col: Int,
        row: Int,
    ): Boolean = previous?.isAlive(col, row) == true && !field.isAlive(col, row)

    /** One generation on, fed according to [mood]. [random] chooses where food lands. */
    fun advance(
        mood: LifeMood,
        random: Random,
    ): LifeRun {
        var next = field.step()
        // Settled means still, or flipping between two states (blinkers), which reads as still.
        val repeating = next == field || next == previous
        val stale = if (repeating) unchangedFor + 1 else 0
        val hungry = next.population == 0 || stale >= SETTLED_AFTER
        val fedByMood = mood.feedEvery > 0 && (generation + 1) % mood.feedEvery == 0
        var staleNow = stale
        if (hungry || fedByMood) {
            val pattern = if (hungry) LifePatterns.rPentomino else LifePatterns.glider
            next = next.stamped(pattern, random.nextInt(next.cols), random.nextInt(next.rows))
            staleNow = 0
        }
        return LifeRun(
            field = next,
            previous = field,
            generation = generation + 1,
            unchangedFor = staleNow,
        )
    }

    companion object {
        /** Generations of no change before a field counts as settled and is fed. */
        const val SETTLED_AFTER = 6
    }
}
