package app.m1k3.ai.assistant.passages

import app.m1k3.ai.assistant.embedding.EmbedderNotHere
import app.m1k3.ai.assistant.embedding.EmbeddingEngine
import app.m1k3.ai.assistant.embedding.EmbeddingTaskType
import app.m1k3.ai.assistant.utils.LogTap
import co.touchlab.kermit.Severity
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Signed: Kev + claude-fable-5.2, 2026-12-11. Prior: none (new file). Confidence 0.85.
 * Context: the app embedded a question with the passage side of EmbeddingGemma's two prompts. On
 * the measured set that sat every question nearer every note and left no floor to draw.
 * Review: Kev + claude-opus-5.5, 2026-12-17 — a model that is not on the phone is said once, plainly.
 */
class EngineBackedPassageEmbedderTest {
    private class RecordingEngine(
        private val loads: Boolean = true,
        private val refusal: () -> Throwable = { IllegalStateException("no file") },
    ) : EmbeddingEngine {
        val asked = mutableListOf<Pair<String, EmbeddingTaskType>>()
        override val modelName = "recording"
        override val embeddingDimensions = 2
        override val maxTokens = 8
        override var isLoaded = false

        override suspend fun loadModel(): Result<Unit> =
            if (loads) Result.success(Unit).also { isLoaded = true } else Result.failure(refusal())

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

    private suspend fun logged(block: suspend () -> Unit): List<Pair<Severity, Throwable?>> {
        val lines = mutableListOf<Pair<Severity, Throwable?>>()
        val before = LogTap.sink
        LogTap.sink = { severity, tag, _, throwable ->
            if (tag == "EngineBackedPassageEmbedder") synchronized(lines) { lines += severity to throwable }
        }
        try {
            block()
        } finally {
            LogTap.sink = before
        }
        return synchronized(lines) { lines.toList() }
    }

    // Kev's Pixel, 2026-12-15 to 16: until the notes model arrived, every chat turn logged a warning
    // with a stack trace, a third of the shareable log. Not having it is not an error: he had not said yes.
    @Test
    fun `a notes model that is not on the phone is said once, with no stack trace`() =
        runTest {
            val embedder = EngineBackedPassageEmbedder(RecordingEngine(loads = false, refusal = { EmbedderNotHere() }))
            val lines =
                logged {
                    repeat(3) { assertNull(embedder.embedQuery("Where do the tomatoes go?")) }
                }

            assertEquals(1, lines.size, "$lines")
            assertTrue(lines.single().first == Severity.Info && lines.single().second == null, "$lines")
        }

    @Test
    fun `an engine that fails to load is still a warning with its cause`() =
        runTest {
            val lines = logged { EngineBackedPassageEmbedder(RecordingEngine(loads = false)).embedQuery("Where do the tomatoes go?") }

            assertTrue(lines.single().first == Severity.Warn && lines.single().second != null, "$lines")
        }
}
