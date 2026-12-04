package app.m1k3.ai.assistant.sound

import app.m1k3.ai.domain.sound.Earcon
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class EarconPlayerTest {
    @Test
    fun `a sound reaches the speaker when sounds are on and M1K3 is quiet`() =
        runTest {
            val heard = mutableListOf<ShortArray>()
            val player = EarconPlayer(enabled = { true }, isSpeaking = { false }, scope = backgroundScope, dispatcher = UnconfinedTestDispatcher(testScheduler), sink = { heard += it })

            player.play(Earcon.ANSWER_LANDED)

            assertEquals(1, heard.size)
            assertTrue(heard.single().any { it != 0.toShort() }, "silence is not a sound")
        }

    @Test
    fun `nothing plays over M1K3's voice or with sounds off`() =
        runTest {
            val heard = mutableListOf<ShortArray>()
            var speaking = true
            var on = true
            val player = EarconPlayer(enabled = { on }, isSpeaking = { speaking }, scope = backgroundScope, dispatcher = UnconfinedTestDispatcher(testScheduler), sink = { heard += it })

            player.play(Earcon.ERROR)
            speaking = false
            on = false
            player.play(Earcon.ERROR)

            assertTrue(heard.isEmpty())
        }

    @Test
    fun `a sound is drawn once and played from memory after that`() =
        runTest {
            val heard = mutableListOf<ShortArray>()
            val player = EarconPlayer(enabled = { true }, isSpeaking = { false }, scope = backgroundScope, dispatcher = UnconfinedTestDispatcher(testScheduler), sink = { heard += it })

            player.play(Earcon.SAVE)
            player.play(Earcon.SAVE)

            assertEquals(2, heard.size)
            assertSame(heard[0], heard[1])
        }

    @Test
    fun `a speaker that throws does not take the app with it`() =
        runTest {
            val player = EarconPlayer(enabled = { true }, isSpeaking = { false }, scope = backgroundScope, dispatcher = UnconfinedTestDispatcher(testScheduler), sink = { error("no audio device") })

            player.play(Earcon.TOOL_CALL)
        }
}
