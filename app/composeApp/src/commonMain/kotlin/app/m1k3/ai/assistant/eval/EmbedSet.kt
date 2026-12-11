package app.m1k3.ai.assistant.eval

import app.m1k3.ai.domain.embedding.EmbeddingTaskType
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * A set of notes and questions through the phone's own embedder, every question scored against
 * every note: how a relevance floor for "Answer from your documents" is MEASURED, not guessed.
 * Launched like the embed probe, on a debuggable build only:
 *
 *     --es m1k3.eval.embed_set <the set, a JSON file>  --es m1k3.eval.out <result file>
 *
 * The set is `{"passages":[{"id","text"}], "questions":[{"id","kind","text","answer"?}]}`. A
 * question's `kind` is "on" (one of these notes answers it, and `answer` names which) or "off"
 * (none does). Each question is embedded twice: as a QUERY, which is what the model card asks for,
 * and as a passage, which is what the app did until 2026-12-11. The result holds both rows of
 * cosines, so one run says what the floor is under each and what the fix is worth.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-11. Prior: none (new file). Confidence 0.7: the shape and
 * the arithmetic are tested over a stand-in embedder; see the Review for what has run on a device.
 * Context: Kev, 2026-12-11: "let's do a measured threshold and resolve the unrelated answers". An
 * unrelated question had been answered from two garden notes: any cosine above zero passed.
 */
@Serializable
data class EmbedSet(
    val passages: List<Passage>,
    val questions: List<Question>,
) {
    @Serializable
    data class Passage(
        val id: String,
        val text: String,
    )

    @Serializable
    data class Question(
        val id: String,
        val kind: String,
        val text: String,
        val answer: String? = null,
    )

    /** Embeds the passages once and each question both ways. [embed] and [cosine] are the engine's own. */
    suspend fun score(
        model: String,
        embed: suspend (String, EmbeddingTaskType) -> FloatArray,
        cosine: (FloatArray, FloatArray) -> Float,
    ): EmbedSetResult {
        val notes = passages.map { embed(it.text, EmbeddingTaskType.RETRIEVAL) }
        val rows =
            questions.map { question ->
                val asQuery = embed(question.text, EmbeddingTaskType.QUERY)
                val asPassage = embed(question.text, EmbeddingTaskType.RETRIEVAL)
                EmbedSetResult.Row(
                    id = question.id,
                    kind = question.kind,
                    answer = question.answer,
                    asQuery = notes.map { cosine(asQuery, it) },
                    asPassage = notes.map { cosine(asPassage, it) },
                )
            }
        return EmbedSetResult(model = model, dim = notes.firstOrNull()?.size ?: 0, passages = passages.map { it.id }, rows = rows)
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun parse(text: String): EmbedSet {
            val set = json.decodeFromString(serializer(), text)
            val ids = set.passages.map { it.id }.toSet()
            require(ids.size == set.passages.size) { "two passages share an id" }
            for (question in set.questions) {
                when (question.kind) {
                    "on" -> require(question.answer in ids) { "${question.id}: an on question names the passage that answers it" }
                    "off" -> require(question.answer == null) { "${question.id}: an off question has no answer here" }
                    else -> throw IllegalArgumentException("${question.id}: kind is on or off, not ${question.kind}")
                }
            }
            return set
        }
    }
}

@Serializable
data class EmbedSetResult(
    val model: String,
    val dim: Int,
    val passages: List<String>,
    val rows: List<Row>,
) {
    @Serializable
    data class Row(
        val id: String,
        val kind: String,
        val answer: String? = null,
        /** Cosine to each passage, in [passages]' order, with the question embedded as a QUERY. */
        val asQuery: List<Float>,
        /** The same with the question embedded as a passage: the app's behaviour before the fix. */
        val asPassage: List<Float>,
    )

    fun toJson(): String = Json.encodeToString(serializer(), this)

    companion object {
        fun parse(text: String): EmbedSetResult = Json.decodeFromString(serializer(), text)
    }
}
