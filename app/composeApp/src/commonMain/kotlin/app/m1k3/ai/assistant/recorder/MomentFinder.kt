package app.m1k3.ai.assistant.recorder

import app.m1k3.ai.domain.passages.Passage
import app.m1k3.ai.domain.passages.SourceKind
import app.m1k3.ai.domain.passages.repositories.PassageRepository
import app.m1k3.ai.domain.recorder.Moment
import app.m1k3.ai.domain.recorder.RecordingFiles
import app.m1k3.ai.domain.recorder.RecordingMoments
import kotlinx.coroutines.CancellationException

/**
 * Where in the person's recordings an answer came from ([RecordingMoments]), looked for once the answer is written: the
 * passages the question finds are asked for again, and of those only the recordings'.
 *
 * Signed: Kev + claude-opus-5-6, 2026-12-31. Prior: none (new file). Confidence 0.75.
 */
class MomentFinder(
    private val passages: PassageRepository,
    private val shelf: RecordingShelf,
    /** The passages a turn is offered for a question: the same search the turn made. */
    private val search: suspend (question: String) -> List<Passage>,
) {
    suspend fun find(
        question: String,
        answer: String,
    ): Moment? =
        try {
            val found = search(question)
            val recordings = passages.getAllSources().filter { it.kind == SourceKind.TRANSCRIPT }.associateBy { it.id }
            val heard =
                found.groupBy { it.sourceId }.flatMap { (id, offered) ->
                    val source = recordings[id] ?: return@flatMap emptyList()
                    val startedAt = RecordingFiles.startedAtOf(source.uri) ?: return@flatMap emptyList()
                    // Every passage is counted, so each knows its place; only the ones the turn was offered can be the answer's.
                    val all = passages.getPassages(id).sortedBy { it.sequence }
                    val placed = RecordingMoments.passages(startedAt, source.title, all.map { it.content })
                    all.zip(placed).filter { (passage, _) -> offered.any { it.id == passage.id } }.map { it.second }
                }
            // A recording deleted since keeps nothing to play.
            val here = shelf.recordings().map { it.startedAt }.toSet()
            RecordingMoments.pick(question, answer, heard.filter { it.startedAt in here }) { shelf.times(it).ifEmpty { null } }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // No chip: the answer stands without one.
            null
        }
}
