package app.m1k3.ai.domain.chat.artifact

/**
 * ArtifactParser — the `<artifact>` tag's one remaining job: telling a page from words.
 *
 * The model uses `<artifact id="..." type="html">...</artifact>` to wrap self-contained HTML documents. Finding
 * those pages is [CodeBlockDetector]'s job (one model, [CodeArtifact], derived from an answer's text each time it is
 * drawn). What stays here is [unwrapWords] and [hasArtifacts].
 * */
object ArtifactParser {

    // Raw string: <artifact...>...</artifact> with lazy inner match
    private val ARTIFACT_REGEX = Regex(
        "<artifact([^>]*)>([\\s\\S]*?)</artifact>",
        RegexOption.IGNORE_CASE
    )

    /**
     * A whole tag: what makes an artifact's inside a page and not a sentence. The name comes
     * straight after the sign and the tag closes, so "a < b and b > c" and "I <3 tea" are words
     * (from the bot review of #964: with a space allowed, a comparison read as a tag and that
     * answer stayed blank).
     */
    private val MARKUP_REGEX = Regex("<[a-zA-Z!/][^<>]*>")

    /**
     * [text] with every artifact that holds only words replaced by those words. A brain taught
     * the artifact tag sometimes wraps a plain answer in it (Big, on the emulator, 2026-12-07:
     * `<artifact id="planet_name" type="text">Mercury</artifact>` to "Name one planet."). The
     * chat hides artifact markup and draws the inside in a web view, so that answer showed as
     * nothing, with no words left to read aloud or copy. An artifact with any tag inside it is
     * left exactly as it was, whatever type it gives itself.
     *
     * Signed (this function): Kev + claude-fable-5.2, 2026-12-07,
     * Confidence 0.8 (ArtifactParserTest; seen fixed on the emulator). Prior: Unknown (this file
     * is unsigned).
     * Review: Kev + claude-fable-5.2, 2026-12-16 — `parse`, `ParseResult` and `ArtifactData` are gone, replaced by
     * [CodeBlockDetector] and [CodeArtifact]: only the legacy path ever attached the page it parsed to a message, so
     * a page on the tools path vanished behind AnswerText. Pages are found from the answer's text now.
     * [CodeBlockDetector.detect] calls this first, so words in a tag are never a page.
     */
    fun unwrapWords(text: String): String =
        ARTIFACT_REGEX.replace(text) { match ->
            val inside = match.groupValues[2]
            if (MARKUP_REGEX.containsMatchIn(inside)) match.value else inside.trim()
        }

    /** Quick check without full parse — use to gate rendering. */
    fun hasArtifacts(text: String): Boolean = ARTIFACT_REGEX.containsMatchIn(text)
}
