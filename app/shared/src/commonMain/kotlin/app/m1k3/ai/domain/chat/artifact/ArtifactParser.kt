package app.m1k3.ai.domain.chat.artifact

/**
 * ArtifactParser — extracts `<artifact>` blocks from model responses.
 *
 * The model uses `<artifact id="..." type="html">...</artifact>` to wrap
 * self-contained HTML documents. This parser splits a response into
 * interleaved text parts and artifact blocks.
 *
 * Usage:
 * ```kotlin
 * val result = ArtifactParser.parse(responseText)
 * // result.textParts[0] = "Here's your timer:\n\n"
 * // result.artifacts[0] = ArtifactData(id="timer", html="...")
 * // result.textParts[1] = "\n\nLet me know if you need changes."
 * ```
 *
 * Text parts always have one more element than artifacts:
 *   textParts.size == artifacts.size + 1
 */
object ArtifactParser {

    // Raw string: <artifact...>...</artifact> with lazy inner match
    private val ARTIFACT_REGEX = Regex(
        "<artifact([^>]*)>([\\s\\S]*?)</artifact>",
        RegexOption.IGNORE_CASE
    )
    // Attribute extractors — escaped regular strings
    private val ATTR_ID_REGEX = Regex("id=\"([^\"]*)\"", RegexOption.IGNORE_CASE)
    private val ATTR_TYPE_REGEX = Regex("type=\"([^\"]*)\"", RegexOption.IGNORE_CASE)

    data class ParseResult(
        /** Text segments between/around artifacts. Always size == artifacts.size + 1. */
        val textParts: List<String>,
        val artifacts: List<ArtifactData>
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
     * Signed (this function and its use in [parse]): Kev + claude-fable-5.2, 2026-12-07,
     * Confidence 0.8 (ArtifactParserTest; seen fixed on the emulator). Prior: Unknown (this file
     * is unsigned).
     */
    fun unwrapWords(text: String): String =
        ARTIFACT_REGEX.replace(text) { match ->
            val inside = match.groupValues[2]
            if (MARKUP_REGEX.containsMatchIn(inside)) match.value else inside.trim()
        }

    fun parse(raw: String): ParseResult {
        val text = unwrapWords(raw)
        val matches = ARTIFACT_REGEX.findAll(text).toList()
        if (matches.isEmpty()) return ParseResult(listOf(text), emptyList())

        val textParts = mutableListOf<String>()
        val artifacts = mutableListOf<ArtifactData>()
        var cursor = 0

        matches.forEach { match ->
            textParts.add(text.substring(cursor, match.range.first))
            cursor = match.range.last + 1

            val attrs = match.groupValues[1]
            val html = match.groupValues[2].trim()
            val id = ATTR_ID_REGEX.find(attrs)?.groupValues?.get(1)
                ?: "artifact-${artifacts.size}"
            val type = ATTR_TYPE_REGEX.find(attrs)?.groupValues?.get(1) ?: "html"

            artifacts.add(ArtifactData(id = id, type = type, html = html))
        }
        textParts.add(text.substring(cursor))

        // Strip < *think *>...</ *think *> blocks (Qwen3.5 extended thinking tokens)
        // and raw HTML tags that leaked outside <artifact> blocks.
        val cleanedParts = textParts.map { part ->
            part
                .replace(Regex("< *think *>[\\s\\S]*?</ *think *>", RegexOption.IGNORE_CASE), "")
                .replace(Regex("<[^>]{1,100}>"), "")
        }

        return ParseResult(cleanedParts, artifacts)
    }

    /** Quick check without full parse — use to gate rendering. */
    fun hasArtifacts(text: String): Boolean = ARTIFACT_REGEX.containsMatchIn(text)
}
