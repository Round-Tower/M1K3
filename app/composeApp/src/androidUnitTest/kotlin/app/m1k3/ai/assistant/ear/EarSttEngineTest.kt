package app.m1k3.ai.assistant.ear

import app.m1k3.ai.domain.stt.SttState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Signed: Kev + claude-opus-5-6, 2026-12-31. Prior: none (new file). Confidence 0.75: the microphone and the ears are fakes. */
@OptIn(ExperimentalCoroutinesApi::class)
class EarSttEngineTest {
    /** Gives [chunks] tenths of a second of sound, then none. */
    private class FakeMic(
        private var chunks: Int,
    ) : OpenMic {
        var closed = false
        var given = 0

        override fun read(into: ShortArray): Int {
            if (chunks-- <= 0) return 0
            into.fill(3_000)
            given++
            return into.size
        }

        override fun close() {
            closed = true
        }
    }

    /** Says what [script] holds at each push, by its number. */
    private class Script(
        private val last: String = "[]",
        private val onPush: (Int) -> Unit = {},
        private val script: Map<Int, String> = emptyMap(),
        /** How many tenths of a second of sound arrive while one is heard. */
        private val pace: Int = 1,
    ) : Hearing {
        var pushes = 0
        var finished = 0

        override suspend fun whole(
            samples: ShortArray,
            language: String,
        ) = error("not here")

        override suspend fun <T> live(
            language: String,
            listen: suspend (LiveListen) -> T,
        ): T =
            listen(
                object : LiveListen {
                    override suspend fun push(samples: ShortArray): String {
                        onPush(pushes)
                        // As the real one does: it moves to its own thread, and a cancelled listen stops there.
                        repeat(pace) { yield() }
                        currentCoroutineContext().ensureActive()
                        return script[pushes++] ?: "[]"
                    }

                    override suspend fun finish(): String {
                        finished++
                        return last
                    }
                },
            )
    }

    private fun words(vararg said: String) = said.joinToString(",", "[", "]") { """{"text":"$it","start":0,"end":1}""" }

    private fun partial(vararg said: String) = """[{"type":"partial","open":${words(*said)},"tail":[]}]"""

    private fun commit(vararg said: String) = """[{"type":"commit","words":${words(*said)}}]"""

    private var trouble = 0

    private fun TestScope.engine(
        hearing: Hearing,
        mic: OpenMic?,
    ): EarSttEngine {
        val on = StandardTestDispatcher(testScheduler)
        return EarSttEngine(hearing, "en", { mic }, { trouble++ }, CoroutineScope(Job() + on), on)
    }

    @Test
    fun `it is listening at once, shows words as they come, and ends when the turn does`() =
        runTest {
            val shown = mutableListOf<SttState>()
            lateinit var stt: EarSttEngine
            val ears =
                Script(
                    last = commit("What", "time", "is", "it?"),
                    onPush = { shown += stt.state.value },
                    script = mapOf(2 to partial("What", "time"), 5 to partial("What", "time", "is", "it").dropLast(1) + """,{"type":"eou","at":1,"p":0.9}]"""),
                )
            val mic = FakeMic(500)
            stt = engine(ears, mic)
            stt.startListening()
            assertEquals(SttState.Listening(), stt.state.value)
            runCurrent()
            assertTrue(SttState.Listening("What time") in shown)
            assertTrue(ears.pushes in 36..38, "three seconds after the last word: ${ears.pushes}")
            assertEquals(mic.given, ears.pushes, "every sample taken was heard")
            assertEquals(SttState.Result("What time is it?"), stt.state.value)
            assertTrue(mic.closed)
            assertEquals(0f, stt.level.value)
        }

    // Kev's Pixel, 2026-12-31: a breath between two sentences read as the end, and the second was never heard.
    @Test
    fun `a breath between two sentences does not end it`() =
        runTest {
            val ended = """,{"type":"eou","at":1,"p":0.9}]"""
            val ears =
                Script(
                    last = commit("Buy", "bread.", "And", "milk."),
                    script = mapOf(3 to partial("Buy", "bread.").dropLast(1) + ended, 20 to partial("Buy", "bread.", "And"), 24 to partial("Buy", "bread.", "And", "milk.").dropLast(1) + ended),
                )
            val stt = engine(ears, FakeMic(500))
            stt.startListening()
            runCurrent()
            assertTrue(ears.pushes in 55..57, "${ears.pushes}")
            assertEquals(SttState.Result("Buy bread. And milk."), stt.state.value)
        }

    @Test
    fun `eight seconds of nobody speaking is a quiet end`() =
        runTest {
            val ears = Script()
            val stt = engine(ears, FakeMic(500))
            stt.startListening()
            runCurrent()
            assertTrue(ears.pushes in 80..82, "${ears.pushes}")
            assertTrue(assertIs<SttState.Error>(stt.state.value).benign)
        }

    @Test
    fun `words that trail off end the segment and are kept`() =
        runTest {
            val ears = Script(last = commit("So", "I", "thought"), script = mapOf(9 to partial("So", "I", "thought...")))
            val stt = engine(ears, FakeMic(500))
            stt.startListening()
            runCurrent()
            assertTrue(ears.pushes in 80..82, "a second of speech and seven of quiet: ${ears.pushes}")
            assertEquals(SttState.Result("So I thought"), stt.state.value)
        }

    @Test
    fun `stop ends the listen with what was heard`() =
        runTest {
            lateinit var stt: EarSttEngine
            val ears = Script(last = commit("Buy", "bread."), onPush = { if (it == 3) stt.stopListening() }, script = mapOf(1 to partial("Buy")), pace = 4)
            val mic = FakeMic(500)
            stt = engine(ears, mic)
            stt.startListening()
            runCurrent()
            assertTrue(mic.given < 40, "it stopped")
            assertEquals(mic.given, ears.pushes, "the last word before Stop was still on its way: ${ears.pushes} of ${mic.given} heard")
            assertEquals(SttState.Result("Buy bread."), stt.state.value)
        }

    @Test
    fun `cancel is silent, lets the microphone go, and the next listen is not touched by it`() =
        runTest {
            lateinit var stt: EarSttEngine
            val mic = FakeMic(500)
            val ears = Script(last = commit("late"), onPush = { if (it == 3) stt.cancel() }, script = mapOf(1 to partial("late")))
            var next: Hearing = ears
            var opened: OpenMic = mic
            val on = StandardTestDispatcher(testScheduler)
            val either =
                object : Hearing {
                    override suspend fun whole(
                        samples: ShortArray,
                        language: String,
                    ) = next.whole(samples, language)

                    override suspend fun <T> live(
                        language: String,
                        listen: suspend (LiveListen) -> T,
                    ): T = next.live(language, listen)
                }
            stt = EarSttEngine(either, "en", { opened }, {}, CoroutineScope(Job() + on), on)
            stt.startListening()
            runCurrent()
            assertEquals(SttState.Idle, stt.state.value)
            assertTrue(mic.closed)
            assertEquals(0, ears.finished)
            val again = Script(last = commit("Hello."))
            next = again
            opened = FakeMic(3)
            stt.startListening()
            runCurrent()
            assertEquals(SttState.Result("Hello."), stt.state.value)
        }

    @Test
    fun `a cancel as the microphone opens still closes it`() =
        runTest {
            lateinit var stt: EarSttEngine
            val mic = FakeMic(500)
            val on = StandardTestDispatcher(testScheduler)
            stt = EarSttEngine(Script(), "en", { mic.also { stt.cancel() } }, {}, CoroutineScope(Job() + on), on)
            stt.startListening()
            runCurrent()
            assertTrue(mic.closed)
        }

    @Test
    fun `a listen can follow a result at once, as voice mode asks`() =
        runTest {
            val ears = Script(last = commit("Yes."), script = mapOf(0 to partial("Yes.")))
            val stt = engine(ears, FakeMic(3))
            stt.startListening()
            runCurrent()
            assertEquals(SttState.Result("Yes."), stt.state.value)
            stt.startListening()
            assertEquals(SttState.Listening(), stt.state.value)
        }

    @Test
    fun `a microphone that will not open is said, and is not a quiet end`() =
        runTest {
            val stt = engine(Script(), null)
            stt.startListening()
            runCurrent()
            val error = assertIs<SttState.Error>(stt.state.value)
            assertFalse(error.benign)
            assertEquals(EarSttEngine.NO_MIC, error.message)
        }

    @Test
    fun `ears that fail are said, not thrown`() =
        runTest {
            val stt = engine(Script(onPush = { error("gone") }), FakeMic(10))
            stt.startListening()
            runCurrent()
            assertEquals(SttState.Error(EarSttEngine.FAILED), stt.state.value)
            assertEquals(1, trouble, "the phone's recogniser is next, as the line says")
        }

    @Test
    fun `a phone that cannot keep up keeps the words and says so once`() =
        runTest {
            val ears = Script(last = commit("Slow."), script = mapOf(1 to partial("Slow"), 20 to partial("Slow", "phone")), pace = 4)
            val mic = FakeMic(500)
            val stt = engine(ears, mic)
            stt.startListening()
            runCurrent()
            assertEquals(1, trouble)
            assertTrue(mic.given < 500, "it stopped taking more")
            assertEquals(mic.given, ears.pushes, "and heard all it had taken")
            assertEquals(SttState.Result("Slow."), stt.state.value)
        }
}
