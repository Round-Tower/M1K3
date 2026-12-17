package app.m1k3.ai.assistant.passages

import app.m1k3.ai.assistant.embedding.EmbedderNotHere
import app.m1k3.ai.assistant.embedding.EmbeddingEngine
import app.m1k3.ai.assistant.embedding.EmbeddingTaskType
import app.m1k3.ai.assistant.utils.Logger
import app.m1k3.ai.domain.passages.services.PassageEmbedder

private val logger = Logger.withTag("EngineBackedPassageEmbedder")

/**
 * EngineBackedPassageEmbedder — adapts the platform [EmbeddingEngine] to the
 * domain [PassageEmbedder] contract.
 *
 * Ensures the engine is loaded on first use (lazy) and tolerates failures
 * without throwing — returns null so the repository falls back to keyword
 * search. Ship-safe: if the on-device model isn't installed, personal-
 * knowledge retrieval still works via `LIKE`.
 *
 * Signed (the not-here line): Kev + claude-opus-5.5, 2026-12-17. Prior: Unknown (the rest is unsigned).
 * Context: until the notes model arrived on Kev's Pixel, every chat turn logged a warning with a stack
 * trace, a third of the shareable log. A model the person has not fetched is said once, at info, with
 * no trace; a real load failure is still a warning with its cause. Confidence 0.85.
 */
class EngineBackedPassageEmbedder(
    private val engine: EmbeddingEngine,
) : PassageEmbedder {
    override val modelId: String get() = engine.modelName
    override val dimension: Int get() = engine.embeddingDimensions

    override suspend fun embed(text: String): FloatArray? = embedAs(text, EmbeddingTaskType.RETRIEVAL)

    /** A question takes the embedder's QUERY side: EmbeddingGemma has one prompt for each (see [PassageEmbedder.embedQuery]). */
    override suspend fun embedQuery(text: String): FloatArray? = embedAs(text, EmbeddingTaskType.QUERY)

    /** Whether "the model is not on this phone" has been said: once is enough until it arrives. */
    private var saidNotHere = false

    private suspend fun embedAs(
        text: String,
        task: EmbeddingTaskType,
    ): FloatArray? {
        if (text.isBlank()) return null
        if (!engine.isLoaded) {
            val loaded = engine.loadModel()
            val failure = loaded.exceptionOrNull()
            if (failure is EmbedderNotHere) {
                if (!saidNotHere) logger.i { "The notes model is not on this phone yet; passage retrieval uses keywords" }
                saidNotHere = true
                return null
            }
            if (failure != null) {
                logger.w(failure) { "Embedding engine failed to load; passage retrieval will degrade to keyword" }
                return null
            }
            saidNotHere = false
        }
        return engine
            .embed(text, task)
            .onFailure { err ->
                logger.w(err) { "Embedding failed for ${text.length} characters as $task" }
            }.getOrNull()
    }
}
