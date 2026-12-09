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
 *
 * Review: Kev + claude-fable-5.2, 2026-12-09 (pre-push review) — the library's usual chunker drops
 * a passage under twenty tokens when a longer one exists, so the last few words of a long
 * transcript were lost, and the recorder had by then thrown its own copy away. [import] must be
 * one that drops nothing (the app builds it so), and [file] now reads back what it filed and
 * fails, taking the short copy out, if any word is missing. A removal that fails throws, so the
 * sound is not deleted over a transcript that stayed. Confidence 0.75.
 */
class LibraryTranscripts(
    private val passages: PassageRepository,
    /** An importer whose chunker keeps every passage, however short. */
    private val import: ImportTextUseCase,
) : TranscriptLibrary {
    override suspend fun all(): Map<Long, Filed> =
        passages
            .getAllSources()
            .filter { it.kind == SourceKind.TRANSCRIPT }
            .sortedBy { it.importedAt }
            .mapNotNull { source -> RecordingFiles.startedAtOf(source.uri)?.let { it to Filed(source.title, read(source.id)) } }
            // Sorted oldest first, so of two filed under one recording the newer is the one kept here.
            .toMap()

    /** The passages in order as one text: a transcript is one paragraph, cut only where a passage was full. */
    private suspend fun read(sourceId: String): String = passages.getPassages(sourceId).sortedBy { it.sequence }.joinToString(" ") { it.content }

    override suspend fun file(
        startedAt: Long,
        title: String,
        content: String,
    ): Result<Unit> =
        import.execute(title = title, content = content, kind = SourceKind.TRANSCRIPT, uri = RecordingFiles.uri(startedAt)).mapCatching { source ->
            if (words(read(source.id)) != words(content)) {
                passages.deleteSource(source.id)
                error("the library kept less than was filed")
            }
        }

    private fun words(text: String): List<String> = text.split(Regex("\\s+")).filter { it.isNotEmpty() }

    override suspend fun remove(startedAt: Long) {
        val uri = RecordingFiles.uri(startedAt)
        passages.getAllSources().filter { it.uri == uri }.forEach { passages.deleteSource(it.id).getOrThrow() }
    }
}
