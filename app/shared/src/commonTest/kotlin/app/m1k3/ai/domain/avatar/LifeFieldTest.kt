package app.m1k3.ai.domain.avatar

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class LifeFieldTest {
    private fun field(
        cols: Int,
        rows: Int,
        vararg alive: Pair<Int, Int>,
    ) = LifeField.empty(cols, rows).stamped(alive.map { FaceCell(it.first, it.second) })

    @Test
    fun `an empty field stays empty`() {
        val next = LifeField.empty(8, 8).step()
        assertEquals(0, next.population)
    }

    @Test
    fun `a lone cell dies`() {
        assertEquals(0, field(8, 8, 3 to 3).step().population)
    }

    @Test
    fun `a block is still`() {
        val block = field(8, 8, 3 to 3, 4 to 3, 3 to 4, 4 to 4)
        assertEquals(block, block.step())
    }

    @Test
    fun `a blinker turns and turns back`() {
        val flat = field(8, 8, 2 to 3, 3 to 3, 4 to 3)
        val upright = field(8, 8, 3 to 2, 3 to 3, 3 to 4)
        assertEquals(upright, flat.step())
        assertEquals(flat, flat.step().step())
    }

    @Test
    fun `a glider moves one cell down and right every four steps`() {
        val glider = LifeField.empty(12, 12).stamped(LifePatterns.glider, atCol = 2, atRow = 2)
        val moved = LifeField.empty(12, 12).stamped(LifePatterns.glider, atCol = 3, atRow = 3)
        var now = glider
        repeat(4) { now = now.step() }
        assertEquals(moved, now)
    }

    @Test
    fun `the edges wrap so a glider never leaves`() {
        var now = LifeField.empty(8, 8).stamped(LifePatterns.glider, atCol = 5, atRow = 5)
        repeat(64) { now = now.step() }
        assertEquals(5, now.population)
    }

    @Test
    fun `stamping wraps and never clears what is there`() {
        val base = field(6, 6, 0 to 0)
        val stamped = base.stamped(listOf(FaceCell(0, 0), FaceCell(1, 0)), atCol = 5, atRow = 5)
        assertTrue(stamped.isAlive(0, 0))
        assertTrue(stamped.isAlive(5, 5))
        assertTrue(stamped.isAlive(0, 5))
        assertEquals(3, stamped.population)
    }

    @Test
    fun `reading outside the grid wraps`() {
        val one = field(6, 6, 0 to 0)
        assertTrue(one.isAlive(6, 6))
        assertTrue(one.isAlive(-6, 0))
        assertFalse(one.isAlive(-1, 0))
    }

    @Test
    fun `the opening field holds the face and is the same every time`() {
        val a = LifeField.opening(27, 60)
        val b = LifeField.opening(27, 60)
        assertEquals(a, b)
        assertTrue(a.population >= PixelFace.litCells(0.0).size)
        val originCol = (27 - PixelFace.COLS) / 2
        val originRow = (60 - PixelFace.ROWS) / 2
        for (cell in PixelFace.litCells(0.0)) {
            assertTrue(a.isAlive(originCol + cell.col, originRow + cell.row), "face cell missing: $cell")
        }
    }

    @Test
    fun `the opening field is still alive after two hundred generations`() {
        var now = LifeField.opening(27, 60)
        repeat(200) { now = now.step() }
        assertTrue(now.population > 0)
    }

    // ----- LifeRun: the field over time -----

    @Test
    fun `a run that has settled is fed and moves again`() {
        // A lone block never changes: the run must notice and feed it.
        val still = field(20, 20, 3 to 3, 4 to 3, 3 to 4, 4 to 4)
        var run = LifeRun(field = still)
        val random = Random(7)
        repeat(LifeRun.SETTLED_AFTER + 2) { run = run.advance(LifeMood.REST, random) }
        assertNotEquals(still, run.field)
        assertTrue(run.field.population > 4)
    }

    @Test
    fun `a run that has died out is fed`() {
        var run = LifeRun(field = LifeField.empty(20, 20))
        val random = Random(7)
        repeat(3) { run = run.advance(LifeMood.REST, random) }
        assertTrue(run.field.population > 0)
    }

    @Test
    fun `thinking feeds the field as it goes and rest does not`() {
        // A glider is alive and never repeats here, so rest leaves it alone.
        val glider = LifeField.empty(40, 40).stamped(LifePatterns.glider, atCol = 2, atRow = 2)
        var resting = LifeRun(field = glider)
        var thinking = LifeRun(field = glider)
        val random = Random(1)
        repeat(LifeMood.THINKING.feedEvery * 2) {
            resting = resting.advance(LifeMood.REST, random)
            thinking = thinking.advance(LifeMood.THINKING, random)
        }
        assertEquals(5, resting.field.population)
        assertTrue(thinking.field.population > 5)
    }

    @Test
    fun `a lone glider at rest is fed in the end`() {
        // It never repeats within two generations, so only the slow beat catches it.
        var run = LifeRun(field = LifeField.empty(40, 40).stamped(LifePatterns.glider, atCol = 2, atRow = 2))
        val random = Random(5)
        repeat(LifeMood.REST.feedEvery) { run = run.advance(LifeMood.REST, random) }
        assertTrue(run.field.population > 5)
    }

    @Test
    fun `a field that only blinks counts as settled`() {
        val blinker = field(20, 20, 2 to 3, 3 to 3, 4 to 3)
        var run = LifeRun(field = blinker)
        repeat(LifeRun.SETTLED_AFTER + 2) { run = run.advance(LifeMood.REST, Random(3)) }
        assertTrue(run.field.population > 3)
    }

    @Test
    fun `a run remembers the cells that just went dark`() {
        val flat = field(8, 8, 2 to 3, 3 to 3, 4 to 3)
        val run = LifeRun(field = flat).advance(LifeMood.REST, Random(1))
        assertTrue(run.justDied(2, 3))
        assertTrue(run.justDied(4, 3))
        assertFalse(run.justDied(3, 3))
        assertFalse(run.justDied(0, 0))
    }

    @Test
    fun `thinking runs faster and brighter than rest and nothing is bright`() {
        assertTrue(LifeMood.THINKING.generationsPerSecond > LifeMood.SPEAKING.generationsPerSecond)
        assertTrue(LifeMood.SPEAKING.generationsPerSecond > LifeMood.REST.generationsPerSecond)
        assertTrue(LifeMood.THINKING.brightness > LifeMood.REST.brightness)
        for (mood in LifeMood.entries) {
            assertTrue(mood.brightness <= 0.2f, "a backdrop behind text must stay dim: $mood")
        }
    }
}
