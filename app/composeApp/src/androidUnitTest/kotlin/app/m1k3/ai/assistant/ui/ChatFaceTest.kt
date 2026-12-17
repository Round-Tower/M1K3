package app.m1k3.ai.assistant.ui

import app.m1k3.ai.assistant.avatar.AvatarActivity
import app.m1k3.ai.assistant.chat.GenerationState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The chat's face while an answer is written: it thinks, then writes, and talks only when M1K3's voice is heard
 * (Kev, build 19: "the speaking animation seems to click in too early").
 */
class ChatFaceTest {
    @Test
    fun `writing is not talking - the mouth waits for the voice`() {
        assertEquals(AvatarActivity.THINKING, chatFaceWhileWriting(GenerationState.Thinking))
        assertEquals(AvatarActivity.THINKING, chatFaceWhileWriting(GenerationState.Streaming("", 3, isThinking = true)))
        assertEquals(AvatarActivity.GENERATING, chatFaceWhileWriting(GenerationState.Streaming("Half nine.", 3)))
        assertNull(chatFaceWhileWriting(GenerationState.Idle))
    }
}
