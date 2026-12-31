package app.m1k3.ai.assistant.chat

import app.m1k3.ai.domain.care.CrisisReply
import app.m1k3.ai.domain.chat.ChatError
import kotlin.test.Test
import kotlin.test.assertEquals

/** Signed: Kev + claude-sonnet-5-6, 2026-12-31. Prior: none (new file). Confidence 0.9. */
class ChatSurfaceTest {
    private val failed = EngineState.Failed(ChatError.EngineInitError("no model"))
    private val said = ChatMessage(text = "I want to die", isUser = true)
    private val quiet = listOf(said, ChatMessage(text = CrisisReply.text(CrisisReply.Kind.SPEAKER, "IE", "en"), isUser = false))

    @Test
    fun `a brain that will not load takes the screen from an ordinary chat`() {
        assertEquals(ChatSurface.NEEDS_BRAIN, chatSurface(failed, emptyList()))
        assertEquals(ChatSurface.NEEDS_BRAIN, chatSurface(failed, listOf(said, ChatMessage(text = "Hello.", isUser = false))))
    }

    @Test
    fun `it never covers the fixed reply`() = assertEquals(ChatSurface.CHAT, chatSurface(failed, quiet))

    @Test
    fun `any other state shows the chat`() {
        assertEquals(ChatSurface.CHAT, chatSurface(EngineState.Loading, emptyList()))
        assertEquals(ChatSurface.CHAT, chatSurface(EngineState.Ready, quiet))
    }
}
