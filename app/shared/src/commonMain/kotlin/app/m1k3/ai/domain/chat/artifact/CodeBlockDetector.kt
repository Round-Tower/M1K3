// Signed: Kev + claude-fable-5.2, 2026-12-16. Prior: none (new file; ports the Mac's CodeBlockDetector.swift).
// Context: finds pages and code in an answer's text. One difference from the Mac, on purpose: a fence that never
// closes (an answer still streaming, or a brain that forgot) is a code block and NEVER a page, so half a document
// is not drawn as a page. Confidence: 0.85.
// Review: Kev + claude-fable-5.2, 2026-12-16 (code review) — a document page is the span from its doctype/html line to the last
// </html> (not the prose around it), fences close on a matching run (markdown/Fences), and a cut-off <artifact> is no page.
package app.m1k3.ai.domain.chat.artifact

import app.m1k3.ai.domain.chat.artifact.CodeArtifact.Language
import app.m1k3.ai.domain.chat.artifact.CodeArtifact.Origin
import app.m1k3.ai.domain.chat.markdown.Fences

object CodeBlockDetector {
    private val ARTIFACT_TAG = Regex("<artifact([^>]*)>([\\s\\S]*?)</artifact>", RegexOption.IGNORE_CASE)
    private val TITLE_ATTR = Regex("title\\s*=\\s*\"([^\"]*)\"", RegexOption.IGNORE_CASE)
    private val UNCLOSED_ARTIFACT = Regex("<artifact[^>]*>[\\s\\S]*$", RegexOption.IGNORE_CASE)
    private val BLANKS = Regex("\\s+")

    /**
     * Everything in [text] worth a card, in order: `<artifact>` tags (as html pages), then fenced blocks (the tag
     * names the language, an untagged one is sniffed), then, only when none of those were found, the whole text
     * if it is an unfenced document. An `<artifact>` holding only words is not a page ([ArtifactParser.unwrapWords]).
     */
    fun detect(text: String): List<CodeArtifact> {
        val artifacts = mutableListOf<CodeArtifact>()

        // The tag's span comes out of the text, so the fence scan does not also pick up fences inside its body.
        val remaining =
            UNCLOSED_ARTIFACT.replace(ARTIFACT_TAG.replace(ArtifactParser.unwrapWords(text)) { match ->
                val source = match.groupValues[2].trim()
                if (source.isNotEmpty()) {
                    val title = TITLE_ATTR.find(match.groupValues[1])?.groupValues?.get(1)?.takeIf { it.isNotBlank() }
                    artifacts += CodeArtifact(source, Language.Html, title = title, origin = Origin.Tag)
                }
                ""
            }, "")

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

        if (artifacts.isEmpty()) {
            documentSpan(mask(ArtifactParser.unwrapWords(text)))?.let { span ->
                val source = ArtifactParser.unwrapWords(text).substring(span.first, span.last + 1)
                // Half a document is not a page (a budget that ran out before its </html>).
                if (ArtifactOpenPolicy.whole(source, fenceClosed = false)) artifacts += CodeArtifact(source, Language.Html, origin = Origin.Document)
            }
        }
        return artifacts
    }

    /**
     * [text] with the page card's document taken out, prose before and after kept: the card stands for it, and drawn
     * as words it was a wall of raw markup. Unchanged when the text holds no whole document of its own.
     */
    fun withoutDocument(text: String): String {
        val words = ArtifactParser.unwrapWords(text)
        if (detect(words).none { it.origin == Origin.Document }) return text
        val span = documentSpan(mask(words)) ?: return text
        return (words.substring(0, span.first).trimEnd() + "\n\n" + words.substring(span.last + 1).trimStart()).trim()
    }

    /**
     * [text] with every `<artifact>` tag (closed, or cut off before its end tag) and every fenced block blanked to
     * spaces of the same length, newlines kept: what is left is the answer's own markup, at the offsets it had.
     */
    private fun mask(text: String): String {
        var masked = ARTIFACT_TAG.replace(text) { blank(it.value) }
        masked = UNCLOSED_ARTIFACT.replace(masked) { blank(it.value) }
        val lines = masked.split("\n").toMutableList()
        var i = 0
        while (i < lines.size) {
            val opening = Fences.opening(lines[i])
            if (opening == null) {
                i++
                continue
            }
            var j = i
            while (true) {
                lines[j] = blank(lines[j])
                j++
                if (j >= lines.size || (j > i && Fences.closes(lines[j], opening.ticks))) break
            }
            if (j < lines.size) lines[j] = blank(lines[j])
            i = j + 1
        }
        return lines.joinToString("\n")
    }

    private fun blank(text: String) = text.map { if (it == '\n') '\n' else ' ' }.joinToString("")

    /** Where the whole document sits in [masked]: from the line that opens it through the last `</html>`, or to the end when it never gets there. */
    private fun documentSpan(masked: String): IntRange? {
        if (!looksLikeFullDocument(masked)) return null
        var offset = 0
        var start = -1
        val lines = masked.split("\n")
        for (line in lines) {
            val head = line.trim().lowercase()
            if (head.startsWith("<!doctype") || head.startsWith("<html")) {
                start = offset + (line.length - line.trimStart().length)
                break
            }
            offset += line.length + 1
        }
        if (start < 0) {
            offset = 0
            for (line in lines) {
                if (line.trim().lowercase().startsWith("<head")) {
                    start = offset + (line.length - line.trimStart().length)
                    break
                }
                offset += line.length + 1
            }
        }
        if (start < 0) return null
        val close = masked.lowercase().lastIndexOf("</html>")
        val end = if (close >= start) close + "</html>".length else masked.trimEnd().length
        return start until end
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
    fun normalisedTag(raw: String): String = raw.trim().lowercase().split(BLANKS).first()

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
            val opening = Fences.opening(lines[i])
            if (opening != null) {
                val tag = normalisedTag(opening.tag)
                i++
                val body = mutableListOf<String>()
                var closed = false
                while (i < lines.size) {
                    if (Fences.closes(lines[i], opening.ticks)) {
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
