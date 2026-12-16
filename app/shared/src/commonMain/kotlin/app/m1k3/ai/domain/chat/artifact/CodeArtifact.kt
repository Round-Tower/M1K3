// Signed: Kev + claude-fable-5.2, 2026-12-16. Prior: none (new file; ports the Mac's CodeArtifact.swift, and replaces
// ArtifactData, which held only an html string for the one `<artifact>` tag).
// Context: one model of "a block of code or a page in an answer". It is derived from the answer's text each time it
// is drawn (as the Mac does) and never stored, so a chat reloaded from History and a tools-path answer find the same
// page as a fresh one. Confidence: 0.85.
package app.m1k3.ai.domain.chat.artifact

/**
 * A block of code or a page found in an answer.
 *
 * @property source the code or page as written (trimmed), not yet formatted for a preview
 * @property language what it is; only [Language.Html] can be shown as a page for now
 * @property title a name the model gave it (`<artifact title="...">`), if any
 * @property languageLabel the fence tag of a generic [Language.Code] block ("python"), for its label
 * @property origin where in the answer it came from: how the UI offers it
 */
data class CodeArtifact(
    val source: String,
    val language: Language,
    val title: String? = null,
    val languageLabel: String? = null,
    val origin: Origin = Origin.Fence,
) {
    /** Whether the Preview tab is meaningful. Html only, for now: the sealed view draws nothing else. */
    val isRenderable: Boolean get() = language.isRenderable

    /** A short name for a card or a sheet. */
    val displayTitle: String
        get() = title ?: when (language) {
            Language.Html -> "Page"
            Language.Code -> languageLabel ?: "Code"
            else -> language.label
        }

    enum class Language(val label: String) {
        Html("html"),
        Css("css"),
        Js("js"),
        Markdown("markdown"),

        /** Any other fenced language (python, swift, bash, ...); the specific one is in [CodeArtifact.languageLabel]. */
        Code("code"),
        ;

        val isRenderable: Boolean get() = this == Html

        companion object {
            /** The language a fence tag names (already lower-cased); null for no tag. Any other name is [Code]. */
            fun fromTag(tag: String): Language? =
                when (tag) {
                    "" -> null
                    "html", "htm" -> Html
                    "css" -> Css
                    "js", "javascript" -> Js
                    "md", "markdown" -> Markdown
                    else -> Code
                }

            /** What an untagged block looks like, or null when it looks like nothing in particular. */
            fun detect(source: String): Language? {
                val trimmed = source.trim().lowercase()
                if (HTML_STARTS.any { trimmed.startsWith(it) }) return Html
                if ('{' in trimmed && CSS_SIGNS.any { it in trimmed }) return Css
                if (JS_STARTS.any { trimmed.startsWith(it) }) return Js
                return null
            }

            private val HTML_STARTS = listOf(
                "<!doctype html", "<html", "<div", "<p", "<h1", "<h2", "<span", "<section", "<header", "<nav", "<main", "<footer",
            )
            private val CSS_SIGNS = listOf("color:", "display:", "margin:", "padding:", "font-")
            private val JS_STARTS = listOf("function ", "const ", "let ", "var ", "class ", "import ")
        }
    }

    /** How an artifact sits in the answer. */
    enum class Origin {
        /** A fenced block: it has its own card with an Open button. */
        Fence,

        /** An `<artifact>` tag: the tag is hidden from the words, so the answer shows a page card for it. */
        Tag,

        /** The whole answer is an unfenced document: shown as a page card too. */
        Document,
    }
}
