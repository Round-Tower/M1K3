package app.m1k3.ai.domain.download

/**
 * What a download IS, as a person would name it: a brain's file, Big's second engine, the model
 * that finds notes by meaning, M1K3's own voice, Big's eyes and ears.
 */
enum class DownloadKind { BRAIN, ENGINE, NOTES, VOICE, EYES, EARS }

/** One cell of a glyph: column [x] and row [y], from the top left. */
data class Cell(
    val x: Int,
    val y: Int,
)

/**
 * A pixel picture for each thing M1K3 can fetch, and the order its cells light in as the file
 * arrives. Each download wears its own picture, so a person can tell at a glance WHAT is coming
 * down, and the picture fills as the file does.
 *
 * The pictures are drawn below as rows of `#` (on) and `.` (off), eleven by eleven, so they can be
 * read and edited in the source. None is a face: an offer never carries the avatar (Kev,
 * 2026-12-07, of offers and sheets).
 *
 * The order is fixed for good: it is worked out once from the picture itself, never from a random
 * number at call time, so a download that is redrawn, resumed or shown on two screens lights the
 * same cells. Cells arrive roughly from the bottom up, scattered, like something landing; and what
 * is lit at one percent is always the start of what is lit at any higher percent, so a cell never
 * goes dark as a download advances.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-11. Prior: none (new file). Confidence 0.7: the rules
 * are tested; whether each picture reads as its thing at 28 to 72 dp is a person's call that had
 * not been made on a screen when this was written.
 * Review: Kev + claude-opus-5-6, 2026-12-31 — EARS, for the recogniser (ADR 0016). Not yet seen on a screen.
 * Context: Kev, 2026-12-11: "downloads should be handled via the user accepting them, with a nice
 * animation for each required".
 */
object DownloadGlyph {
    const val SIZE = 11

    /** How many rows a cell may arrive ahead of or behind its own: the scatter in "roughly bottom-up". */
    private const val SCATTER_ROWS = 3.0

    private val pictures: Map<DownloadKind, List<String>> =
        mapOf(
            // A brain from the side, folds and stem. Not a face: no two matching holes.
            DownloadKind.BRAIN to
                listOf(
                    "...........",
                    "...#####...",
                    "..#######..",
                    ".###.#####.",
                    ".##.###.##.",
                    ".#######.#.",
                    ".###.####..",
                    "..######...",
                    "....###....",
                    ".....##....",
                    "...........",
                ),
            // A cog: eight teeth round a ring.
            DownloadKind.ENGINE to
                listOf(
                    "....###....",
                    ".#..###..#.",
                    "..#######..",
                    "..##...##..",
                    "###.....###",
                    "###.....###",
                    "###.....###",
                    "..##...##..",
                    "..#######..",
                    ".#..###..#.",
                    "....###....",
                ),
            // A page with its corner folded and two lines of writing.
            DownloadKind.NOTES to
                listOf(
                    "...........",
                    "..#####....",
                    "..#...##...",
                    "..#...####.",
                    "..#......#.",
                    "..#.####.#.",
                    "..#......#.",
                    "..#.####.#.",
                    "..#......#.",
                    "..########.",
                    "...........",
                ),
            // Four bars of sound.
            DownloadKind.VOICE to
                listOf(
                    "...........",
                    "...##......",
                    "...##.##...",
                    "##.##.##...",
                    "##.##.##.##",
                    "##.##.##.##",
                    "##.##.##.##",
                    "##.##.##...",
                    "...##.##...",
                    "...##......",
                    "...........",
                ),
            // One eye: lids and a pupil.
            DownloadKind.EYES to
                listOf(
                    "...........",
                    "...........",
                    "..#######..",
                    ".##.....##.",
                    "##..###..##",
                    "#...###...#",
                    "##..###..##",
                    ".##.....##.",
                    "..#######..",
                    "...........",
                    "...........",
                ),
            // An ear: the rim, the fold inside it, the lobe.
            DownloadKind.EARS to
                listOf(
                    "...#####...",
                    "..##...##..",
                    ".##.....##.",
                    ".#..###..#.",
                    ".#.##.##.#.",
                    ".#.#...#.#.",
                    "......##.#.",
                    ".....##.##.",
                    "..#..#.##..",
                    "..##..##...",
                    "...####....",
                ),
        )

    /** The picture as drawn: [SIZE] rows of [SIZE] characters, `#` on and `.` off. */
    fun rows(kind: DownloadKind): List<String> = pictures.getValue(kind)

    private val shapes: Map<DownloadKind, List<Cell>> =
        DownloadKind.entries.associateWith { kind ->
            rows(kind).flatMapIndexed { y, row -> row.mapIndexedNotNull { x, mark -> if (mark == '#') Cell(x, y) else null } }
        }

    /** Every cell of the picture, left to right and top to bottom. */
    fun cells(kind: DownloadKind): List<Cell> = shapes.getValue(kind)

    private val arrivals: Map<DownloadKind, List<Cell>> =
        DownloadKind.entries.associateWith { kind ->
            cells(kind).sortedWith(
                compareBy<Cell> { (SIZE - 1 - it.y) + scatter(kind, it) }
                    .thenByDescending { it.y }
                    .thenBy { it.x },
            )
        }

    /**
     * A cell's own fixed place in [0, SCATTER_ROWS): an integer mix of where it is and which
     * picture it belongs to. The same every run and on every platform (no Random, no hashCode()).
     */
    private fun scatter(
        kind: DownloadKind,
        cell: Cell,
    ): Double {
        var mixed = (cell.x + 1) * 73_856_093 xor (cell.y + 1) * 19_349_663 xor (kind.ordinal + 1) * 83_492_791
        mixed = mixed xor (mixed ushr 13)
        mixed *= 1_274_126_177
        mixed = mixed xor (mixed ushr 16)
        return (mixed and 0x7fffffff) % 1000 / 1000.0 * SCATTER_ROWS
    }

    /**
     * The cells lit when [percent] of the file is here, in the order they arrived. Nothing at zero
     * or under; everything at a hundred or over; at least one from the first percent.
     */
    fun lit(
        kind: DownloadKind,
        percent: Int,
    ): List<Cell> {
        val order = arrivals.getValue(kind)
        if (percent <= 0) return emptyList()
        if (percent >= 100) return order
        val count = (order.size * percent + 99) / 100 // the ceiling, in whole numbers
        return order.take(count.coerceIn(1, order.size))
    }

    /**
     * The last [tail] cells to arrive at [percent]: the ones a view draws brighter. None before a
     * download starts, and none once it is whole (a finished picture has no newest cell).
     */
    fun fresh(
        kind: DownloadKind,
        percent: Int,
        tail: Int = 3,
    ): List<Cell> {
        if (percent <= 0 || percent >= 100 || tail <= 0) return emptyList()
        return lit(kind, percent).takeLast(tail)
    }

    /** What a screen reader is told in place of the picture. */
    fun spoken(
        percent: Int?,
        landed: Boolean,
    ): String =
        when {
            landed -> "Downloaded"
            percent == null -> "Waiting to download"
            else -> "Downloading, ${percent.coerceIn(0, 100)} percent"
        }
}
