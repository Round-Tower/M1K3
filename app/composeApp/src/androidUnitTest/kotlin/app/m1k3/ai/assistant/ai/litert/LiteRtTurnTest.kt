package app.m1k3.ai.assistant.ai.litert

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class LiteRtTurnTest {
    @Test
    fun `text passes through until the runtime says done`() =
        runTest {
            val heard = mutableListOf<String>()
            val turn = LiteRtTurn(heard::add)
            turn.text("Hel")
            turn.text("")
            turn.text("lo")
            turn.done()
            turn.await()
            assertEquals(listOf("Hel", "lo"), heard)
        }

    @Test
    fun `done and an error arriving together do not blow up, and the first one wins`() =
        runTest {
            val turn = LiteRtTurn {}
            turn.done()
            turn.failed(IllegalStateException("late"))
            turn.done()
            turn.await()
        }

    @Test
    fun `an error is the turn's failure`() =
        runTest {
            val turn = LiteRtTurn {}
            turn.failed(IllegalStateException("no memory"))
            assertFailsWith<IllegalStateException> { turn.await() }
        }

    @Test
    fun `an error after a stop is the stop, not a failure`() =
        runTest {
            val turn = LiteRtTurn {}
            turn.stop()
            turn.failed(IllegalStateException("cancelled"))
            turn.await()
            assertTrue(turn.stopped)
        }

    @Test
    fun `text that arrives after the turn has settled goes nowhere`() =
        runTest {
            val heard = mutableListOf<String>()
            val turn = LiteRtTurn(heard::add)
            turn.text("kept")
            turn.done()
            turn.settle(timeoutMs = 100)
            turn.text("late")
            assertEquals(listOf("kept"), heard)
        }

    @Test
    fun `settling waits for the runtime to say it has stopped`() =
        runTest {
            val turn = LiteRtTurn {}
            var settled = false
            launch {
                turn.settle(timeoutMs = 2_000)
                settled = true
            }
            runCurrent()
            assertFalse(settled)
            turn.failed(IllegalStateException("cancelled"))
            runCurrent()
            assertTrue(settled)
        }

    @Test
    fun `settling gives up after its timeout if the runtime never answers`() =
        runTest {
            val turn = LiteRtTurn {}
            val settling = async { turn.settle(timeoutMs = 2_000) }
            advanceTimeBy(2_001)
            runCurrent()
            assertTrue(settling.isCompleted)
        }
}
