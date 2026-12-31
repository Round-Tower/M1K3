package app.m1k3.ai.assistant.chat

/*
 * Signed: Kev + claude-sonnet-5-6, 2026-12-31, Confidence 0.85 (ChatSurfaceTest; the screen is not seen). Prior: none
 * (new file).
 * Review: Kev + claude-sonnet-5-6, 2026-12-31: [leftByBrainChange], since a quiet chat is kept through a brain change.
 * Confidence unchanged.
 */

/** What the chat screen draws. */
enum class ChatSurface {
    CHAT,

    /** No brain would load: the screen that says so and offers to try again. */
    NEEDS_BRAIN,
}

/** A brain that will not load takes the screen, except from a chat that has had the fixed crisis reply ([isQuietChat]). */
fun chatSurface(
    engine: EngineState,
    messages: List<ChatMessage>,
): ChatSurface = if (engine is EngineState.Failed && !messages.isQuietChat()) ChatSurface.NEEDS_BRAIN else ChatSurface.CHAT

/** Whether changing brain leaves this chat for a new one, which the picker asks about first. A quiet chat is kept. */
fun leftByBrainChange(messages: List<ChatMessage>): Boolean = messages.any { it.isUser } && !messages.isQuietChat()
