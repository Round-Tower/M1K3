package app.m1k3.ai.assistant.ui.components

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Which hellos arrive through the dither. Its front runs left to right, so a line with a right-to-left name in
 * it is typed instead: the name goes into the day's first hello and can be in any script.
 */
class GreetingLineSweepTest {
    @Test
    fun `a hello written left to right arrives through the dither`() {
        assertTrue(sweepsCleanly("Morning, Kev. What are we making?"))
        assertTrue(sweepsCleanly("Still up?"))
        assertTrue(sweepsCleanly("Evening, Zo\u00eb. How did it go?"))
        assertTrue(sweepsCleanly("Afternoon, \u7f8e\u54b2. What's next?"))
    }

    @Test
    fun `a hello with a Hebrew or an Arabic name in it is typed`() {
        assertFalse(sweepsCleanly("Evening, \u05d3\u05d5\u05d3. How did the day go?"))
        assertFalse(sweepsCleanly("Morning, \u0633\u0627\u0631\u0629. What are we making?"))
    }

    @Test
    fun `an empty line is nothing to worry about`() {
        assertTrue(sweepsCleanly(""))
    }
}
