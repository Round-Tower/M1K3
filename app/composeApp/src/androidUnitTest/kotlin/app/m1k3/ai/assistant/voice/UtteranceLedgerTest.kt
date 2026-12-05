package app.m1k3.ai.assistant.voice

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class UtteranceLedgerTest {
    private val finished = mutableListOf<String>()
    private val ledger = UtteranceLedger()

    @Test
    fun `the utterance that ends is the one told`() {
        val id = ledger.begin { finished += "a" }

        ledger.ended(id)
        ledger.ended(id)

        assertEquals(listOf("a"), finished)
    }

    @Test
    fun `a new utterance releases the one it cuts off`() {
        // Found by the code review, 2026-12-04: the cut-off speak waited for ever,
        // which left the app believing M1K3 was still talking.
        val first = ledger.begin { finished += "a" }
        val second = ledger.begin { finished += "b" }

        assertNotEquals(first, second)
        assertEquals(listOf("a"), finished)
    }

    @Test
    fun `news of the old utterance does not end the new one`() {
        val first = ledger.begin { finished += "a" }
        ledger.begin { finished += "b" }
        finished.clear()

        ledger.ended(first)

        assertEquals(emptyList(), finished)
    }

    @Test
    fun `an ending with no name ends whatever is waiting`() {
        ledger.begin { finished += "a" }

        ledger.ended(null)

        assertEquals(listOf("a"), finished)
    }
}
