package app.m1k3.ai.assistant.recorder

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CardHoldTest {
    private val hold = CardHold()
    private val first = Any()
    private val second = Any()

    @Test
    fun `nothing holds until a card is asked for`() {
        assertFalse(hold.holds)
    }

    @Test
    fun `a card on its way already holds, so Record then Home at once keeps recording`() {
        hold.asked()
        assertTrue(hold.holds)
    }

    @Test
    fun `a card that will not come holds nothing`() {
        hold.asked()
        hold.refused()
        assertFalse(hold.holds)
    }

    @Test
    fun `a card that is up holds, and its going lets the recording go`() {
        hold.asked()
        hold.up(first)
        assertTrue(hold.holds)

        assertTrue(hold.gone(first))
        assertFalse(hold.holds)
    }

    @Test
    fun `an earlier card's late goodbye takes nothing from the card asked for after it`() {
        hold.up(first)
        hold.asked()

        assertFalse(hold.gone(first), "the next card is on its way: the recording is not let go")
        assertTrue(hold.holds)

        hold.up(second)
        assertFalse(hold.gone(first))
        assertTrue(hold.holds)
    }

    @Test
    fun `a card that never came up says goodbye to nothing`() {
        hold.up(first)
        assertFalse(hold.gone(second))
        assertTrue(hold.holds)
    }
}
