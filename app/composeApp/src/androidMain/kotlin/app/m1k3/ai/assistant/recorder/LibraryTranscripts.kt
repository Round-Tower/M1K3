package app.m1k3.ai.assistant.recorder

import app.m1k3.ai.domain.passages.SourceKind
import app.m1k3.ai.domain.passages.repositories.PassageRepository
import app.m1k3.ai.domain.passages.usecases.ImportTextUseCase
import app.m1k3.ai.domain.recorder.RecordingFiles

/**
 * Where what was said is filed: the documents library, as a document of its own kind
 * ([SourceKind.TRANSCRIPT]) under the recording's address ([RecordingFiles.uri]). From there
 * M1K3's retrieval finds it like any document and names it under an answer.
 *
 * The library does not hold addresses unique, so removing takes every document filed under the
 * recording's address, and the recorder removes before it files.
 *
 * Signed: Kev + claude-fable-5.2, 2026-12-09
 * Prior: none (new file).
 * Context: Kev, 2026-12-09: "everything pushed into memory". Read as the documents library, not
 * Memories: ADR 0012 keeps Memories to what the person asks to be remembered, in their words.
 * Kev has not yet said which he meant.
 * Confidence: 0.65. Tested against the real repository on an in-memory database.
 */
class LibraryTranscripts(
    private val passages: PassageRepository,
    private val import: ImportTextUseCase,
) : TranscriptLibrary {
    private suspend fun filed(startedAt: Long) = RecordingFiles.uri(startedAt).let { uri -> passages.getAllSources().filter { it.uri == uri } }

    override suspend fun transcript(startedAt: Long): String? {
        val source = filed(startedAt).maxByOrNull { it.importedAt } ?: return null
        return passages.getPassages(source.id).sortedBy { it.sequence }.joinToString("\n\n") { it.content }
    }

    override suspend fun file(
        startedAt: Long,
        title: String,
        content: String,
    ): Result<Unit> = import.execute(title = title, content = content, kind = SourceKind.TRANSCRIPT, uri = RecordingFiles.uri(startedAt)).map { }

    override suspend fun remove(startedAt: Long) {
        filed(startedAt).forEach { passages.deleteSource(it.id) }
    }
}
