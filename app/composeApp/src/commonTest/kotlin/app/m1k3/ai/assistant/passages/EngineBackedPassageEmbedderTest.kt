package app.m1k3.ai.assistant.passages

import app.m1k3.ai.assistant.embedding.EmbeddingEngine
import app.m1k3.ai.assistant.embedding.EmbeddingTaskType
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Signed: Kev + claude-fable-5.2, 2026-12-11. Prior: none (new file). Confidence 0.85.
 * Context: the app embedded a question with the passage side of EmbeddingGemma's two prompts. On
 * the measured set that sat every question nearer every note and left no floor to draw.
 */
class EngineBackedPassageEmbedderTest {
    private class RecordingEngine(
        private val loads: Boolean = true,
    ) : EmbeddingEngine {
        val asked = mutableListOf<Pair<String, EmbeddingTaskType>>()
        override val modelName = "recording"
        override val embeddingDimensions = 2
        override val maxTokens = 8
        override var isLoaded = false

        override suspend fun loadModel(): Result<Unit> =
            if (loads) Result.success(Unit).also { isLoaded = true } else Result.failure(IllegalStateException("no file"))

        override suspend fun unloadModel() {
            isLoaded = false
        }

        override suspend fun embed(
            text: String,
            taskType: EmbeddingTaskType,
        ): Result<FloatArray> {
            asked += text to taskType
            return Result.success(floatArrayOf(1f, 0f))
        }

        override suspend fun embedBatch(
            texts: List<String>,
            taskType: EmbeddingTaskType,
        ): Result<List<FloatArray>> = Result.success(texts.map { floatArrayOf(1f, 0f) })
    }

    @Test
    fun `a passage is embedded as a passage and a question as a query`() =
        runTest {
            val engine = RecordingEngine()
            val embedder = EngineBackedPassageEmbedder(engine)
            embedder.embed("Tomatoes go on the south wall.")
            embedder.embedQuery("Where do the tomatoes go?")
            assertEquals(
                listOf(
                    "Tomatoes go on the south wall." to EmbeddingTaskType.RETRIEVAL,
                    "Where do the tomatoes go?" to EmbeddingTaskType.QUERY,
                ),
                engine.asked,
            )
        }

    @Test
    fun `a blank question and an engine that will not load both give nothing`() =
        runTest {
            assertNull(EngineBackedPassageEmbedder(RecordingEngine()).embedQuery("  "))
            assertNull(EngineBackedPassageEmbedder(RecordingEngine(loads = false)).embedQuery("Where do the tomatoes go?"))
        }
}
