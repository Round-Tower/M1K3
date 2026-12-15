package app.m1k3.ai.domain.tools.services

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ClockAskTest {
    @Test
    fun `a question about now is an ask`() {
        for (q in listOf("What time is it?", "whats the time", "time?", "what's the date today", "what day is it", "wat tiem is it", "tell me the time", "what's today's date", "how many days until Friday", "how long till payday", "is it the weekend yet", "is it still morning?", "what year is it", "battery percent and time of day", "what day of the week is it", "what month are we in")) {
            assertTrue(ClockAsk.asks(q), q)
        }
    }

    @Test
    fun `a time-ish word is not an ask`() {
        for (q in listOf("What colour is the sky on a clear day?", "ugh, long day", "what should I cook tonight", "what time period was the Renaissance", "time complexity of quicksort", "first date ideas", "how long does it take to boil an egg", "when was the Eiffel Tower built", "is it true that cats see in the dark", "what's the date format in the US", "translate \"what time is it\" into German", "how do you say what time is it in French", "is it going to be a long day", "explain space and time", "what time does the shop open today", "what is the best time to visit Japan right now", "is it 3 times bigger than Earth")) {
            assertFalse(ClockAsk.asks(q), q)
        }
    }
}
