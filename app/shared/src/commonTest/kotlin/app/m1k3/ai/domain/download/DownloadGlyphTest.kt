package app.m1k3.ai.domain.download

import kotlin.math.ceil
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Signed: Kev + claude-fable-5.2, 2026-12-11. Prior: none (new file). Confidence 0.85: these hold
 * the glyphs' shape rules and the order cells arrive in; whether a glyph READS as its thing is a
 * person's call, made on the previews.
 * Context: Kev, 2026-12-11: "downloads should be handled via the user accepting them, with a nice
 * animation for each required".
 */
class DownloadGlyphTest {
    private val kinds = DownloadKind.entries

    @Test
    fun `every glyph is eleven rows of eleven cells, on or off`() {
        for (kind in kinds) {
            val rows = DownloadGlyph.rows(kind)
            assertEquals(DownloadGlyph.SIZE, rows.size, "$kind rows")
            for (row in rows) {
                assertEquals(DownloadGlyph.SIZE, row.length, "$kind row '$row'")
                assertTrue(row.all { it == '#' || it == '.' }, "$kind row '$row'")
            }
        }
    }

    @Test
    fun `every glyph is bold enough to read and leaves room to breathe`() {
        for (kind in kinds) {
            assertTrue(DownloadGlyph.cells(kind).size in 35..70, "$kind has ${DownloadGlyph.cells(kind).size} cells")
        }
    }

    @Test
    fun `the cells are the glyph's own, read left to right and top to bottom`() {
        for (kind in kinds) {
            val rows = DownloadGlyph.rows(kind)
            val expected = rows.flatMapIndexed { y, row -> row.mapIndexedNotNull { x, c -> if (c == '#') Cell(x, y) else null } }
            assertEquals(expected, DownloadGlyph.cells(kind), "$kind")
        }
    }

    @Test
    fun `no two downloads wear the same glyph`() {
        val shapes = kinds.map { DownloadGlyph.cells(it).toSet() }
        assertEquals(kinds.size, shapes.toSet().size)
        // And not nearly the same either: any two differ in at least a third of the smaller one's cells.
        for (a in kinds.indices) {
            for (b in a + 1 until kinds.size) {
                val apart = (shapes[a] - shapes[b]).size + (shapes[b] - shapes[a]).size
                assertTrue(apart >= minOf(shapes[a].size, shapes[b].size) / 3, "${kinds[a]} and ${kinds[b]} differ in only $apart cells")
            }
        }
    }

    @Test
    fun `a solid glyph has no empty row or column inside its own box`() {
        // The sound bars are separate bars and the cog has a hole and teeth: gaps are what they are.
        for (kind in listOf(DownloadKind.BRAIN, DownloadKind.NOTES, DownloadKind.EYES)) {
            val cells = DownloadGlyph.cells(kind)
            for (x in cells.minOf { it.x }..cells.maxOf { it.x }) assertTrue(cells.any { it.x == x }, "$kind column $x is empty")
            for (y in cells.minOf { it.y }..cells.maxOf { it.y }) assertTrue(cells.any { it.y == y }, "$kind row $y is empty")
        }
    }

    @Test
    fun `nothing is lit before the download starts and everything when it is whole`() {
        for (kind in kinds) {
            assertTrue(DownloadGlyph.lit(kind, 0).isEmpty())
            assertTrue(DownloadGlyph.lit(kind, -5).isEmpty())
            assertEquals(DownloadGlyph.cells(kind).toSet(), DownloadGlyph.lit(kind, 100).toSet())
            assertEquals(DownloadGlyph.cells(kind).size, DownloadGlyph.lit(kind, 100).size)
            assertEquals(DownloadGlyph.lit(kind, 100), DownloadGlyph.lit(kind, 250))
        }
    }

    @Test
    fun `a cell that has arrived never goes dark again`() {
        for (kind in kinds) {
            var before = emptyList<Cell>()
            for (percent in 1..100) {
                val now = DownloadGlyph.lit(kind, percent)
                assertEquals(before, now.take(before.size), "$kind at $percent% is not what was lit before, plus more")
                before = now
            }
        }
    }

    @Test
    fun `the first percent lights something, and the count keeps pace with the download`() {
        for (kind in kinds) {
            val total = DownloadGlyph.cells(kind).size
            assertTrue(DownloadGlyph.lit(kind, 1).isNotEmpty(), "$kind at 1%")
            for (percent in 1..99) {
                val want = ceil(total * percent / 100.0).toInt()
                val got = DownloadGlyph.lit(kind, percent).size
                assertTrue(got in (want - 1)..(want + 1), "$kind at $percent%: $got lit, about $want expected")
            }
        }
    }

    @Test
    fun `the order is the same every time it is asked for`() {
        for (kind in kinds) {
            assertEquals(DownloadGlyph.lit(kind, 100), DownloadGlyph.lit(kind, 100))
            assertEquals(DownloadGlyph.lit(kind, 37), DownloadGlyph.lit(kind, 37))
        }
    }

    @Test
    fun `a glyph fills from the bottom up, like something landing`() {
        for (kind in kinds) {
            val order = DownloadGlyph.lit(kind, 100)
            val half = order.size / 2
            val early = order.take(half).map { it.y }.average()
            val late = order.drop(order.size - half).map { it.y }.average()
            assertTrue(early > late + 2.0, "$kind: the first half sits at row $early on average, the last at $late")
            // Scattered, not a flat rising line: the first row to arrive is not complete before the next starts.
            val firstRow = order.first().y
            val firstRowDone = order.indexOfLast { it.y == firstRow }
            assertTrue(order.take(firstRowDone).any { it.y != firstRow }, "$kind fills row by row with no scatter")
        }
    }

    @Test
    fun `the newest cells are the last few to arrive, and there are none at either end`() {
        for (kind in kinds) {
            assertTrue(DownloadGlyph.fresh(kind, 0).isEmpty())
            assertTrue(DownloadGlyph.fresh(kind, 100).isEmpty())
            assertTrue(DownloadGlyph.fresh(kind, 140).isEmpty())
            val lit = DownloadGlyph.lit(kind, 50)
            assertEquals(lit.takeLast(3), DownloadGlyph.fresh(kind, 50))
            assertEquals(lit.takeLast(5), DownloadGlyph.fresh(kind, 50, tail = 5))
            assertEquals(DownloadGlyph.lit(kind, 1), DownloadGlyph.fresh(kind, 1), "at 1% fewer than three have arrived")
        }
    }

    @Test
    fun `what a screen reader is told is the state, in words`() {
        assertEquals("Waiting to download", DownloadGlyph.spoken(percent = null, landed = false))
        assertEquals("Downloading, 40 percent", DownloadGlyph.spoken(percent = 40, landed = false))
        assertEquals("Downloading, 100 percent", DownloadGlyph.spoken(percent = 180, landed = false))
        assertEquals("Downloading, 0 percent", DownloadGlyph.spoken(percent = -3, landed = false))
        assertEquals("Downloaded", DownloadGlyph.spoken(percent = 40, landed = true))
    }
}
