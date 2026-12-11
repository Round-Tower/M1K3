package app.m1k3.ai.domain.chat

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BrainArrivalTest {
    @Test
    fun `no bytes yet lights nothing`() {
        assertEquals(0, BrainArrival.litBlocks(0.0))
        assertEquals(0, BrainArrival.litBlocks(-0.2))
    }

    @Test
    fun `a started download never shows an empty bar`() {
        assertEquals(1, BrainArrival.litBlocks(0.001))
        assertEquals(1, BrainArrival.litBlocks(0.049))
    }

    @Test
    fun `blocks follow the fraction`() {
        assertEquals(10, BrainArrival.litBlocks(0.5))
        assertEquals(15, BrainArrival.litBlocks(0.75))
    }

    @Test
    fun `the last block lights only when the download is whole`() {
        assertEquals(BrainArrival.BLOCK_COUNT - 1, BrainArrival.litBlocks(0.999))
        assertEquals(BrainArrival.BLOCK_COUNT, BrainArrival.litBlocks(1.0))
        assertEquals(BrainArrival.BLOCK_COUNT, BrainArrival.litBlocks(1.4))
    }

    @Test
    fun `fetching rotates true lines and names the brain`() {
        val lines = BrainArrival.lines(BrainArrival.Phase.Fetching(0.3), name = "Lil", sees = false)
        assertEquals(listOf("Fetching Lil", "Works offline once it lands", "It stays on this device"), lines)
    }

    @Test
    fun `a brain that sees says so and one that does not stays quiet`() {
        val seeing = BrainArrival.lines(BrainArrival.Phase.Fetching(0.3), name = "Big", sees = true)
        assertEquals("Big can see photos too", seeing[2])
        assertEquals(4, seeing.size)
        val blind = BrainArrival.lines(BrainArrival.Phase.Fetching(0.3), name = "Mini", sees = false)
        assertFalse(blind.any { it.contains("photos") })
    }

    @Test
    fun `waking and arrival are one line each`() {
        assertEquals(listOf("Waking Lil"), BrainArrival.lines(BrainArrival.Phase.Waking, "Lil", sees = false))
        assertEquals(listOf("Lil is ready"), BrainArrival.lines(BrainArrival.Phase.Arrived, "Lil", sees = false))
    }

    @Test
    fun `every line suits the pixel font`() {
        val phases = listOf(BrainArrival.Phase.Fetching(0.5), BrainArrival.Phase.Waking, BrainArrival.Phase.Arrived)
        for (phase in phases) {
            for (line in BrainArrival.lines(phase, name = "Mini", sees = true)) {
                assertTrue(BrainWordmark.suitsPixelFace(line), "too long or punctuated for the pixel font: $line")
            }
        }
    }

    @Test
    fun `a download under way is fetching until its bytes are all in`() {
        assertEquals(BrainArrival.Phase.Fetching(0.42), BrainArrival.phase(downloadFraction = 0.42, isLoading = true))
        assertEquals(BrainArrival.Phase.Waking, BrainArrival.phase(downloadFraction = 1.0, isLoading = true))
    }

    @Test
    fun `loading from disk is waking and a ready brain shows nothing`() {
        assertEquals(BrainArrival.Phase.Waking, BrainArrival.phase(downloadFraction = null, isLoading = true))
        assertNull(BrainArrival.phase(downloadFraction = null, isLoading = false))
    }

    @Test
    fun `the percent label never reads zero once bytes move`() {
        assertEquals("<1%", BrainArrival.percentLabel(0.002))
        assertEquals("0%", BrainArrival.percentLabel(0.0))
        assertEquals("42%", BrainArrival.percentLabel(0.42))
        assertEquals("100%", BrainArrival.percentLabel(1.0))
    }

    @Test
    fun `a download size reads in the unit a person would say`() {
        assertEquals("about 532 MB", BrainArrival.sizeLabel(532))
        assertEquals("about 999 MB", BrainArrival.sizeLabel(999))
        assertEquals("about 1 GB", BrainArrival.sizeLabel(1000))
        assertEquals("about 1.2 GB", BrainArrival.sizeLabel(1240))
        assertEquals("about 2.8 GB", BrainArrival.sizeLabel(2800))
    }

    @Test
    fun `typing shows the first letters of a line`() {
        assertEquals("", BrainWordmark.typed("LIL", step = 0))
        assertEquals("LI", BrainWordmark.typed("LIL", step = 2))
        assertEquals("LIL", BrainWordmark.typed("LIL", step = 9))
        assertEquals("", BrainWordmark.typed("LIL", step = -1))
    }

    @Test
    fun `the tag is the brain's short name and is absent when another machine answers`() {
        assertEquals("LIL", BrainWordmark.tag(shortName = "Lil", elsewhere = false))
        assertNull(BrainWordmark.tag(shortName = "Lil", elsewhere = true))
    }

    @Test
    fun `quoted or site-naming labels keep the system font`() {
        assertTrue(BrainWordmark.suitsPixelFace("Thinking…"))
        assertFalse(BrainWordmark.suitsPixelFace("Searching the web for “cats”…"))
        assertFalse(BrainWordmark.suitsPixelFace("Reading example.com…"))
        assertFalse(BrainWordmark.suitsPixelFace(""))
        assertFalse(BrainWordmark.suitsPixelFace("A line that runs well past the limit"))
    }
}
