package app.m1k3.ai.domain.passages.services

import app.m1k3.ai.domain.embedding.EmbeddingModelSpec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Signed: Kev + claude-fable-5.2, 2026-12-11. Prior: none (new file). Confidence 0.85: these hold
 * the rule's shape; the number itself is held by the measurement it names.
 */
class PassageRelevanceTest {
    @Test
    fun `the embedder the app ships has its measured floor`() {
        assertEquals(0.27f, PassageRelevance.floorFor(EmbeddingModelSpec.MODEL_ID))
    }

    @Test
    fun `an embedder nobody measured passes nothing`() {
        // A floor is a property of the space the vectors are in. Another model's cosines mean
        // something else, so until it is measured its passages are not offered at all.
        assertFalse(PassageRelevance.passes(0.99f, "some-other-embedder"))
        assertFalse(PassageRelevance.passes(0.99f, EmbeddingModelSpec.MODEL_ID + "-v2"))
    }

    @Test
    fun `a passage at the floor passes and one under it does not`() {
        assertTrue(PassageRelevance.passes(0.27f, EmbeddingModelSpec.MODEL_ID))
        assertTrue(PassageRelevance.passes(0.5f, EmbeddingModelSpec.MODEL_ID))
        assertFalse(PassageRelevance.passes(0.2699f, EmbeddingModelSpec.MODEL_ID))
    }

    @Test
    fun `the measured floor sits between what the tuning set measured on each side`() {
        // 2026-12-11, question embedded as a QUERY: the highest cosine of any note to a question no
        // note is about was 0.250; the lowest cosine of the right note to its question was 0.287.
        val floor = PassageRelevance.floorFor(EmbeddingModelSpec.MODEL_ID)
        assertTrue(floor > 0.250f && floor < 0.287f)
    }
}
