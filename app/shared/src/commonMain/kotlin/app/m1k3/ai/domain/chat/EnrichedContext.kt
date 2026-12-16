package app.m1k3.ai.domain.chat

import app.m1k3.ai.domain.tools.web.AskedBefore

/**
 * EnrichedContext - Combined context for AI generation.
 *
 * Output of context retrieval containing:
 * - Combined context string for prompt enrichment
 * - Conversation history for multi-turn context
 * - Metadata about what was retrieved (history, RAG, memory)
 * - Intent classification for config building
 *
 * Domain entity - Pure Kotlin, no platform dependencies.
 *
 * @property context Combined context string for prompt enrichment
 * @property conversationHistory Formatted conversation history (User: X\nAssistant: Y\n...)
 * @property intentCategory Detected intent category from RAG (e.g., "SCIENCE", "CODE_DEBUG")
 * @property ragInfo Human-readable RAG info (e.g., "SCIENCE (85%) - 3 facts")
 * @property ragSources Formatted RAG sources for display
 * @property ragConfidence RAG confidence score (0.0 - 1.0)
 * @property hasConversationHistory Whether conversation history was retrieved
 * @property hasRagContext Whether RAG context was retrieved
 * @property hasMemoryContext Whether memory context was retrieved
 * @property retrievalErrors Failures encountered while gathering context. Empty
 *                           on the happy path. Each entry is a short diagnostic
 *                           string (source + reason) — retrieval catches the
 *                           exception so generation can still proceed, but we
 *                           keep the signal instead of swallowing it.
 */
data class EnrichedContext(
    val context: String,
    val conversationHistory: String? = null,
    val intentCategory: String,
    val ragInfo: String? = null,
    val ragSources: String? = null,
    val ragConfidence: Double? = null,
    val hasConversationHistory: Boolean = false,
    val hasRagContext: Boolean,
    val hasMemoryContext: Boolean,
    val retrievalErrors: List<String> = emptyList(),
    /**
     * The user's recent messages, oldest first, as they were typed and when (the
     * current one may be last). A bare "search the web" searches the question before it from here.
     * Added 2026-12-05 (Kev + claude-opus-5.5); Prior: Unknown for the rest of this type.
     */
    val recentUserMessages: List<AskedBefore> = emptyList(),
    /**
     * What M1K3 Home showed when this turn was asked from it (TurnFacts), already in
     * [context]. For this turn only: never saved, never part of a web query.
     * Added 2026-12-06 (Kev + claude-opus-5.5).
     */
    val hasTurnFacts: Boolean = false,
    /**
     * What the person asked to have remembered, worded as something they said earlier in the chat
     * (MemoryLines.turn): the prompt gives it a turn of its own ahead of the question, and it is
     * never part of [context]. Added 2026-12-15 (Kev + claude-opus-5.5).
     */
    val memoryTurn: String? = null,
    /**
     * The chat so far, as the turns the prompt puts ahead of everything else ([ChatHistory]).
     * Only a plain turn is given any. Added 2026-12-15 (Kev + claude-opus-5.5).
     */
    val historyTurns: List<ChatHistory.Turn> = emptyList(),
) {
    /**
     * Whether any retrieval source failed. Generation may still succeed —
     * callers use this to warn in debug builds rather than block.
     */
    val hasRetrievalErrors: Boolean
        get() = retrievalErrors.isNotEmpty()

    /**
     * Check if any context was retrieved.
     */
    val hasContext: Boolean
        get() = hasConversationHistory || hasRagContext || hasMemoryContext || hasTurnFacts

    /**
     * Check if context is empty.
     */
    val isEmpty: Boolean
        get() = context.isEmpty()

    /**
     * Count of turns in conversation history.
     */
    val conversationTurnCount: Int
        get() = conversationHistory?.lines()?.size?.div(2) ?: 0

    /**
     * Summary of what context sources were used.
     */
    val contextSummary: String
        get() =
            buildString {
                val sources = mutableListOf<String>()
                if (hasConversationHistory) sources.add("history")
                if (hasRagContext) sources.add("RAG")
                if (hasMemoryContext) sources.add("memory")

                if (sources.isEmpty()) {
                    append("No context")
                } else {
                    append(sources.joinToString(", "))
                }
            }

    companion object {
        /**
         * Create an empty context with a default intent.
         */
        fun empty(intentCategory: String = "CONVERSATIONAL"): EnrichedContext =
            EnrichedContext(
                context = "",
                intentCategory = intentCategory,
                hasRagContext = false,
                hasMemoryContext = false,
            )
    }
}
