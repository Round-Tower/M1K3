package app.m1k3.ai.assistant.eval

import app.m1k3.ai.domain.embedding.EmbeddingTaskType
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/**
 * Signed: Kev + claude-fable-5.2, 2026-12-11. Prior: none (new file). Confidence 0.8: the set's
 * shape and the arithmetic, over an embedder that answers with the first letters of what it is given.
 */
class EmbedSetTest {
    private val fixture =
        """
        {"passages":[{"id":"garden","text":"Tomatoes go on the south wall."},{"id":"bike","text":"The bike is a Trek."}],
         "questions":[{"id":"q1","kind":"on","answer":"garden","text":"Where do the tomatoes go?"},
                      {"id":"q2","kind":"off","text":"How do I sleep better?"}]}
        """.trimIndent()

    /** A vector that says which task embedded it (x) and which text (y, z): enough to tell the cells apart. */
    private val seen = mutableListOf<Pair<String, EmbeddingTaskType>>()

    private suspend fun embed(
        text: String,
        task: EmbeddingTaskType,
    ): FloatArray {
        seen += text to task
        val about = if (text.contains("omato")) 1f else 0f
        return floatArrayOf(if (task == EmbeddingTaskType.QUERY) 1f else 0.5f, about, 1f - about)
    }

    @Test
    fun `a set is its passages and its questions, each question on or off`() {
        val set = EmbedSet.parse(fixture)
        assertEquals(listOf("garden", "bike"), set.passages.map { it.id })
        assertEquals(listOf("on", "off"), set.questions.map { it.kind })
        assertEquals("garden", set.questions[0].answer)
        assertEquals(null, set.questions[1].answer)
    }

    @Test
    fun `an on question must name a passage the set holds, and an off question none`() {
        assertFailsWith<IllegalArgumentException> { EmbedSet.parse(fixture.replace("\"answer\":\"garden\"", "\"answer\":\"shed\"")) }
        assertFailsWith<IllegalArgumentException> { EmbedSet.parse(fixture.replace("\"kind\":\"off\"", "\"kind\":\"off\",\"answer\":\"bike\"")) }
        assertFailsWith<IllegalArgumentException> { EmbedSet.parse(fixture.replace("\"kind\":\"on\"", "\"kind\":\"maybe\"")) }
    }

    @Test
    fun `every question is scored against every passage, embedded both ways`() =
        runTest {
            val result = EmbedSet.parse(fixture).score("stub-model", ::embed, ::cosine)
            assertEquals("stub-model", result.model)
            assertEquals(3, result.dim)
            assertEquals(listOf("garden", "bike"), result.passages)
            assertEquals(2, result.rows.size)
            val on = result.rows[0]
            assertEquals(2, on.asQuery.size)
            assertEquals(2, on.asPassage.size)
            assertTrue(on.asQuery[0] > on.asQuery[1], "the tomato question sits nearer the garden note")
            // The passages are embedded once, as passages; each question twice, once each way.
            assertEquals(2, seen.count { it.second == EmbeddingTaskType.RETRIEVAL && it.first.startsWith("T") })
            assertEquals(2, seen.count { it.second == EmbeddingTaskType.QUERY })
            assertEquals(2, seen.count { it.second == EmbeddingTaskType.RETRIEVAL && it.first.endsWith("?") })
        }

    @Test
    fun `the result goes out as json and comes back the same`() =
        runTest {
            val result = EmbedSet.parse(fixture).score("stub-model", ::embed, ::cosine)
            assertEquals(result, EmbedSetResult.parse(result.toJson()))
        }

    private fun cosine(
        a: FloatArray,
        b: FloatArray,
    ): Float {
        var dot = 0f
        var na = 0f
        var nb = 0f
        for (i in a.indices) {
            dot += a[i] * b[i]
            na += a[i] * a[i]
            nb += b[i] * b[i]
        }
        return dot / kotlin.math.sqrt(na * nb)
    }
}
