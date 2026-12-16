// Signed: Kev + claude-fable-5.2, 2026-12-16. Prior: none (new file; ports the Mac's ArtifactOpenPolicy.swift).
// Context: which code opens in the page sheet. Confidence: 0.85.
// Review: Kev + claude-fable-5.2, 2026-12-16 (second code review) — the header said [autoOpen] was not used by the UI.
// It is: a page asked for and written whole in its own chat opens by itself (ChatResponse.madePage). And half a
// page that was said to be cut is not whole, though its fence was shut for it ([whole]).
package app.m1k3.ai.domain.chat.artifact

import app.m1k3.ai.domain.chat.artifact.CodeArtifact.Language
import app.m1k3.ai.domain.chat.artifact.CodeArtifact.Origin

object ArtifactOpenPolicy {
    /**
     * The artifact behind one code block's Open button. [language] is the fence tag (null or empty when untagged).
     * A blank block opens nothing; anything else opens as the language its tag names, sniffed from its source when
     * untagged, else as generic code.
     */
    fun artifact(
        language: String?,
        code: String,
    ): CodeArtifact? {
        val source = code.trim()
        if (source.isEmpty()) return null
        val tag = CodeBlockDetector.normalisedTag(language.orEmpty())
        return CodeBlockDetector.artifact(tag, source) ?: CodeArtifact(source, Language.Code)
    }

    /**
     * Whether a fenced block is all there: its fence shut, or, for a page, written through to its `</html>` (a
     * budget that runs out on the next line leaves the fence open and the page whole). Half a page is code.
     */
    fun whole(
        code: String,
        fenceClosed: Boolean,
        /** The answer says under this block that its page was cut ([app.m1k3.ai.domain.chat.MakingAsk.saidCut]): the fence was shut for it. */
        saidCut: Boolean = false,
    ): Boolean = !saidCut && (fenceClosed || code.trimEnd().endsWith("</html>", ignoreCase = true))

    /** The first renderable artifact of a finished answer's text, else nothing: what opens by itself when a page was asked for. */
    fun autoOpen(inAnswer: String): CodeArtifact? = autoOpen(CodeBlockDetector.detect(inAnswer))

    fun autoOpen(from: List<CodeArtifact>): CodeArtifact? = from.firstOrNull { it.isRenderable }

    /**
     * Whether a page written for the chat it was [askedIn] may open by itself over the chat now [showing]: only
     * the same one. A page that opened over another chat would look like that chat's own (security read, 2026-12-16).
     */
    fun opensOver(
        askedIn: Long?,
        showing: Long?,
    ): Boolean = askedIn == showing

    /**
     * The pages in an answer that have no code block of their own to carry an Open button: an `<artifact>` tag
     * (hidden from the words) and an unfenced whole-text document. The answer shows each as a page card.
     */
    fun pageCards(inAnswer: String): List<CodeArtifact> =
        CodeBlockDetector.detect(inAnswer).filter { it.isRenderable && it.origin != Origin.Fence }
}
