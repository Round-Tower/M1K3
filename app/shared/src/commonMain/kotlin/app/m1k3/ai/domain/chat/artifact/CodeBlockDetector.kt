// Signed: Kev + claude-fable-5.2, 2026-12-16. Prior: none (new file; ports the Mac's CodeBlockDetector.swift).
// Context: finds pages and code in an answer's text. One difference from the Mac, on purpose: a fence that never
// closes (an answer still streaming, or a brain that forgot) is a code block and NEVER a page, so half a document
// is not drawn as a page. Confidence: 0.85.
package app.m1k3.ai.domain.chat.artifact

import app.m1k3.ai.domain.chat.artifact.CodeArtifact.Language
import app.m1k3.ai.domain.chat.artifact.CodeArtifact.Origin

object CodeBlockDetector {
    private val ARTIFACT_TAG = Regex("<artifact([^>]*)>([\\s\\S]*?)</artifact>", RegexOption.IGNORE_CASE)
    private val TITLE_ATTR = Regex("title\\s*=\\s*\"([^\"]*)\"", RegexOption.IGNORE_CASE)
    private const val FENCE = "```"

    /**
     * Everything in [text] worth a card, in order: `<artifact>` tags (as html pages), then fenced blocks (the tag
     * names the language, an untagged one is sniffed), then, only when none of those were found, the whole text
     * if it is an unfenced document. An `<artifact>` holding only words is not a page ([ArtifactParser.unwrapWords]).
     */
    fun detect(text: String): List<CodeArtifact> {
        val artifacts = mutableListOf<CodeArtifact>()

        // The tag's span comes out of the text, so the fence scan does not also pick up fences inside its body.
        val remaining =
            ARTIFACT_TAG.replace(ArtifactParser.unwrapWords(text)) { match ->
                val source = match.groupValues[2].trim()
                if (source.isNotEmpty()) {
                    val title = TITLE_ATTR.find(match.groupValues[1])?.groupValues?.get(1)?.takeIf { it.isNotBlank() }
                    artifacts += CodeArtifact(source, Language.Html, title = title, origin = Origin.Tag)
                }
                ""
            }

        for (block in fencedBlocks(remaining)) {
            // A typed answer block (`m1k3-steps`, `m1k3-choices`) is a card of its own; its raw JSON is never offered.
            if (block.tag.startsWith("m1k3-")) continue
            val language = Language.fromTag(block.tag) ?: Language.detect(block.source) ?: continue
            // Half a page is not a page: a fence that never closed is shown as code.
            if (language.isRenderable && !ArtifactOpenPolicy.whole(block.source, block.closed)) {
                artifacts += CodeArtifact(block.source, Language.Code, languageLabel = block.tag.ifEmpty { null })
            } else {
                artifacts += CodeArtifact(block.source, language, languageLabel = labelFor(language, block.tag))
            }
        }

        if (artifacts.isEmpty() && looksLikeFullDocument(remaining)) {
            artifacts += CodeArtifact(remaining.trim(), Language.Html, origin = Origin.Document)
        }
        return artifacts
    }

    /**
     * One code block as an artifact (the Open button): the language its tag names, or sniffed from the source when
     * untagged; null when untagged and unrecognisable. [tag] is already [normalisedTag].
     */
    fun artifact(
        tag: String,
        source: String,
    ): CodeArtifact? {
        val language = Language.fromTag(tag) ?: Language.detect(source) ?: return null
        return CodeArtifact(source, language, languageLabel = labelFor(language, tag))
    }

    /** A fence line's tag: its first word, lower-cased ("```HTML title=x" is "html"). */
    fun normalisedTag(raw: String): String = raw.trim().lowercase().split(Regex("\\s+")).first()

    private fun labelFor(
        language: Language,
        tag: String,
    ): String? = if (language == Language.Code && tag.isNotEmpty()) tag else null

    private data class Fenced(val tag: String, val source: String, val closed: Boolean)

    private fun fencedBlocks(text: String): List<Fenced> {
        val blocks = mutableListOf<Fenced>()
        val lines = text.lines()
        var i = 0
        while (i < lines.size) {
            val opener = lines[i].trim()
            if (opener.startsWith(FENCE)) {
                val tag = normalisedTag(opener.removePrefix(FENCE))
                i++
                val body = mutableListOf<String>()
                var closed = false
                while (i < lines.size) {
                    if (lines[i].trim().startsWith(FENCE)) {
                        closed = true
                        break
                    }
                    body += lines[i]
                    i++
                }
                val source = body.joinToString("\n").trim()
                if (source.isNotEmpty()) blocks += Fenced(tag, source, closed)
            }
            i++
        }
        return blocks
    }

    /**
     * A real document opens its doctype or `<html>` at the START of a line, not mid-sentence, so prose like
     * "wrap it in <html> tags" does not read as a page. (A head line and a body line together also count.)
     */
    private fun looksLikeFullDocument(text: String): Boolean {
        val lines = text.lowercase().split("\n").map { it.trim() }
        if (lines.any { it.startsWith("<!doctype html") || it.startsWith("<html") }) return true
        return lines.any { it.startsWith("<head") } && lines.any { it.startsWith("<body") }
    }
}
