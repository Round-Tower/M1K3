package app.m1k3.ai.assistant.stt

import app.m1k3.ai.domain.stt.SttEngine
import app.m1k3.ai.domain.stt.SttState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Signed: Kev + claude-opus-5-6, 2026-12-31. Prior: none (new file). Confidence 0.8. */
@OptIn(ExperimentalCoroutinesApi::class)
class ChoosingSttEngineTest {
    private class Fake(
        network: Boolean = false,
    ) : SttEngine {
        override val state = MutableStateFlow<SttState>(SttState.Idle)
        override val level = MutableStateFlow(0f)
        override val mayUseNetwork = MutableStateFlow(network)
        var starts = 0
        var released = false

        override fun startListening() {
            starts++
            state.value = SttState.Listening()
        }

        override fun stopListening() {
            state.value = SttState.Processing
        }

        override fun cancel() {
            state.value = SttState.Idle
        }

        override fun release() {
            released = true
        }

        override fun isAvailable() = false
    }

    private val ears = Fake()
    private val phone = Fake(network = true)
    private var here = true

    private fun TestScope.choosing() = ChoosingSttEngine({ ears.takeIf { here } }, phone, CoroutineScope(Job() + UnconfinedTestDispatcher(testScheduler)))

    @Test
    fun `the ears listen where they can and the phone where they cannot`() =
        runTest {
            val stt = choosing()
            assertTrue(stt.isAvailable())
            stt.startListening()
            assertEquals(1 to 0, ears.starts to phone.starts)
            assertFalse(stt.mayUseNetwork.value)
            ears.state.value = SttState.Result("one")
            here = false
            stt.startListening()
            assertEquals(1 to 1, ears.starts to phone.starts)
            assertTrue(stt.mayUseNetwork.value)
            assertFalse(stt.isAvailable())
        }

    // The words of the very listen that found the trouble used to be thrown away with the engine.
    @Test
    fun `ears that fail during a listen still give its words, and the next is the phone's`() =
        runTest {
            val stt = choosing()
            stt.startListening()
            here = false
            ears.state.value = SttState.Processing
            ears.state.value = SttState.Result("the words")
            assertEquals(SttState.Result("the words"), stt.state.value)
            stt.startListening()
            assertEquals(SttState.Listening(), stt.state.value)
            phone.state.value = SttState.Listening("next")
            assertEquals(SttState.Listening("next"), stt.state.value)
            ears.state.value = SttState.Result("late")
            assertEquals(SttState.Listening("next"), stt.state.value)
        }

    @Test
    fun `it is listening before start returns, so an old result is not seen twice`() =
        runTest {
            val stt = choosing()
            stt.startListening()
            ears.state.value = SttState.Result("yes")
            stt.startListening()
            assertEquals(SttState.Listening(), stt.state.value)
        }

    @Test
    fun `cancel is quiet and release lets both go`() =
        runTest {
            val stt = choosing()
            stt.startListening()
            ears.level.value = 0.5f
            assertEquals(0.5f, stt.level.value)
            stt.cancel()
            assertEquals(SttState.Idle, stt.state.value)
            assertEquals(0f, stt.level.value)
            stt.release()
            assertTrue(ears.released && phone.released)
        }
}
