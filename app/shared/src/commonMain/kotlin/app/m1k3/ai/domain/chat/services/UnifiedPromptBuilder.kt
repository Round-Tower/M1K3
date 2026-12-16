package app.m1k3.ai.domain.chat.services

import app.m1k3.ai.domain.chat.EnrichedContext
import app.m1k3.ai.domain.chat.format.MessageRole
import app.m1k3.ai.domain.platform.DeviceContext
import app.m1k3.ai.domain.tools.Tool

/**
 * Unified Prompt Builder - Single point for prompt construction.
 *
 * Consolidates all prompt building logic into one place:
 * - Context integration (RAG, memory, conversation history)
 * - Tool schema injection
 * - Format-aware message structure (Gemma3, ChatML, Llama)
 *
 * **Replaces:**
 * - Ad-hoc concatenation in SendMessageUseCase
 * - Inline formatting in ChatWithToolsUseCase
 * - Gemma3PromptBuilder direct usage
 *
 * **Usage:**
 * ```kotlin
 * val builder = UnifiedPromptBuilder(formatter, assembler)
 * val prompt = builder.build(
 *     userPrompt = "What time is it?",
 *     context = enrichedContext,
 *     tools = toolRegistry.getAvailableTools()
 * )
 * ```
 *
 * @property formatter ChatFormatter for format-specific message construction
 * @property contextAssembler ContextAssembler for combining context sources
 * @property deviceContextFormatter Formatter for device context strings
 */
class UnifiedPromptBuilder(
    private val formatter: ChatFormatter,
    private val contextAssembler: ContextAssembler,
    private val deviceContextFormatter: DeviceContextFormatter = DeviceContextFormatter()
) {
    companion object {
        /** M1K3's answer to the turn that carries the person's memories: heard, and no more said. */
        const val MEMORY_ACK = "Got it."

        private const val DEFAULT_SYSTEM_PROMPT =
            "You are M1k3, a helpful AI. Answer questions directly and conversationally."
    }

    /**
     * Build a complete prompt for LLM generation.
     *
     * @param userPrompt The user's current message
     * @param context Enriched context from RAG/memory retrieval
     * @param tools Available tools (empty list disables tool calling)
     * @param systemPrompt Custom system prompt (uses default if empty)
     * @param deviceContext Device/temporal context for prompt enrichment (optional)
     * @return Complete prompt string ready for LLM
     */
    fun build(
        userPrompt: String,
        context: EnrichedContext,
        tools: List<Tool> = emptyList(),
        systemPrompt: String = "",
        deviceContext: DeviceContext? = null
    ): String {
        // Build user message with context prepended
        val userMessage = buildUserMessage(userPrompt, context)

        // Convert to ChatMessage list for formatter
        // Memories are a turn the person said earlier, acknowledged, and then the question: "I" in
        // them is plainly the person's, and nothing about them is a header to say back
        // (MemoryLines.turn; Kev + claude-opus-5.5, 2026-12-15).
        val earlier = context.memoryTurn?.takeIf { it.isNotBlank() }?.let {
            listOf(
                ChatMessage(role = MessageRole.USER, content = it),
                ChatMessage(role = MessageRole.ASSISTANT, content = MEMORY_ACK),
            )
        }.orEmpty()
        // The chat so far comes first, as it happened ([ChatHistory]); the memories sit between it
        // and the question, where the memory-turn runs measured them.
        val said = context.historyTurns.map {
            ChatMessage(role = if (it.fromUser) MessageRole.USER else MessageRole.ASSISTANT, content = it.text)
        }
        val messages = said + earlier + ChatMessage(
            role = MessageRole.USER,
            content = userMessage
        )

        // Build enriched system prompt with device context
        val enrichedSystemPrompt = buildSystemPrompt(
            basePrompt = systemPrompt.ifEmpty { DEFAULT_SYSTEM_PROMPT },
            deviceContext = deviceContext
        )

        // Use formatter to build format-aware prompt
        return formatter.buildPrompt(
            systemPrompt = enrichedSystemPrompt,
            messages = messages,
            tools = tools
        )
    }

    /**
     * Build system prompt with optional device context appended.
     */
    private fun buildSystemPrompt(basePrompt: String, deviceContext: DeviceContext?): String {
        return if (deviceContext != null) {
            val contextString = deviceContextFormatter.formatForSystemPrompt(deviceContext)
            "$basePrompt\n\n$contextString"
        } else {
            basePrompt
        }
    }

    /**
     * Build user message with context prepended.
     *
     * Context is placed before the user query so the model sees
     * relevant information first.
     */
    private fun buildUserMessage(userPrompt: String, context: EnrichedContext): String {
        // Not hasContext alone: a turn whose only context is its memories has no context text.
        return if (context.hasContext && context.context.isNotBlank()) {
            "${context.context}\n\n$userPrompt"
        } else {
            userPrompt
        }
    }
}
