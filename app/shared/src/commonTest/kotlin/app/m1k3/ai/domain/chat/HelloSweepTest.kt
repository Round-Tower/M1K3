package app.m1k3.ai.domain.chat

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The hello arriving through dither: a front crosses the line at the rhythm the typed hello had, and each
 * letter condenses out of dither behind it. These pin the rhythm against [Greeting.pauses] (it must still
 * sound like somebody saying it) and where the front is on a line that wraps.
 */
class HelloSweepTest {
    private val line = "Morning, Kev. What's next?"
    private val lead = Greeting.LEAD_MS

    @Test
    fun `nothing has arrived until the pause before the first letter is over`() {
        assertEquals(HelloSweep.Moment(front = 0f, settled = 0f), HelloSweep.at(0, line))
        assertEquals(HelloSweep.Moment(front = 0f, settled = 0f), HelloSweep.at(lead, line))
    }

    @Test
    fun `the front crosses a letter in the time the typed hello gave it`() {
        // An ordinary letter is 32 ms: half way across after 16.
        assertEquals(0.5f, HelloSweep.at(lead + 16, line).front, 1e-3f)
        assertEquals(1f, HelloSweep.at(lead + 32, line).front, 1e-3f)
        assertEquals(1.5f, HelloSweep.at(lead + 48, line).front, 1e-3f)
    }

    @Test
    fun `each letter has arrived when the typed hello would have shown the one after it`() {
        val pauses = Greeting.pauses(line)
        var typedAt = lead
        for (letter in 0 until line.length - 1) {
            typedAt += pauses[letter]
            // The typed hello shows letter + 2 letters at this moment; the front has finished letter + 1 by now.
            assertEquals(letter + 1f, HelloSweep.at(typedAt, line).front, 1e-3f, "after letter $letter")
        }
    }

    @Test
    fun `the front waits at a comma and at the end of a sentence, as speech does`() {
        val comma = line.indexOf(',')
        val pauses = Greeting.pauses(line)
        val reached = lead + pauses.take(comma).sum() + HelloSweep.CROSS_MS
        assertEquals(comma + 1f, HelloSweep.at(reached, line).front, 1e-3f)
        assertEquals(comma + 1f, HelloSweep.at(reached + 100, line).front, 1e-3f, "still at the comma 100 ms on")
        assertTrue(HelloSweep.at(reached + 100, line).front < HelloSweep.at(reached + 140, line).front)
    }

    @Test
    fun `during that wait the letters behind the front finish arriving`() {
        val comma = line.indexOf(',')
        val pauses = Greeting.pauses(line)
        val reached = lead + pauses.take(comma).sum() + HelloSweep.CROSS_MS
        // On arriving at the comma only the letters more than an edge behind are whole.
        assertEquals(comma + 1f - HelloSweep.EDGE_LETTERS, HelloSweep.at(reached, line).settled, 1e-3f)
        // By the end of the breath every letter up to and including the comma is.
        assertEquals(comma + 1f, HelloSweep.at(reached + HelloSweep.SETTLE_MS, line).settled, 1e-3f)
        // And they stay whole once the front moves on.
        assertTrue(HelloSweep.at(reached + 400, line).settled >= comma + 1f)
    }

    @Test
    fun `the whole line is there at the end, and not before`() {
        val total = HelloSweep.totalMs(line)
        assertEquals(HelloSweep.Moment(front = line.length.toFloat(), settled = line.length.toFloat()), HelloSweep.at(total, line))
        assertEquals(HelloSweep.Moment(front = line.length.toFloat(), settled = line.length.toFloat()), HelloSweep.at(total + 5_000, line))
        assertTrue(HelloSweep.at(total - 10, line).settled < line.length)
        assertTrue(HelloSweep.landed(total, line))
        assertTrue(!HelloSweep.landed(total - 1, line))
    }

    @Test
    fun `it takes the typed hello's time and one settling more, however long the name`() {
        assertEquals(Greeting.typingMs(line) + HelloSweep.CROSS_MS + HelloSweep.SETTLE_MS, HelloSweep.totalMs(line))
        val long = "Good evening, Bartholomew-Christopher Featherstonehaugh the Third. What are we making tonight, then?"
        assertTrue(HelloSweep.totalMs(long) <= Greeting.MAX_TYPING_MS + HelloSweep.CROSS_MS + HelloSweep.SETTLE_MS)
        assertEquals(long.length.toFloat(), HelloSweep.at(HelloSweep.totalMs(long), long).front)
    }

    @Test
    fun `nothing ever goes back, and what is whole is never ahead of the front`() {
        var before = HelloSweep.at(0, line)
        var ms = 0L
        while (ms <= HelloSweep.totalMs(line) + 50) {
            val now = HelloSweep.at(ms, line)
            assertTrue(now.front >= before.front, "front at $ms")
            assertTrue(now.settled >= before.settled, "settled at $ms")
            assertTrue(now.settled <= now.front + 1e-4f, "settled past the front at $ms")
            assertTrue(now.settled >= 0f)
            before = now
            ms += 7
        }
    }

    @Test
    fun `an empty line has landed at once`() {
        assertTrue(HelloSweep.landed(0, ""))
        assertEquals(HelloSweep.Moment(0f, 0f), HelloSweep.at(1_000, ""))
    }

    // "Hi, K" on one line and "ev." wrapped onto the next, each letter ten wide, the second line indented.
    private val wrapped =
        "Hi, K".indices.map { HelloSweep.Letter(line = 0, left = 100f + it * 10f, right = 110f + it * 10f) } +
            "ev.".indices.map { HelloSweep.Letter(line = 1, left = 120f + it * 10f, right = 130f + it * 10f) }

    @Test
    fun `a place in the line is how far along it is, rows laid end to end`() {
        // Row 0 is fifty wide and row 1 thirty: the line is eighty long, whatever the rows' indents.
        assertEquals(0f, HelloSweep.along(0f, wrapped))
        assertEquals(25f, HelloSweep.along(2.5f, wrapped), 1e-3f)
        assertEquals(49f, HelloSweep.along(4.9f, wrapped), 1e-3f)
        assertEquals(50f, HelloSweep.along(5f, wrapped), 1e-3f)
        assertEquals(65f, HelloSweep.along(6.5f, wrapped), 1e-3f)
    }

    @Test
    fun `a row break is no jump, the edge behind the front carries on round it`() {
        // Half a letter either side of the break is a letter apart along the line, as anywhere else.
        assertEquals(10f, HelloSweep.along(5.5f, wrapped) - HelloSweep.along(4.5f, wrapped), 1e-3f)
        var before = -1f
        var letters = -1f
        while (letters <= wrapped.size + 1f) {
            val now = HelloSweep.along(letters, wrapped)
            assertTrue(now >= before, "along goes back at $letters")
            before = now
            letters += 0.125f
        }
    }

    @Test
    fun `before the first letter is the start of the line and past the last is its end`() {
        assertEquals(0f, HelloSweep.along(-3f, wrapped))
        assertEquals(80f, HelloSweep.along(8f, wrapped), 1e-3f)
        assertEquals(80f, HelloSweep.along(12f, wrapped), 1e-3f)
        assertEquals(0f, HelloSweep.along(2f, emptyList()))
    }

    @Test
    fun `each row knows where it starts on the screen and how far along the line that is`() {
        assertEquals(
            listOf(HelloSweep.Row(left = 100f, start = 0f), HelloSweep.Row(left = 120f, start = 50f)),
            HelloSweep.rows(wrapped),
        )
        assertEquals(emptyList(), HelloSweep.rows(emptyList()))
    }

    @Test
    fun `a long line's letters are crossed in the shorter time the typed hello gave them`() {
        // Two hundred letters are typed at about 10 ms each to fit: the front keeps that pace, not 32 ms.
        val long = "a".repeat(200)
        val pause = Greeting.pauses(long).first()
        assertTrue(pause < HelloSweep.CROSS_MS, "the fixture must be long enough to be hurried")
        assertEquals(0.5f, HelloSweep.at(lead + pause / 2, long).front, 0.06f)
        assertEquals(1f, HelloSweep.at(lead + pause, long).front, 1e-3f)
        var before = HelloSweep.at(0, long)
        var ms = 0L
        while (ms <= HelloSweep.totalMs(long)) {
            val now = HelloSweep.at(ms, long)
            assertTrue(now.front >= before.front && now.settled >= before.settled && now.settled <= now.front + 1e-4f, "at $ms")
            before = now
            ms += 3
        }
        assertEquals(HelloSweep.Moment(200f, 200f), HelloSweep.at(HelloSweep.totalMs(long), long))
    }

    @Test
    fun `a line of one letter arrives and settles`() {
        assertEquals(0.5f, HelloSweep.at(lead + 16, "a").front, 1e-3f)
        assertEquals(HelloSweep.Moment(1f, 1f), HelloSweep.at(HelloSweep.totalMs("a"), "a"))
        assertEquals(lead + HelloSweep.CROSS_MS + HelloSweep.SETTLE_MS, HelloSweep.totalMs("a"))
    }

    @Test
    fun `the dithered edge is as wide as four of the line's letters`() {
        assertEquals(40f, HelloSweep.edgeWidth(wrapped), 1e-3f)
        assertEquals(0f, HelloSweep.edgeWidth(emptyList()))
    }
}
