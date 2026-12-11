package app.m1k3.ai.domain.passages.services

import app.m1k3.ai.domain.embedding.EmbeddingModelSpec

/**
 * How near a saved passage must sit to a question before it is offered to the brain, per embedder.
 *
 * Until 2026-12-11 any cosine above zero passed, and with mean-pooled, normalised vectors that is
 * nearly every passage: the top three notes went into every turn that was not small talk. "How do I
 * get better sleep?" was answered from two notes about a vegetable garden.
 *
 * **The number is measured, not chosen** (app/docs/evals/2026-12-11-passage-floor): 16 notes and
 * 82 questions through this embedder on the m1k3_dev emulator, the question embedded as a QUERY.
 * The right note's cosine to its question was never under 0.287; the best note's cosine to a
 * question NO note was about was never over 0.250. The floor is the midpoint. It was fixed before a
 * blind set (20 notes, 66 questions, written without sight of any score) was run once:
 *
 * - every question a note answered kept its note (30 of 30: at or over the floor, and among the
 *   three nearest, which is how many the app offers);
 * - of 7 questions no note was about, 2 still passed (a poem about a cat, at 0.365 to a
 *   house-sitting note; a pep talk for a driving test, at 0.305 to a note about a car's test).
 *   The bar set beforehand was at most 1 in 7, and the blind set missed it;
 * - of 21 questions on a note's own subject that the note does not answer, 18 passed.
 *
 * So this floor stops questions that are near no note. It does not, and no cosine floor on this
 * embedder can, tell "the same subject" from "the answer": those two overlap from 0.287 to 0.53.
 * What the brain does with a near note is the prompt's job ([app.m1k3.ai.domain.chat.ContextAssembler]).
 *
 * A floor belongs to the space its vectors are in. An embedder with no measured floor here passes
 * nothing, so a new model cannot inherit this number: measure it (`tools/eval/android/floor.py`),
 * then add its line.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-11. Prior: none (new file). Confidence 0.6: the
 * measurement is real and blind-scored, on an emulator (the same GGUF and llama.cpp build as a
 * phone, but no phone has run it), and on invented notes in English only.
 * Context: Kev, 2026-12-11: "let's do a measured threshold and resolve the unrelated answers".
 */
object PassageRelevance {
    private val measured: Map<String, Float> =
        mapOf(
            EmbeddingModelSpec.MODEL_ID to 0.27f,
        )

    /** The floor for [modelId]'s vectors, or one nothing can reach when that embedder was never measured. */
    fun floorFor(modelId: String): Float = measured[modelId] ?: Float.POSITIVE_INFINITY

    fun passes(
        cosine: Float,
        modelId: String,
    ): Boolean = cosine >= floorFor(modelId)
}
